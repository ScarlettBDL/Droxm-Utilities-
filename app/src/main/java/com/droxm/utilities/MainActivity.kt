package com.droxm.utilities

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.widget.*
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var tabs: LinearLayout
    private var tab = 0
    private val tabNames = listOf("Pantalla", "Apps", "Juegos", "Red", "Sistema")
    private val perm = Shizuku.OnRequestPermissionResultListener { _, _ -> start() }
    private val binder = Shizuku.OnBinderReceivedListener { start() }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        tab = s?.getInt("tab") ?: 0
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 16, 40, 80) }
        tabs = LinearLayout(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(HorizontalScrollView(context).apply { addView(tabs) })
            addView(ScrollView(context).apply { addView(root) })
        }
        setContentView(page)
        Shizuku.addRequestPermissionResultListener(perm)
        start()
        Shizuku.addBinderReceivedListener(binder)
    }

    override fun onSaveInstanceState(out: Bundle) { out.putInt("tab", tab); super.onSaveInstanceState(out) }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(perm)
        Shizuku.removeBinderReceivedListener(binder)
        super.onDestroy()
    }

    private fun start() {
        if (Shizuku.pingBinder() && Shell.ready()) Firewall.reapply(this)
        build()
    }

    private fun build() {
        root.removeAllViews()
        tabs.removeAllViews()
        if (!Shizuku.pingBinder()) { title("Shizuku no está activo"); button("Reintentar") { start() }; return }
        if (!Shell.ready()) { button("Dar permiso de Shizuku") { Shizuku.requestPermission(1) }; return }
        tabNames.forEachIndexed { i, name ->
            tabs.addView(Button(this).apply {
                text = name; isAllCaps = false; alpha = if (i == tab) 1f else 0.5f
                setOnClickListener { tab = i; build() }
            })
        }
        when (tab) {
            0 -> screen()
            1 -> apps()
            2 -> Games.build(this, root) { if (tab == 2) build() }
            3 -> { network(); Firewall.build(this, root) { if (tab == 3) build() } }
            else -> { captures(); files(); battery(); terminal() }
        }
    }

    // ---------- Secciones ----------
    private fun screen() {
        title("Pantalla")
        button("Cambiar DPI") { ask("DPI (120-640)", true) { v ->
            val n = v.toIntOrNull()
            if (n != null && n in 120..640) risky("wm density $n", "wm density reset") else toast("Valor no válido")
        } }
        button("Cambiar resolución") { ask("Ancho x alto, ej. 720x1600") { v ->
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
            AppPicker.show(this, "Apps", mark = { if (it.enabled) "" else "❄️" }) { manage(it.packageName) }
        }
        button("Instalar APK / APKS / XAPK") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2)
        }
        button("Ver apps congeladas") {
            AppPicker.show(this, "Congeladas", { !it.enabled }) { exec("pm enable ${it.packageName}") }
        }
        button("Restaurar app desinstalada") { ask("Nombre del paquete") { if (valid(it)) exec("cmd package install-existing $it") } }
        button("Limpiar caché de todas las apps") { exec("pm trim-caches 999G") }
        button("Optimizar todas las apps") {
            confirm("Puede tardar varios minutos y calentar el teléfono. ¿Seguir?") {
                toast("Optimizando…"); exec("cmd package compile -m speed-profile -a")
            }
        }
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
            "Bloquear en segundo plano", "Permitir en segundo plano", "Optimizar (abre más rápido)", "Dar permiso", "Quitar permiso")
        pick(actions) { i ->
            when (i) {
                0 -> if (isVital(p)) toast("App crítica: bloqueado") else confirm("¿Congelar $p?") { exec("pm disable-user --user 0 $p") }
                1 -> exec("pm enable $p")
                2 -> exec("am force-stop $p")
                3 -> if (isVital(p)) toast("App crítica: bloqueado") else confirm("¿Desinstalar $p?") { exec("pm uninstall --user 0 $p") }
                4 -> exec("d=/sdcard/Download/$p; mkdir -p \$d; for f in \$(pm path $p | cut -d: -f2); do cp \$f \$d/; done; echo Guardado en \$d")
                5 -> exec("cmd appops set $p RUN_ANY_IN_BACKGROUND ignore")
                6 -> exec("cmd appops set $p RUN_ANY_IN_BACKGROUND allow")
                7 -> { toast("Optimizando…"); exec("cmd package compile -m speed -f $p") }
                else -> ask("Permiso, ej. android.permission.WRITE_SECURE_SETTINGS") {
                    if (valid(it)) exec("pm ${if (i == 8) "grant" else "revoke"} $p $it") }
            }
        }
    }

    private fun files() {
        title("Archivos")
        listOf("Almacenamiento" to "/sdcard", "Android/data" to "/sdcard/Android/data", "Android/obb" to "/sdcard/Android/obb")
            .forEach { (name, path) -> button(name) { startActivity(Intent(this, FilesActivity::class.java).putExtra("path", path)) } }
    }

    private fun battery() {
        title("Batería y rendimiento")
        button("Info de la batería") { batteryInfo() }
        toggle("Ahorro de batería", "settings get global low_power", { it == "1" }, "cmd power set-mode 1", "cmd power set-mode 0")
        toggle("Forzar Doze", "dumpsys deviceidle get deep", { it == "IDLE" }, "dumpsys deviceidle force-idle", "dumpsys deviceidle unforce")
        button("Activar rendimiento fijo") { exec("cmd power set-fixed-performance-mode-enabled true") }
        button("Desactivar rendimiento fijo") { exec("cmd power set-fixed-performance-mode-enabled false") }
    }

    private fun batteryInfo() {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val health = when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Buena"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Sobrecalentada"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Muerta"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Sobrevoltaje"
            BatteryManager.BATTERY_HEALTH_COLD -> "Fría"
            else -> "Desconocida"
        }
        val cycles = if (Build.VERSION.SDK_INT >= 34) i.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) else -1
        show("Nivel: ${i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)}%\n" +
            "Temperatura: ${i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0} °C\n" +
            "Voltaje: ${i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)} mV\n" +
            "Estado: $health\n" +
            "Ciclos: ${if (cycles >= 0) cycles.toString() else "no informado"}\n" +
            "Tipo: ${i.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "?"}")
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
        button("Ejecutar comando") { ask("Comando") { exec(it) } }
    }

    // ---------- Utilidades ----------
    private fun valid(s: String) = Regex("[A-Za-z0-9._]+").matches(s).also { if (!it) toast("Nombre no válido") }
    private fun add(v: android.view.View) = root.addView(v)
    private fun title(s: String) = root.title(s)
    private fun button(s: String, f: () -> Unit) = root.button(s, f)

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
