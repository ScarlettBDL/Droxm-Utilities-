package com.droxm.utilities

import android.service.quicksettings.TileService

class CaptureTile : TileService() {
    override fun onClick() {
        if (!Shell.ready()) return
        val apk = applicationInfo.sourceDir
        // Cierra el panel y espera 1 s para que no salga en la captura.
        Thread { Shell.run("cmd statusbar collapse; " + SecureCapture.command(apk, 1)) }.start()
    }
}
