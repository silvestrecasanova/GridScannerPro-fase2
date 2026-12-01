package com.gridsscanner.pro

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Datos de un mercado necesarios para planificar (sin Android ni red). */
data class PlanInput(
    val symbol: String,
    val capital: Double,          // USDT disponibles para este grid
    val price: Double,
    val support: Double,
    val resistance: Double,
    val atrPct1h: Double,         // ATR(14) de 1h en % del precio
    val breakoutRisk: Int = 0,    // 0..100
    val feePct: Double = 0.10     // comisión por operación (0.10 normal, 0.075 pagando con BNB)
)

/** Ganancia estimada por escenario (USDT por día). */
data class Scenario(val name: String, val cyclesPerDay: Double, val profitPerDay: Double)

data class GridPlan(
    val symbol: String,
    val viable: Boolean,
    val lower: Double,
    val upper: Double,
    val grids: Int,
    val spacingPct: Double,       // separación geométrica entre niveles
    val perOrderUsdt: Double,     // capital por nivel
    val netPerCyclePct: Double,   // ganancia neta de un ciclo compra->venta, tras comisiones
    val scenarios: List<Scenario>,
    val lossIfBreakdownUsdt: Double, // pérdida latente si el precio cae hasta el límite inferior
    val rangeFromScanner: Boolean,
    val warnings: List<String>
) {
    val base: Scenario? get() = scenarios.firstOrNull { it.name == "Base" }
}

/**
 * Planificador de configuración de grid según el capital.
 *
 * IMPORTANTE: la ganancia es una ESTIMACIÓN heurística con supuestos sin calibrar contra datos reales
 * (se validará en la fase de backtesting). No es una promesa ni una probabilidad.
 *
 * Modelo:
 *  - Niveles geométricos: r = (U/L)^(1/N). Un ciclo (comprar en p, vender en p*r) gana (r-1) - fee*(1+r).
 *  - Recorrido diario del precio ≈ ATR1h% * 24 * 0.6.
 *  - Ciclos/día = captura * recorrido / (2 * separación). La captura baja cuando la separación es grande
 *    frente a la volatilidad (el precio rara vez completa un tramo entero).
 *  - Se elige N que maximiza la ganancia diaria base, respetando orden mínimo y margen neto mínimo.
 */
object GridPlanner {
    const val MIN_ORDER_USDT = 5.0          // mínimo habitual de Binance Spot; verifícalo por par
    const val MIN_ORDER_MARGIN = 1.2        // colchón sobre el mínimo
    const val MIN_GRIDS = 5
    const val MAX_GRIDS = 150
    const val MIN_NET_PER_CYCLE_PCT = 0.10
    const val PATH_FACTOR = 0.6
    const val MAX_CAPTURE = 0.7
    val SCENARIO_FACTORS = listOf("Conservador" to 0.4, "Base" to 0.7, "Optimista" to 1.0)

    fun netPerCyclePct(ratio: Double, feePct: Double): Double {
        val f = feePct / 100.0
        return ((ratio - 1.0) - f * (1.0 + ratio)) * 100.0
    }

    fun capture(spacingPct: Double, atrPct1h: Double): Double {
        if (atrPct1h <= 0.0) return 0.0
        val k = spacingPct / atrPct1h
        return if (k <= 1.0) MAX_CAPTURE else MAX_CAPTURE / k.pow(1.5)
    }

    /** Ciclos completos por día (escenario "captura total" = 1.0 de los factores de escenario). */
    fun rawCyclesPerDay(spacingPct: Double, atrPct1h: Double): Double {
        if (spacingPct <= 0.0) return 0.0
        val path = atrPct1h * 24.0 * PATH_FACTOR
        return capture(spacingPct, atrPct1h) * path / (2.0 * spacingPct)
    }

    fun plan(i: PlanInput): GridPlan {
        val warnings = mutableListOf<String>()
        var lower = i.support
        var upper = i.resistance
        var fromScanner = true
        if (!(upper > lower && lower > 0.0)) {
            // Rango no detectado: se estima con la volatilidad.
            val half = max(4.0 * i.atrPct1h, 2.0) / 100.0
            lower = i.price * (1.0 - half)
            upper = i.price * (1.0 + half)
            fromScanner = false
            warnings += "No se detectó un rango claro; el rango se estimó con la volatilidad (±${"%.1f".format(java.util.Locale.US, half * 100)}%)."
        }
        if (i.price < lower || i.price > upper) warnings += "El precio actual está fuera del rango sugerido: no actives el grid hasta que vuelva dentro."
        if (i.breakoutRisk >= 52) warnings += "Riesgo de ruptura alto (${i.breakoutRisk}%): el grid podría quedar fuera de rango."

        val maxByCapital = floor(i.capital / (MIN_ORDER_USDT * MIN_ORDER_MARGIN)).toInt()
        val maxN = min(MAX_GRIDS, maxByCapital)
        if (maxN < MIN_GRIDS) {
            warnings += "Capital insuficiente: con ${"%.2f".format(java.util.Locale.US, i.capital)} USDT no alcanzan $MIN_GRIDS órdenes de al menos ${"%.0f".format(java.util.Locale.US, MIN_ORDER_USDT * MIN_ORDER_MARGIN)} USDT. Necesitas como mínimo ${"%.0f".format(java.util.Locale.US, MIN_GRIDS * MIN_ORDER_USDT * MIN_ORDER_MARGIN)} USDT."
            return empty(i, lower, upper, fromScanner, warnings)
        }

        var bestN = -1
        var bestProfit = -1.0
        for (n in MIN_GRIDS..maxN) {
            val ratio = (upper / lower).pow(1.0 / n)
            if (netPerCyclePct(ratio, i.feePct) < MIN_NET_PER_CYCLE_PCT) continue
            val spacing = (ratio - 1.0) * 100.0
            val profit = rawCyclesPerDay(spacing, i.atrPct1h) * (i.capital / n) * netPerCyclePct(ratio, i.feePct) / 100.0
            if (profit > bestProfit) { bestProfit = profit; bestN = n }
        }
        if (bestN < 0) {
            warnings += "El rango es demasiado estrecho para cubrir las comisiones con al menos $MIN_GRIDS grids; no conviene operar este par con este rango."
            return empty(i, lower, upper, fromScanner, warnings)
        }

        val ratio = (upper / lower).pow(1.0 / bestN)
        val spacing = (ratio - 1.0) * 100.0
        val net = netPerCyclePct(ratio, i.feePct)
        val perOrder = i.capital / bestN
        val raw = rawCyclesPerDay(spacing, i.atrPct1h)
        val scenarios = SCENARIO_FACTORS.map { (name, factor) ->
            val cycles = raw * factor
            Scenario(name, cycles, cycles * perOrder * net / 100.0)
        }
        if (perOrder < MIN_ORDER_USDT * 2) warnings += "Órdenes pequeñas (${"%.1f".format(java.util.Locale.US, perOrder)} USDT): el redondeo de cantidades de Binance puede restar precisión."
        if (scenarios[1].profitPerDay <= 0.0) warnings += "La ganancia estimada es prácticamente nula con esta volatilidad."

        return GridPlan(
            i.symbol, true, lower, upper, bestN, spacing, perOrder, net, scenarios,
            lossIfBreakdown(lower, upper, bestN, i.price, perOrder), fromScanner, warnings
        )
    }

    /** Pérdida latente aproximada (USDT, sin comisiones) si el precio cae desde el actual hasta el límite inferior y se llenan todas las compras. */
    fun lossIfBreakdown(lower: Double, upper: Double, n: Int, price: Double, perOrder: Double): Double {
        val ratio = (upper / lower).pow(1.0 / n)
        var loss = 0.0
        for (k in 0 until n) {
            val level = lower * ratio.pow(k.toDouble())   // niveles de compra: lower .. antes de upper
            if (level < price) loss += perOrder * (1.0 - lower / level)
        }
        return loss
    }

    /** Niveles del grid (N+1 precios de lower a upper). */
    fun levels(lower: Double, upper: Double, n: Int): List<Double> {
        val ratio = (upper / lower).pow(1.0 / n)
        return (0..n).map { lower * ratio.pow(it.toDouble()) }
    }

    private fun empty(i: PlanInput, lo: Double, hi: Double, fromScanner: Boolean, w: List<String>) =
        GridPlan(i.symbol, false, lo, hi, 0, 0.0, 0.0, 0.0, emptyList(), 0.0, fromScanner, w)
}
