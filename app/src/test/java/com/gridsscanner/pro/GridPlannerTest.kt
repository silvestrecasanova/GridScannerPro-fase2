package com.gridsscanner.pro

import org.junit.Assert.*
import org.junit.Test

class GridPlannerTest {
    private fun input(capital: Double, fee: Double = 0.10, support: Double = 100.0, resistance: Double = 106.0, atr: Double = 0.3) =
        PlanInput("TESTUSDT", capital, 103.0, support, resistance, atr, 10, fee)

    @Test fun capitalSuficienteGeneraPlanViable() {
        val p = GridPlanner.plan(input(1000.0))
        assertTrue(p.viable)
        assertTrue(p.grids in GridPlanner.MIN_GRIDS..GridPlanner.MAX_GRIDS)
        assertEquals(1000.0 / p.grids, p.perOrderUsdt, 1e-9)
        assertTrue(p.perOrderUsdt >= GridPlanner.MIN_ORDER_USDT * GridPlanner.MIN_ORDER_MARGIN)
        assertTrue(p.netPerCyclePct >= GridPlanner.MIN_NET_PER_CYCLE_PCT)
    }

    @Test fun capitalMuyPequenoNoEsViable() {
        val p = GridPlanner.plan(input(20.0))
        assertFalse(p.viable)
        assertTrue(p.warnings.isNotEmpty())
    }

    @Test fun masCapitalNuncaReduceGanancia() {
        val a = GridPlanner.plan(input(500.0)).base!!.profitPerDay
        val b = GridPlanner.plan(input(2000.0)).base!!.profitPerDay
        assertTrue(b > a)
    }

    @Test fun escenariosOrdenados() {
        val s = GridPlanner.plan(input(1000.0)).scenarios
        assertEquals(listOf("Conservador", "Base", "Optimista"), s.map { it.name })
        assertTrue(s[0].profitPerDay < s[1].profitPerDay && s[1].profitPerDay < s[2].profitPerDay)
    }

    @Test fun comisionMenorMejoraGananciaPorCiclo() {
        val normal = GridPlanner.netPerCyclePct(1.01, 0.10)
        val bnb = GridPlanner.netPerCyclePct(1.01, 0.075)
        assertTrue(bnb > normal)
        assertEquals(0.8, normal, 0.01) // 1% - ~0.2% de comisiones
    }

    @Test fun rangoEstrechoNoCubreComisiones() {
        val p = GridPlanner.plan(input(1000.0, resistance = 100.4))
        assertFalse(p.viable)
    }

    @Test fun rangoInvalidoSeEstimaConVolatilidad() {
        val p = GridPlanner.plan(input(1000.0, support = 0.0, resistance = 0.0))
        assertFalse(p.rangeFromScanner)
        assertTrue(p.lower < 103.0 && p.upper > 103.0)
    }

    @Test fun nivelesCubrenElRango() {
        val l = GridPlanner.levels(100.0, 110.0, 10)
        assertEquals(11, l.size)
        assertEquals(100.0, l.first(), 1e-9)
        assertEquals(110.0, l.last(), 1e-9)
    }

    @Test fun perdidaLatenteEsPositivaYCreceConElRango() {
        val a = GridPlanner.lossIfBreakdown(100.0, 106.0, 10, 103.0, 100.0)
        val b = GridPlanner.lossIfBreakdown(90.0, 106.0, 10, 103.0, 100.0)
        assertTrue(a > 0.0)
        assertTrue(b > a)
    }
}
