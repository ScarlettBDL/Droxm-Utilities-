package com.droxm.utilities

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** Captura disparada desde la notificación o el tile, con aviso del resultado. */
object Capture {
    private const val CHANNEL = "capture"
    private const val BUTTON = 1
    private const val ERROR = 2

    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java).apply {
        createNotificationChannel(NotificationChannel(CHANNEL, "Captura", NotificationManager.IMPORTANCE_LOW))
    }

    private fun builder(c: Context) = Notification.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_camera)

    fun showButton(c: Context) {
        val tap = PendingIntent.getBroadcast(c, 0, Intent(c, CaptureReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val action = Notification.Action.Builder(Icon.createWithResource(c, android.R.drawable.ic_menu_camera), "Capturar", tap).build()
        manager(c).notify(BUTTON, builder(c).setContentTitle("Captura segura")
            .setContentText("Tocá Capturar en la pantalla que querés guardar")
            .setOngoing(true).setOnlyAlertOnce(true).addAction(action).build())
    }

    fun hideButton(c: Context) = manager(c).cancel(BUTTON)

    /** Llamar fuera del hilo principal. */
    fun take(context: Context) {
        val c = context.applicationContext
        // Si la app estaba cerrada, Shizuku tarda un momento en conectarse.
        var tries = 0
        while (!Shell.ready() && tries++ < 30) Thread.sleep(100)
        val out = if (Shell.ready())
            Shell.run("cmd statusbar collapse; " + SecureCapture.command(c.applicationInfo.sourceDir, 1))
        else "Shizuku no está activo o falta el permiso"
        val ok = SecureCapture.OK in out
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(c, if (ok) "¡Listo! Captura guardada" else "No se pudo capturar", Toast.LENGTH_SHORT).show()
        }
        if (ok) manager(c).cancel(ERROR)
        else manager(c).notify(ERROR, builder(c).setContentTitle("No se pudo capturar")
            .setContentText(out).setStyle(Notification.BigTextStyle().bigText(out)).build())
    }
}

class CaptureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread { try { Capture.take(context) } finally { pending.finish() } }.start()
    }
}
