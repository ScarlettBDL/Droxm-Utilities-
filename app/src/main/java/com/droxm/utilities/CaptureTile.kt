package com.droxm.utilities

import android.service.quicksettings.TileService

class CaptureTile : TileService() {
    override fun onClick() {
        Thread { Capture.take(this) }.start()
    }
}
