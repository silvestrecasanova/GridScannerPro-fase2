"""Genera app/src/test/.../IndicatorsGoldenTest.kt: datos y valores esperados salen de la referencia Python (indicators_ref.py)."""
import os, sys
sys.path.insert(0, os.path.dirname(__file__))
import indicators_ref as R
from test_reference import serie

def csv(x): return "\n".join(f"{t},{o},{h},{l},{c},{v}" for t, o, h, l, c, v in x)
def esperado(x):
    closes = [k[4] for k in x]
    return dict(ema20=R.ema(closes, 20)[-1], rsi=R.rsi(closes, 14), atr=R.atr(x, 14), adx=R.adx(x, 14), chop=R.choppiness(x, 14),
                bw=R.bollinger_bandwidth(x, 20), bwMedian=R.bandwidth_median(x, 20, 40), range=R.range_pct(x, 48), eff=R.efficiency(x, 24),
                edge=R.edge_proximity(x, 48), vol=R.volume_ratio(x, 20), trend=R.directional_trend(x))
def kt_expected(name, e):
    d = ", ".join(f"{k} = {repr(float(v))}" if k != "trend" else f"{k} = {v}" for k, v in e.items())
    return f"    private val EXP_{name} = Expected({d})"

series = {"LATERAL": serie("lateral", 150, 11), "TENDENCIA": serie("tendencia", 150, 12), "ALEATORIO": serie("aleatorio", 150, 13)}
out = ['''package com.gridsscanner.pro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ARCHIVO GENERADO por reference/generate_kotlin_tests.py. No editar a mano: se regenera desde la referencia en Python.
 * Compara el motor Kotlin (Indicators) contra los valores de la referencia sobre 3 series de 150 velas.
 */
class IndicatorsGoldenTest {

    private data class Expected(
        val ema20: Double, val rsi: Double, val atr: Double, val adx: Double, val chop: Double, val bw: Double,
        val bwMedian: Double, val range: Double, val eff: Double, val edge: Double, val vol: Double, val trend: Int
    )

    private fun parse(csv: String): List<Candle> = csv.trim().lines().map { line ->
        val p = line.split(",")
        Candle(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toDouble(), p[4].toDouble(), p[5].toDouble())
    }

    private fun near(msg: String, expected: Double, actual: Double) {
        assertEquals(msg, expected, actual, 1e-7 * maxOf(1.0, Math.abs(expected)))
    }

    private fun verify(name: String, x: List<Candle>, e: Expected) {
        val closes = x.map { it.c }
        near("$name ema20", e.ema20, Indicators.ema(closes, 20).last())
        near("$name rsi", e.rsi, Indicators.rsi(closes, 14))
        near("$name atr", e.atr, Indicators.atr(x, 14))
        near("$name adx", e.adx, Indicators.adx(x, 14))
        near("$name chop", e.chop, Indicators.choppiness(x, 14))
        near("$name bandwidth", e.bw, Indicators.bollingerBandwidth(x, 20))
        near("$name bandwidthMedian", e.bwMedian, Indicators.bandwidthMedian(x, 20, 40))
        near("$name range", e.range, Indicators.rangePct(x, 48))
        near("$name efficiency", e.eff, Indicators.efficiency(x, 24))
        near("$name edge", e.edge, Indicators.edgeProximity(x, 48))
        near("$name volume", e.vol, Indicators.volumeRatio(x, 20))
        assertEquals("$name trend", e.trend, Indicators.directionalTrend(x))
    }
''']
for name, x in series.items():
    out.append(f'    private val CSV_{name} = """\n{csv(x)}\n"""\n')
    out.append(kt_expected(name, esperado(x)) + "\n")
for name, x in series.items():
    out.append(f'    @Test\n    fun {name.lower()}_coincide_con_la_referencia() {{\n        verify("{name.lower()}", parse(CSV_{name}), EXP_{name})\n    }}\n')
out.append('''    @Test
    fun rsi_coincide_con_el_ejemplo_publicado_de_stockcharts() {
        val closes = listOf(
            44.3389, 44.0902, 44.1497, 43.6124, 44.3278, 44.8264, 45.0955, 45.4245, 45.8433, 46.0826,
            45.8931, 46.0328, 45.6140, 46.2820, 46.2820, 46.0028, 46.0328, 46.4116, 46.2222, 45.6439
        )
        val expected = listOf(70.53, 66.32, 66.55, 69.41, 66.36, 57.97)
        for (i in expected.indices) {
            assertEquals("RSI con ${15 + i} cierres", expected[i], Indicators.rsi(closes.subList(0, 15 + i), 14), 0.006)
        }
    }

    @Test
    fun adx_distingue_lateral_de_tendencia() {
        val lateral = parse(CSV_LATERAL)
        val tendencia = parse(CSV_TENDENCIA)
        assertTrue("ADX lateral debe ser bajo", Indicators.adx(lateral, 14) < 22.0)
        assertTrue("ADX tendencia debe ser alto", Indicators.adx(tendencia, 14) > 40.0)
    }

    @Test
    fun adx_siempre_entre_0_y_100() {
        for (csv in listOf(CSV_LATERAL, CSV_TENDENCIA, CSV_ALEATORIO)) {
            val v = Indicators.adx(parse(csv), 14)
            assertTrue("ADX fuera de rango: $v", v in 0.0..100.0)
        }
    }

    @Test
    fun serie_plana_no_inventa_senales() {
        val flat = List(60) { i -> Candle(i * 3_600_000L, 100.0, 100.0, 100.0, 100.0, 10.0) }
        assertEquals(0.0, Indicators.adx(flat, 14), 0.0)
        assertEquals(0.0, Indicators.atr(flat, 14), 0.0)
        assertEquals(50.0, Indicators.rsi(flat.map { it.c }, 14), 0.0)
    }

    @Test
    fun datos_insuficientes_devuelven_nan_y_no_un_valor_neutral() {
        val corta = parse(CSV_LATERAL).take(20)
        assertTrue(Indicators.adx(corta, 14).isNaN())
        assertTrue(Indicators.rsi(corta.map { it.c }.take(10), 14).isNaN())
        assertTrue(Indicators.atr(corta.take(10), 14).isNaN())
    }

    @Test
    fun mediana_de_bandwidth_usa_las_ventanas_recientes() {
        // 100 velas muy volátiles (oscila 3%) seguidas de 100 tranquilas (0.1%): la mediana reciente debe ser baja.
        val x = ArrayList<Candle>()
        var p = 100.0
        for (i in 0 until 200) {
            p = if (i < 100) (if (i % 2 == 0) 100.0 else 103.0) else (if (i % 2 == 0) 100.0 else 100.1)
            x.add(Candle(i * 3_600_000L, p, p * 1.001, p * 0.999, p, 10.0))
        }
        assertTrue("mediana reciente debe ser < 2", Indicators.bandwidthMedian(x, 20, 40) < 2.0)
    }
}
''')
dest = os.path.join(os.path.dirname(__file__), "..", "app", "src", "test", "java", "com", "gridsscanner", "pro")
os.makedirs(dest, exist_ok=True)
open(os.path.join(dest, "IndicatorsGoldenTest.kt"), "w", encoding="utf-8").write("\n".join(out))
print("generado en", os.path.normpath(dest))
