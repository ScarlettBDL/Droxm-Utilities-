package com.droxm.utilities

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

// Diálogos y controles compartidos.

fun Activity.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

fun Activity.show(s: String) { AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK", null).show() }

fun Activity.bg(cmd: String, done: (String) -> Unit) {
    Thread { val r = Shell.run(cmd); runOnUiThread { if (!isDestroyed) done(r) } }.start()
}

fun Activity.exec(cmd: String) = bg(cmd) { if (it.isNotBlank()) show(it) else toast("Hecho") }

fun Activity.pick(items: List<String>, f: (Int) -> Unit) {
    AlertDialog.Builder(this).setItems(items.toTypedArray()) { _, i -> f(i) }.show()
}

fun Activity.confirm(s: String, f: () -> Unit) {
    AlertDialog.Builder(this).setMessage(s).setPositiveButton("Sí") { _, _ -> f() }.setNegativeButton("No", null).show()
}

fun Activity.ask(hint: String, number: Boolean = false, initial: String = "", ok: (String) -> Unit) {
    val e = EditText(this).apply { this.hint = hint; setText(initial); if (number) inputType = InputType.TYPE_CLASS_NUMBER }
    AlertDialog.Builder(this).setTitle(hint).setView(e)
        .setPositiveButton("Aceptar") { _, _ -> ok(e.text.toString().trim()) }
        .setNegativeButton("Cancelar", null).show()
}

fun LinearLayout.title(s: String) = addView(TextView(context).apply { text = s; textSize = 20f; setPadding(0, 32, 0, 16) })

fun LinearLayout.note(s: String) = addView(TextView(context).apply { text = s; setPadding(0, 0, 0, 16) })

fun LinearLayout.button(s: String, f: () -> Unit) =
    addView(Button(context).apply { text = s; isAllCaps = false; setOnClickListener { f() } })

/** Apps que no se pueden congelar, desinstalar ni dejar sin internet. */
fun Activity.isVital(p: String) = p == packageName || p == "android" || listOf("systemui", "shizuku", "settings",
    "launcher", "inputmethod", "dialer", "telephony", "packageinstaller", "permissioncontroller").any { it in p }

/** Revierte en 15 s si no se confirma; el temporizador vive en el shell. */
fun Activity.risky(apply: String, reset: String) {
    val flag = "/data/local/tmp/droxm_ok_${System.currentTimeMillis()}"
    Thread { Shell.run("$apply; sleep 15; [ -f $flag ] || $reset; rm -f $flag") }.start()
    val d = AlertDialog.Builder(this).setMessage("¿Mantener el cambio? Se revierte en 15 s.")
        .setCancelable(false)
        .setPositiveButton("Mantener") { _, _ -> bg("touch $flag") {} }
        .setNegativeButton("Revertir") { _, _ -> exec(reset) }.show()
    window.decorView.postDelayed({ if (d.isShowing) d.dismiss() }, 14000)
}
