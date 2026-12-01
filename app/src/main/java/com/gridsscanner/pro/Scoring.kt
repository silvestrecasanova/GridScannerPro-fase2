package com.gridsscanner.pro

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Pesos por defecto de la puntuación. Se normalizan (la suma no tiene que ser 100). El orden es el de presentación. */
val DEFAULT_SCORE_WEIGHTS: Map<String, Double> = linkedMapOf(
    "trend" to 20.0, "chop" to 15.0, "bollinger" to 10.0, "volatility" to 8.0, "emaSlope" to 8.0, "equilibrium" to 5.0,
    "volume" to 6.0, "supportResistance" to 12.0, "oscillations" to 10.0, "breakoutRisk" to 6.0
)

/** Todos los parámetros del motor, configurables. Los valores por defecto NO están calibrados con datos históricos reales. */
data class ScoreConfig(
    val weights: Map<String, Double> = DEFAULT_SCORE_WEIGHTS,
    val optimalMin: Double = 80.0,
    val goodMin: Double = 65.0,
    val regularMin: Double = 45.0,
    val dangerRisk: Double = 55.0,
    val htfAdxVeto: Double = 28.0,
    val earlyRisk: Double = 30.0,
    val possibleRisk: Double = 55.0,
    val closesPossible: Int = 1,
    val closesConfirm: Int = 4,
    val confirmMs: Long = 30L * 60L * 1000L,
    val recoverMs: Long = 3L * 3600L * 1000L,
    val rangeLookback: Int = 96,
    val pivotK: Int = 3,
    val donchianN: Int = 48
)

enum class BreakoutLevel { NONE, EARLY, POSSIBLE, CONFIRMING, CONFIRMED }

enum class Status(val label: String) {
    OPTIMAL("ÓPTIMO PARA ACTIVAR"),
    GOOD("BUENO PARA ACTIVAR"),
    REGULAR("REGULAR"),
    DANGER("PELIGRO DE RUPTURA"),
    EXIT("NO ACTIVAR / SALIR")
}

/** Una fila del desglose: valor medido, subpuntuación 0..1, peso y puntos aportados a la nota final. */
data class ScoreItem(val key: String, val raw: Double, val sub: Double, val weight: Double, val points: Double)

data class Analysis(
    val score: Double, val risk: Double, val level: BreakoutLevel,
    val breakdown: List<ScoreItem>, val riskPoints: Map<String, Double>, val activeSignals: Int,
    val support: Double, val resistance: Double, val validRange: Boolean, val rangeWidthPct: Double,
    val supportTouches: Int, val resistanceTouches: Int, val oscillations: Int,
    val closesOutside: Int, val outsideDirection: Int, val donchian: Int, val structure: Int,
    val adx: Double, val adx15: Double, val adx4h: Double, val chop: Double, val atrPct: Double, val rsi: Double, val vwapDevPct: Double
)

/** Estado persistente de la ruptura de un par (sobrevive entre escaneos). */
data class BreakoutState(val level: BreakoutLevel, val since: Long, val calmSince: Long?)

object Scoring {
    private val RISK_WEIGHTS: Map<String, Double> = linkedMapOf(
        "adxRising" to 15.0, "bbExpansion" to 15.0, "atrIncrease" to 10.0, "donchianBreak" to 20.0, "volumeSpike" to 10.0,
        "outsideCloses" to 15.0, "emaSlope" to 5.0, "structure" to 5.0, "edge" to 5.0
    )

    /** Nombres para mostrar en la app (desglose de la puntuación). */
    val LABELS: Map<String, String> = mapOf(
        "trend" to "Fuerza de tendencia (ADX)", "chop" to "Choppiness", "bollinger" to "Estabilidad de Bollinger",
        "volatility" to "Volatilidad aprovechable (ATR%)", "emaSlope" to "Pendiente de la EMA50", "equilibrium" to "Equilibrio (RSI y VWAP)",
        "volume" to "Estabilidad del volumen", "supportResistance" to "Calidad de soportes y resistencias",
        "oscillations" to "Oscilaciones dentro del rango", "breakoutRisk" to "Riesgo de ruptura (inverso)"
    )

    private fun clamp(x: Double): Double = if (x < 0.0) 0.0 else if (x > 1.0) 1.0 else x
    private fun lin(x: Double, x0: Double, x1: Double): Double = clamp((x - x0) / (x1 - x0))

    /** c15, c1h, c4h = velas CERRADAS. Requiere al menos ~100 velas de 15m y 1h y ~60 de 4h. */
    fun analyze(c15: List<Candle>, c1h: List<Candle>, c4h: List<Candle>, cfg: ScoreConfig = ScoreConfig()): Analysis {
        val b = c1h
        val closes = b.map { it.c }
        val last = b.last().c
        val adx1 = Indicators.adx(b, 14)
        val adxRise = adx1 - Indicators.adx(b.dropLast(5), 14)
        val adx15 = Indicators.adx(c15, 14)
        val adx4 = Indicators.adx(c4h, 14)
        val chop = Indicators.choppiness(b, 14)
        val atrV = Indicators.atr(b, 14)
        val atrPct = atrV / last * 100.0
        val bw = Indicators.bollingerBandwidth(b, 20)
        val bwm = Indicators.bandwidthMedian(b, 20, 40)
        val exp1 = if (bwm > 0) bw / bwm else 1.0
        val bw15 = Indicators.bollingerBandwidth(c15, 20)
        val bwm15 = Indicators.bandwidthMedian(c15, 20, 40)
        val exp15 = if (bwm15 > 0) bw15 / bwm15 else 1.0
        val slope = Levels.emaSlope(closes, 50, 5)
        val slopePrev = Levels.emaSlope(closes, 50, 5, 5)
        val rsi = Indicators.rsi(closes, 14)
        val vw = Levels.vwap(b, 48)
        val vwapDev = if (vw != 0.0) (last - vw) / vw * 100.0 else 0.0
        val vol = Indicators.volumeRatio(b, 20)
        check(!listOf(adx1, adxRise, adx15, adx4, chop, atrV, bw, bwm, bw15, bwm15, rsi, vol).any { it.isNaN() }) { "indicadores incompletos" }

        val sr = Levels.supportResistance(b, cfg.rangeLookback, cfg.pivotK, atrV)
        val valid = sr.valid
        val osc = if (valid) Levels.oscillations(b, cfg.rangeLookback, sr.support, sr.resistance) else 0
        val don = Levels.donchianDirection(b, cfg.donchianN)
        val outside = if (valid) Levels.consecutiveOutside(c15, sr.support, sr.resistance, sr.tolerance) else Pair(0, 0)
        val struct = Levels.structure(sr.highs, sr.lows)
        val pos = if (valid) (last - sr.support) / (sr.resistance - sr.support) else 0.5
        val edge = valid && (pos >= 0.85 || pos <= 0.15)
        val atrR = Levels.atrRatio(b)

        // --- riesgo de ruptura (0..100): 9 señales con peso fijo ---
        val pts = linkedMapOf<String, Double>()
        pts["adxRising"] = if (adx1 >= 15) 15.0 * lin(adxRise, 2.0, 8.0) else 0.0
        pts["bbExpansion"] = 15.0 * lin(max(exp1, exp15), 1.2, 1.8)
        pts["atrIncrease"] = 10.0 * lin(atrR, 1.2, 2.0)
        pts["donchianBreak"] = if (don != 0) 20.0 else 0.0
        pts["volumeSpike"] = 10.0 * lin(vol, 1.5, 3.0)
        pts["outsideCloses"] = 15.0 * min(outside.first / 4.0, 1.0)
        pts["emaSlope"] = if (abs(slope) > abs(slopePrev)) 5.0 * lin(abs(slope), 0.2, 0.6) else 0.0
        pts["structure"] = if (struct != 0) 5.0 else 0.0
        pts["edge"] = if (edge) 5.0 else 0.0
        var riskSum = 0.0
        for ((_, v) in pts) riskSum += v
        val risk = min(100.0, riskSum)
        var active = 0
        for ((k, v) in pts) {
            if (v >= 0.5 * (RISK_WEIGHTS[k] ?: 0.0)) active++
        }
        val level = when {
            valid && outside.first >= cfg.closesConfirm -> BreakoutLevel.CONFIRMING
            (valid && outside.first >= cfg.closesPossible) || risk >= cfg.possibleRisk || (!valid && don != 0) -> BreakoutLevel.POSSIBLE
            risk >= cfg.earlyRisk || active >= 2 -> BreakoutLevel.EARLY
            else -> BreakoutLevel.NONE
        }

        // --- puntuación de lateralización: 10 componentes con subpuntuación 0..1 y peso configurable ---
        val touches = min(sr.supportTouches, sr.resistanceTouches)
        val sub = linkedMapOf<String, Double>()
        sub["trend"] = max(0.0, (1 - lin(adx1, 16.0, 28.0)) - 0.5 * lin(adxRise, 2.0, 10.0))
        sub["chop"] = lin(chop, 45.0, 61.8)
        sub["bollinger"] = 1 - lin(exp1, 1.15, 1.6)
        sub["volatility"] = min(lin(atrPct, 0.12, 0.25), 1 - lin(atrPct, 2.0, 3.5))
        sub["emaSlope"] = 1 - lin(abs(slope), 0.15, 0.6)
        val vwapPart = if (atrPct > 0) 1 - lin(abs(vwapDev) / atrPct, 0.5, 2.5) else 0.5
        sub["equilibrium"] = 0.5 * (1 - lin(abs(rsi - 50), 8.0, 25.0)) + 0.5 * vwapPart
        sub["volume"] = 1 - lin(vol, 1.5, 3.0)
        sub["supportResistance"] = if (!valid) 0.0 else when (touches) { 0 -> 0.0; 1 -> 0.3; 2 -> 0.6; else -> 1.0 }
        sub["oscillations"] = min(osc / 4.0, 1.0)
        sub["breakoutRisk"] = 1 - risk / 100.0
        val raw = linkedMapOf(
            "trend" to adx1, "chop" to chop, "bollinger" to exp1, "volatility" to atrPct, "emaSlope" to abs(slope), "equilibrium" to rsi,
            "volume" to vol, "supportResistance" to touches.toDouble(), "oscillations" to osc.toDouble(), "breakoutRisk" to risk
        )
        var totalW = 0.0
        for ((_, wk) in cfg.weights) totalW += wk
        var weighted = 0.0
        for ((k, wk) in cfg.weights) weighted += wk * (sub[k] ?: 0.0)
        val score = 100.0 * weighted / totalW
        val breakdown = ArrayList<ScoreItem>()
        for ((k, wk) in cfg.weights) {
            val s = sub[k] ?: 0.0
            breakdown.add(ScoreItem(k, raw[k] ?: 0.0, s, wk, 100.0 * wk * s / totalW))
        }
        return Analysis(
            score, risk, level, breakdown, pts, active, sr.support, sr.resistance, valid, sr.widthPct, sr.supportTouches, sr.resistanceTouches,
            osc, outside.first, outside.second, don, struct, adx1, adx15, adx4, chop, atrPct, rsi, vwapDev
        )
    }

    /** Estado visual. El NIVEL DE RUPTURA manda sobre la puntuación: en confirmación = naranja, confirmada = rojo. */
    fun classify(score: Double, level: BreakoutLevel, risk: Double, adx4h: Double, cfg: ScoreConfig = ScoreConfig()): Pair<Status, List<String>> {
        if (level == BreakoutLevel.CONFIRMED) return Pair(Status.EXIT, listOf("ruptura confirmada"))
        if (level == BreakoutLevel.CONFIRMING) return Pair(Status.DANGER, listOf("ruptura en confirmación"))
        if (level == BreakoutLevel.POSSIBLE) return Pair(Status.DANGER, listOf("posible ruptura"))
        if (score < cfg.regularMin) return Pair(Status.EXIT, listOf("puntuación ${Math.round(score)} menor que ${cfg.regularMin.toInt()}: rango no apto"))
        if (risk >= cfg.dangerRisk) return Pair(Status.DANGER, listOf("riesgo de ruptura ${Math.round(risk)}"))
        val reasons = ArrayList<String>()
        var st = if (score >= cfg.optimalMin && level == BreakoutLevel.NONE) Status.OPTIMAL else if (score >= cfg.goodMin) Status.GOOD else Status.REGULAR
        if (level == BreakoutLevel.EARLY) reasons.add("advertencia temprana")
        if (adx4h >= cfg.htfAdxVeto && (st == Status.OPTIMAL || st == Status.GOOD)) {
            st = Status.REGULAR
            reasons.add("4h con tendencia fuerte (ADX ${Math.round(adx4h)})")
        }
        return Pair(st, reasons)
    }
}

/**
 * Persistencia de la ruptura entre escaneos.
 * - CONFIRMADA sólo si "en confirmación" se mantiene confirmMs sin interrupción.
 * - Una vez confirmada no se libera hasta llevar recoverMs de calma (evita parpadeos).
 * - Por debajo de "en confirmación" no hay inercia: una falsa ruptura (mecha, vuelta al rango) baja de inmediato.
 */
object BreakoutTracker {
    fun update(prev: BreakoutState?, instant: BreakoutLevel, nowMs: Long, cfg: ScoreConfig = ScoreConfig()): BreakoutState {
        val lvl = prev?.level ?: BreakoutLevel.NONE
        val prevSince = prev?.since ?: nowMs
        if (instant == BreakoutLevel.CONFIRMING) {
            if (lvl == BreakoutLevel.CONFIRMED) return BreakoutState(BreakoutLevel.CONFIRMED, prevSince, null)
            if (lvl == BreakoutLevel.CONFIRMING) {
                if (nowMs - prevSince >= cfg.confirmMs) return BreakoutState(BreakoutLevel.CONFIRMED, nowMs, null)
                return BreakoutState(BreakoutLevel.CONFIRMING, prevSince, null)
            }
            return BreakoutState(BreakoutLevel.CONFIRMING, nowMs, null)
        }
        if (lvl == BreakoutLevel.CONFIRMED) {
            val calm = prev?.calmSince ?: nowMs
            if (nowMs - calm >= cfg.recoverMs) return BreakoutState(instant, nowMs, null)
            return BreakoutState(BreakoutLevel.CONFIRMED, prevSince, calm)
        }
        if (instant == lvl) return BreakoutState(lvl, prevSince, null)
        return BreakoutState(instant, nowMs, null)
    }
}
