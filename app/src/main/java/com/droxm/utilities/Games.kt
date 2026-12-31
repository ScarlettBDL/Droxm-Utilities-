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

    /** Resolución de toda la pantalla, en píxeles. Las propias quedan guardadas. */
    private fun screen(a: Activity, root: LinearLayout, refresh: () -> Unit) {
        root.title("Resolución de pantalla")
        root.note("Más píxeles se ve más nítido pero puede bajar los FPS. Volvé a Normal al terminar.")
        root.button("Elegir resolución") {
            withScreen(a) { w, h, _ ->
                // Mismas proporciones que tu pantalla, para que no se deforme.
                val list = listOf(720, 900, 1080, 1260, 1440, 1600).map { it to it * h / w / 2 * 2 }
                a.pick(list.map { (x, y) -> "${x}x$y" + if (x == w) " (nativa)" else "" }) { i ->
                    applySize(a, list[i].first, list[i].second)
                }
            }
        }
        val saved = prefs(a).getStringSet("sizes", emptySet())!!.toSet()
        fun store(set: Set<String>) { prefs(a).edit().putStringSet("sizes", set).apply(); refresh() }
        saved.sorted().forEach { v ->
            root.button(v) {
                a.pick(listOf("Aplicar", "Borrar")) { i ->
                    if (i == 1) store(saved - v)
                    else parse(v)?.let { (x, y) -> applySize(a, x, y) }
                }
            }
        }
        root.button("Agregar mi resolución") {
            a.ask("Ancho x alto, ej. 1080x1920") { v ->
                val size = parse(v.lowercase().replace(" ", ""))
                if (size == null) a.toast("Formato no válido")
                else { store(saved + "${size.first}x${size.second}"); applySize(a, size.first, size.second) }
            }
        }
        root.button("Normal") { a.exec("wm size reset; wm density reset") }
    }

    private fun parse(v: String): Pair<Int, Int>? {
        val m = Regex("(\\d{3,4})x(\\d{3,4})").matchEntire(v) ?: return null
        val (w, h) = m.destructured
        return (w.toInt() to h.toInt()).takeIf { it.first in 480..3840 && it.second in 480..3840 }
    }

    /** Lee ancho, alto y DPI físicos del panel. */
    private fun withScreen(a: Activity, f: (Int, Int, Int) -> Unit) = a.bg("wm size; wm density") { out ->
        val size = Regex("Physical size: (\\d+)x(\\d+)").find(out)
        val dpi = Regex("Physical density: (\\d+)").find(out)
        if (size == null || dpi == null) a.show("No se pudo leer la pantalla.\n$out")
        else f(size.groupValues[1].toInt(), size.groupValues[2].toInt(), dpi.groupValues[1].toInt())
    }

    private fun applySize(a: Activity, w: Int, h: Int) = withScreen(a) { nativeW, _, nativeDpi ->
        // El DPI acompaña al ancho para que todo conserve su tamaño.
        a.risky("wm size ${w}x$h; wm density ${nativeDpi * w / nativeW}", "wm size reset; wm density reset")
    }

    fun build(a: Activity, root: LinearLayout, refresh: () -> Unit) {
        screen(a, root, refresh)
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
