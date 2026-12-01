package com.gridsscanner.pro

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object Alerts {
    private const val CHANNEL = "grid_scanner_alerts"
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Alertas de Grid", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avisos de deterioro y ruptura de rangos"
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    fun notify(context: Context, title: String, message: String, id: Int = 1) {
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(title).setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) { }
    }
}
