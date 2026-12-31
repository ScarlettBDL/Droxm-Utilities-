package com.droxm.utilities

import android.app.Activity
import android.content.Context
import android.os.Build
import android.widget.LinearLayout

/** Corta internet por app con la cadena OEM_DENY_3 de Android 13+. Se pierde al reiniciar. */
object Firewall {
    private fun prefs(c: Context) = c.getSharedPreferences("firewall", Context.MODE_PRIVATE)
    private fun blocked(c: Context) = prefs(c).getStringSet("blocked", emptySet())!!.toSet()
    private fun save(c: Context, s: Set<String>) = prefs(c).edit().putStringSet("blocked", s).apply()

    private fun block(p: String) =
        "cmd connectivity set-chain3-enabled true && cmd connectivity set-package-networking-enabled false $p"
    private fun unblock(p: String) = "cmd connectivity set-package-networking-enabled true $p"

    /** Vuelve a aplicar los bloqueos guardados (por ejemplo, tras reiniciar). */
    fun reapply(a: Activity) {
        val apps = blocked(a)
        if (Build.VERSION.SDK_INT >= 33 && apps.isNotEmpty()) a.bg(apps.joinToString("; ") { block(it) }) {}
    }

    fun build(a: Activity, root: LinearLayout, refresh: () -> Unit) {
        root.title("Firewall")
        if (Build.VERSION.SDK_INT < 33) { root.note("Necesita Android 13 o superior"); return }
        root.note("Después de reiniciar el teléfono, abrí la app para volver a aplicar los bloqueos.")
        root.button("Bloquear o desbloquear app") {
            AppPicker.show(a, "Firewall", mark = { if (it.packageName in blocked(a)) "🚫" else "" }) {
                toggle(a, it.packageName, refresh)
            }
        }
        val apps = blocked(a).sorted()
        if (apps.isEmpty()) return
        root.title("Sin internet")
        apps.forEach { p -> root.button("🚫 $p") { a.confirm("¿Devolver internet a $p?") { toggle(a, p, refresh) } } }
    }

    private fun toggle(a: Activity, p: String, refresh: () -> Unit) {
        val isBlocked = p in blocked(a)
        if (!isBlocked && a.isVital(p)) { a.toast("App crítica: bloqueado"); return }
        a.bg(if (isBlocked) unblock(p) else block(p)) { out ->
            // Estos comandos no imprimen nada o una línea de confirmación; los errores mencionan Exception o Error.
            if (listOf("exception", "error", "unknown", "denied").any { it in out.lowercase() }) a.show(out)
            else {
                save(a, if (isBlocked) blocked(a) - p else blocked(a) + p)
                refresh()
            }
        }
    }
}
