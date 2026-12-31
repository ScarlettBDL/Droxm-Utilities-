package com.droxm.utilities

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private val perm = Shizuku.OnRequestPermissionResultListener { _, _ -> build() }
    private val binder = Shizuku.OnBinderReceivedListener { build() }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 80) }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(root) })
        Shizuku.addRequestPermissionResultListener(perm)
        build()
        Shizuku.addBinderReceivedListener(binder)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(perm)
        Shizuku.removeBinderReceivedListener(binder)
        super.onDestroy()
    }

    private fun build() {
        root.removeAllViews()
        if (!Shizuku.pingBinder()) { title("Shizuku no está activo"); button("Reintentar") { build() }; return }
        if (!Shell.ready()) { button("Dar permiso de Shizuku") { Shizuku.requestPermission(1) }; return }
        screen(); captures(); apps(); battery(); network(); terminal()
    }

    // ---------- Secciones ----------
    private fun screen() {
        title("Pantalla")
        button("Cambiar DPI") { ask("DPI (120-640)", true) { v ->
            val n = v.toIntOrNull()
            if (n != null && n in 120..640) risky("wm density $n", "wm density reset") else toast("Valor no válido")
        } }
        button("Cambiar resolución") { ask("Ancho x alto, ej. 720x1600", false) { v ->
            val m = Regex("(\\d{3,4})x(\\d{3,4})").matchEntire(v)
            if (m != null && m.groupValues.drop(1).all { it.toInt() in 480..3840 })
                risky("wm size $v", "wm size reset") else toast("Formato no válido")
        } }
        button("Restaurar DPI y resolución") { exec("wm size reset; wm density reset") }
        @Suppress("DEPRECATION")
        val rates = windowManager.defaultDisplay.supportedModes.map { Math.round(it.refreshRate) }.distinct().sorted()
        button("Tasa de refresco (máx. ${rates.last()} Hz)") {
            pick(rates.map { "$it Hz" } + "Automática") { i ->
                if (i == rates.size) exec("settings delete system peak_refresh_rate; settings delete system min_refresh_rate")
                else exec("settings put system peak_refresh_rate ${rates[i]}; settings put system min_refresh_rate ${rates[i]}")
            }
        }
        toggle("Animaciones rápidas (0.5x)", "settings get global window_animation_scale", { it == "0.5" }, Shell.anim("0.5"), Shell.anim("1"))
        toggle("Modo oscuro", "cmd uimode night", { it.endsWith("yes") }, "cmd uimode night yes", "cmd uimode night no")
        toggle("Modo juego (Hz máx. + rendimiento)", Shell.GAME_CHECK, { it == "1" },
            Shell.game(true, rates.last()), Shell.game(false, rates.last())) {
            getSharedPreferences("p", MODE_PRIVATE).edit().putBoolean("game", it).apply() }
    }

    private fun captures() {
        title("Capturas")
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val sw = Switch(this).apply { text = "Notificación con botón de captura"; textSize = 16f; setPadding(0, 24, 0, 24) }
        add(sw)
        sw.isChecked = prefs.getBoolean("shot", false)
        if (sw.isChecked) Capture.showButton(this)
        sw.setOnCheckedChangeListener { _, on ->
            prefs.edit().putBoolean("shot", on).apply()
            if (!on) Capture.hideButton(this)
            // Shizuku puede dar el permiso de notificaciones sin preguntar.
            else bg("pm grant $packageName android.permission.POST_NOTIFICATIONS") { Capture.showButton(this) }
        }
    }

    private fun apps() {
        title("Apps")
        button("Gestionar una app") {
            bg("pm list packages") { out ->
                val list = out.lines().map { it.removePrefix("package:") }.filter { it.isNotBlank() }.sorted()
                pick(list) { manage(list[it]) }
            }
        }
        button("Instalar APK / APKS / XAPK") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2)
        }
        button("Restaurar app desinstalada") { ask("Nombre del paquete", false) { if (valid(it)) exec("cmd package install-existing $it") } }
        button("Limpiar caché de todas las apps") { exec("pm trim-caches 999G") }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri = data?.data
        if (req != 2 || res != RESULT_OK || uri == null) return
        toast("Instalando…")
        Thread {
            val r = Installer.install(applicationContext, uri)
            runOnUiThread { if (!isDestroyed) show(r) }
        }.start()
    }

    private fun manage(p: String) {
        val actions = listOf("Congelar", "Descongelar", "Forzar cierre", "Desinstalar", "Extraer APK",
            "Bloquear en segundo plano", "Permitir en segundo plano", "Dar permiso", "Quitar permiso")
        pick(actions) { i ->
            val vital = p == packageName || p == "android" || listOf("systemui", "shizuku", "settings",
                "launcher", "inputmethod", "dialer", "telephony", "packageinstaller", "permissioncontroller").any { it in p }
            when (i) {
                0 -> if (vital) toast("App crítica: bloqueado") else confirm("¿Congelar $p?") { exec("pm disable-user --user 0 $p") }
                1 -> exec("pm enable $p")
                2 -> exec("am force-stop $p")
                3 -> if (vital) toast("App crítica: bloqueado") else confirm("¿Desinstalar $p?") { exec("pm uninstall --user 0 $p") }
                4 -> exec("d=/sdcard/Download/$p; mkdir -p \$d; for f in \$(pm path $p | cut -d: -f2); do cp \$f \$d/; done; echo Guardado en \$d")
                5 -> exec("cmd appops set $p RUN_ANY_IN_BACKGROUND ignore")
                6 -> exec("cmd appops set $p RUN_ANY_IN_BACKGROUND allow")
                else -> ask("Permiso, ej. android.permission.WRITE_SECURE_SETTINGS", false) {
                    if (valid(it)) exec("pm ${if (i == 7) "grant" else "revoke"} $p $it") }
            }
        }
    }

    private fun battery() {
        title("Batería y rendimiento")
        toggle("Ahorro de batería", "settings get global low_power", { it == "1" }, "cmd power set-mode 1", "cmd power set-mode 0")
        toggle("Forzar Doze", "dumpsys deviceidle get deep", { it == "IDLE" }, "dumpsys deviceidle force-idle", "dumpsys deviceidle unforce")
        button("Activar rendimiento fijo") { exec("cmd power set-fixed-performance-mode-enabled true") }
        button("Desactivar rendimiento fijo") { exec("cmd power set-fixed-performance-mode-enabled false") }
    }

    private fun network() {
        title("Red")
        toggle("Wi-Fi", "settings get global wifi_on", { it != "0" }, "svc wifi enable", "svc wifi disable")
        toggle("Datos móviles", "settings get global mobile_data", { it == "1" }, "svc data enable", "svc data disable")
        toggle("Modo avión", "settings get global airplane_mode_on", { it == "1" },
            "cmd connectivity airplane-mode enable", "cmd connectivity airplane-mode disable")
        toggle("NFC", "dumpsys nfc | grep -m1 mState", { it.endsWith("=on") }, "svc nfc enable", "svc nfc disable")
        toggle("Bloquear anuncios (DNS AdGuard)", "settings get global private_dns_specifier; settings get global private_dns_mode",
            { "adguard" in it && it.endsWith("hostname") }, Shell.adblock(true), Shell.adblock(false))
    }

    private fun terminal() {
        title("Terminal")
        button("Ejecutar comando") { ask("Comando", false) { exec(it) } }
    }

    // ---------- Utilidades ----------
    private fun valid(s: String) = Regex("[A-Za-z0-9._]+").matches(s).also { if (!it) toast("Nombre no válido") }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun add(v: View) = root.addView(v)
    private fun title(s: String) = add(TextView(this).apply { text = s; textSize = 22f; setPadding(0, 40, 0, 16) })
    private fun button(s: String, f: () -> Unit) = add(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { f() } })

    private fun bg(cmd: String, done: (String) -> Unit) {
        Thread { val r = Shell.run(cmd); runOnUiThread { if (!isDestroyed) done(r) } }.start()
    }
    private fun exec(cmd: String) = bg(cmd) { if (it.isNotBlank()) show(it) else toast("Hecho") }
    private fun show(s: String) { AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK", null).show() }

    /** Después de cambiar, vuelve a leer el estado real: si falló, el switch regresa y avisa. */
    private fun toggle(label: String, check: String, isOn: (String) -> Boolean, on: String, off: String, save: (Boolean) -> Unit = {}) {
        val sw = Switch(this).apply { text = label; textSize = 16f; setPadding(0, 24, 0, 24) }
        add(sw)
        fun listen() {
            sw.setOnCheckedChangeListener { _, v ->
                sw.isEnabled = false
                bg((if (v) on else off) + "\nsleep 1.5") { out ->
                    bg(check) { state ->
                        val real = isOn(state)
                        sw.setOnCheckedChangeListener(null)
                        sw.isChecked = real
                        sw.isEnabled = true
                        save(real)
                        if (real != v) show("No se pudo cambiar \"$label\".\n$out".trim()) else toast("Listo")
                        listen()
                    }
                }
            }
        }
        bg(check) { sw.isChecked = isOn(it); save(isOn(it)); listen() }
    }

    private fun ask(hint: String, number: Boolean, ok: (String) -> Unit) {
        val e = EditText(this).apply { this.hint = hint; if (number) inputType = InputType.TYPE_CLASS_NUMBER }
        AlertDialog.Builder(this).setTitle(hint).setView(e)
            .setPositiveButton("Aceptar") { _, _ -> ok(e.text.toString().trim()) }
            .setNegativeButton("Cancelar", null).show()
    }
    private fun pick(items: List<String>, f: (Int) -> Unit) {
        AlertDialog.Builder(this).setItems(items.toTypedArray()) { _, i -> f(i) }.show()
    }
    private fun confirm(s: String, f: () -> Unit) {
        AlertDialog.Builder(this).setMessage(s).setPositiveButton("Sí") { _, _ -> f() }.setNegativeButton("No", null).show()
    }

    /** Revierte en 15 s si no se confirma; el temporizador vive en el shell. */
    private fun risky(apply: String, reset: String) {
        val flag = "/data/local/tmp/droxm_ok_${System.currentTimeMillis()}"
        Thread { Shell.run("$apply; sleep 15; [ -f $flag ] || $reset; rm -f $flag") }.start()
        val d = AlertDialog.Builder(this).setMessage("¿Mantener el cambio? Se revierte en 15 s.")
            .setCancelable(false)
            .setPositiveButton("Mantener") { _, _ -> bg("touch $flag") {} }
            .setNegativeButton("Revertir") { _, _ -> exec(reset) }.show()
        root.postDelayed({ if (d.isShowing) d.dismiss() }, 14000)
    }
}
