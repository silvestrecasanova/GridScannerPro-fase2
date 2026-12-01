package com.gridsscanner.pro

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Vela de mercado. t = hora de apertura (ms desde 1970). */
data class Candle(val t: Long, val o: Double, val h: Double, val l: Double, val c: Double, val v: Double)

/**
 * Indicadores técnicos PUROS (sin Android ni red), por eso se pueden probar en la JVM.
 * Las definiciones son idénticas a las de la referencia en Python (carpeta reference/indicators_ref.py)
 * y las pruebas unitarias comparan ambas con vectores generados desde esa referencia.
 *
 * Convención: si no hay datos suficientes devuelven Double.NaN (nunca un valor "neutral" inventado).
 */
object Indicators {

    fun trueRange(prev: Candle, cur: Candle): Double =
        max(cur.h - cur.l, max(abs(cur.h - prev.c), abs(cur.l - prev.c)))

    /** EMA con semilla = primer valor. Devuelve una serie del mismo tamaño que la entrada. */
    fun ema(x: List<Double>, n: Int): List<Double> {
        if (x.isEmpty()) return emptyList()
        val k = 2.0 / (n + 1)
        val out = ArrayList<Double>(x.size)
        var e = x[0]
        for (v in x) {
            e = v * k + e * (1 - k)
            out.add(e)
        }
        return out
    }

    /** RSI de Wilder: primeras medias simples y luego suavizado (previo*(n-1)+actual)/n. Necesita n+1 cierres. */
    fun rsi(x: List<Double>, n: Int): Double {
        if (x.size < n + 1) return Double.NaN
        var gain = 0.0
        var loss = 0.0
        for (i in 1..n) {
            val d = x[i] - x[i - 1]
            if (d > 0) gain += d else loss -= d
        }
        var avgGain = gain / n
        var avgLoss = loss / n
        for (i in n + 1 until x.size) {
            val d = x[i] - x[i - 1]
            val g = if (d > 0) d else 0.0
            val l = if (d < 0) -d else 0.0
            avgGain = (avgGain * (n - 1) + g) / n
            avgLoss = (avgLoss * (n - 1) + l) / n
        }
        if (avgLoss == 0.0) return if (avgGain == 0.0) 50.0 else 100.0
        return 100.0 - 100.0 / (1.0 + avgGain / avgLoss)
    }

    /** ATR de Wilder (suavizado exponencial de Wilder sobre el rango verdadero). Necesita n+1 velas. */
    fun atr(x: List<Candle>, n: Int): Double {
        if (x.size < n + 1) return Double.NaN
        val tr = DoubleArray(x.size - 1) { i -> trueRange(x[i], x[i + 1]) }
        var a = 0.0
        for (i in 0 until n) a += tr[i]
        a /= n
        for (i in n until tr.size) a = (a * (n - 1) + tr[i]) / n
        return a
    }

    private fun dxOf(sp: Double, sm: Double, st: Double): Double {
        if (st == 0.0) return 0.0
        val pdi = 100.0 * sp / st
        val mdi = 100.0 * sm / st
        val s = pdi + mdi
        return if (s == 0.0) 0.0 else 100.0 * abs(pdi - mdi) / s
    }

    /**
     * ADX de Wilder: +DM, -DM y TR suavizados -> DI -> DX -> ADX suavizado.
     * Necesita al menos 2n velas. (La versión original promediaba DX de una sola vela y daba 70-100 siempre.)
     */
    fun adx(x: List<Candle>, n: Int): Double {
        if (x.size < 2 * n) return Double.NaN
        val m = x.size - 1
        val pdm = DoubleArray(m)
        val mdm = DoubleArray(m)
        val tr = DoubleArray(m)
        for (i in 0 until m) {
            val p = x[i]
            val c = x[i + 1]
            val up = c.h - p.h
            val dn = p.l - c.l
            pdm[i] = if (up > dn && up > 0) up else 0.0
            mdm[i] = if (dn > up && dn > 0) dn else 0.0
            tr[i] = trueRange(p, c)
        }
        var sp = 0.0
        var sm = 0.0
        var st = 0.0
        for (i in 0 until n) {
            sp += pdm[i]
            sm += mdm[i]
            st += tr[i]
        }
        val dx = ArrayList<Double>(m - n + 1)
        dx.add(dxOf(sp, sm, st))
        for (i in n until m) {
            sp = sp - sp / n + pdm[i]
            sm = sm - sm / n + mdm[i]
            st = st - st / n + tr[i]
            dx.add(dxOf(sp, sm, st))
        }
        var a = 0.0
        for (i in 0 until n) a += dx[i]
        a /= n
        for (i in n until dx.size) a = (a * (n - 1) + dx[i]) / n
        return a
    }

    /** Choppiness Index: 100*ln(suma TR / (máx - mín)) / ln(n). Alto = mercado congestionado. */
    fun choppiness(x: List<Candle>, n: Int): Double {
        if (x.size < n + 1) return Double.NaN
        val w = x.takeLast(n + 1)
        var tr = 0.0
        for (i in 0 until w.size - 1) tr += trueRange(w[i], w[i + 1])
        val hi = w.maxOf { it.h }
        val lo = w.minOf { it.l }
        if (hi <= lo || tr <= 0.0) return 50.0
        return 100.0 * ln(tr / (hi - lo)) / ln(n.toDouble())
    }

    /** Ancho de Bollinger (k=2, desviación poblacional): (superior - inferior) / media * 100 = 4*sd/media*100. */
    fun bollingerBandwidth(x: List<Candle>, n: Int): Double {
        if (x.size < n) return Double.NaN
        val c = x.takeLast(n).map { it.c }
        val m = c.average()
        if (m == 0.0) return 0.0
        var s = 0.0
        for (v in c) s += (v - m) * (v - m)
        return 4.0 * sqrt(s / n) / m * 100.0
    }

    /** Mediana del ancho de Bollinger en las ÚLTIMAS `count` ventanas (la versión original usaba las más antiguas). */
    fun bandwidthMedian(x: List<Candle>, n: Int, count: Int): Double {
        val k = min(count, x.size - n + 1)
        if (k <= 0) return Double.NaN
        val vals = ArrayList<Double>(k)
        for (j in 0 until k) {
            val end = x.size - j
            vals.add(bollingerBandwidth(x.subList(end - n, end), n))
        }
        vals.sort()
        return vals[vals.size / 2]
    }

    /** Amplitud porcentual (máx - mín) / último cierre * 100 en las últimas n velas. */
    fun rangePct(x: List<Candle>, n: Int): Double {
        if (x.isEmpty()) return Double.NaN
        val w = x.takeLast(min(n, x.size))
        val p = w.last().c
        if (p == 0.0) return 0.0
        return (w.maxOf { it.h } - w.minOf { it.l }) / p * 100.0
    }

    /** Eficiencia de Kaufman: |cambio neto| / recorrido total. Cerca de 0 = lateral, cerca de 1 = tendencia limpia. */
    fun efficiency(x: List<Candle>, n: Int): Double {
        if (x.size < n + 1) return Double.NaN
        val w = x.takeLast(n + 1)
        val net = abs(w.last().c - w.first().c)
        var path = 0.0
        for (i in 0 until w.size - 1) path += abs(w[i + 1].c - w[i].c)
        return if (path == 0.0) 0.0 else net / path
    }

    /** Cercanía del precio al borde más próximo del rango reciente: 0.5 = centro, 1.0 = en el borde. */
    fun edgeProximity(x: List<Candle>, n: Int): Double {
        if (x.isEmpty()) return Double.NaN
        val w = x.takeLast(min(n, x.size))
        val hi = w.maxOf { it.h }
        val lo = w.minOf { it.l }
        val p = w.last().c
        if (hi <= lo) return 0.0
        val pos = (p - lo) / (hi - lo)
        return max(pos, 1 - pos).coerceIn(0.0, 1.0)
    }

    /** Volumen de la última vela / media de las n-1 anteriores. */
    fun volumeRatio(x: List<Candle>, n: Int): Double {
        if (x.size < n || n < 2) return Double.NaN
        val v = x.takeLast(n).map { it.v }
        val avg = v.dropLast(1).average()
        return if (avg <= 0.0) 1.0 else v.last() / avg
    }

    /** Dirección según EMA20 vs EMA50: 1 alcista, -1 bajista, 0 sin dirección (banda de ±0.2%). */
    fun directionalTrend(x: List<Candle>): Int {
        val closes = x.map { it.c }
        val e20 = ema(closes, 20).last()
        val e50 = ema(closes, 50).last()
        return if (e20 > e50 * 1.002) 1 else if (e20 < e50 * 0.998) -1 else 0
    }
}
