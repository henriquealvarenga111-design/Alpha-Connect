package com.wantu.fnb48companion

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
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
    private lateinit var mediaSessionManager: MediaSessionManager
    private val registeredControllers = mutableMapOf<String, MediaController>()
    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            publishNowPlaying(metadata)
        }
        override fun onPlaybackStateChanged(state: android.media.session.PlaybackState?) {
            val controller = activeController()
            publishNowPlaying(controller?.metadata, isPlaybackActive(state?.state))
        }
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        val current = controllers.orEmpty()
        synchronized(registeredControllers) {
            registeredControllers.values.forEach { controller ->
                runCatching { controller.unregisterCallback(mediaCallback) }
            }
            registeredControllers.clear()
            current.forEach { controller ->
                val key = "${controller.packageName}:${controller.sessionToken.hashCode()}"
                if (!registeredControllers.containsKey(key)) {
                    runCatching { controller.registerCallback(mediaCallback) }
                    registeredControllers[key] = controller
                }
            }
        }
        val active = current.firstOrNull { isPlaybackActive(it.playbackState?.state) }
            ?: current.firstOrNull()
        publishNowPlaying(active?.metadata, isPlaybackActive(active?.playbackState?.state))
    }

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            mediaSessionManager.addOnActiveSessionsChangedListener(
                sessionsListener, ComponentName(this, NotificationReaderService::class.java), null
            )
            val controllers = mediaSessionManager.getActiveSessions(ComponentName(this, NotificationReaderService::class.java))
            sessionsListener.onActiveSessionsChanged(controllers)

        } catch (_: SecurityException) {
            publishNowPlaying(null)
        }
    }

    override fun onListenerDisconnected() {
        try { mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
        publishNowPlaying(null)
        super.onListenerDisconnected()
    }

    private fun activeController(): MediaController? {
        return try {
            mediaSessionManager.getActiveSessions(ComponentName(this, NotificationReaderService::class.java))
                .firstOrNull { isPlaybackActive(it.playbackState?.state) }
                ?: mediaSessionManager.getActiveSessions(ComponentName(this, NotificationReaderService::class.java)).firstOrNull()
        } catch (_: SecurityException) { null }
    }

    private fun isPlaybackActive(state: Int?): Boolean {
        return state == android.media.session.PlaybackState.STATE_PLAYING ||
            state == android.media.session.PlaybackState.STATE_BUFFERING ||
            state == android.media.session.PlaybackState.STATE_CONNECTING
    }

    private fun publishNowPlaying(metadata: MediaMetadata?, playing: Boolean? = null) {
        // Never parcel album artwork through a broadcast: media providers can expose very
        // large or short-lived bitmaps when a track changes, which can crash the receiver.
        val title = runCatching { metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty() }.getOrDefault("")
        val artist = runCatching {
            metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        }.getOrDefault("")
        val isPlaying = playing ?: runCatching {
            isPlaybackActive(activeController()?.playbackState?.state)
        }.getOrDefault(false)
        val intent = Intent(ACTION_NOW_PLAYING).setPackage(packageName)
            .putExtra("title", title).putExtra("artist", artist).putExtra("playing", isPlaying)
        runCatching { sendBroadcast(intent) }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("pt", "BR"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        // MediaStyle notifications carry the session token even when the active-session
        // callback has not fired yet (or the player was started before this listener bound).
        try {
            val token = if (android.os.Build.VERSION.SDK_INT >= 33) {
                sbn.notification.extras.getParcelable(
                    android.app.Notification.EXTRA_MEDIA_SESSION,
                    android.media.session.MediaSession.Token::class.java
                )
            } else {
                @Suppress("DEPRECATION")
                sbn.notification.extras.getParcelable(android.app.Notification.EXTRA_MEDIA_SESSION)
            }
            if (token != null) {
                val controller = MediaController(this, token)
                publishNowPlaying(controller.metadata, isPlaybackActive(controller.playbackState?.state))
            }
        } catch (_: Exception) {}
        val prefs = getSharedPreferences("fnb48", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("notif_reader_on", false) || prefs.getLong("reader_muted_until", 0L) > System.currentTimeMillis() || !ttsReady) return
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = sbn.notification.extras
        if (prefs.getBoolean("ignore_media_notifications", true) &&
            (sbn.notification.category == android.app.Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION) ||
            isKnownMediaPackage(sbn.packageName))) return
        if (!isBluetoothAudioOutputActive()) return

        val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() } ?: return
        val message = (extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(android.app.Notification.EXTRA_TEXT))?.toString()?.takeIf { it.isNotBlank() } ?: return
        val fingerprint = 31 * title.hashCode() + message.hashCode()
        if (spokenNotifications.put(sbn.key, fingerprint) == fingerprint) return

        val appName = when {
            sbn.packageName.contains("whatsapp", true) -> "WhatsApp"
            sbn.packageName.contains("telegram", true) -> "Telegram"
            sbn.packageName.contains("instagram", true) -> "Instagram"
            else -> "um aplicativo"
        }
        val parts = mutableListOf<String>()
        if (prefs.getBoolean("reader_announce_app", true)) parts.add("Notificação de $appName.")
        parts.add(title)
        if (prefs.getBoolean("reader_announce_message", true)) parts.add(message)
        val rate = prefs.getInt("reader_speed", 10).coerceIn(5, 20) / 10f
        tts?.setSpeechRate(rate)
        tts?.speak(parts.joinToString(". "), TextToSpeech.QUEUE_ADD, null, sbn.key)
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
        try {
            mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
            synchronized(registeredControllers) {
                registeredControllers.values.forEach { runCatching { it.unregisterCallback(mediaCallback) } }
                registeredControllers.clear()
            }
        } catch (_: Exception) {}
        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        spokenNotifications.clear()
        super.onDestroy()
    }

    companion object {
        const val ACTION_NOW_PLAYING = "com.wantu.fnb48companion.NOW_PLAYING"
        const val ACTION_REQUEST_NOW_PLAYING = "com.wantu.fnb48companion.REQUEST_NOW_PLAYING"
        fun isListenerEnabled(context: Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            return enabled?.contains(context.packageName) == true
        }
    }
}