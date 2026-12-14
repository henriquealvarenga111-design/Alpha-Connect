package com.wantu.fnb48companion

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.content.ComponentName

class NotificationReaderTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = getSharedPreferences("fnb48", MODE_PRIVATE)
        if (!NotificationReaderService.isListenerEnabled(this)) {
            unlockAndRun {
                startActivityAndCollapse(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        val enabled = !prefs.getBoolean("notif_reader_on", false)
        prefs.edit().putBoolean("notif_reader_on", enabled).apply()
        updateTileState()
    }

    private fun updateTileState() {
        val enabled = getSharedPreferences("fnb48", MODE_PRIVATE).getBoolean("notif_reader_on", false)
        qsTile?.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        qsTile?.label = if (enabled) "Leitor ligado" else "Leitor desligado"
        qsTile?.updateTile()
        requestListeningState(this, ComponentName(this, NotificationReaderTileService::class.java))
    }
}