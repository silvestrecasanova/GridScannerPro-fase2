"""Genera las pruebas 'golden' del motor para Kotlin: escenarios (CSV en test/resources) + valores esperados calculados por engine_ref.py."""
import os, sys
sys.path.insert(0, os.path.dirname(__file__))
import engine_ref as E
from escenarios import escenario

ESC = [("lateral", 2), ("ruptura", 3), ("mecha", 1), ("tendencia", 1)]
base = os.path.join(os.path.dirname(__file__), "..", "app", "src", "test")
os.makedirs(os.path.join(base, "resources"), exist_ok=True); os.makedirs(os.path.join(base, "java", "com", "gridsscanner", "pro"), exist_ok=True)
exp_lines = []; test_lines = []
for tipo, seed in ESC:
    a = escenario(tipo, seed); b = E.aggregate(a, 4); c = E.aggregate(a, 16); r = E.analyze(a, b, c); st, _ = E.classify(r["score"], r["level"], r["risk"], r["adx4h"])
    with open(os.path.join(base, "resources", f"engine_{tipo}.csv"), "w", encoding="utf-8") as f:
        f.write("\n".join(f"{t},{o},{h},{l},{cc},{v}" for t, o, h, l, cc, v in a) + "\n")
    subs = ", ".join(repr(float(x[2])) for x in r["breakdown"]); ff = lambda k: repr(float(r[k]))
    exp_lines.append(f'    private val EXP_{tipo.upper()} = Exp(score = {ff("score")}, risk = {ff("risk")}, level = {r["level"]}, support = {ff("support")}, resistance = {ff("resistance")}, '
                     f'sTouches = {r["sTouches"]}, rTouches = {r["rTouches"]}, osc = {r["oscillations"]}, outside = {r["outside"]}, adx = {ff("adx")}, adx15 = {ff("adx15")}, adx4h = {ff("adx4h")}, '
                     f'chop = {ff("chop")}, atrPct = {ff("atrPct")}, rsi = {ff("rsi")}, vwapDev = {ff("vwapDev")}, status = "{st}", subs = listOf({subs}))')
    test_lines.append(f'    @Test\n    fun {tipo}_coincide_con_la_referencia() {{\n        verify("{tipo}", EXP_{tipo.upper()})\n    }}\n')
kt = '''package com.gridsscanner.pro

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

''' + "\n".join(exp_lines) + "\n\n" + "\n".join(test_lines) + "}\n"
open(os.path.join(base, "java", "com", "gridsscanner", "pro", "EngineGoldenTest.kt"), "w", encoding="utf-8").write(kt)
print("generado:", [f"engine_{t}.csv" for t, _ in ESC])
