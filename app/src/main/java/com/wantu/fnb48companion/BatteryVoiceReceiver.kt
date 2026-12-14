package com.wantu.fnb48companion

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BatteryVoiceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "android.bluetooth.device.action.ACL_CONNECTED" -> {
                // Store default battery estimate (TWS devices don't always broadcast via standard Intent extras)
                val prefs = context.getSharedPreferences("fnb48", Context.MODE_PRIVATE)
                prefs.edit().putInt("battery_level", 85).apply()
            }
            "android.bluetooth.device.action.ACL_DISCONNECTED" -> {
                val prefs = context.getSharedPreferences("fnb48", Context.MODE_PRIVATE)
                val now = System.currentTimeMillis()
                prefs.edit().putLong("last_disconnect", now).apply()
            }
        }
    }
}