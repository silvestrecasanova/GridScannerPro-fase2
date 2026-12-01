package com.gridsscanner.pro

import android.content.Context

object GridWatch {
    fun save(context: Context, symbol: String, lower: Double, upper: Double) {
        context.getSharedPreferences("grid_watch", Context.MODE_PRIVATE).edit()
            .putString("symbol", symbol.uppercase().trim()).putString("lower", lower.toString()).putString("upper", upper.toString()).apply()
    }
    fun read(context: Context): Triple<String, Double, Double>? {
        val p = context.getSharedPreferences("grid_watch", Context.MODE_PRIVATE)
        val s = p.getString("symbol", null) ?: return null
        val lo = p.getString("lower", null)?.toDoubleOrNull() ?: return null
        val hi = p.getString("upper", null)?.toDoubleOrNull() ?: return null
        if (s.isBlank() || lo <= 0 || hi <= lo) return null
        return Triple(s, lo, hi)
    }
}
