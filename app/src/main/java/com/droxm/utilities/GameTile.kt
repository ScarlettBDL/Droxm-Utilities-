package com.droxm.utilities

import android.hardware.display.DisplayManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.Display

class GameTile : TileService() {
    private val prefs get() = getSharedPreferences("p", MODE_PRIVATE)
    private fun paint() {
        qsTile?.apply { state = if (prefs.getBoolean("game", false)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() }
    }
    override fun onStartListening() = paint()
    override fun onClick() {
        if (!Shell.ready()) return
        val on = !prefs.getBoolean("game", false)
        val d = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val hz = d.supportedModes.maxOf { Math.round(it.refreshRate) }
        prefs.edit().putBoolean("game", on).apply()
        paint()
        Thread { Shell.run(Shell.game(on, hz)) }.start()
    }
}
