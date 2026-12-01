package com.gridsscanner.pro

/** Reglas puras (sin red ni Android) para decidir qué activos de Binance Spot se excluyen del universo. */
object SymbolRules {
    private val stablecoinsAndFiat = setOf(
        "USDT", "USDC", "BUSD", "FDUSD", "TUSD", "USDP", "DAI", "USDE", "USDS", "USTC",
        "PYUSD", "USD1", "RLUSD", "BFUSD", "AEUR", "EURI", "EUR", "TRY", "BRL", "GBP", "AUD"
    )
    private val leveragedSuffixes = listOf("UP", "DOWN", "BULL", "BEAR", "2L", "2S", "3L", "3S", "5L", "5S")

    fun isStablecoinOrFiat(base: String): Boolean = base in stablecoinsAndFiat

    /**
     * Token apalancado: el activo base termina en UP/DOWN/BULL/BEAR/3L/3S... Y lo que queda al quitar el sufijo
     * es otro activo listado (BTCUP -> BTC existe). Así JUP (Jupiter) ya no se excluye por terminar en "UP".
     */
    fun isLeveragedToken(base: String, listedBases: Set<String>): Boolean {
        for (suffix in leveragedSuffixes) {
            if (base.length > suffix.length && base.endsWith(suffix)) {
                if (base.removeSuffix(suffix) in listedBases) return true
            }
        }
        return false
    }

    fun isExcludedBase(base: String, listedBases: Set<String>): Boolean =
        isStablecoinOrFiat(base) || isLeveragedToken(base, listedBases)
}
