package com.gridsscanner.pro

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolRulesTest {
    private val listed = setOf("BTC", "ETH", "SOL", "JUP", "SUPER", "USDC", "BULL")

    @Test
    fun jupiter_no_se_excluye_aunque_termine_en_UP() {
        assertFalse(SymbolRules.isExcludedBase("JUP", listed))
    }

    @Test
    fun tokens_apalancados_se_excluyen_si_el_subyacente_esta_listado() {
        assertTrue(SymbolRules.isExcludedBase("BTCUP", listed))
        assertTrue(SymbolRules.isExcludedBase("ETHDOWN", listed))
        assertTrue(SymbolRules.isExcludedBase("BTCBULL", listed))
        assertTrue(SymbolRules.isExcludedBase("ETHBEAR", listed))
        assertTrue(SymbolRules.isExcludedBase("SOL3L", listed))
        assertTrue(SymbolRules.isExcludedBase("SOL3S", listed))
    }

    @Test
    fun un_activo_normal_no_se_excluye() {
        assertFalse(SymbolRules.isExcludedBase("BTC", listed))
        assertFalse(SymbolRules.isExcludedBase("SUPER", listed))
        assertFalse(SymbolRules.isExcludedBase("SOL", listed))
    }

    @Test
    fun el_sufijo_solo_no_cuenta_como_apalancado() {
        assertFalse(SymbolRules.isLeveragedToken("BULL", listed))
        assertFalse(SymbolRules.isLeveragedToken("UP", listed))
    }

    @Test
    fun stablecoins_y_monedas_fiat_se_excluyen() {
        for (b in listOf("USDC", "FDUSD", "TUSD", "USDE", "DAI", "EUR", "TRY", "BRL", "PYUSD", "USD1")) {
            assertTrue("$b debe excluirse", SymbolRules.isExcludedBase(b, listed))
        }
    }
}
