package com.gridsscanner.pro

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ScanWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        Alerts.createChannel(applicationContext)
        val breakoutStates = BreakoutStore.load(applicationContext)
        val rows = MarketScanner.scan({}, breakoutStates)
        BreakoutStore.save(applicationContext, breakoutStates)
        val danger = rows.filter { it.status == "PELIGRO DE RUPTURA" || it.status == "NO ACTIVAR / SALIR" }.take(4)
        if (danger.isNotEmpty()) {
            val msg = danger.joinToString(" · ") { "${it.symbol}: ${it.status}" }
            Alerts.notify(applicationContext, "Grid Scanner: alerta de mercado", msg, 200)
        }
        GridWatch.read(applicationContext)?.let { (symbol, lower, upper) ->
            rows.firstOrNull { it.symbol == symbol }?.let { m ->
                val nearLower = (m.price - lower) / lower <= 0.005 && m.price >= lower
                val nearUpper = (upper - m.price) / upper <= 0.005 && m.price <= upper
                when {
                    m.price < lower || m.price > upper -> Alerts.notify(applicationContext, "$symbol: precio fuera del Grid", "Precio ${m.price}; rango configurado $lower - $upper USDT", 220)
                    nearLower || nearUpper -> Alerts.notify(applicationContext, "$symbol: cerca del límite del Grid", "Precio ${m.price}; rango $lower - $upper USDT. Revisa el riesgo de salida.", 221)
                }
            }
        }
        Result.success()
    } catch (_: Exception) { Result.retry() }
}
