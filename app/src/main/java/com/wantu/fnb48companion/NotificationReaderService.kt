package com.wantu.fnb48companion

import android.content.Context
import android.media.AudioManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class NotificationReaderService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private val spokenNotifications = ConcurrentHashMap<String, Int>()

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("pt", "BR"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val prefs = getSharedPreferences("fnb48", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("notif_reader_on", false) || !ttsReady) return
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = sbn.notification.extras
        // Ignora cartões de reprodução/mídia para não anunciar nome de música, artista ou álbum.
        if (sbn.notification.category == android.app.Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION) ||
            isKnownMediaPackage(sbn.packageName)) return

        if (!isBluetoothAudioOutputActive()) return

        val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
            ?.takeIf { it.isNotBlank() } ?: return
        val text = extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString()
            ?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
                ?.takeIf { it.isNotBlank() }
            ?: return

        val fingerprint = 31 * title.hashCode() + text.hashCode()
        val previous = spokenNotifications.put(sbn.key, fingerprint)
        if (previous == fingerprint) return

        val appName = when {
            sbn.packageName.contains("whatsapp", ignoreCase = true) -> "WhatsApp"
            sbn.packageName.contains("telegram", ignoreCase = true) -> "Telegram"
            sbn.packageName.contains("instagram", ignoreCase = true) -> "Instagram"
            else -> "um aplicativo"
        }
        tts?.speak("Notificação de $appName. $title. $text", TextToSpeech.QUEUE_ADD, null, sbn.key)
    }

    private fun isKnownMediaPackage(packageName: String): Boolean {
        val name = packageName.lowercase(Locale.ROOT)
        return listOf("spotify", "youtube.music", "music.youtube", "deezer", "amazon.mp3",
            "apple.android.music", "samsung.android.app.music", "vlc").any { name.contains(it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn?.let { spokenNotifications.remove(it.key) }
    }

    private fun isBluetoothAudioOutputActive(): Boolean {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        @Suppress("DEPRECATION")
        val a2dpActive = audioManager.isBluetoothA2dpOn
        @Suppress("DEPRECATION")
        val scoActive = audioManager.isBluetoothScoOn
        return a2dpActive || scoActive
    }

    override fun onDestroy() {
        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        spokenNotifications.clear()
        super.onDestroy()
    }

    companion object {
        fun isListenerEnabled(context: Context): Boolean {
            val enabledListeners = android.provider.Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            )
            return enabledListeners?.contains(context.packageName) == true
        }
    }
}