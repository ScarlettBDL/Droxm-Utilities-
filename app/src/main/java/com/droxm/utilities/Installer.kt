package com.droxm.utilities

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** Instala .apk, .apks, .apkm y .xapk (incluidos los OBB) mediante una sesión de pm. */
object Installer {

    fun install(c: Context, uri: Uri): String {
        val tmp = File.createTempFile("install", ".zip", c.cacheDir)
        return try {
            c.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            ZipFile(tmp).use { zip ->
                // Un APK suelto también es un zip, pero tiene el manifest en la raíz.
                if (zip.getEntry("AndroidManifest.xml") != null) {
                    session(listOf(tmp.length() to { tmp.inputStream() }))
                } else {
                    val entries = zip.entries().toList()
                    val apks = entries.filter { it.name.endsWith(".apk") && !it.name.startsWith("standalones/") }
                    check(apks.isNotEmpty()) { "El archivo no tiene ningún APK" }
                    val result = session(apks.map { e -> e.size to { zip.getInputStream(e) } })
                    val obbs = entries.filter { it.name.startsWith("Android/obb/") && it.name.endsWith(".obb") && ".." !in it.name }
                    if (result.startsWith("Instalado")) obbs.forEach { e ->
                        val dest = quote("/sdcard/" + e.name)
                        send("mkdir -p \"\$(dirname $dest)\" && cat > $dest", zip.getInputStream(e))
                    }
                    result
                }
            }
        } catch (e: Exception) {
            "No se pudo instalar: ${e.message}"
        } finally {
            tmp.delete()
        }
    }

    private fun session(apks: List<Pair<Long, () -> InputStream>>): String {
        val created = Shell.run("pm install-create -r")
        val id = Regex("\\[(\\d+)]").find(created)?.groupValues?.get(1) ?: error(created)
        apks.forEachIndexed { i, (size, open) ->
            val out = send("pm install-write -S $size $id split$i.apk -", open())
            if ("Success" !in out) {
                Shell.run("pm install-abandon $id")
                error(out)
            }
        }
        val out = Shell.run("pm install-commit $id")
        return if ("Success" in out) "Instalado correctamente" else "No se pudo instalar:\n$out"
    }

    /** Ejecuta [cmd] pasándole [input] por la entrada estándar. */
    private fun send(cmd: String, input: InputStream): String {
        val p = Shell.start(cmd)
        input.use { src -> p.outputStream.use { src.copyTo(it) } }
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { out.trim() }
        return out.trim()
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
