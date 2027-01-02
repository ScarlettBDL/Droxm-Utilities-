package com.droxm.utilities

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.widget.ScrollView
import android.widget.TextView

/** Logs de una app leídos con Shizuku: sirven para ver por qué se cierra. */
object Logs {
    private const val LIMIT = 100_000

    fun show(a: Activity, app: ApplicationInfo) {
        val p = app.packageName
        a.pick(listOf("Por qué se cerró", "Errores y advertencias", "Log completo reciente")) { i ->
            a.toast("Leyendo logs…")
            Thread {
                val text = when (i) {
                    0 -> crashes(p)
                    1 -> Shell.run("logcat -d -v time --uid=${app.uid} '*:W' | tail -n 1000")
                    else -> Shell.run("logcat -d -v time --uid=${app.uid} | tail -n 1000")
                }
                a.runOnUiThread { if (!a.isDestroyed) dialog(a, p, text.takeLast(LIMIT)) }
            }.start()
        }
    }

    /** Cierres y "la app no responde" guardados por el sistema; si no hay, el búfer de crashes. */
    private fun crashes(p: String): String {
        val saved = listOf("data_app_crash", "data_app_native_crash", "data_app_anr").flatMap { tag ->
            Shell.run("dumpsys dropbox --print $tag").split(Regex("(?m)^={10,}\\n"))
                .filter { block -> Regex("(?m)^Process: ${Regex.escape(p)}(:\\S*)?$").containsMatchIn(block) }
                .map { it.take(8000) }
        }
        if (saved.isNotEmpty()) return saved.takeLast(5).joinToString("\n\n──────────\n\n")
        val buffer = Shell.run("logcat -b crash -d -v time | grep -F -B 3 -A 40 '$p' | tail -n 300")
        return buffer.ifBlank { "No hay cierres registrados de esta app. Abrila, repetí el error y volvé a mirar." }
    }

    private fun dialog(a: Activity, p: String, content: String) {
        val text = content.ifBlank { "Sin registros. Abrí la app y volvé a mirar." }
        val view = TextView(a).apply {
            this.text = text; textSize = 11f; typeface = Typeface.MONOSPACE
            setTextIsSelectable(true); setPadding(32, 16, 32, 16)
        }
        AlertDialog.Builder(a).setTitle(p).setView(ScrollView(a).apply { addView(view) })
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Copiar") { _, _ ->
                a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(p, text))
                a.toast("Copiado")
            }
            .setNegativeButton("Guardar") { _, _ -> save(a, p, text) }
            .show()
    }

    private fun save(a: Activity, p: String, text: String) {
        val file = "/sdcard/Download/log_${p}_${System.currentTimeMillis()}.txt"
        Thread {
            val ok = runCatching {
                val proc = Shell.start("cat > $file")
                proc.outputStream.use { it.write(text.toByteArray()) }
                proc.waitFor() == 0
            }.getOrDefault(false)
            a.runOnUiThread { a.toast(if (ok) "Guardado en Descargas" else "No se pudo guardar") }
        }.start()
    }
}
