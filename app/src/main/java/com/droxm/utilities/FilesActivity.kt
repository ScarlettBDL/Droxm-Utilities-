package com.droxm.utilities

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.io.File
import java.text.DateFormat
import java.util.Date

private const val HOME = "/storage/emulated/0"
private const val BAR = 0xFF303030.toInt()
private const val BAR_RESTRICTED = 0xFF8E2709.toInt()
private const val BACKGROUND = 0xFF201A1B.toInt()
private const val GREEN = 0xFF5EA80C.toInt()
private const val GRAY = 0xFFBDB5B7.toInt()

private class Entry(val path: String, val dir: Boolean, val size: Long, val time: Long) {
    val name = path.substringAfterLast('/')
    val ext = if (dir) "" else name.substringAfterLast('.', "").lowercase()
}

private enum class Kind(val title: String, val color: Int, val ext: List<String>) {
    FOLDER("📁", 0xFFF44336.toInt(), emptyList()),
    APK("APK", 0xFFFF8A33.toInt(), listOf("apk", "apks", "apkm", "xapk")),
    ARCHIVE("Archivado", 0xFFFF9800.toInt(), listOf("zip", "rar", "7z", "tar", "gz", "obb")),
    AUDIO("Audio", 0xFFD500F9.toInt(), listOf("mp3", "m4a", "ogg", "wav", "flac", "aac", "opus")),
    DOC("Documento", 0xFF2979FF.toInt(), listOf("pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub")),
    IMAGE("Imagen", 0xFF34A853.toInt(), listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")),
    VIDEO("Video", 0xFF651FFF.toInt(), listOf("mp4", "mkv", "webm", "avi", "mov", "3gp")),
}

private val textExt = listOf("txt", "json", "ini", "cfg", "conf", "xml", "properties", "log", "md", "lua", "luau",
    "js", "py", "kt", "java", "sh", "yml", "yaml", "csv", "html", "css", "toml")

/** Explorador que trabaja con Shizuku, así puede entrar a Android/data y Android/obb. */
class FilesActivity : Activity() {
    private var path = HOME
    private var entries = listOf<Entry>()
    private var counts = mapOf<String, Int>()
    private var shown = listOf<Entry?>() // null = fila ".."
    private val selected = linkedSetOf<String>()
    private var selecting = false
    private var clip = listOf<String>()
    private var moving = false
    private var searching = false
    private var query = ""
    private var kind: Kind? = null
    private var searchRun = 0
    private var fabOpen = false
    private val apps = HashMap<String, ApplicationInfo?>()

    private lateinit var toolbar: LinearLayout
    private lateinit var chips: HorizontalScrollView
    private lateinit var grid: GridView
    private lateinit var bottomBox: LinearLayout
    private lateinit var fabs: LinearLayout
    private var titleBox: View? = null

    private val prefs by lazy { getSharedPreferences("files", MODE_PRIVATE) }
    private val view get() = prefs.getInt("view", 0) // 0 detallado, 1 compacto, 2 cuadrícula
    private val hidden get() = prefs.getBoolean("hidden", true)
    private val sort get() = prefs.getInt("sort", 0) // nombre, tamaño, fecha, tipo
    private val desc get() = prefs.getBoolean("desc", false)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
    private fun join(dir: String, name: String) = if (dir == "/") "/$name" else "$dir/$name"
    private fun parent(p: String) = p.substringBeforeLast('/').ifEmpty { "/" }
    private fun valid(n: String) = (n.isNotBlank() && '/' !in n && n != "." && n != "..").also { if (!it) toast("Nombre no válido") }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        path = (s?.getString("path") ?: intent.getStringExtra("path") ?: HOME).replaceFirst("/sdcard", HOME)
        toolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56) }
        chips = HorizontalScrollView(this).apply { visibility = View.GONE; setBackgroundColor(BAR) }
        grid = GridView(this).apply { setBackgroundColor(BACKGROUND); isFastScrollEnabled = true }
        bottomBox = LinearLayout(this).apply { setBackgroundColor(BAR) }
        fabs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val body = FrameLayout(this).apply {
            addView(grid)
            addView(fabs, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(20), dp(20)) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(BAR)
            addView(toolbar)
            addView(chips)
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bottomBox)
        })
        grid.setOnItemClickListener { _, _, i, _ -> tap(shown[i]) }
        grid.setOnItemLongClickListener { _, _, i, _ -> shown[i]?.let { if (selecting) toggle(it) else actions(it) }; true }
        buildChips()
        fabMenu()
        load()
    }

    override fun onSaveInstanceState(out: Bundle) { out.putString("path", path); super.onSaveInstanceState(out) }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fabOpen -> { fabOpen = false; fabMenu() }
            selecting -> endSelection()
            searching -> endSearch()
            path == HOME || path == "/" -> finish()
            else -> go(parent(path))
        }
    }

    // ---------- Navegación y lista ----------
    private fun go(p: String) { path = p; selected.clear(); selecting = false; entries = emptyList(); render(); load() }

    /** Devuelve las entradas y el texto de error, si lo hubo. */
    private fun list(cmd: String): Pair<List<Entry>, String> {
        val p = Shell.start(cmd)
        val errors = StringBuilder()
        val found = p.inputStream.bufferedReader().readLines().mapNotNull { line ->
            val f = line.split('|', limit = 4)
            val size = f.getOrNull(1)?.toLongOrNull()
            val time = f.getOrNull(2)?.toLongOrNull()
            if (f.size < 4 || size == null || time == null) { errors.appendLine(line); null }
            else Entry(f[3].replace("//", "/"), f[0] == "directory", size, time * 1000)
        }
        p.waitFor()
        return found to errors.toString().trim()
    }

    private val statCmd = "-exec stat -L -c '%F|%s|%Y|%n' {} +"

    private fun load() {
        if (searching) return search()
        val current = path
        Thread {
            val base = q(if (current == "/") "/" else "$current/")
            val result = runCatching { list("find $base -mindepth 1 -maxdepth 1 $statCmd") }
            runOnUiThread {
                if (isDestroyed || current != path || searching) return@runOnUiThread
                val (found, error) = result.getOrElse { emptyList<Entry>() to (it.message ?: "Error") }
                entries = found
                counts = emptyMap()
                render()
                if (found.isEmpty() && error.isNotEmpty()) show("No se pudo abrir:\n$error")
                else count(current)
            }
        }.start()
    }

    /** Cuenta los elementos de cada carpeta en segundo plano. */
    private fun count(current: String) {
        if (current == "/" || entries.none { it.dir }) return
        Thread {
            val out = Shell.run("find ${q("$current/")} -mindepth 2 -maxdepth 2 2>/dev/null")
            val result = out.lines().filter { it.startsWith("/") }.groupingBy { parent(it.replace("//", "/")) }.eachCount()
            runOnUiThread { if (!isDestroyed && current == path && !searching) { counts = result; render() } }
        }.start()
    }

    private fun render() {
        val comparator: Comparator<Entry> = when (sort) {
            1 -> compareBy { it.size }
            2 -> compareBy { it.time }
            3 -> compareBy<Entry> { it.ext }.thenBy { it.name.lowercase() }
            else -> compareBy { it.name.lowercase() }
        }
        val ordered = entries.filter { hidden || !it.name.startsWith(".") }
            .sortedWith(if (desc) comparator.reversed() else comparator)
            .sortedByDescending { it.dir }
        val up: List<Entry?> = if (path == "/" || searching) emptyList() else listOf(null)
        shown = up + ordered
        val state = grid.onSaveInstanceState()
        grid.numColumns = if (view == 2) 4 else 1
        grid.adapter = adapter()
        if (entries.isNotEmpty()) grid.onRestoreInstanceState(state)
        header()
        bottomBar()
    }

    private fun appOf(e: Entry): ApplicationInfo? {
        val folder = parent(e.path)
        if (!e.dir || !(folder.endsWith("/Android/data") || folder.endsWith("/Android/obb") || folder.endsWith("/Android/media"))) return null
        return apps.getOrPut(e.name) { runCatching { packageManager.getApplicationInfo(e.name, 0) }.getOrNull() }
    }

    private fun icon(e: Entry?, app: ApplicationInfo?): FileIcon {
        if (e == null) return FileIcon(true, "⬆")
        if (e.dir) {
            val glyph = mapOf("Download" to "↓", "Music" to "♪", "Android" to "⚙", "DCIM" to "◉", "Pictures" to "▲",
                "Movies" to "▶", "Documents" to "≡")[e.name] ?: ""
            return FileIcon(true, glyph, badge = app?.loadIcon(packageManager))
        }
        val color = Kind.values().firstOrNull { e.ext in it.ext }?.color ?: 0xFF78909C.toInt()
        return FileIcon(false, e.ext.take(4).uppercase(), color)
    }

    private fun sizeText(n: Long): String = when {
        n >= 1L shl 30 -> "%.2f GB".format(n / (1L shl 30).toDouble())
        n >= 1L shl 20 -> "%.1f MB".format(n / (1L shl 20).toDouble())
        n >= 1024 -> "%.1f KB".format(n / 1024.0)
        else -> "$n B"
    }

    private fun text(s: String, size: Float, color: Int = Color.WHITE) =
        TextView(this).apply { text = s; textSize = size; setTextColor(color) }

    private fun adapter() = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parentView: ViewGroup): View {
            val e = shown[i]
            val app = e?.let { appOf(it) }
            val mode = view
            val size = dp(if (mode == 1) 32 else if (mode == 2) 56 else 46)
            val row = LinearLayout(this@FilesActivity).apply {
                orientation = if (mode == 2) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                gravity = if (mode == 2) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(if (mode == 1) 3 else 6), dp(8), dp(if (mode == 1) 3 else 6))
                if (e != null && e.path in selected) setBackgroundColor(0x665EA80C)
            }
            row.addView(ImageView(this@FilesActivity).apply { setImageDrawable(icon(e, app)) }, LinearLayout.LayoutParams(size, size))
            val name = e?.name ?: ".."
            if (mode == 2) {
                row.addView(text(name, 12f).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                return row
            }
            val column = LinearLayout(this@FilesActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
            column.addView(text(name, if (mode == 1) 15f else 17f))
            if (e != null && mode == 0) {
                val info = when {
                    searching -> parent(e.path)
                    app != null -> app.loadLabel(packageManager).toString()
                    !e.dir -> sizeText(e.size)
                    counts.isEmpty() -> "Carpeta"
                    else -> when (val n = counts[e.path] ?: 0) { 0 -> "Vacío"; 1 -> "1 elemento"; else -> "$n elementos" }
                }
                val line = LinearLayout(this@FilesActivity)
                line.addView(text(info, 12f, GRAY).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.START },
                    LinearLayout.LayoutParams(0, -2, 1f))
                line.addView(text(DateFormat.getDateInstance(DateFormat.SHORT).format(Date(e.time)), 12f, GRAY))
                column.addView(line)
            }
            row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
            return row
        }
    }

    // ---------- Barra superior ----------
    private fun barButton(symbol: String, action: (View) -> Unit) = text(symbol, 22f).apply {
        gravity = Gravity.CENTER
        minWidth = dp(44)
        minHeight = dp(48)
        setOnClickListener { action(it) }
    }

    private fun header() {
        val restricted = "/Android/data" in path || "/Android/obb" in path
        toolbar.setBackgroundColor(if (restricted) BAR_RESTRICTED else BAR)
        // Mientras se escribe en el buscador no se reconstruye la barra, para no perder el teclado.
        if (searching && toolbar.tag == "search") return
        toolbar.removeAllViews()
        toolbar.tag = if (searching) "search" else null
        toolbar.addView(barButton("←") { onBackPressed() })
        val weight = LinearLayout.LayoutParams(0, -2, 1f)
        if (searching) {
            val input = EditText(this).apply {
                hint = "Buscar"; setSingleLine(); setText(query); setTextColor(Color.WHITE); setHintTextColor(GRAY)
            }
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable) { query = s.toString().trim(); search() }
            })
            toolbar.addView(input, weight)
            input.requestFocus()
            input.post { getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(input, 0) }
            toolbar.addView(barButton("✕") { input.setText("") })
        } else {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
            val title = if (selecting) "${selected.size} seleccionados" else if (path == "/") "/" else path.substringAfterLast('/')
            box.addView(text(title, 18f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            box.addView(text(parent(path) + "  ◢", 14f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.START })
            box.setOnClickListener { places() }
            titleBox = box
            toolbar.addView(box, weight)
            toolbar.addView(barButton("⌕") { searching = true; entries = emptyList(); render() })
        }
        toolbar.addView(barButton("☰") { viewPanel(it) })
        toolbar.addView(barButton("⋮") { overflow(it) })
    }

    private fun popup(content: View, anchor: View, width: Int): PopupWindow =
        PopupWindow(content, width, -2, true).apply {
            setBackgroundDrawable(ColorDrawable(BAR))
            elevation = dp(8).toFloat()
            showAsDropDown(anchor)
        }

    private fun places() {
        Thread {
            val cards = Shell.run("ls /storage").lines().filter { Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}").matches(it) }
            fun space(p: String): String {
                val f = Shell.run("df -k ${q(p)} | tail -n 1").split(Regex("\\s+"))
                val total = f.getOrNull(1)?.toLongOrNull() ?: return ""
                val used = f.getOrNull(2)?.toLongOrNull() ?: return ""
                return "${sizeText(used * 1024)} /\n${sizeText(total * 1024)}"
            }
            val items = mutableListOf(Triple("ROOT", "/", ""), Triple("Memoria del dispositivo", HOME, space(HOME)))
            cards.forEach { items.add(Triple("Tarjeta SD", "/storage/$it", space("/storage/$it"))) }
            listOf("Descargas" to "Download", "Música" to "Music", "Documentos" to "Documents")
                .forEach { items.add(Triple(it.first, "$HOME/${it.second}", "")) }
            listOf("Android/data" to "data", "Android/obb" to "obb")
                .forEach { items.add(Triple(it.first, "$HOME/Android/${it.second}", "")) }
            runOnUiThread {
                val anchor = titleBox
                if (isDestroyed || anchor == null) return@runOnUiThread
                val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val scroll = ScrollView(this).apply { addView(column) }
                val window = popup(scroll, toolbar, -1)
                items.forEach { (name, target, info) ->
                    val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
                    val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    names.addView(text(name, 17f))
                    names.addView(text(target, 13f, GRAY))
                    row.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(text(info, 13f).apply { gravity = Gravity.END })
                    row.setOnClickListener { window.dismiss(); go(target) }
                    column.addView(row)
                }
            }
        }.start()
    }

    private fun viewPanel(anchor: View) {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val window = popup(column, anchor, dp(320))
        fun option(row: LinearLayout, symbol: String, label: String, active: Boolean, set: () -> Unit) {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            box.addView(text(symbol, 24f).apply { gravity = Gravity.CENTER })
            box.addView(View(this).apply { setBackgroundColor(if (active) GREEN else Color.TRANSPARENT) }, LinearLayout.LayoutParams(dp(40), dp(4)))
            box.addView(text(label, 11f))
            box.setOnClickListener { set(); window.dismiss(); render() }
            row.addView(box, LinearLayout.LayoutParams(0, -2, 1f))
        }
        column.addView(text("Ver", 15f))
        val views = LinearLayout(this)
        option(views, "▤", "Detallado", view == 0) { prefs.edit().putInt("view", 0).apply() }
        option(views, "☰", "Compacto", view == 1) { prefs.edit().putInt("view", 1).apply() }
        option(views, "▦", "Cuadrícula", view == 2) { prefs.edit().putInt("view", 2).apply() }
        option(views, "◪", "Oculto", hidden) { prefs.edit().putBoolean("hidden", !hidden).apply() }
        column.addView(views)
        column.addView(text("Ordenar", 15f))
        val sorts = LinearLayout(this)
        listOf("AZ" to "Nombre", "≡" to "Tamaño", "▣" to "Fecha", "▯" to "Tipo").forEachIndexed { i, (symbol, label) ->
            option(sorts, symbol, label, sort == i) { prefs.edit().putInt("sort", i).apply() }
        }
        option(sorts, "⇅", "Desc", desc) { prefs.edit().putBoolean("desc", !desc).apply() }
        column.addView(sorts)
    }

    private fun overflow(anchor: View) {
        val menu = PopupMenu(this, anchor)
        val items = listOf("Selección múltiple", "Crear", "Actualizar", "Salir")
        items.forEachIndexed { i, s -> menu.menu.add(0, i, i, s) }
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                0 -> { selecting = true; render() }
                1 -> pick(listOf("Carpeta", "Archivo ZIP", "Archivo")) { i -> create(i) }
                2 -> load()
                else -> finish()
            }
            true
        }
        menu.show()
    }

    // ---------- Búsqueda ----------
    private fun buildChips() {
        val row = LinearLayout(this).apply { setPadding(dp(4), dp(4), dp(4), dp(8)) }
        Kind.values().forEach { k ->
            val chip = text(k.title, 14f).apply {
                setPadding(dp(14), dp(6), dp(14), dp(6))
                background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setStroke(dp(1), k.color) }
                tag = k
            }
            chip.setOnClickListener {
                kind = if (kind == k) null else k
                for (j in 0 until row.childCount) {
                    val c = row.getChildAt(j)
                    (c.background as GradientDrawable).setColor(if (c.tag == kind) (c.tag as Kind).color else Color.TRANSPARENT)
                }
                search()
            }
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        chips.addView(row)
    }

    private fun search() {
        chips.visibility = View.VISIBLE
        fabs.visibility = View.GONE
        val run = ++searchRun
        val k = kind
        if (query.isEmpty() && k == null) { entries = emptyList(); render(); return }
        val type = when {
            k == Kind.FOLDER -> "-type d"
            k != null -> "-type f \\( " + k.ext.joinToString(" -o ") { "-iname '*.$it'" } + " \\)"
            else -> ""
        }
        val cmd = "find ${q(if (path == "/") "/" else "$path/")} -mindepth 1 $type -iname ${q("*$query*")} $statCmd 2>/dev/null | head -n 500"
        Thread {
            Thread.sleep(300) // espera a que termine de escribir
            if (run != searchRun) return@Thread
            val found = runCatching { list(cmd).first }.getOrDefault(emptyList())
            runOnUiThread { if (!isDestroyed && run == searchRun && searching) { entries = found; render() } }
        }.start()
    }

    private fun endSearch() {
        searching = false; query = ""; kind = null; searchRun++
        for (j in 0 until (chips.getChildAt(0) as ViewGroup).childCount)
            ((chips.getChildAt(0) as ViewGroup).getChildAt(j).background as GradientDrawable).setColor(Color.TRANSPARENT)
        chips.visibility = View.GONE
        fabs.visibility = View.VISIBLE
        go(path)
    }

    // ---------- Botón verde y barra inferior ----------
    private fun round(label: String, size: Int, textSize: Float, action: () -> Unit) {
        val b = text(label, textSize).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GREEN) }
            elevation = dp(6).toFloat()
            setOnClickListener { action() }
        }
        fabs.addView(b, LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(0, dp(6), 0, 0) })
    }

    private fun fabMenu() {
        fabs.removeAllViews()
        if (fabOpen) listOf("Carpeta", "ZIP", "Archivo").forEachIndexed { i, s ->
            round(s, 54, 11f) { fabOpen = false; fabMenu(); create(i) }
        }
        round(if (fabOpen) "✕" else "+", 64, 28f) { fabOpen = !fabOpen; fabMenu() }
    }

    private fun bottomBar() {
        bottomBox.removeAllViews()
        fun item(label: String, action: () -> Unit) = bottomBox.addView(
            text(label, 14f).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(14)); setOnClickListener { action() } },
            LinearLayout.LayoutParams(0, -2, 1f))
        if (selecting) {
            item("Todo") { selected.addAll(shown.mapNotNull { it?.path }); render() }
            item("Copiar") { take(selected.toList(), false) }
            item("Cortar") { take(selected.toList(), true) }
            item("Comprimir") { compress(selected.toList()) }
            item("Borrar") { delete(selected.toList()) }
        } else if (clip.isNotEmpty()) {
            item(if (moving) "Mover acá (${clip.size})" else "Pegar acá (${clip.size})") { paste() }
            item("Cancelar") { clip = emptyList(); render() }
        }
    }

    // ---------- Acciones ----------
    private fun tap(e: Entry?) {
        when {
            e == null -> if (!selecting) go(parent(path))
            selecting -> toggle(e)
            e.dir -> if (searching) { path = e.path; endSearch() } else go(e.path)
            e.ext in Kind.APK.ext -> confirm("¿Instalar ${e.name}?") { install(e) }
            e.ext == "zip" -> pick(listOf("Extraer acá", "Abrir con…")) { i -> if (i == 0) extract(e) else open(e) }
            e.ext in textExt -> edit(e)
            else -> open(e)
        }
    }

    private fun toggle(e: Entry) {
        if (!selected.remove(e.path)) selected.add(e.path)
        render()
    }

    private fun endSelection() { selecting = false; selected.clear(); render() }

    private fun actions(e: Entry) {
        val items = mutableListOf("Copiar", "Cortar", "Renombrar", "Borrar", "Comprimir", "Propiedades", "Seleccionar")
        if (!e.dir) items.addAll(0, listOf("Abrir con…", "Editar como texto"))
        if (e.ext == "zip" || e.ext in Kind.APK.ext) items.add("Extraer")
        pick(items) { i ->
            when (items[i]) {
                "Abrir con…" -> open(e)
                "Editar como texto" -> edit(e)
                "Copiar" -> take(listOf(e.path), false)
                "Cortar" -> take(listOf(e.path), true)
                "Renombrar" -> if (!protect(e.path)) ask("Nuevo nombre", initial = e.name) {
                    val dest = join(parent(e.path), it)
                    if (valid(it)) run("if [ -e ${q(dest)} ]; then echo Ya existe; else mv ${q(e.path)} ${q(dest)}; fi")
                }
                "Borrar" -> delete(listOf(e.path))
                "Comprimir" -> compress(listOf(e.path))
                "Extraer" -> extract(e)
                "Seleccionar" -> { selecting = true; toggle(e) }
                else -> bg("du -sk ${q(e.path)} 2>/dev/null | cut -f1") { kb ->
                    show("${e.path}\n\nTamaño: ${kb.toLongOrNull()?.let { sizeText(it * 1024) } ?: "?"}\n" +
                        "Modificado: ${DateFormat.getDateTimeInstance().format(Date(e.time))}")
                }
            }
        }
    }

    /** Raíces y carpetas del sistema que no conviene mover ni borrar. */
    private fun protect(p: String): Boolean {
        val bad = p == HOME || p.count { it == '/' } < 2 || Regex("/storage/[^/]+(/0)?").matches(p) ||
            listOf("Android", "Android/data", "Android/obb", "Android/media").any { p == "$HOME/$it" }
        if (bad) toast("Carpeta protegida")
        return bad
    }

    private fun take(paths: List<String>, move: Boolean) {
        if (paths.isEmpty() || (move && paths.any { protect(it) })) return
        clip = paths
        moving = move
        endSelection()
    }

    private fun delete(paths: List<String>) {
        if (paths.isEmpty() || paths.any { protect(it) }) return
        val what = if (paths.size == 1) paths[0].substringAfterLast('/') else "${paths.size} elementos"
        confirm("¿Borrar $what? No se puede deshacer.") {
            selecting = false; selected.clear()
            run("rm -rf ${paths.joinToString(" ") { q(it) }}")
        }
    }

    private fun paste() {
        val target = path
        if (clip.any { "${join(target, "")}/".replace("//", "/").startsWith("$it/") }) {
            toast("No se puede pegar dentro de sí misma"); return
        }
        val verb = if (moving) "mv" else "cp -r"
        val commands = clip.joinToString("; ") {
            val dest = join(target, it.substringAfterLast('/'))
            "if [ -e ${q(dest)} ]; then echo \"Ya existe: \"${q(dest)}; else $verb ${q(it)} ${q(dest)}; fi"
        }
        clip = emptyList()
        render()
        run(commands)
    }

    private fun run(cmd: String) {
        toast("Trabajando…")
        bg(cmd) { if (it.isNotBlank() && it != "Listo") show(it) else toast("Listo"); load() }
    }

    private fun create(type: Int) {
        if (type == 1) {
            selecting = true; render(); toast("Elegí qué comprimir y tocá Comprimir"); return
        }
        ask(if (type == 0) "Nombre de la carpeta" else "Nombre del archivo") {
            if (valid(it)) {
                val p = q(join(path, it))
                run("if [ -e $p ]; then echo Ya existe; else ${if (type == 0) "mkdir" else "touch"} $p; fi")
            }
        }
    }

    private fun compress(paths: List<String>) {
        if (paths.isEmpty()) return
        val suggested = if (paths.size == 1) paths[0].substringAfterLast('/').substringBeforeLast('.') else "archivo"
        ask("Nombre del ZIP", initial = suggested.ifEmpty { "archivo" }) {
            if (valid(it)) {
                val out = join(path, if (it.endsWith(".zip")) it else "$it.zip")
                selecting = false; selected.clear()
                run(ZipTool.command(applicationInfo.sourceDir, "c", (listOf(out) + paths).map { p -> q(p) }))
            }
        }
    }

    private fun extract(e: Entry) {
        val dest = join(parent(e.path), e.name.substringBeforeLast('.').ifEmpty { "extraido" })
        run(ZipTool.command(applicationInfo.sourceDir, "x", listOf(q(e.path), q(dest))))
    }

    /** Copia el archivo a la caché de la app para poder abrirlo desde acá u otra app. */
    private fun fetch(e: Entry, done: (File) -> Unit) {
        toast("Abriendo…")
        Thread {
            val result = runCatching {
                val dir = File(cacheDir, "open").apply { deleteRecursively(); mkdirs() }
                val file = File(dir, e.name)
                val p = Shell.start("cat ${q(e.path)}")
                p.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                check(p.waitFor() == 0) { "No se pudo leer el archivo" }
                file
            }
            runOnUiThread { if (!isDestroyed) result.fold(done) { show("No se pudo abrir: ${it.message}") } }
        }.start()
    }

    private fun open(e: Entry) = fetch(e) { file ->
        val uri = Uri.Builder().scheme("content").authority("$packageName.open").appendPath(file.name).build()
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, OpenProvider.mimeOf(file.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(Intent.createChooser(intent, e.name)) }.onFailure { show("Ninguna app puede abrirlo") }
    }

    private fun install(e: Entry) = fetch(e) { file ->
        Thread {
            val result = Installer.install(applicationContext, Uri.fromFile(file))
            runOnUiThread { if (!isDestroyed) show(result) }
        }.start()
    }

    private fun edit(e: Entry) {
        if (e.size > 300_000) { toast("Muy grande para el editor"); return open(e) }
        fetch(e) { file ->
            val content = file.readText()
            if ('\u0000' in content || '\uFFFD' in content) { show("No es un archivo de texto UTF-8"); return@fetch }
            val input = EditText(this).apply {
                setText(content); textSize = 13f; gravity = Gravity.TOP
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            AlertDialog.Builder(this).setTitle(e.name).setView(input).setCancelable(false)
                .setPositiveButton("Guardar") { _, _ -> write(e, input.text.toString()) }
                .setNegativeButton("Cerrar", null).show()
        }
    }

    private fun write(e: Entry, content: String) {
        Thread {
            val result = runCatching {
                val p = Shell.start("cat > ${q(e.path)}")
                p.outputStream.use { it.write(content.toByteArray()) }
                val out = p.inputStream.bufferedReader().readText()
                check(p.waitFor() == 0) { out }
            }
            runOnUiThread {
                if (!isDestroyed) result.fold({ toast("Guardado"); load() }) { show("No se pudo guardar: ${it.message}") }
            }
        }.start()
    }
}
