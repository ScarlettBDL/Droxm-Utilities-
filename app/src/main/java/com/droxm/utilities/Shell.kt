package com.droxm.utilities

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object Shell {
    fun ready() = Shizuku.pingBinder() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    /** Llamar fuera del hilo principal. */
    fun run(cmd: String): String = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", "($cmd) 2>&1"), null, null) as Process
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.trim()
    } catch (e: Exception) { "Error: ${e.cause?.message ?: e.message}" }

    fun game(on: Boolean, hz: Int) = if (on)
        "settings put system peak_refresh_rate $hz; settings put system min_refresh_rate $hz; " +
        anim("0.5") + "; cmd power set-fixed-performance-mode-enabled true"
    else "settings delete system peak_refresh_rate; settings delete system min_refresh_rate; " +
        anim("1") + "; cmd power set-fixed-performance-mode-enabled false"

    fun anim(v: String) = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
        .joinToString("; ") { "settings put global $it $v" }
}
