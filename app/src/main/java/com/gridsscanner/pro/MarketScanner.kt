package com.gridsscanner.pro

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val http = OkHttpClient.Builder().callTimeout(18, TimeUnit.SECONDS).build()
private const val BASE = "https://api.binance.com"

data class MarketResult(
    val symbol: String, val price: Double, val volumeUsdt: Double, val score: Int,
    val status: String, val detail: String, val adx: Double, val chop: Double,
    val atrPct: Double, val rangePct: Double, val breakoutRisk: Int, val updated: Long,
    val level: Int = 0, val support: Double = 0.0, val resistance: Double = 0.0,
    val reasons: List<String> = emptyList(), val breakdown: List<ScoreItem> = emptyList()
)

object MarketScanner {

    private fun get(path: String): String {
        val req = Request.Builder().url(BASE + path).header("User-Agent", "GridScannerPro/1.0").build()
        http.newCall(req).execute().use { response ->
            if (!response.isSuccessful) error("Binance HTTP ${response.code}")
            return response.body?.string() ?: error("Respuesta vacía de Binance")
        }
    }

    suspend fun scan(
        onProgress: (String) -> Unit = {},
        states: MutableMap<String, BreakoutState> = HashMap(),
        cfg: ScoreConfig = ScoreConfig()
    ): List<MarketResult> = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val exchange = JSONObject(get("/api/v3/exchangeInfo"))
        val symbols = exchange.getJSONArray("symbols")
        fun tradable(s: JSONObject): Boolean = s.optString("status") == "TRADING" &&
            s.optString("quoteAsset") == "USDT" && s.optBoolean("isSpotTradingAllowed", true)
        val listedBases = mutableSetOf<String>()
        for (i in 0 until symbols.length()) {
            val s = symbols.getJSONObject(i)
            if (tradable(s)) listedBases.add(s.optString("baseAsset"))
        }
        val allowed = mutableSetOf<String>()
        for (i in 0 until symbols.length()) {
            val s = symbols.getJSONObject(i)
            if (tradable(s) && !SymbolRules.isExcludedBase(s.optString("baseAsset"), listedBases)) allowed.add(s.optString("symbol"))
        }
        val tickers = JSONArray(get("/api/v3/ticker/24hr"))
        val candidates = mutableListOf<Triple<String, Double, Double>>()
        for (i in 0 until tickers.length()) {
            val t = tickers.getJSONObject(i); val sym = t.optString("symbol")
            if (sym in allowed) {
                val qv = t.optString("quoteVolume").toDoubleOrNull() ?: 0.0
                val price = t.optString("lastPrice").toDoubleOrNull() ?: 0.0
                if (qv >= 2_000_000.0 && price > 0) candidates.add(Triple(sym, qv, price))
            }
        }
        val top = candidates.sortedByDescending { it.second }.take(100)
        if (top.isEmpty()) error("Binance no devolvió pares USDT con el filtro mínimo de liquidez.")
        val results = coroutineScope {
            val gate = Semaphore(6)
            top.mapIndexed { idx, item -> async {
                gate.withPermit {
                    try {
                        val r = analyze(item.first, item.second, item.third, states, cfg, nowMs)
                        onProgress("Analizando ${idx + 1}/${top.size}: ${item.first}")
                        r
                    } catch (e: Exception) {
                        onProgress("Omitido ${item.first}: ${e.message ?: "error"}"); null
                    }
                }
            } }.awaitAll().filterNotNull()
        }
        results.sortedByDescending { it.score }
    }

    private fun klines(symbol: String, interval: String): List<Candle> {
        val arr = JSONArray(get("/api/v3/klines?symbol=$symbol&interval=$interval&limit=300"))
        return (0 until arr.length()).map { i ->
            val a = arr.getJSONArray(i)
            Candle(a.getLong(0), a.getString(1).toDouble(), a.getString(2).toDouble(), a.getString(3).toDouble(), a.getString(4).toDouble(), a.getString(5).toDouble())
        }.dropLast(1) // Solo velas cerradas; evita señales que cambian intravela.
    }

    private suspend fun analyze(
        symbol: String, qv: Double, price: Double,
        states: MutableMap<String, BreakoutState>, cfg: ScoreConfig, nowMs: Long
    ): MarketResult = coroutineScope {
        val f15 = async(Dispatchers.IO) { klines(symbol, "15m") }
        val f1h = async(Dispatchers.IO) { klines(symbol, "1h") }
        val f4h = async(Dispatchers.IO) { klines(symbol, "4h") }
        val a = f15.await(); val b = f1h.await(); val c = f4h.await()
        check(a.size >= 100 && b.size >= 100 && c.size >= 60) { "historial insuficiente (${a.size}/${b.size}/${c.size} velas)" }
        val an = Scoring.analyze(a, b, c, cfg)
        val state = synchronized(states) {
            val s = BreakoutTracker.update(states[symbol], an.level, nowMs, cfg)
            states[symbol] = s
            s
        }
        val classified = Scoring.classify(an.score, state.level, an.risk, an.adx4h, cfg)
        val detail = "ADX 1h ${fmt(an.adx)} / 15m ${fmt(an.adx15)} / 4h ${fmt(an.adx4h)} · CHOP ${fmt(an.chop)} · ATR ${fmt(an.atrPct)}% · " +
            "Rango ${fmt(an.rangeWidthPct)}% · Toques ${an.supportTouches}/${an.resistanceTouches} · Osc ${an.oscillations}"
        MarketResult(
            symbol, price, qv, an.score.toInt(), classified.first.label, detail, an.adx, an.chop, an.atrPct, an.rangeWidthPct,
            an.risk.toInt(), System.currentTimeMillis(), state.level.ordinal, an.support, an.resistance, classified.second, an.breakdown
        )
    }

    private fun fmt(v: Double) = String.format(java.util.Locale.US, "%.1f", v)
}
