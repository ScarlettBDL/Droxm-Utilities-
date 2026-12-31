package com.droxm.utilities

import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import java.io.File
import kotlin.system.exitProcess

/**
 * Captura que incluye ventanas FLAG_SECURE (Android 14+). Se ejecuta con app_process como
 * usuario shell (vía Shizuku) y le pide la captura a WindowManager, que sí tiene permiso.
 * Técnica basada en Secure Snap: https://github.com/sazenlabs/secure-snap
 */
object SecureCapture {

    const val OK = "Captura guardada en "

    /** Comando de shell: espera [delay] segundos y guarda el PNG en Pictures/Screenshots. */
    fun command(apk: String, delay: Int): String {
        val dir = "/sdcard/Pictures/Screenshots"
        return "sleep $delay; mkdir -p $dir; CLASSPATH='$apk' app_process /system/bin " +
            "${SecureCapture::class.java.name} $dir/Droxm_\$(date +%Y%m%d_%H%M%S).png"
    }

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            save(capture(), File(args[0]))
            check(File(args[0]).length() > 0) { "El archivo quedó vacío" }
            println(OK + args[0])
            exitProcess(0)
        } catch (e: Throwable) {
            println("No se pudo capturar: ${e.cause ?: e}")
            exitProcess(1)
        }
    }

    private fun capture(): Bitmap {
        check(Build.VERSION.SDK_INT >= 34) { "Hace falta Android 14 o superior" }
        // Android 17 movió las clases a ScreenCaptureInternal.
        val internal = runCatching { Class.forName("android.window.ScreenCaptureInternal") }.getOrNull()
        val api = internal ?: Class.forName("android.window.ScreenCapture")
        val builderClass = Class.forName(api.name + if (internal != null) "\$DisplayCaptureArgs\$Builder" else "\$CaptureArgs\$Builder")

        val builder = if (internal != null) {
            val token = Class.forName("android.view.SurfaceControl").getMethod("getInternalDisplayToken").invoke(null)
            builderClass.getDeclaredConstructor(IBinder::class.java).apply { isAccessible = true }.newInstance(token)
        } else {
            builderClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }
        listOf("setCaptureSecureLayers", "setAllowProtected").forEach { name ->
            val method = builderClass.methods.firstOrNull { it.name == name && it.parameterCount == 1 }
            // setAllowProtected no existe en todas las versiones.
            if (method != null) method.invoke(builder, true)
            else check(name != "setCaptureSecureLayers") { "Esta versión de Android no tiene $name" }
        }
        val captureArgs = builderClass.methods.first { it.name == "build" && it.parameterCount == 0 }.invoke(builder)
        val listener = api.getMethod("createSyncCaptureListener").invoke(null)!!

        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java).invoke(null, "window") as IBinder
        val wm = Class.forName("android.view.IWindowManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        wm.javaClass.methods.first { it.name == "captureDisplay" && it.parameterCount == 3 }
            .invoke(wm, 0, captureArgs, listener)

        val result = listener.javaClass.getMethod("getBuffer").invoke(listener)
            ?: error("El sistema no devolvió imagen (¿pantalla apagada o bloqueada por el fabricante?)")
        val hardware = result.javaClass.getMethod("asBitmap").invoke(result) as Bitmap
        return hardware.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun save(bitmap: Bitmap, file: File) = file.outputStream().use {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "No se pudo codificar el PNG" }
    }
}
