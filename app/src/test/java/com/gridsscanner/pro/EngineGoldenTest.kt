package com.gridsscanner.pro

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ARCHIVO GENERADO por reference/generate_engine_tests.py (no editar a mano).
 * Compara el motor Kotlin (Scoring/Levels) con la referencia en Python sobre escenarios completos de 1.600 velas de 15 minutos
 * (archivos engine_*.csv en src/test/resources). 1h y 4h se obtienen agrupando velas de 15m, igual que en Python.
 */
class EngineGoldenTest {
    private data class Exp(
        val score: Double, val risk: Double, val level: Int, val support: Double, val resistance: Double, val sTouches: Int, val rTouches: Int,
        val osc: Int, val outside: Int, val adx: Double, val adx15: Double, val adx4h: Double, val chop: Double, val atrPct: Double,
        val rsi: Double, val vwapDev: Double, val status: String, val subs: List<Double>
    )

    private fun load(name: String): List<Candle> {
        val stream = javaClass.classLoader!!.getResourceAsStream("engine_$name.csv")!!
        return stream.bufferedReader().readLines().filter { it.isNotBlank() }.map { line ->
            val p = line.split(",")
            Candle(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toDouble(), p[4].toDouble(), p[5].toDouble())
        }
    }

    private fun aggregate(x: List<Candle>, per: Int): List<Candle> {
        val out = ArrayList<Candle>()
        var i = 0
        while (i + per <= x.size) {
            val g = x.subList(i, i + per)
            out.add(Candle(g[0].t, g[0].o, g.maxOf { it.h }, g.minOf { it.l }, g.last().c, g.sumOf { it.v }))
            i += per
        }
        return out
    }

    private fun near(msg: String, expected: Double, actual: Double) {
        assertEquals(msg, expected, actual, 1e-6 * maxOf(1.0, Math.abs(expected)))
    }

    private fun verify(name: String, e: Exp) {
        val a = load(name)
        val b = aggregate(a, 4)
        val c = aggregate(a, 16)
        val r = Scoring.analyze(a, b, c)
        near("$name score", e.score, r.score)
        near("$name risk", e.risk, r.risk)
        assertEquals("$name level", e.level, r.level.ordinal)
        near("$name support", e.support, r.support)
        near("$name resistance", e.resistance, r.resistance)
        assertEquals("$name supportTouches", e.sTouches, r.supportTouches)
        assertEquals("$name resistanceTouches", e.rTouches, r.resistanceTouches)
        assertEquals("$name oscillations", e.osc, r.oscillations)
        assertEquals("$name closesOutside", e.outside, r.closesOutside)
        near("$name adx", e.adx, r.adx)
        near("$name adx15", e.adx15, r.adx15)
        near("$name adx4h", e.adx4h, r.adx4h)
        near("$name chop", e.chop, r.chop)
        near("$name atrPct", e.atrPct, r.atrPct)
        near("$name rsi", e.rsi, r.rsi)
        near("$name vwapDev", e.vwapDev, r.vwapDevPct)
        assertEquals("$name status", e.status, Scoring.classify(r.score, r.level, r.risk, r.adx4h).first.name)
        for (i in e.subs.indices) near("$name sub ${r.breakdown[i].key}", e.subs[i], r.breakdown[i].sub)
    }

    private val EXP_LATERAL = Exp(score = 53.387063613820835, risk = 10.389262295962745, level = 0, support = 98.7223, resistance = 101.6726, sTouches = 1, rTouches = 1, osc = 1, outside = 0, adx = 20.93574340436842, adx15 = 34.43781538557833, adx4h = 10.12363246936979, chop = 42.5850333384074, atrPct = 0.46897432159131985, rsi = 39.3098421384622, vwapDev = -0.6453396155470525, status = "REGULAR", subs = listOf(0.5546861276996748, 0.0, 0.5307390739101211, 1.0, 1.0, 0.7018612116967788, 1.0, 0.3, 0.25, 0.8961073770403726))
    private val EXP_RUPTURA = Exp(score = 37.97518145616666, risk = 69.46734043030462, level = 3, support = 98.3479, resistance = 101.618, sTouches = 2, rTouches = 1, osc = 1, outside = 6, adx = 19.45342684467072, adx15 = 47.230765010980925, adx4h = 21.312789949599438, chop = 27.06600639655168, atrPct = 0.6294637100611018, rsi = 75.06890534774256, vwapDev = 3.1391463753827593, status = "DANGER", subs = listOf(0.5402593506237887, 0.0, 0.0, 1.0, 0.8293559727352465, 0.0, 0.7671978479378655, 0.3, 0.25, 0.30532659569695386))
    private val EXP_MECHA = Exp(score = 65.85615998506239, risk = 17.351569685263623, level = 1, support = 99.1572, resistance = 100.6818, sTouches = 5, rTouches = 3, osc = 4, outside = 0, adx = 22.973399482953997, adx15 = 30.5237606911163, adx4h = 10.67876396932979, chop = 27.560951789243852, atrPct = 0.645370083745578, rsi = 58.930181980645706, vwapDev = 0.5302909000168106, status = "GOOD", subs = listOf(0.3334990558752813, 0.0, 0.576617073301192, 1.0, 1.0, 0.8922204631321338, 1.0, 1.0, 1.0, 0.8264843031473638))
    private val EXP_TENDENCIA = Exp(score = 29.356354722403168, risk = 48.93107811205013, level = 3, support = 202.9317, resistance = 204.4604, sTouches = 1, rTouches = 1, osc = 1, outside = 333, adx = 81.37969972564963, adx15 = 65.13831762353506, adx4h = 97.0175028561869, chop = 19.567084997881157, atrPct = 0.4902799341151256, rsi = 92.76693333376241, vwapDev = 5.902619482172825, status = "DANGER", subs = listOf(0.0, 0.0, 0.6192219409126174, 1.0, 0.0, 0.0, 1.0, 0.3, 0.25, 0.5106892188794987))

    @Test
    fun lateral_coincide_con_la_referencia() {
        verify("lateral", EXP_LATERAL)
    }

    @Test
    fun ruptura_coincide_con_la_referencia() {
        verify("ruptura", EXP_RUPTURA)
    }

    @Test
    fun mecha_coincide_con_la_referencia() {
        verify("mecha", EXP_MECHA)
    }

    @Test
    fun tendencia_coincide_con_la_referencia() {
        verify("tendencia", EXP_TENDENCIA)
    }
}
