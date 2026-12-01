package com.gridsscanner.pro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pruebas de la lógica del motor (espejo de reference/test_engine.py). */
class EngineLogicTest {
    private val MIN = 60_000L

    private fun c(t: Int, o: Double, h: Double, l: Double, cl: Double, v: Double = 100.0): Candle =
        Candle(t.toLong(), o, h, l, cl, v)

    @Test
    fun donchian_excluye_la_vela_actual_y_ignora_mechas() {
        val x = MutableList(50) { i -> c(i, 10.0, 11.0, 9.0, 10.0) }
        assertEquals(0, Levels.donchianDirection(x, 48))
        x[49] = c(49, 10.0, 13.0, 9.0, 12.0)
        assertEquals(1, Levels.donchianDirection(x, 48))
        x[49] = c(49, 10.0, 13.0, 9.0, 10.5)
        assertEquals(0, Levels.donchianDirection(x, 48))
        x[49] = c(49, 10.0, 11.0, 7.0, 8.0)
        assertEquals(-1, Levels.donchianDirection(x, 48))
    }

    @Test
    fun vwap_pondera_por_volumen() {
        val x = listOf(c(0, 100.0, 100.0, 100.0, 100.0, 1.0), c(1, 110.0, 110.0, 110.0, 110.0, 3.0))
        assertEquals(107.5, Levels.vwap(x, 2), 1e-9)
        assertEquals(5.0, Levels.vwap(listOf(c(0, 5.0, 5.0, 5.0, 5.0, 0.0)), 1), 1e-9)
    }

    @Test
    fun pivotes_detectados() {
        val h = listOf(1.0, 2.0, 3.0, 2.0, 1.0, 2.0, 5.0, 2.0, 1.0, 2.0, 3.0)
        val x = h.mapIndexed { i, v -> c(i, v, v, v - 0.5, v) }
        val (highs, lows) = Levels.pivots(x, 2)
        assertEquals(listOf(2, 6), highs.map { it.index })
        assertTrue(lows.all { it.index == 4 || it.index == 8 })
    }

    @Test
    fun soporte_y_resistencia_de_una_onda_cuadrada() {
        val x = List(120) { i ->
            val base = if (i % 12 < 6) 110.0 else 100.0
            c(i, base, base + 1.0, base - 1.0, base)
        }
        val sr = Levels.supportResistance(x, 96, 3, 1.0)
        assertTrue(sr.valid)
        assertEquals(111.0, sr.resistance, 0.6)
        assertEquals(99.0, sr.support, 0.6)
    }

    @Test
    fun rango_invalido_si_todo_es_igual() {
        val x = List(120) { i -> c(i, 100.0, 100.0, 100.0, 100.0) }
        assertFalse(Levels.supportResistance(x, 96, 3, 0.0).valid)
    }

    @Test
    fun oscilaciones_cuentan_viajes_completos() {
        val z = listOf(101.0, 101.0, 105.0, 109.0, 109.0, 101.0, 109.0, 101.0)
        val x = z.mapIndexed { i, v -> c(i, v, v, v, v) }
        assertEquals(4, Levels.oscillations(x, 50, 100.0, 110.0))
    }

    @Test
    fun cierres_fuera_ignoran_las_mechas() {
        val dentro = List(10) { i -> c(i, 105.0, 105.0, 105.0, 105.0) }
        val mecha = dentro.dropLast(1) + c(9, 105.0, 120.0, 105.0, 106.0)
        assertEquals(Pair(0, 0), Levels.consecutiveOutside(mecha, 100.0, 110.0, 0.5))
        val arriba = dentro + List(3) { i -> c(10 + i, 111.0, 112.0, 110.5, 111.5) }
        assertEquals(Pair(3, 1), Levels.consecutiveOutside(arriba, 100.0, 110.0, 0.5))
        val abajo = dentro + c(10, 99.0, 99.0, 98.0, 98.0)
        assertEquals(Pair(1, -1), Levels.consecutiveOutside(abajo, 100.0, 110.0, 0.5))
    }

    @Test
    fun estructura_de_maximos_y_minimos() {
        assertEquals(1, Levels.structure(listOf(Pivot(1, 10.0), Pivot(5, 11.0)), listOf(Pivot(2, 5.0), Pivot(6, 6.0))))
        assertEquals(-1, Levels.structure(listOf(Pivot(1, 10.0), Pivot(5, 9.0)), listOf(Pivot(2, 5.0), Pivot(6, 4.0))))
        assertEquals(0, Levels.structure(listOf(Pivot(1, 10.0), Pivot(5, 11.0)), listOf(Pivot(2, 5.0), Pivot(6, 4.0))))
        assertEquals(0, Levels.structure(listOf(Pivot(1, 10.0)), listOf(Pivot(2, 5.0), Pivot(6, 4.0))))
    }

    // ---------- persistencia de la ruptura ----------

    @Test
    fun la_confirmacion_requiere_persistencia() {
        var s = BreakoutTracker.update(null, BreakoutLevel.CONFIRMING, 0L)
        assertEquals(BreakoutLevel.CONFIRMING, s.level)
        s = BreakoutTracker.update(s, BreakoutLevel.CONFIRMING, 29 * MIN)
        assertEquals(BreakoutLevel.CONFIRMING, s.level)
        s = BreakoutTracker.update(s, BreakoutLevel.CONFIRMING, 30 * MIN)
        assertEquals(BreakoutLevel.CONFIRMED, s.level)
    }

    @Test
    fun una_falsa_ruptura_baja_de_inmediato_y_reinicia_el_reloj() {
        var s = BreakoutTracker.update(null, BreakoutLevel.CONFIRMING, 0L)
        s = BreakoutTracker.update(s, BreakoutLevel.CONFIRMING, 15 * MIN)
        s = BreakoutTracker.update(s, BreakoutLevel.NONE, 30 * MIN)
        assertEquals(BreakoutLevel.NONE, s.level)
        s = BreakoutTracker.update(s, BreakoutLevel.CONFIRMING, 45 * MIN)
        assertEquals(BreakoutLevel.CONFIRMING, s.level)
        assertEquals(45 * MIN, s.since)
    }

    @Test
    fun la_ruptura_confirmada_no_parpadea() {
        val h = 60 * MIN
        var s = BreakoutState(BreakoutLevel.CONFIRMED, 0L, null)
        s = BreakoutTracker.update(s, BreakoutLevel.EARLY, 1 * h)
        assertEquals(BreakoutLevel.CONFIRMED, s.level)
        s = BreakoutTracker.update(s, BreakoutLevel.NONE, 2 * h)
        assertEquals(BreakoutLevel.CONFIRMED, s.level)
        s = BreakoutTracker.update(s, BreakoutLevel.NONE, 3 * h)
        assertEquals(BreakoutLevel.CONFIRMED, s.level)
        s = BreakoutTracker.update(s, BreakoutLevel.NONE, 4 * h)
        assertEquals(BreakoutLevel.NONE, s.level)
    }

    @Test
    fun una_recaida_reinicia_la_calma() {
        val h = 60 * MIN
        var s = BreakoutState(BreakoutLevel.CONFIRMED, 0L, null)
        s = BreakoutTracker.update(s, BreakoutLevel.NONE, 1 * h)
        s = BreakoutTracker.update(s, BreakoutLevel.CONFIRMING, 2 * h)
        assertEquals(BreakoutLevel.CONFIRMED, s.level)
        assertNull(s.calmSince)
    }

    @Test
    fun primer_escaneo_sin_ruptura_no_falla() {
        val s = BreakoutTracker.update(null, BreakoutLevel.NONE, 1000L)
        assertEquals(BreakoutLevel.NONE, s.level)
        assertEquals(1000L, s.since)
        assertNull(s.calmSince)
    }

    // ---------- clasificación visual ----------

    @Test
    fun el_nivel_de_ruptura_manda_sobre_la_puntuacion() {
        assertEquals(Status.DANGER, Scoring.classify(20.0, BreakoutLevel.CONFIRMING, 80.0, 10.0).first)
        assertEquals(Status.EXIT, Scoring.classify(20.0, BreakoutLevel.CONFIRMED, 80.0, 10.0).first)
        assertEquals(Status.DANGER, Scoring.classify(90.0, BreakoutLevel.POSSIBLE, 10.0, 10.0).first)
    }

    @Test
    fun umbrales_de_los_cinco_estados() {
        assertEquals(Status.EXIT, Scoring.classify(30.0, BreakoutLevel.NONE, 10.0, 10.0).first)
        assertEquals(Status.REGULAR, Scoring.classify(50.0, BreakoutLevel.NONE, 10.0, 10.0).first)
        assertEquals(Status.GOOD, Scoring.classify(70.0, BreakoutLevel.NONE, 10.0, 10.0).first)
        assertEquals(Status.OPTIMAL, Scoring.classify(85.0, BreakoutLevel.NONE, 10.0, 10.0).first)
        assertEquals(Status.GOOD, Scoring.classify(85.0, BreakoutLevel.EARLY, 10.0, 10.0).first)
    }

    @Test
    fun una_tendencia_fuerte_en_4h_impide_que_sea_optimo() {
        val r = Scoring.classify(90.0, BreakoutLevel.NONE, 10.0, 35.0)
        assertEquals(Status.REGULAR, r.first)
        assertTrue(r.second.any { it.contains("4h") })
    }

    @Test
    fun los_umbrales_son_configurables() {
        val cfg = ScoreConfig(optimalMin = 101.0)
        assertEquals(Status.GOOD, Scoring.classify(99.0, BreakoutLevel.NONE, 10.0, 10.0, cfg).first)
    }

    @Test
    fun los_pesos_por_defecto_suman_100() {
        assertEquals(100.0, DEFAULT_SCORE_WEIGHTS.values.sum(), 1e-9)
    }
}
