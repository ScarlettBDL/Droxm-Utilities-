package com.droxm.utilities

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

/** ZIP ejecutado como usuario shell (app_process), para poder usar rutas restringidas. */
object ZipTool {
    /** mode "c": out + orígenes. mode "x": zip + carpeta destino. Los argumentos ya vienen entre comillas. */
    fun command(apk: String, mode: String, quoted: List<String>) =
        "CLASSPATH='$apk' app_process /system/bin ${ZipTool::class.java.name} $mode ${quoted.joinToString(" ")}"

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            if (args[0] == "c") compress(File(args[1]), args.drop(2).map(::File)) else extract(File(args[1]), File(args[2]))
            println("Listo")
            exitProcess(0)
        } catch (e: Throwable) {
            println("Error: ${e.message ?: e}")
            exitProcess(1)
        }
    }

    private fun compress(out: File, sources: List<File>) {
        check(!out.exists()) { "Ya existe ${out.name}" }
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            sources.forEach { src ->
                val base = src.parentFile!!
                src.walkTopDown().filter { it != out }.forEach { f ->
                    val name = f.relativeTo(base).invariantSeparatorsPath
                    if (f.isDirectory) zip.putNextEntry(ZipEntry("$name/"))
                    else {
                        zip.putNextEntry(ZipEntry(name))
                        f.inputStream().use { it.copyTo(zip) }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun extract(zipFile: File, dest: File) {
        check(!dest.exists()) { "Ya existe la carpeta ${dest.name}" }
        val root = dest.canonicalPath + File.separator
        ZipFile(zipFile).use { zip ->
            check(dest.mkdirs()) { "No se pudo crear ${dest.path}" }
            zip.entries().asSequence().forEach { e ->
                val f = File(dest, e.name)
                // Evita que una entrada con ".." escriba fuera del destino.
                check(f.canonicalPath.startsWith(root)) { "Entrada peligrosa: ${e.name}" }
                if (e.isDirectory) f.mkdirs()
                else {
                    f.parentFile?.mkdirs()
                    zip.getInputStream(e).use { input -> f.outputStream().use { input.copyTo(it) } }
                }
            }
        }
    }
}
