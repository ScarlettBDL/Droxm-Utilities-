package com.droxm.utilities

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object Shell {
    fun ready() = Shizuku.pingBinder() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun start(cmd: String): Process {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        return m.invoke(null, arrayOf("sh", "-c", "($cmd) 2>&1"), null, null) as Process
    }

    /** Llamar fuera del hilo principal. */
    fun run(cmd: String): String = try {
        val p = start(cmd)
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.trim()
    } catch (e: Exception) { "Error: ${e.cause?.message ?: e.message}" }

    const val GAME_CHECK = "[ -f /data/local/tmp/droxm_game_on ] && echo 1"

    /** Guarda los valores actuales (sin pisar una copia anterior). keys: "espacio clave". */
    private fun backup(name: String, keys: List<String>): String {
        val f = "/data/local/tmp/droxm_$name"
        return "[ -f $f ] || { " + keys.joinToString("; ") { "echo \"$it \$(settings get $it)\"" } + "; } > $f"
    }

    /** Vuelve a lo guardado; si no hay copia, ejecuta [fallback]. */
    private fun restore(name: String, fallback: String): String {
        val f = "/data/local/tmp/droxm_$name"
        return "if [ -f $f ]; then while read n k v; do " +
            "if [ \"\$v\" = null ]; then settings delete \$n \$k </dev/null; else settings put \$n \$k \"\$v\" </dev/null; fi; " +
            "done < $f; rm -f $f; else $fallback; fi"
    }

    private val animKeys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")

    fun game(on: Boolean, hz: Int) = if (on)
        backup("game", listOf("system peak_refresh_rate", "system min_refresh_rate") + animKeys.map { "global $it" }) +
        "; settings put system peak_refresh_rate $hz && settings put system min_refresh_rate $hz && " +
        anim("0.5").replace("; ", " && ") + " && touch /data/local/tmp/droxm_game_on; " +
        "cmd power set-fixed-performance-mode-enabled true"
    else restore("game", "settings delete system peak_refresh_rate; settings delete system min_refresh_rate; " + anim("1")) +
        "; rm -f /data/local/tmp/droxm_game_on; cmd power set-fixed-performance-mode-enabled false"

    fun adblock(on: Boolean) = if (on)
        backup("dns", listOf("global private_dns_specifier", "global private_dns_mode")) +
        "; settings put global private_dns_specifier dns.adguard-dns.com && settings put global private_dns_mode hostname"
    else restore("dns", "settings put global private_dns_mode opportunistic")

    fun anim(v: String) = animKeys.joinToString("; ") { "settings put global $it $v" }
}
