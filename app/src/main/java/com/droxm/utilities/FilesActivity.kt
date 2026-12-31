package com.droxm.utilities

import android.app.Activity
import android.os.Bundle
import android.widget.*

/** Explorador que lee con Shizuku, así puede entrar a Android/data y Android/obb. */
class FilesActivity : Activity() {
    private val top = "/sdcard"
    private var path = top
    private var names = listOf<String>()
    private var clip: String? = null
    private var moving = false
    private lateinit var where: TextView
    private lateinit var paste: Button
    private lateinit var list: ListView

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        path = s?.getString("path") ?: intent.getStringExtra("path") ?: top
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setPadding(24, 24, 24, 24) }
        where = TextView(this).apply { textSize = 16f }
        root.addView(where)
        root.button("Nueva carpeta") {
            ask("Nombre de la carpeta") { if (valid(it)) run("mkdir ${q("$path/$it")}") }
        }
        paste = Button(this).apply { isAllCaps = false; setOnClickListener { paste() } }
        root.addView(paste)
        list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        list.setOnItemClickListener { _, _, i, _ ->
            val n = names[i]
            if (n.endsWith("/")) { path = "$path/${n.dropLast(1)}"; load() } else actions(n)
        }
        list.setOnItemLongClickListener { _, _, i, _ -> actions(names[i]); true }
        load()
    }

    override fun onSaveInstanceState(out: Bundle) { out.putString("path", path); super.onSaveInstanceState(out) }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (path == top) finish() else { path = path.substringBeforeLast('/'); load() }
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
    private fun valid(n: String) = (n.isNotBlank() && '/' !in n && n != "." && n != "..").also { if (!it) toast("Nombre no válido") }

    private fun load() {
        val current = path
        where.text = current
        paste.visibility = if (clip == null) android.view.View.GONE else android.view.View.VISIBLE
        paste.text = (if (moving) "Mover acá: " else "Pegar acá: ") + clip?.substringAfterLast('/')
        Thread {
            val result = runCatching {
                val p = Shell.start("ls -1Ap ${q("$current/")}")
                val lines = p.inputStream.bufferedReader().readLines()
                check(p.waitFor() == 0) { lines.joinToString("\n") }
                lines.sortedWith(compareBy({ !it.endsWith("/") }, { it.lowercase() }))
            }
            runOnUiThread {
                if (isDestroyed || current != path) return@runOnUiThread
                names = result.getOrDefault(emptyList())
                list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1,
                    names.map { (if (it.endsWith("/")) "📁 " else "📄 ") + it })
                result.exceptionOrNull()?.let { show("No se pudo abrir:\n${it.message}") }
            }
        }.start()
    }

    private fun run(cmd: String) = bg(cmd) { if (it.isNotBlank()) show(it); load() }

    private fun actions(name: String) {
        val clean = name.removeSuffix("/")
        val full = "$path/$clean"
        // Carpetas del sistema que no conviene mover ni borrar.
        val protected = full in listOf("$top/Android", "$top/Android/data", "$top/Android/obb", "$top/Android/media")
        pick(listOf("Copiar", "Mover", "Renombrar", "Borrar")) { i ->
            if (protected && i > 0) { toast("Carpeta protegida"); return@pick }
            when (i) {
                0, 1 -> { clip = full; moving = i == 1; load() }
                2 -> ask("Nuevo nombre", initial = clean) { if (valid(it)) run(free("$path/$it") + "mv ${q(full)} ${q("$path/$it")}") }
                else -> confirm("¿Borrar $clean? No se puede deshacer.") { run("rm -rf ${q(full)}") }
            }
        }
    }

    private fun free(dest: String) = "if [ -e ${q(dest)} ]; then echo Ya existe; else true; fi && [ ! -e ${q(dest)} ] && "

    private fun paste() {
        val from = clip ?: return
        val dest = "$path/${from.substringAfterLast('/')}"
        if ("$path/".startsWith("$from/")) { toast("No se puede pegar dentro de sí misma"); return }
        val cmd = if (moving) "mv" else "cp -r"
        clip = null
        toast("Trabajando…")
        run(free(dest) + "$cmd ${q(from)} ${q(dest)}")
    }
}
