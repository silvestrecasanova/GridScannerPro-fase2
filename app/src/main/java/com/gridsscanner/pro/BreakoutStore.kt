package com.gridsscanner.pro

import android.content.Context
import org.json.JSONObject

/** Guarda en el teléfono el estado de ruptura de cada par, para que persista entre escaneos y reinicios. */
object BreakoutStore {
    private const val PREFS = "grid_scanner_breakout"
    private const val KEY = "states"

    fun load(ctx: Context): MutableMap<String, BreakoutState> {
        val out = HashMap<String, BreakoutState>()
        try {
            val text = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "{}") ?: "{}"
            val json = JSONObject(text)
            val keys = json.keys()
            while (keys.hasNext()) {
                val sym = keys.next()
                val o = json.getJSONObject(sym)
                val lvl = BreakoutLevel.values().getOrNull(o.optInt("l", 0)) ?: BreakoutLevel.NONE
                val calm: Long? = if (o.has("c")) o.getLong("c") else null
                out[sym] = BreakoutState(lvl, o.optLong("s", 0L), calm)
            }
        } catch (e: Exception) {
            // Datos corruptos: se empieza de cero (no se inventa ningún estado).
        }
        return out
    }

    fun save(ctx: Context, states: Map<String, BreakoutState>) {
        val copy: Map<String, BreakoutState> = synchronized(states) { HashMap(states) }
        val json = JSONObject()
        for ((sym, st) in copy) {
            val o = JSONObject()
            o.put("l", st.level.ordinal)
            o.put("s", st.since)
            val calm = st.calmSince
            if (calm != null) o.put("c", calm)
            json.put(sym, o)
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json.toString()).apply()
    }
}
