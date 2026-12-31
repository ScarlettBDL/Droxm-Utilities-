package com.droxm.utilities

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.widget.LinearLayout

/** Resolución por juego con las "game mode interventions" de Android 12+. */
object Games {
    private val presets = listOf(90, 80, 70, 60, 50)
    private val defaults = listOf(85, 75, 65)

    private fun prefs(c: Context) = c.getSharedPreferences("games", Context.MODE_PRIVATE)
    private fun slot(c: Context, i: Int) = prefs(c).getInt("slot$i", defaults[i])
    private fun label(c: Context, p: String) = runCatching {
        c.packageManager.getApplicationInfo(p, 0).loadLabel(c.packageManager).toString()
    }.getOrDefault(p)

    /** Renderiza con más píxeles que el panel y el sistema los reduce (supersampling). */
    private fun screen(a: Activity, root: LinearLayout) {
        root.title("Más píxeles (toda la pantalla)")
        root.note("Se ve más nítido, pero gasta más batería y puede bajar los FPS. Volvé a Normal al terminar.")
        listOf(115, 130, 150).forEach { percent ->
            root.button("$percent%") {
                a.bg("wm size; wm density") { out ->
                    val size = Regex("Physical size: (\\d+)x(\\d+)").find(out)
                    val dpi = Regex("Physical density: (\\d+)").find(out)
                    if (size == null || dpi == null) a.show("No se pudo leer la pantalla.\n$out")
                    else {
                        fun scale(v: String) = v.toInt() * percent / 100
                        // El DPI sube igual que la resolución para que todo conserve su tamaño.
                        a.risky("wm size ${scale(size.groupValues[1])}x${scale(size.groupValues[2])}; " +
                            "wm density ${scale(dpi.groupValues[1])}", "wm size reset; wm density reset")
                    }
                }
            }
        }
        root.button("Normal") { a.exec("wm size reset; wm density reset") }
    }

    fun build(a: Activity, root: LinearLayout, refresh: () -> Unit) {
        screen(a, root)
        root.title("Resolución por juego")
        root.note("El juego se cierra al aplicar. No todos los juegos ni teléfonos lo respetan.")
        root.button("Elegir juego") {
            AppPicker.show(a, "Juegos", { it.category == ApplicationInfo.CATEGORY_GAME }) { options(a, it.packageName, refresh) }
        }
        root.button("No aparece: ver todas las apps") {
            AppPicker.show(a, "Apps") { options(a, it.packageName, refresh) }
        }

        root.title("Tus 3 opciones")
        repeat(3) { i ->
            root.button("Opción ${i + 1}: ${slot(a, i)}%") {
                a.ask("Porcentaje de resolución (30 a 90)", true, slot(a, i).toString()) { v ->
                    val n = v.toIntOrNull()
                    if (n != null && n in 30..90) {
                        prefs(a).edit().putInt("slot$i", n / 5 * 5).apply(); refresh()
                    } else a.toast("Valor no válido")
                }
            }
        }

        val assigned = prefs(a).all.keys.filter { it.startsWith("res_") }.map { it.removePrefix("res_") }
        if (assigned.isNotEmpty()) root.title("Juegos configurados")
        assigned.forEach { p ->
            root.button("${label(a, p)}: ${prefs(a).getInt("res_$p", 100)}%") { options(a, p, refresh) }
        }
    }

    private fun options(a: Activity, p: String, refresh: () -> Unit) {
        val custom = List(3) { slot(a, it) }
        val values = custom + presets
        val names = custom.mapIndexed { i, v -> "Opción ${i + 1} ($v%)" } + presets.map { "$it%" } + "Nativa (restaurar)"
        a.pick(names) { i -> apply(a, p, values.getOrNull(i), refresh) }
    }

    /** percent = null restaura la resolución original. */
    private fun apply(a: Activity, p: String, percent: Int?, refresh: () -> Unit) {
        val cmd = if (percent == null)
            "am force-stop $p; device_config delete game_overlay $p && cmd game mode standard $p"
        else "am force-stop $p; device_config put game_overlay $p mode=2,downscaleFactor=${percent / 100.0} && " +
            "cmd game mode performance $p"
        a.bg("($cmd) >/dev/null && echo OKDROXM") { out ->
            if (!out.endsWith("OKDROXM")) a.show("No se pudo aplicar.\n$out")
            else {
                val edit = prefs(a).edit()
                if (percent == null) edit.remove("res_$p") else edit.putInt("res_$p", percent)
                edit.apply()
                a.toast("Listo. Abrí el juego")
                refresh()
            }
        }
    }
}
