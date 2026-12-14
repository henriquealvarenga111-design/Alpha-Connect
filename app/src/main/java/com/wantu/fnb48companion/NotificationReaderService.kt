package com.wantu.fnb48companion

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.Locale

class NotificationReaderService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("pt", "BR")
            ttsReady = true
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val prefs = getSharedPreferences("fnb48", MODE_PRIVATE)
        if (!prefs.getBoolean("notif_reader_on", false)) return

        val pkg = sbn.packageName
        // Skip system notifications
        if (pkg.startsWith("android.") || pkg.contains("launcher")) return

        val title = sbn.notification.extras.getString(android.app.Notification.EXTRA_TITLE) ?: "Notificação"
        val text = sbn.notification.extras.getString(android.app.Notification.EXTRA_TEXT) ?: ""

        if (text.isNotBlank() && ttsReady) {
            val appName = when {
                pkg.contains("whatsapp", ignoreCase = true) -> "WhatsApp"
                pkg.contains("telegram", ignoreCase = true) -> "Telegram"
                pkg.contains("instagram", ignoreCase = true) -> "Instagram"
                else -> "aplicativo"
            }
            val message = "Mensagem de $title no $appName: $text"
            tts?.speak(message, TextToSpeech.QUEUE_ADD, null, "notif")
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    companion object {
        fun isListenerEnabled(context: android.content.Context): Boolean {
            val enabledListeners = android.provider.Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            )
            return enabledListeners?.contains(context.packageName) == true
        }
    }
}