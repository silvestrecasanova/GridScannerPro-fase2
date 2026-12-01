package com.gridsscanner.pro

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Pivot(val index: Int, val price: Double)

/** Rango estimado: soporte/resistencia, cuántas veces se "tocaron" (pivotes agrupados) y su amplitud. */
data class RangeInfo(
    val support: Double, val resistance: Double, val supportTouches: Int, val resistanceTouches: Int,
    val tolerance: Double, val widthPct: Double, val valid: Boolean, val highs: List<Pivot>, val lows: List<Pivot>
)

/**
 * Niveles de precio y estructura (puro, sin Android). Idéntico a reference/engine_ref.py.
 * Todas las funciones esperan velas CERRADAS.
 */
object Levels {

    /** Cierre de la última vela vs. canal Donchian de las n velas ANTERIORES (sin incluirla): 1 rompe arriba, -1 abajo, 0 dentro. */
    fun donchianDirection(x: List<Candle>, n: Int): Int {
        val prev = x.subList(x.size - n - 1, x.size - 1)
        val up = prev.maxOf { it.h }
        val lo = prev.minOf { it.l }
        val c = x.last().c
        return if (c > up) 1 else if (c < lo) -1 else 0
    }

    /** VWAP móvil de las últimas n velas (precio típico (h+l+c)/3 ponderado por volumen). */
    fun vwap(x: List<Candle>, n: Int): Double {
        val w = x.takeLast(n)
        val sv = w.sumOf { it.v }
        if (sv <= 0.0) return w.last().c
        return w.sumOf { ((it.h + it.l + it.c) / 3.0) * it.v } / sv
    }

    /** Pivotes confirmados: máximo (mínimo) estrictamente mayor (menor) que las k velas previas y >= (<=) que las k siguientes. */
    fun pivots(x: List<Candle>, k: Int): Pair<List<Pivot>, List<Pivot>> {
        val highs = ArrayList<Pivot>()
        val lows = ArrayList<Pivot>()
        for (i in k until x.size - k) {
            var leftH = Double.NEGATIVE_INFINITY
            var rightH = Double.NEGATIVE_INFINITY
            var leftL = Double.POSITIVE_INFINITY
            var rightL = Double.POSITIVE_INFINITY
            for (j in i - k until i) {
                leftH = max(leftH, x[j].h)
                leftL = min(leftL, x[j].l)
            }
            for (j in i + 1..i + k) {
                rightH = max(rightH, x[j].h)
                rightL = min(rightL, x[j].l)
            }
            if (x[i].h > leftH && x[i].h >= rightH) highs.add(Pivot(i, x[i].h))
            if (x[i].l < leftL && x[i].l <= rightL) lows.add(Pivot(i, x[i].l))
        }
        return Pair(highs, lows)
    }

    /**
     * Límites del rango: resistencia = grupo de pivotes altos más alto; soporte = grupo de pivotes bajos más bajo.
     * Un grupo = pivotes a menos de `tolerance` del extremo; "toques" = cuántos pivotes tiene el grupo.
     */
    fun supportResistance(x: List<Candle>, lookback: Int, k: Int, atrValue: Double): RangeInfo {
        val w = x.takeLast(lookback)
        val last = w.last().c
        val tol = max(0.5 * atrValue, 0.0015 * last)
        val (highs, lows) = pivots(w, k)
        var resistance = 0.0
        var rt = 0
        if (highs.isNotEmpty()) {
            val r0 = highs.maxOf { it.price }
            val cluster = highs.filter { abs(it.price - r0) <= tol }
            resistance = cluster.sumOf { it.price } / cluster.size
            rt = cluster.size
        } else {
            resistance = w.maxOf { it.h }
        }
        var support = 0.0
        var st = 0
        if (lows.isNotEmpty()) {
            val s0 = lows.minOf { it.price }
            val cluster = lows.filter { abs(it.price - s0) <= tol }
            support = cluster.sumOf { it.price } / cluster.size
            st = cluster.size
        } else {
            support = w.minOf { it.l }
        }
        val valid = resistance > support
        val width = if (valid) (resistance - support) / ((resistance + support) / 2.0) * 100.0 else 0.0
        return RangeInfo(support, resistance, st, rt, tol, width, valid, highs, lows)
    }

    /** Viajes completos entre el cuarto inferior y el cuarto superior del rango. */
    fun oscillations(x: List<Candle>, lookback: Int, support: Double, resistance: Double): Int {
        if (resistance <= support) return 0
        val loZ = support + 0.25 * (resistance - support)
        val upZ = support + 0.75 * (resistance - support)
        var state = 0
        var count = 0
        for (k in x.takeLast(lookback)) {
            val c = k.c
            var z = 0
            if (c <= loZ) z = 1 else if (c >= upZ) z = 2
            if (z == 0) continue
            if (state != 0 && z != state) count++
            state = z
        }
        return count
    }

    /** Cierres de 15 min consecutivos (desde el último) fuera del rango y del mismo lado. Las mechas NO cuentan, sólo los cierres. Devuelve (cantidad, lado). */
    fun consecutiveOutside(c15: List<Candle>, support: Double, resistance: Double, tol: Double): Pair<Int, Int> {
        fun side(c: Double): Int = if (c > resistance + tol) 1 else if (c < support - tol) -1 else 0
        val last = side(c15.last().c)
        if (last == 0) return Pair(0, 0)
        var n = 0
        for (i in c15.indices.reversed()) {
            if (side(c15[i].c) == last) n++ else break
        }
        return Pair(n, last)
    }

    /** 1 = máximos y mínimos crecientes, -1 = decrecientes, 0 = sin estructura clara. */
    fun structure(highs: List<Pivot>, lows: List<Pivot>): Int {
        if (highs.size < 2 || lows.size < 2) return 0
        val h1 = highs[highs.size - 1].price
        val h0 = highs[highs.size - 2].price
        val l1 = lows[lows.size - 1].price
        val l0 = lows[lows.size - 2].price
        if (h1 > h0 && l1 > l0) return 1
        if (h1 < h0 && l1 < l0) return -1
        return 0
    }

    /** Rango verdadero reciente (10 velas) / histórico (velas -100 a -20). */
    fun atrRatio(x: List<Candle>): Double {
        val tr = DoubleArray(x.size - 1) { i -> Indicators.trueRange(x[i], x[i + 1]) }.toList()
        val now = tr.takeLast(10).sum() / 10.0
        val baseList = tr.takeLast(100).dropLast(20)
        val base = baseList.sum() / baseList.size
        return if (base <= 0.0) 1.0 else now / base
    }

    /** Pendiente (%) de la EMA n entre `bars` velas atrás y ahora; offset desplaza el punto final hacia atrás. */
    fun emaSlope(closes: List<Double>, n: Int, bars: Int, offset: Int = 0): Double {
        val e = Indicators.ema(closes, n)
        val i = e.size - 1 - offset
        return (e[i] - e[i - bars]) / e[i] * 100.0
    }
}
