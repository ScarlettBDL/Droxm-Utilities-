package com.droxm.utilities

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.ApplicationInfo
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Lista de apps con ícono, nombre y buscador. */
object AppPicker {
    private class App(val info: ApplicationInfo, val label: String)

    fun show(
        a: Activity,
        title: String,
        filter: (ApplicationInfo) -> Boolean = { true },
        mark: (ApplicationInfo) -> String = { "" },
        onPick: (ApplicationInfo) -> Unit,
    ) {
        a.toast("Cargando apps…")
        Thread {
            val pm = a.packageManager
            val all = pm.getInstalledApplications(0).filter(filter)
                .map { App(it, it.loadLabel(pm).toString()) }.sortedBy { it.label.lowercase() }
            a.runOnUiThread { if (!a.isDestroyed) dialog(a, title, all, mark, onPick) }
        }.start()
    }

    private fun dialog(a: Activity, title: String, all: List<App>, mark: (ApplicationInfo) -> String, onPick: (ApplicationInfo) -> Unit) {
        var shown = all
        val size = (40 * a.resources.displayMetrics.density).toInt()
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val row = old as? TextView ?: TextView(a).apply { setPadding(40, 20, 40, 20); compoundDrawablePadding = 24 }
                val app = shown[i]
                val icon = app.info.loadIcon(a.packageManager).apply { setBounds(0, 0, size, size) }
                row.setCompoundDrawables(icon, null, null, null)
                row.text = "${app.label} ${mark(app.info)}\n${app.info.packageName}"
                return row
            }
        }
        val list = ListView(a).apply { this.adapter = adapter }
        val search = EditText(a).apply { hint = "Buscar"; setSingleLine() }
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(search); addView(list) }
        val d = AlertDialog.Builder(a).setTitle(title).setView(box).setNegativeButton("Cerrar", null).show()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable) {
                val q = s.toString().trim()
                shown = all.filter { it.label.contains(q, true) || it.info.packageName.contains(q, true) }
                adapter.notifyDataSetChanged()
            }
        })
        list.setOnItemClickListener { _, _, i, _ -> d.dismiss(); onPick(shown[i].info) }
    }
}
