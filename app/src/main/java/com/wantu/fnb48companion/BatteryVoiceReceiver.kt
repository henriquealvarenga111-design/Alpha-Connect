package com.wantu.fnb48companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.bluetooth.BluetoothDevice

class BatteryVoiceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("fnb48", Context.MODE_PRIVATE)
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                // Não inventa um nível: muitos fones não disponibilizam a bateria por broadcast padrão.
                prefs.edit().remove("battery_level").apply()
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                prefs.edit().putLong("last_disconnect", System.currentTimeMillis()).apply()
            }
        }
    }
}