package com.wantu.fnb48companion

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.DownloadManager
import android.net.Uri
import android.os.Environment
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import android.graphics.drawable.GradientDrawable
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var btStatus: TextView
        private lateinit var lastSeenText: TextView
    private lateinit var connectionDetails: TextView
    private lateinit var usageStats: TextView
    private lateinit var historyText: TextView
    private lateinit var diagnosticText: TextView
    private lateinit var toggleNotifReader: CompoundButton
    private lateinit var checkReadApp: CompoundButton
    private lateinit var checkReadMessage: CompoundButton
    private lateinit var speechRate: SeekBar
    private lateinit var speechRateLabel: TextView
        private lateinit var btnPrevious: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnDiagnostics: Button
    private lateinit var nowPlayingArt: ImageView
    private lateinit var nowPlayingTitle: TextView
    private lateinit var nowPlayingArtist: TextView
    private lateinit var mediaProgress: SeekBar
    private lateinit var mediaElapsed: TextView
    private lateinit var mediaDuration: TextView
    private var isTrackingMediaProgress = false
    private val mediaProgressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val mediaProgressTicker = object : Runnable {
        override fun run() {
            updateMediaProgress()
            if (!isFinishing) mediaProgressHandler.postDelayed(this, 500L)
        }
    }
    private var notificationAccessAction: View? = null
    private var nowPlayingReceiverRegistered = false
    private val nowPlayingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != NotificationReaderService.ACTION_NOW_PLAYING) return
            val title = intent.getStringExtra("title").orEmpty()
            val artist = intent.getStringExtra("artist").orEmpty()
            nowPlayingTitle.text = title.ifBlank { "Nenhuma mídia em reprodução" }
            nowPlayingArtist.text = artist.ifBlank { "O título e a capa aparecerão aqui" }
            updatePlayPauseIcon(intent.getBooleanExtra("playing", false))
            // Artwork is read from the current session locally, never transferred in a broadcast.
            refreshNowPlaying()
        }
    }

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var receiverRegistered = false
    private val prefs by lazy { getSharedPreferences("fnb48", Context.MODE_PRIVATE) }
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var updateStatusView: TextView? = null
    private var updateDownloadButton: com.google.android.material.button.MaterialButton? = null
    private var latestUpdateUrl: String? = null
    private var updateDownloadId: Long = -1L
    private var updateDownloadFinished = false
    private var activeTabIndex = 0
    private var activityScrollView: android.widget.ScrollView? = null
    private var settingsScrollView: android.widget.ScrollView? = null

    private lateinit var lyricsButton: com.google.android.material.button.MaterialButton
    private lateinit var lyricsScroll: android.widget.ScrollView
    private lateinit var lyricsContainer: LinearLayout
    private val lyricsHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var lyricsVisible = false
    private var lyricsTrackKey = ""
    private var lyricsRequestToken = 0
    private var lyricLines: List<Pair<Long, String>> = emptyList()
    private val lyricViews = mutableListOf<TextView>()
    private var activeLyricIndex = -1
    private var lyricsAutoFollowPausedUntil = 0L
    private val lyricsManualScrollResumeDelayMs = 2200L
    private var initialPermissionFlow = false
    private val lyricsTicker = object : Runnable {
        override fun run() {
            updateSynchronizedLyrics()
            if (lyricsVisible && !isFinishing) lyricsHandler.postDelayed(this, 32L)
        }
    }

    private fun scheduleUpdateChecks() {
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "alpha_connect_update_check",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private val updateDownloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != updateDownloadId) return
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
                if (cursor.moveToFirst() && cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL) {
                    updateDownloadFinished = true
                    updateStatusView?.text = "Atualização baixada. Preparando a instalação…"
                    installDownloadedUpdate()
                } else {
                    updateStatusView?.text = "Não foi possível baixar a atualização. Tente novamente."
                    showAppMessage("Falha ao baixar a atualização.", error = true)
                }
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        checkConnectedDevices()
        if (initialPermissionFlow) {
            initialPermissionFlow = false
            promptNotificationListenerAccess()
        }
    }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    btStatus.text = device?.name?.let { "$it conectado" } ?: "FN-B48 conectado"
                    registerConnection(true, device?.name ?: "Dispositivo Bluetooth")
                    if (prefs.getBoolean("connection_voice_alerts", true)) speak("Fone conectado")
                    refreshDashboard()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    btStatus.text = "Fone desconectado"
                    registerConnection(false, "FN-B48")
                    prefs.edit().putLong("last_disconnect", System.currentTimeMillis()).apply()
                    refreshDashboard()
                }
            }
        }
    }

    // Applies the supplied SF Pro Display Black font to every app-owned text view,
    // including views created later (tabs, dialogs hosted in this window, and lyrics).
    private class ThemeFrame(var bitmap: android.graphics.Bitmap? = null)
    private val previousFrame = ThemeFrame()
    override fun onRetainCustomNonConfigurationInstance(): Any? = previousFrame

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(if (getSharedPreferences("fnb48", Context.MODE_PRIVATE).getBoolean("dark_mode", false)) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btStatus = findViewById(R.id.btStatus)
        lastSeenText = findViewById(R.id.lastSeenText)
        connectionDetails = findViewById(R.id.connectionDetails)
        usageStats = findViewById(R.id.usageStats)
        historyText = findViewById(R.id.historyText)
        diagnosticText = findViewById(R.id.diagnosticText)
        toggleNotifReader = findViewById(R.id.toggleNotifReader)
        checkReadApp = findViewById(R.id.checkReadApp)
        checkReadMessage = findViewById(R.id.checkReadMessage)
        speechRate = findViewById(R.id.speechRate)
        speechRateLabel = findViewById(R.id.speechRateLabel)
        btnPrevious = findViewById(R.id.btnPrevious)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNext = findViewById(R.id.btnNext)
        btnDiagnostics = findViewById(R.id.btnDiagnostics)
        nowPlayingArt = findViewById(R.id.nowPlayingArt)
        nowPlayingTitle = findViewById(R.id.nowPlayingTitle)
        nowPlayingArtist = findViewById(R.id.nowPlayingArtist)
        mediaProgress = findViewById(R.id.mediaProgress)
        mediaElapsed = findViewById(R.id.mediaElapsed)
        mediaDuration = findViewById(R.id.mediaDuration)
        mediaProgress.max = 1000
        mediaProgress.progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary)); alpha = 65 },
            android.graphics.drawable.ClipDrawable(GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(ContextCompat.getColor(this@MainActivity, R.color.accent)) }, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL)
        )).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
            for (i in 0..1) { setLayerHeight(i, dp(8)); setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL) }
        }
        mediaProgress.thumb = GradientDrawable().apply { shape = GradientDrawable.OVAL; setSize(dp(16), dp(16)); setColor(ContextCompat.getColor(this@MainActivity, R.color.accent)) }
        mediaProgress.progressBackgroundTintList = null
        mediaProgress.thumbOffset = dp(8)
        mediaProgress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(bar: SeekBar?) { isTrackingMediaProgress = true; bar?.animate()?.scaleY(1.18f)?.setDuration(140L)?.start() }
            override fun onStopTrackingTouch(bar: SeekBar?) {
                isTrackingMediaProgress = false
                bar?.animate()?.scaleY(1f)?.setDuration(260L)?.setInterpolator(android.view.animation.OvershootInterpolator(1.2f))?.start()
                val controller = activeMediaController()
                val duration = controller?.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                if (duration > 0L && bar != null) {
                    controller?.transportControls?.seekTo((duration * bar.progress / 1000L).coerceIn(0L, duration))
                    updateMediaProgress()
                }
            }
        })
        lyricsButton = findViewById(R.id.lyricsButton)
        lyricsScroll = findViewById(R.id.lyricsScroll)
        lyricsContainer = findViewById(R.id.lyricsContainer)
        // Keep manual touch scrolling available without the playback ticker fighting it.
        lyricsScroll.isVerticalScrollBarEnabled = false
        lyricsScroll.isHorizontalScrollBarEnabled = false
        lyricsScroll.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    // Prevent every ancestor ScrollView from intercepting the lyrics drag.
                    var ancestor: android.view.ViewParent? = view.parent
                    while (ancestor != null) {
                        ancestor.requestDisallowInterceptTouchEvent(true)
                        ancestor = ancestor.parent
                    }
                    lyricsAutoFollowPausedUntil = android.os.SystemClock.uptimeMillis() + lyricsManualScrollResumeDelayMs
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    var ancestor: android.view.ViewParent? = view.parent
                    while (ancestor != null) {
                        ancestor.requestDisallowInterceptTouchEvent(false)
                        ancestor = ancestor.parent
                    }
                    lyricsAutoFollowPausedUntil = android.os.SystemClock.uptimeMillis() + lyricsManualScrollResumeDelayMs
                    // Resume following the latest active line even if the lyric index
                    // did not change while the user was manually browsing.
                    lyricsHandler.postDelayed({
                        if (lyricsVisible && !isFinishing &&
                            android.os.SystemClock.uptimeMillis() >= lyricsAutoFollowPausedUntil) {
                            followActiveLyric()
                        }
                    }, lyricsManualScrollResumeDelayMs + 80L)
                }
            }
            false
        }
        lyricsButton.setOnClickListener {
            lyricsVisible = !lyricsVisible
            lyricsScroll.visibility = if (lyricsVisible) View.VISIBLE else View.GONE
            lyricsButton.text = if (lyricsVisible) "Ocultar letras" else "Ver letras"
            if (lyricsVisible) {
                val metadata = activeMediaController()?.metadata
                val title = metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE).orEmpty()
                val artist = (metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
                    ?: metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
                loadLyrics(title, artist, metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L)
                lyricsHandler.removeCallbacks(lyricsTicker)
                lyricsHandler.post(lyricsTicker)
            } else lyricsHandler.removeCallbacks(lyricsTicker)
        }
        findViewById<View>(R.id.nowPlayingCard).setOnClickListener {
            if (!NotificationReaderService.isListenerEnabled(this)) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                showAppMessage("Ative o acesso do Alpha Connect às notificações para identificar a mídia.", error = true)
            } else {
                refreshNowPlaying()
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(this, nowPlayingReceiver, android.content.IntentFilter(NotificationReaderService.ACTION_NOW_PLAYING), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        nowPlayingReceiverRegistered = true
        ContextCompat.registerReceiver(this, updateDownloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)

        // Monta a navegação somente depois de inicializar todas as views usadas por ela.
        installTabNavigation(savedInstanceState)
        scheduleUpdateChecks()
        checkForAppUpdates(null, updateStatusView)

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("pt", "BR"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        btnPrevious.setOnClickListener { animatePlayerTap(btnPrevious); sendMediaCommand("previous") }
        btnPlayPause.setOnClickListener {
            animatePlayerTap(btnPlayPause)
            val controller = activeMediaController()
            val playing = isPlaybackActive(controller?.playbackState?.state)
            sendMediaCommand(if (playing) "pause" else "play")
        }
        btnNext.setOnClickListener { animatePlayerTap(btnNext); sendMediaCommand("next") }
        btnDiagnostics.setOnClickListener { runDiagnostics() }

        toggleNotifReader.isChecked = prefs.getBoolean("notif_reader_on", false) &&
            NotificationReaderService.isListenerEnabled(this)
        toggleNotifReader.setOnCheckedChangeListener { button, checked ->
            if (checked && !NotificationReaderService.isListenerEnabled(this)) {
                button.isChecked = false
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                showAppMessage("Autorize o Alpha Connect em Acesso às notificações.", error = true)
            } else {
                prefs.edit().putBoolean("notif_reader_on", checked).apply()
                playReaderToggleSound(checked)
                speak(if (checked) "Leitor de notificações ativado" else "Leitor de notificações desativado")
            }
        }

        checkReadApp.isChecked = prefs.getBoolean("reader_announce_app", true)
        checkReadMessage.isChecked = prefs.getBoolean("reader_announce_message", true)
        checkReadApp.setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("reader_announce_app", checked).apply() }
        checkReadMessage.setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("reader_announce_message", checked).apply() }
        speechRate.max = 100
        speechRate.progress = (prefs.getInt("reader_speed", 10).coerceIn(5, 15) - 5) * 10
        updateSpeechRateLabel()
        speechRate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val rate = 5 + (progress / 10)
                prefs.edit().putInt("reader_speed", rate).apply()
                updateSpeechRateLabel()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        updateLastSeen()
        refreshDashboard()
        registerBluetoothReceiver()
        showFirstRunPermissionsIfNeeded()
    }

    private fun showFirstRunPermissionsIfNeeded() {
        if (prefs.getBoolean("first_run_permissions_explained", false)) {
            checkConnectedDevices()
            return
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Permissões do Alpha Connect")
            .setMessage(
                "Para funcionar corretamente, o Alpha Connect precisa de algumas permissões:\n\n" +
                    "• Bluetooth: detectar quando o fone está conectado.\n" +
                    "• Notificações: mostrar avisos, inclusive sobre atualizações.\n" +
                    "• Acesso às notificações: opcional, necessário para ler mensagens e identificar a música em reprodução.\n\n" +
                    "Você poderá conceder ou recusar cada acesso. O acesso às notificações será solicitado separadamente nas configurações do Android."
            )
            .setPositiveButton("Continuar") { _, _ ->
                prefs.edit().putBoolean("first_run_permissions_explained", true).apply()
                requestInitialRuntimePermissions()
            }
            .setNegativeButton("Agora não") { _, _ ->
                prefs.edit().putBoolean("first_run_permissions_explained", true).apply()
                checkConnectedDevices()
            }
            .setOnCancelListener {
                prefs.edit().putBoolean("first_run_permissions_explained", true).apply()
                checkConnectedDevices()
            }
            .show()
    }

    private fun requestInitialRuntimePermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        initialPermissionFlow = true
        if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray())
        else {
            initialPermissionFlow = false
            checkConnectedDevices()
            promptNotificationListenerAccess()
        }
    }

    private fun promptNotificationListenerAccess() {
        if (NotificationReaderService.isListenerEnabled(this) || isFinishing) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Ativar leitor de notificações")
            .setMessage(
                "Para ler notificações em voz alta e mostrar a música atual, permita o acesso do Alpha Connect às notificações. " +
                    "O Android abrirá uma tela do sistema para você ativar essa opção. Esse acesso é opcional."
            )
            .setPositiveButton("Abrir configurações") { _, _ ->
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            .setNegativeButton("Depois", null)
            .show()
    }

    private fun animateButtonTap(view: View) {
        view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
        view.animate().cancel()
        view.scaleX = 1f
        view.scaleY = 1f
        view.animate()
            .scaleX(0.92f).scaleY(0.92f)
            .setDuration(85L)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0.2f, 1f))
            .withEndAction {
                view.animate().scaleX(1f).scaleY(1f).setDuration(220L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.25f)).start()
            }.start()
    }

    private fun installTabNavigation(savedInstanceState: Bundle?) {
        val content = findViewById<FrameLayout>(android.R.id.content)
        val home = content.getChildAt(0) as View
        content.removeAllViews()
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bg = ContextCompat.getColor(this, R.color.surface)
        val surface = ContextCompat.getColor(this, R.color.card)
        val stroke = ContextCompat.getColor(this, R.color.card_stroke)
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val neutral = ContextCompat.getColor(this, R.color.button_secondary)
        val selectedSurface = ContextCompat.getColor(this, R.color.selected_surface)
        var accent = prefs.getInt("accent_custom", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
            ?: accentColor(prefs.getString("accent_color", "blue") ?: "blue")
        val buttonColor = prefs.getInt("button_custom", accent)

        fun readableOn(color: Int): Int =
            if (android.graphics.Color.luminance(color) < 0.179f) android.graphics.Color.WHITE
            else android.graphics.Color.BLACK
        fun readableAccent(color: Int, background: Int): Int =
            if (androidx.core.graphics.ColorUtils.calculateContrast(color, background) >= 4.5) color else readableOn(background)

        fun hideCard(view: View) {
            var p = view.parent as? View
            while (p != null && p !== home) {
                if (p is com.google.android.material.card.MaterialCardView) { p.visibility = View.GONE; return }
                p = p.parent as? View
            }
        }
        hideCard(toggleNotifReader)
        hideCard(usageStats)
        hideCard(btnDiagnostics)

        val album = nowPlayingArt.parent as LinearLayout
        album.orientation = LinearLayout.VERTICAL
        album.gravity = Gravity.CENTER_HORIZONTAL
        (album.parent as LinearLayout).getChildAt(0).visibility = View.GONE
        val side = dp((resources.configuration.screenWidthDp * .44f).toInt().coerceIn(120,190))
        nowPlayingArt.layoutParams = LinearLayout.LayoutParams(side,side)
        album.getChildAt(1).apply {
            layoutParams = LinearLayout.LayoutParams(-1,-2)
            setPaddingRelative(0,dp(16),0,0)
        }
        nowPlayingTitle.gravity = Gravity.CENTER
        nowPlayingArtist.gravity = Gravity.CENTER
        val shell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        var currentTab = if (savedInstanceState != null) savedInstanceState.getInt("ui_selected_tab", 0).coerceIn(0, 2) else 0
        activeTabIndex = currentTab
        lateinit var navigateToTab: (Int) -> Unit
        var swipeStartX = 0f
        var swipeStartY = 0f
        var swipeTarget = -1
        val pages = object : FrameLayout(this) {
            private fun applySwipeBlur(view: View?, distance: Float) {
                if (Build.VERSION.SDK_INT >= 31 && view != null) {
                    val radius = (kotlin.math.abs(distance) / width.coerceAtLeast(1) * 2.2f).coerceIn(0f, 1.8f)
                    view.setRenderEffect(if (radius > 0.15f)
                        android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
                    else null)
                }
            }

            private fun clearSwipeBlur(view: View?) {
                if (Build.VERSION.SDK_INT >= 31) view?.setRenderEffect(null)
            }

            private fun preview(dx: Float) {
                val direction = if (dx < 0) 1 else -1
                val target = (currentTab + direction).coerceIn(0, 2)
                val current = getChildAt(currentTab)
                val width = this.width.toFloat().coerceAtLeast(1f)
                if (target == currentTab) {
                    if (swipeTarget >= 0) {
                        val oldTarget = getChildAt(swipeTarget)
                        oldTarget?.animate()?.cancel()
                        oldTarget?.visibility = View.GONE
                        oldTarget?.translationX = 0f
                        clearSwipeBlur(oldTarget)
                        swipeTarget = -1
                    }
                    // Elastic edge resistance: the page follows the finger, then springs back.
                    val resisted = kotlin.math.sign(dx) * (kotlin.math.abs(dx) * 0.22f).coerceAtMost(dp(54).toFloat())
                    current?.translationX = resisted
                    applySwipeBlur(current, resisted)
                    return
                }
                if (swipeTarget != target) {
                    if (swipeTarget >= 0) {
                        val oldTarget = getChildAt(swipeTarget)
                        oldTarget?.visibility = View.GONE
                        oldTarget?.translationX = 0f
                        clearSwipeBlur(oldTarget)
                    }
                    swipeTarget = target
                    getChildAt(target)?.apply {
                        animate().cancel()
                        visibility = View.VISIBLE
                        alpha = 1f
                    }
                }
                current?.translationX = dx
                val incoming = getChildAt(target)
                incoming?.translationX = (if (direction > 0) width else -width) + dx
                applySwipeBlur(current, dx)
                applySwipeBlur(incoming, dx)
            }

            private fun settleSwipe(commit: Boolean) {
                val width = this.width.toFloat().coerceAtLeast(1f)
                val target = swipeTarget
                val outgoing = getChildAt(currentTab)
                if (target < 0) {
                    outgoing?.animate()?.cancel()
                    outgoing?.animate()?.translationX(0f)?.setDuration(260L)
                        ?.setInterpolator(android.view.animation.OvershootInterpolator(0.72f))
                        ?.withEndAction { clearSwipeBlur(outgoing) }?.start()
                    return
                }
                val incoming = getChildAt(target)
                if (commit) {
                    // Reuse the same navigation animator as tab taps to avoid competing animations.
                    clearSwipeBlur(outgoing)
                    clearSwipeBlur(incoming)
                    navigateToTab(target)
                } else {
                    outgoing?.let { page ->
                        page.animate().translationX(0f).setDuration(220L)
                            .setInterpolator(android.view.animation.OvershootInterpolator(0.65f))
                            .withEndAction { clearSwipeBlur(page) }.start()
                    }
                    incoming?.let { page ->
                        page.animate().translationX(if (target > currentTab) width else -width).setDuration(210L)
                            .setInterpolator(android.view.animation.DecelerateInterpolator())
                            .withEndAction { page.visibility = View.GONE; page.translationX = 0f; clearSwipeBlur(page) }.start()
                    }
                }
                swipeTarget = -1
            }

            override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        swipeStartX = event.x
                        swipeStartY = event.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - swipeStartX
                        val dy = event.y - swipeStartY
                        if (kotlin.math.abs(dx) > dp(10) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.15f) return true
                    }
                }
                return super.onInterceptTouchEvent(event)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        preview(event.x - swipeStartX)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = event.x - swipeStartX
                        val commit = kotlin.math.abs(dx) > width * 0.22f && swipeTarget >= 0
                        settleSwipe(commit)
                        performClick()
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        settleSwipe(false)
                        return true
                    }
                }
                return true
            }

            override fun performClick(): Boolean {
                super.performClick()
                return true
            }
        }
        shell.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        pages.addView(home, FrameLayout.LayoutParams(-1, -1))
        fun page(): Pair<android.widget.ScrollView, LinearLayout> {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(24),dp(20),dp(24)); setBackgroundColor(bg) }
            val scroll = android.widget.ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled=false; overScrollMode=View.OVER_SCROLL_NEVER; visibility = View.GONE; setBackgroundColor(bg); addView(col, FrameLayout.LayoutParams(-1,-2)) }
            pages.addView(scroll, FrameLayout.LayoutParams(-1,-1))
            return scroll to col
        }
        val (activityScroll, activityPage) = page()
        val (settingsScroll, settingsPage) = page()
        activityScrollView = activityScroll
        settingsScrollView = settingsScroll
        fun heading(parent: LinearLayout, title: String, sub: String) {
            parent.addView(TextView(this).apply { text=title; textSize=34f; letterSpacing=-0.035f; setTextColor(primary); typeface=android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) })
            parent.addView(TextView(this).apply { text=sub; textSize=14f; setTextColor(secondary); setPadding(0,dp(6),0,dp(20)) })
        }
        fun section(parent: LinearLayout, title: String) {
            parent.addView(TextView(this).apply { text=title.uppercase(Locale.ROOT); textSize=12f; letterSpacing=0.08f; setTextColor(secondary); setTypeface(null, android.graphics.Typeface.BOLD); setPadding(dp(2),dp(20),0,dp(10)) })
        }
        fun infoCard(parent: LinearLayout, title: String, value: String): TextView {
            val card = com.google.android.material.card.MaterialCardView(this).apply {
                radius=dp(24).toFloat(); cardElevation=0f; setCardBackgroundColor(surface); strokeWidth=dp(1); strokeColor=stroke
                minimumHeight=dp(104)
            }
            val box = LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(20),dp(18),dp(20),dp(18))
            }
            box.addView(TextView(this).apply {
                text=title.uppercase(Locale.ROOT); textSize=11f; letterSpacing=0.08f
                setTextColor(secondary); setTypeface(null, android.graphics.Typeface.BOLD)
            })
            val valueView = TextView(this).apply {
                text=value; textSize=if(title=="Tempo conectado") 19f else 15f; setTextColor(primary); setPadding(0,dp(10),0,0); setLineSpacing(dp(4).toFloat(),1f)
                typeface=android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            }
            box.addView(valueView); card.addView(box)
            parent.addView(card, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) })
            return valueView
        }
        fun showPickerSheet(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
            val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
            val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(18),dp(20),dp(24)); background=GradientDrawable().apply { setColor(surface); cornerRadii=floatArrayOf(28f,28f,28f,28f,0f,0f,0f,0f) } }
            root.addView(View(this).apply { background=GradientDrawable().apply { setColor(stroke); cornerRadius=dp(20).toFloat() } },LinearLayout.LayoutParams(dp(38),dp(4)).apply { gravity=Gravity.CENTER; bottomMargin=dp(18) })
            root.addView(TextView(this).apply { text=title; textSize=20f; setTextColor(primary); setTypeface(null,android.graphics.Typeface.BOLD); setPadding(dp(2),0,dp(2),dp(14)) })
            options.forEachIndexed { index, option ->
                val chosen=index==selected
                val item=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(dp(14),0,dp(14),0); background=GradientDrawable().apply { setColor(if(chosen) (accent and 0x22ffffff) else surface); cornerRadius=dp(16).toFloat() }; isClickable=true; isFocusable=true }
                item.addView(TextView(this).apply { text=option; textSize=16f; setTextColor(primary) },LinearLayout.LayoutParams(0,dp(54),1f))
                item.addView(TextView(this).apply { text=if(chosen) "✓" else "○"; textSize=19f; gravity=Gravity.CENTER; setTextColor(if(chosen) readableAccent(accent,surface) else secondary) },LinearLayout.LayoutParams(dp(30),dp(54)))
                item.setOnClickListener { onSelect(index); sheet.dismiss() }
                root.addView(item,LinearLayout.LayoutParams(-1,dp(54)).apply { bottomMargin=dp(6) })
            }
            sheet.setContentView(root); sheet.show()
        }
        heading(activityPage, "Sua atividade", "Resumo da conexão e do funcionamento do FN-B48.")
        activityPage.minimumHeight = (resources.displayMetrics.heightPixels - dp(190)).coerceAtLeast(dp(420))
        val usage = infoCard(activityPage, "Tempo conectado", usageStats.text.toString())
        val history = infoCard(activityPage, "Histórico de conexão", historyText.text.toString())
        val diagnostics = infoCard(activityPage, "Diagnóstico", diagnosticText.text.toString())
        activityPage.addView(com.google.android.material.button.MaterialButton(this).apply {
            text="Atualizar atividade"; isAllCaps=false
            setOnClickListener { refreshDashboard(); runDiagnostics(); usage.text=usageStats.text; history.text=historyText.text; diagnostics.text=diagnosticText.text }
        }, LinearLayout.LayoutParams(-1,-2))

        heading(settingsPage, "Ajustes", "")
        settingsPage.getChildAt(1).visibility = View.GONE
        val updateCard = com.google.android.material.card.MaterialCardView(this).apply {
            radius = dp(20).toFloat(); cardElevation = 0f; setCardBackgroundColor(surface); strokeWidth = dp(1); strokeColor = stroke
        }
        val updateBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)) }
        updateBox.addView(TextView(this).apply {
            text = "Mantenha o Alpha Connect atualizado"
            textSize = 15f; setTextColor(primary); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        updateStatusView = TextView(this).apply {
            text = "Verifique se existe uma versão mais recente disponível."
            textSize = 12f; setTextColor(secondary); setPadding(0, dp(6), 0, dp(12))
        }
        updateBox.addView(updateStatusView)
        val updateCheckButton = com.google.android.material.button.MaterialButton(this).apply {
            text = "Procurar atualizações"; isAllCaps = false
            setOnClickListener { checkForAppUpdates(this, updateStatusView!!) }
        }
        updateBox.addView(updateCheckButton, LinearLayout.LayoutParams(-1, -2))
        updateDownloadButton = com.google.android.material.button.MaterialButton(this).apply {
            text = "Baixar e instalar"; isAllCaps = false; visibility = View.GONE
            setOnClickListener {
                if (updateDownloadFinished) installDownloadedUpdate()
                else latestUpdateUrl?.let { downloadAppUpdate(it) }
            }
        }
        updateBox.addView(updateDownloadButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        updateCard.addView(updateBox)
        section(settingsPage, "Aparência")
        fun group(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius=dp(19).toFloat(); setColor(surface) }
            clipToOutline = true
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerDrawable = GradientDrawable().apply { setColor(stroke); setSize(1,1) }
            dividerPadding = dp(16)
            settingsPage.addView(this,LinearLayout.LayoutParams(-1,-2))
        }
        var rows = group()
        fun row(sw: CompoundButton, title:String) {
            (sw.parent as? ViewGroup)?.removeView(sw)
            sw.text = title
            sw.textSize = 16f
            sw.minimumHeight = dp(56)
            sw.setTextColor(primary)
            sw.setPaddingRelative(dp(16),dp(6),dp(16),dp(6))
            sw.isSaveEnabled = false
            sw.setOnTouchListener { v,e ->
                if(e.actionMasked == MotionEvent.ACTION_DOWN && e.x >= v.width-dp(80))
                    v.parent.requestDisallowInterceptTouchEvent(true)
                false
            }
            rows.addView(sw,LinearLayout.LayoutParams(-1,-2))
        }
        val themeToggle = com.google.android.material.materialswitch.MaterialSwitch(this)
        themeToggle.isChecked = dark
        themeToggle.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_moon,0,0,0)
        themeToggle.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(primary)
        themeToggle.compoundDrawablePadding = dp(12)
        row(themeToggle,"Modo escuro")
        val changeTheme = Runnable {
            if (!isFinishing && !isDestroyed && themeToggle.isChecked != dark) {
                prefs.edit().putBoolean("dark_mode",themeToggle.isChecked).apply()
                if(shell.width>1 && shell.height>1) {
                    previousFrame.bitmap = android.graphics.Bitmap.createBitmap(shell.width/2,shell.height/2,android.graphics.Bitmap.Config.ARGB_8888).also {
                        val canvas = android.graphics.Canvas(it)
                        canvas.scale(.5f,.5f)
                        shell.draw(canvas)
                    }
                }
                AppCompatDelegate.setDefaultNightMode(if(themeToggle.isChecked) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
            }
        }
        themeToggle.setOnCheckedChangeListener { button,_ ->
            button.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
            button.removeCallbacks(changeTheme)
            button.postDelayed(changeTheme,260L)
        }
        section(settingsPage,"Leitor de notificações")
        rows = group()
        row(toggleNotifReader,"Leitura via Bluetooth")
        row(checkReadApp,"Anunciar aplicativo")
        row(checkReadMessage,"Ler mensagem")
        fun preference(title:String,key:String) {
            val sw = com.google.android.material.materialswitch.MaterialSwitch(this)
            sw.isChecked = prefs.getBoolean(key,true)
            sw.setOnCheckedChangeListener { _,value -> prefs.edit().putBoolean(key,value).apply() }
            row(sw,title)
        }
        preference("Ignorar mídia","ignore_media_notifications")
        preference("Avisar ao conectar","connection_voice_alerts")
        section(settingsPage,"Pausa")
        rows = group()

        val muteLabels = listOf("15 minutos","30 minutos","1 hora","2 horas","4 horas","Até reativar")
        val muteMinutes = listOf(15L,30L,60L,120L,240L,0L)
        val muteIndex = prefs.getInt("mute_duration_index",1).coerceIn(0,5)
        val muteSwitch = com.google.android.material.materialswitch.MaterialSwitch(this).apply {
            text="Silenciar leitor"; textSize=15f; setTextColor(primary)
            isChecked=prefs.getLong("reader_muted_until",0L)>System.currentTimeMillis()
        }
        val durationButton = com.google.android.material.button.MaterialButton(this).apply {
            isAllCaps=false; text="Duração: "+muteLabels[muteIndex]; setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0); compoundDrawablePadding=dp(10)
            setOnClickListener {
                showPickerSheet("Silenciar por",muteLabels,prefs.getInt("mute_duration_index",1).coerceIn(0,5)) { which ->
                    prefs.edit().putInt("mute_duration_index",which).apply()
                    text="Duração: "+muteLabels[which]
                    if(muteSwitch.isChecked) {
                        val mins=muteMinutes[which]
                        prefs.edit().putLong("reader_muted_until",if(mins==0L) Long.MAX_VALUE else System.currentTimeMillis()+mins*60000L).apply()
                    }
                }
            }
        }
        muteSwitch.setOnCheckedChangeListener { _,checked ->
            val idx=prefs.getInt("mute_duration_index",1).coerceIn(0,5)
            val mins=muteMinutes[idx]
            prefs.edit().putLong("reader_muted_until",if(!checked) 0L else if(mins==0L) Long.MAX_VALUE else System.currentTimeMillis()+mins*60000L).apply()
        }
        row(muteSwitch,"Silenciar leitor")
        rows.addView(durationButton,LinearLayout.LayoutParams(-1,-2))
        section(settingsPage,"Voz")

        val speedCard=com.google.android.material.card.MaterialCardView(this).apply { radius=dp(20).toFloat(); cardElevation=0f; setCardBackgroundColor(surface); strokeWidth=dp(1); strokeColor=stroke }
        val speedBox=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(14),dp(16),dp(12)) }
        val speedValue=TextView(this).apply { text="Velocidade da fala · "+String.format(Locale.getDefault(),"%.1fx",prefs.getInt("reader_speed",10)/10f); textSize=15f; setTextColor(primary); setTypeface(null,android.graphics.Typeface.BOLD) }
        speedBox.addView(speedValue)
        speedBox.addView(TextView(this).apply { text="Ajuste a velocidade em que as mensagens são lidas."; textSize=12f; setTextColor(secondary); setPadding(0,dp(4),0,dp(4)) })
        val speedSeek=SeekBar(this).apply {
            max=100
            progress=(prefs.getInt("reader_speed",10).coerceIn(5,15)-5)*10
            splitTrack=false
            setPadding(dp(10),dp(10),dp(10),dp(10))
            minimumHeight=dp(40)
            progressDrawable=android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=dp(8).toFloat(); setColor(stroke) },
                android.graphics.drawable.ClipDrawable(GradientDrawable().apply { shape=GradientDrawable.RECTANGLE; cornerRadius=dp(8).toFloat(); setColor(accent) },Gravity.START,android.graphics.drawable.ClipDrawable.HORIZONTAL)
            )).apply {
                setId(0,android.R.id.background); setId(1,android.R.id.progress)
                setLayerHeight(0,dp(8)); setLayerHeight(1,dp(8))
                setLayerGravity(0,Gravity.CENTER_VERTICAL); setLayerGravity(1,Gravity.CENTER_VERTICAL)
            }
            thumb=ContextCompat.getDrawable(this@MainActivity,R.drawable.speech_slider_thumb)
            thumbTintList=android.content.res.ColorStateList.valueOf(accent)
            setOnTouchListener { v,e ->
                if(e.actionMasked == MotionEvent.ACTION_DOWN) v.parent.requestDisallowInterceptTouchEvent(true)
                false
            }
            setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    val rate=5+(p/10)
                    prefs.edit().putInt("reader_speed",rate).apply()
                    speedValue.text="Velocidade da fala · "+String.format(Locale.getDefault(),"%.1fx",rate/10f)
                    if (::speechRate.isInitialized) speechRate.progress=p
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        speedBox.addView(speedSeek)
        speedBox.addView(LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply { text="0,5x"; textSize=11f; setTextColor(secondary); gravity=Gravity.START },LinearLayout.LayoutParams(0,dp(22),1f))
            addView(TextView(this@MainActivity).apply { text="1,0x"; textSize=12f; setTextColor(secondary); setTypeface(null,android.graphics.Typeface.BOLD); gravity=Gravity.CENTER },LinearLayout.LayoutParams(0,dp(22),1f))
            addView(TextView(this@MainActivity).apply { text="1,5x"; textSize=11f; setTextColor(secondary); gravity=Gravity.END },LinearLayout.LayoutParams(0,dp(22),1f))
        })
        speedCard.addView(speedBox)
        settingsPage.addView(speedCard,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
        section(settingsPage, "Personalização")
        rows = group()
        val tabs = mutableListOf<LinearLayout>()
        val palette = listOf(
            "Azul" to "blue", "Verde" to "green", "Roxo" to "purple", "Laranja" to "orange",
            "Rosa" to "pink", "Turquesa" to "teal", "Vermelho" to "red", "Amarelo" to "yellow",
            "Índigo" to "indigo", "Ciano" to "cyan", "Coral" to "coral", "Grafite" to "graphite"
        )
        fun styleTab(tab: LinearLayout, selected: Boolean) {
            val icon = tab.getChildAt(0) as ImageView
            val label = tab.getChildAt(1) as TextView
            val ink = if (selected) readableAccent(accent, selectedSurface) else secondary
            tab.background = if (selected) GradientDrawable().apply {
                cornerRadius=dp(18).toFloat(); setColor(selectedSurface)
            } else null
            icon.imageTintList=android.content.res.ColorStateList.valueOf(ink)
            label.setTextColor(if(selected) primary else secondary)
            tab.isSelected=selected
        }
        fun applyButtonColor(color: Int, persist: Boolean = true) {
            if (persist) prefs.edit().putInt("button_custom", color).apply()
            val custom = prefs.contains("button_custom")
            val active = if (custom) color else accent
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            val track = android.content.res.ColorStateList(states,intArrayOf(android.graphics.Color.rgb(44,190,94),if(dark) 0xff535358.toInt() else 0xffc7c7cc.toInt()))
            val thumb = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            fun tintTree(view: View) {
                when (view) {
                    is com.google.android.material.button.MaterialButton -> {
                        if ((view.parent as? LinearLayout)?.parent === settingsPage) {
                            view.backgroundTintList = android.content.res.ColorStateList.valueOf(0)
                            view.setTextColor(readableAccent(active,surface))
                            view.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                            view.setPaddingRelative(dp(16),dp(8),dp(16),dp(8))
                            view.minHeight = dp(52)
                            view.textSize = 16f
                            view.isAllCaps = false
                            return
                        }
                        val fill = if (custom) color else neutral
                        val foreground = if(custom) readableOn(fill) else primary
                        view.backgroundTintList = android.content.res.ColorStateList.valueOf(fill)
                        view.setTextColor(foreground)
                        view.iconTint = android.content.res.ColorStateList.valueOf(foreground)
                        view.cornerRadius=dp(16)
                        view.minHeight=dp(48)
                        view.isAllCaps=false
                        view.typeface=android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    }
                    is ImageButton -> {
                        val fill = if (view === btnPlayPause || custom) active else neutral
                        view.backgroundTintList = android.content.res.ColorStateList.valueOf(fill)
                        view.imageTintList = android.content.res.ColorStateList.valueOf(if (view === btnPlayPause || custom) readableOn(fill) else primary)
                    }
                    is com.google.android.material.materialswitch.MaterialSwitch -> {
                        view.thumbTintList = thumb
                        view.trackTintList = track
                    }
                    is android.widget.Button -> {
                        val fill = if(custom) color else neutral
                        view.backgroundTintList = android.content.res.ColorStateList.valueOf(fill)
                        view.setTextColor(if(custom) readableOn(fill) else primary)
                    }
                    is SeekBar -> {
                        view.progressTintList = android.content.res.ColorStateList.valueOf(active)
                        view.thumbTintList = android.content.res.ColorStateList.valueOf(active)
                    }
                }
                if (view is android.view.ViewGroup) {
                    for (i in 0 until view.childCount) tintTree(view.getChildAt(i))
                }
            }
            tintTree(shell)
        }
        fun applyAccent(color: Int) {
            accent=color
            prefs.edit().putInt("accent_custom",color).apply()
            applyButtonColor(prefs.getInt("button_custom",color), persist = false)
            tabs.forEachIndexed { i, tab ->
                styleTab(tab, i==currentTab)
            }
        }
        rows.addView(com.google.android.material.button.MaterialButton(this).apply {
            text="Cores prontas"; isAllCaps=false
            setOnClickListener {
                val current=prefs.getString("accent_color","blue") ?: "blue"
                showPickerSheet("Paleta de cores",palette.map { it.first },palette.indexOfFirst { it.second==current }.coerceAtLeast(0)) { which ->
                    val key=palette[which].second
                    prefs.edit().putString("accent_color",key).remove("accent_custom").apply()
                    applyAccent(accentColor(key))
                }
            }
        },LinearLayout.LayoutParams(-1,-2))
        rows.addView(com.google.android.material.button.MaterialButton(this).apply {
            text="Escolher qualquer cor"; isAllCaps=false
            setOnClickListener {
                val picker=HueWheelView(this@MainActivity)
                val sheet=com.google.android.material.bottomsheet.BottomSheetDialog(this@MainActivity)
                val body=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(18),dp(20),dp(24)); setBackgroundColor(surface) }
                body.addView(TextView(this@MainActivity).apply { text="Seletor de cores"; textSize=20f; setTextColor(primary); setTypeface(null,android.graphics.Typeface.BOLD) })
                body.addView(picker,LinearLayout.LayoutParams(-1,dp(250)).apply { topMargin=dp(12) })
                val preview=View(this@MainActivity).apply { background=GradientDrawable().apply { cornerRadius=dp(14).toFloat(); setColor(accent) } }
                body.addView(preview,LinearLayout.LayoutParams(-1,dp(42)))
                val brightness=SeekBar(this@MainActivity).apply { max=100; progress=100; progressTintList=android.content.res.ColorStateList.valueOf(accent); thumbTintList=android.content.res.ColorStateList.valueOf(accent) }
                body.addView(TextView(this@MainActivity).apply { text="Luminosidade"; textSize=13f; setTextColor(secondary); setPadding(0,dp(8),0,0) })
                body.addView(brightness)
                fun updatePreview() { preview.background=GradientDrawable().apply { cornerRadius=dp(14).toFloat(); setColor(picker.selectedColor(brightness.progress.coerceAtLeast(1)/100f)) } }
                picker.onColorChanged={ updatePreview() }
                brightness.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) { updatePreview() }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
                body.addView(com.google.android.material.button.MaterialButton(this@MainActivity).apply {
                    text="Aplicar cor"; isAllCaps=false
                    setOnClickListener { applyAccent(picker.selectedColor(brightness.progress.coerceAtLeast(1)/100f)); sheet.dismiss() }
                },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
                sheet.setContentView(body); sheet.show()
            }
        },LinearLayout.LayoutParams(-1,-2))
        rows.addView(com.google.android.material.button.MaterialButton(this).apply {
            text="Cor dos botões"; isAllCaps=false
            setOnClickListener {
                val picker=HueWheelView(this@MainActivity)
                val sheet=com.google.android.material.bottomsheet.BottomSheetDialog(this@MainActivity)
                val body=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(18),dp(20),dp(24)); setBackgroundColor(surface) }
                body.addView(TextView(this@MainActivity).apply { text="Personalizar botões"; textSize=20f; setTextColor(primary); setTypeface(null,android.graphics.Typeface.BOLD) })
                body.addView(picker,LinearLayout.LayoutParams(-1,dp(250)).apply { topMargin=dp(12) })
                val preview=ImageButton(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_play_pause); imageTintList=android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
                    background=GradientDrawable().apply { cornerRadius=dp(20).toFloat(); setColor(prefs.getInt("button_custom",accent)) }
                    scaleType=ImageView.ScaleType.CENTER; isClickable=false
                }
                body.addView(preview,LinearLayout.LayoutParams(dp(68),dp(68)).apply { gravity=Gravity.CENTER; topMargin=dp(8) })
                val brightness=SeekBar(this@MainActivity).apply { max=100; progress=100 }
                body.addView(TextView(this@MainActivity).apply { text="Luminosidade"; textSize=13f; setTextColor(secondary); setPadding(0,dp(8),0,0) })
                body.addView(brightness)
                fun updateButtonPreview() {
                    preview.background=GradientDrawable().apply { cornerRadius=dp(20).toFloat(); setColor(picker.selectedColor(brightness.progress.coerceAtLeast(1)/100f)) }
                }
                picker.onColorChanged={ updateButtonPreview() }
                brightness.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) { updateButtonPreview() }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
                body.addView(com.google.android.material.button.MaterialButton(this@MainActivity).apply {
                    text="Aplicar cor"; isAllCaps=false
                    setOnClickListener { applyButtonColor(picker.selectedColor(brightness.progress.coerceAtLeast(1)/100f)); sheet.dismiss() }
                },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
                sheet.setContentView(body); sheet.show()
            }
        },LinearLayout.LayoutParams(-1,-2))
        rows.addView(com.google.android.material.button.MaterialButton(this).apply {
            text="Restaurar cores padrão"; isAllCaps=false
            setOnClickListener {
                prefs.edit().remove("accent_custom").remove("button_custom").putString("accent_color","blue").apply()
                accent=accentColor("blue")
                applyButtonColor(accent, persist=false)
                tabs.forEachIndexed { i, tab -> styleTab(tab, i==currentTab) }
            }
        },LinearLayout.LayoutParams(-1,-2))
        section(settingsPage, "Conexão e manutenção")
        rows = group()
        fun action(label: String, callback: () -> Unit) {
            rows.addView(com.google.android.material.button.MaterialButton(this).apply { text=label; isAllCaps=false; setOnClickListener { callback() } }, LinearLayout.LayoutParams(-1,-2))
        }
        val accessButton = com.google.android.material.button.MaterialButton(this).apply {
            text="Permissão de acesso às notificações"; isAllCaps=false
            visibility=if(NotificationReaderService.isListenerEnabled(this@MainActivity)) View.GONE else View.VISIBLE
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        notificationAccessAction = accessButton
        rows.addView(accessButton,LinearLayout.LayoutParams(-1,-2))
        action("Abrir configurações de Bluetooth") { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        section(settingsPage, "Atualizações")
        settingsPage.addView(updateCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val nav = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER; setBackgroundColor(surface); elevation=dp(3).toFloat(); setPadding(dp(10),dp(6),dp(10),dp(6)); minimumHeight=dp(72); clipChildren=false; clipToPadding=false }
        window.navigationBarColor=surface
        if(android.os.Build.VERSION.SDK_INT>=26) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if(dark) 0 else (View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        }
        ViewCompat.setOnApplyWindowInsetsListener(nav) { view, insets ->
            val bottom=insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.setPadding(dp(10),dp(6),dp(10),bottom+dp(6))
            view.layoutParams=view.layoutParams.apply { height=dp(72)+bottom }
            insets
        }
        val indicator = View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(3).toFloat(); setColor(accent) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val navFrame = FrameLayout(this)
        val names = listOf("Início","Atividade","Ajustes")
        val icons = listOf(R.drawable.ic_tab_home,R.drawable.ic_tab_activity,R.drawable.ic_tab_settings)
        fun select(index: Int) {
            val previous = currentTab
            if (previous != index) {
                for (i in 0 until pages.childCount) {
                    if (i != previous && i != index) pages.getChildAt(i).apply { animate().cancel(); visibility = View.GONE; translationX = 0f }
                }
            }
            val outgoing = pages.getChildAt(previous)
            val incoming = pages.getChildAt(index)
            currentTab = index
            activeTabIndex = index
            if (previous != index) {
                val width = pages.width.toFloat().coerceAtLeast(1f)
                outgoing?.animate()?.cancel()
                incoming?.animate()?.cancel()
                incoming?.visibility = View.VISIBLE
                if (incoming?.translationX == 0f) incoming.translationX = if (index > previous) width else -width
                incoming?.alpha = 1f
                outgoing?.let { page ->
                    page.animate().translationX(if (index > previous) -width else width)
                        .setDuration(240L).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                        .withEndAction { page.visibility = View.GONE; page.translationX = 0f }.start()
                }
                incoming?.let { page ->
                    page.animate().translationX(0f).setDuration(360L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(0.65f)).start()
                }
            } else {
                home.visibility=if(index==0) View.VISIBLE else View.GONE
                activityScroll.visibility=if(index==1) View.VISIBLE else View.GONE
                settingsScroll.visibility=if(index==2) View.VISIBLE else View.GONE
            }
            tabs.forEachIndexed { i, tab ->
                styleTab(tab,i==index)
                val icon = tab.getChildAt(0)
                icon.animate().cancel()
                icon.scaleX = 1f; icon.scaleY = 1f
                if (i == index && previous != index) {
                    icon.scaleX = 0.82f; icon.scaleY = 0.82f
                    icon.animate().scaleX(1f).scaleY(1f).setDuration(380L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
                }
            }
            nav.post {
                val tab = tabs[currentTab]
                val target = tab.left + (tab.width - indicator.width) / 2f
                indicator.animate().cancel()
                (indicator.background as GradientDrawable).setColor(accent)
                if (previous == index) indicator.translationX = target
                else indicator.animate().translationX(target).setDuration(380L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(0.85f)).start()
            }
            if(index==1) { refreshDashboard(); usage.text=usageStats.text; history.text=historyText.text; diagnostics.text=diagnosticText.text }
        }
        navigateToTab = { index -> select(index) }
        names.forEachIndexed { i, name ->
            val tab=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER; setPadding(dp(2),dp(2),dp(2),dp(2)); isClickable=true; isFocusable=true; minimumHeight=dp(58); clipChildren=false; clipToPadding=false
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(icons[i]); imageTintList=android.content.res.ColorStateList.valueOf(secondary)
                    scaleType=ImageView.ScaleType.FIT_CENTER; setPadding(dp(19),dp(5),dp(19),dp(5)); importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(dp(62),dp(34)).apply { gravity=Gravity.CENTER; bottomMargin=dp(3) })
                addView(TextView(this@MainActivity).apply { text=name; textSize=12f; gravity=Gravity.CENTER; typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL); setTextColor(secondary); includeFontPadding=false; maxLines=1 },LinearLayout.LayoutParams(-1,-2))
                setOnClickListener { select(i) }
            }
            tabs.add(tab); nav.addView(tab,LinearLayout.LayoutParams(0,-1,1f))
        }
        navFrame.addView(nav, FrameLayout.LayoutParams(-1, -2))
        navFrame.addView(indicator, FrameLayout.LayoutParams(dp(32), dp(4), Gravity.TOP or Gravity.LEFT))
        shell.addView(navFrame, LinearLayout.LayoutParams(-1,-2))
        content.addView(shell)
        select(currentTab)
        if (savedInstanceState != null) {
            activityScroll.post { activityScroll.scrollTo(0, savedInstanceState.getInt("ui_activity_scroll_y", 0)) }
            settingsScroll.post { settingsScroll.scrollTo(0, savedInstanceState.getInt("ui_settings_scroll_y", 0)) }
        }
        // Keep the semantic light/dark colors and only restore explicit button preferences.
        applyButtonColor(buttonColor, persist = false) 
        (lastCustomNonConfigurationInstance as? ThemeFrame)?.let { it.bitmap.also { _ -> it.bitmap = null } }?.let { frame ->
            val overlay = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(frame)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            content.addView(overlay,FrameLayout.LayoutParams(-1,-1))
            overlay.animate().alpha(0f).setDuration(220L).withEndAction {
                content.removeView(overlay)
            }.start()
        }
    }

    private fun checkForAppUpdates(button: View?, status: TextView?) {
        button?.isEnabled = false
        updateDownloadButton?.visibility = View.GONE
        latestUpdateUrl = null
        status?.text = "Consultando a versão mais recente…"
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = URL("https://api.github.com/repos/henriquealvarenga111-design/Alpha-Connect/releases/latest").openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "Alpha-Connect-Android")
                if (connection.responseCode !in 200..299) throw IllegalStateException("GitHub HTTP " + connection.responseCode)
                val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val tag = release.optString("tag_name")
                val latestBuildCode = Regex("build-(\\d+)", RegexOption.IGNORE_CASE).find(tag)
                    ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: -1L
                val releaseName = release.optString("name").ifBlank { tag }
                val assets = release.optJSONArray("assets") ?: JSONArray()
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val assetName = asset.optString("name")
                    if (assetName.endsWith(".apk", true) &&
                        (assetName.equals("Alpha-Conect-debug.apk", true) || assetName.contains("alpha", true))) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.startsWith("https://") }
                        if (apkUrl != null) break
                    }
                }
                if (apkUrl == null && tag.isNotBlank()) {
                    apkUrl = "https://github.com/henriquealvarenga111-design/Alpha-Connect/releases/latest/download/Alpha-Conect-debug.apk"
                }
                val info = packageManager.getPackageInfo(packageName, 0)
                val currentCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
                val currentName = info.versionName?.takeIf { it.isNotBlank() } ?: "desconhecida"
                runOnUiThread {
                    button?.isEnabled = true
                    val summary = "Versão atual: $currentName\nÚltima versão disponível: $releaseName"
                    if (latestBuildCode < 0L) {
                        latestUpdateUrl = null
                        status?.text = "$summary\nNão foi possível identificar a versão publicada."
                        updateDownloadButton?.visibility = View.GONE
                    } else if (latestBuildCode <= currentCode) {
                        latestUpdateUrl = null
                        status?.text = "$summary\nVocê já está usando a versão mais recente."
                        updateDownloadButton?.visibility = View.GONE
                    } else {
                        latestUpdateUrl = apkUrl
                        updateDownloadFinished = false
                        status?.text = "$summary\nUma atualização está disponível."
                        updateDownloadButton?.text = "Baixar e instalar atualização"
                        updateDownloadButton?.visibility = View.VISIBLE
                        showAppMessage("Nova atualização disponível.")
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    button?.isEnabled = true
                    status?.text = "Não foi possível verificar atualizações. Confira sua conexão e tente novamente."
                    showAppMessage("Falha ao procurar atualizações.", error = true)
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun downloadAppUpdate(url: String) {
        try {
            updateStatusView?.text = "Baixando atualização…"; updateDownloadButton?.isEnabled = false
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle("Alpha Connect"); setDescription("Baixando a atualização do aplicativo")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalFilesDir(this@MainActivity, Environment.DIRECTORY_DOWNLOADS, "Alpha-Conect-update.apk")
                setMimeType("application/vnd.android.package-archive")
            }
            updateDownloadId = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        } catch (_: Exception) { updateDownloadButton?.isEnabled = true; updateStatusView?.text = "Não foi possível iniciar o download."; showAppMessage("Falha ao iniciar o download.", error = true) }
    }

    private fun installDownloadedUpdate() {
        if (updateDownloadId < 0L) return
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            updateStatusView?.text = "Permita que o Alpha Connect instale atualizações e toque em Instalar atualização novamente."
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            updateDownloadButton?.isEnabled = true; updateDownloadButton?.text = "Instalar atualização"; updateDownloadButton?.visibility = View.VISIBLE
            return
        }
        val apkUri = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).getUriForDownloadedFile(updateDownloadId)
        if (apkUri == null) { updateStatusView?.text = "O arquivo baixado não foi encontrado. Faça o download novamente."; updateDownloadFinished = false; updateDownloadButton?.isEnabled = true; return }
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply { setDataAndType(apkUri, "application/vnd.android.package-archive"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) })
            updateStatusView?.text = "Confirme a instalação na tela do Android."
            updateDownloadButton?.isEnabled = true; updateDownloadButton?.text = "Instalação aberta"
        } catch (_: Exception) { updateStatusView?.text = "Não foi possível abrir o instalador do Android."; updateDownloadButton?.isEnabled = true; showAppMessage("Não foi possível abrir o instalador.", error = true) }
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun accentColor(key: String): Int = when(key) {
        "green" -> android.graphics.Color.rgb(46,125,92)
        "purple" -> android.graphics.Color.rgb(126,87,194)
        "orange" -> android.graphics.Color.rgb(197,112,48)
        "pink" -> android.graphics.Color.rgb(190,86,132)
        "teal" -> android.graphics.Color.rgb(0,137,123)
        "red" -> android.graphics.Color.rgb(211,67,67)
        "yellow" -> android.graphics.Color.rgb(196,153,32)
        "indigo" -> android.graphics.Color.rgb(63,81,181)
        "cyan" -> android.graphics.Color.rgb(0,151,167)
        "coral" -> android.graphics.Color.rgb(239,108,91)
        "graphite" -> android.graphics.Color.rgb(85,95,105)
        else -> ContextCompat.getColor(this, R.color.accent)
    }

    private fun updateSpeechRateLabel() {
        speechRateLabel.text = "Velocidade da voz: ${((5 + (speechRate.progress / 10)) / 10f).let { String.format(Locale.getDefault(), "%.1fx", it) }}"
    }

    private fun registerBluetoothReceiver() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, btReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
    }

    private fun checkPermissions() {
        checkConnectedDevices()
    }

    @Suppress("DEPRECATION")
    private fun checkConnectedDevices() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            btStatus.text = "Permissão Bluetooth necessária"
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            btStatus.text = "Bluetooth desligado ou indisponível"
            connectionDetails.text = "Ative o Bluetooth para consultar os perfis."
            return
        }
        try {
            val a2dp = adapter.getProfileConnectionState(BluetoothProfile.A2DP)
            val headset = adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
            val connected = a2dp == BluetoothProfile.STATE_CONNECTED || headset == BluetoothProfile.STATE_CONNECTED
            btStatus.text = if (connected) "Fone conectado via Bluetooth" else "Nenhum fone conectado"
            val profiles = buildList {
                if (a2dp == BluetoothProfile.STATE_CONNECTED) add("Áudio estéreo (A2DP)")
                if (headset == BluetoothProfile.STATE_CONNECTED) add("Chamadas/microfone (HFP)")
            }
            connectionDetails.text = if (profiles.isEmpty()) "Perfis ativos: nenhum" else "Perfis ativos: ${profiles.joinToString(" · ")}"
            if (connected && prefs.getLong("active_session_start", 0L) == 0L) registerConnection(true, "FN-B48")
            if (!connected && prefs.getLong("active_session_start", 0L) > 0L) registerConnection(false, "FN-B48")
            refreshDashboard()
        } catch (_: SecurityException) {
            btStatus.text = "Permissão Bluetooth necessária"
        }
    }

    private fun registerConnection(connected: Boolean, deviceName: String) {
        val now = System.currentTimeMillis()
        val activeStart = prefs.getLong("active_session_start", 0L)
        if (connected && activeStart == 0L) {
            prefs.edit().putLong("active_session_start", now).putString("active_device", deviceName).apply()
            appendHistory("Conectado", now, 0L)
        } else if (!connected && activeStart > 0L) {
            val duration = (now - activeStart).coerceAtLeast(0L)
            prefs.edit().putLong("active_session_start", 0L)
                .putLong("total_connected_ms", prefs.getLong("total_connected_ms", 0L) + duration)
                .putInt("connection_count", prefs.getInt("connection_count", 0) + 1).apply()
            appendHistory("Desconectado", now, duration)
        }
    }

    private fun appendHistory(event: String, timestamp: Long, duration: Long) {
        val history = try { JSONArray(prefs.getString("connection_history", "[]")) } catch (_: Exception) { JSONArray() }
        history.put(JSONObject().put("event", event).put("time", timestamp).put("duration", duration))
        val trimmed = JSONArray()
        for (i in (history.length() - 30).coerceAtLeast(0) until history.length()) trimmed.put(history.getJSONObject(i))
        prefs.edit().putString("connection_history", trimmed.toString()).apply()
    }

    private fun refreshDashboard() {
        if (!::usageStats.isInitialized) return
        val activeStart = prefs.getLong("active_session_start", 0L)
        val total = prefs.getLong("total_connected_ms", 0L) +
            if (activeStart > 0L) (System.currentTimeMillis() - activeStart).coerceAtLeast(0L) else 0L
        val hours = total / 3600000
        val minutes = (total % 3600000) / 60000
        val count = prefs.getInt("connection_count", 0)
        usageStats.text = "Tempo acumulado: ${hours}h ${minutes}min\nSessões concluídas: $count" +
            if (prefs.getLong("active_session_start", 0L) > 0L) "\nSessão atual: em andamento" else ""
        val history = try { JSONArray(prefs.getString("connection_history", "[]")) } catch (_: Exception) { JSONArray() }
        val lines = mutableListOf<String>()
        for (i in (history.length() - 6).coerceAtLeast(0) until history.length()) {
            val item = history.getJSONObject(i)
            val date = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date(item.getLong("time")))
            val duration = item.optLong("duration")
            val suffix = if (duration > 0) " · ${duration / 60000} min" else ""
            lines.add("$date — ${item.getString("event")}$suffix")
        }
        historyText.text = if (lines.isEmpty()) "As próximas conexões aparecerão aqui." else lines.asReversed().joinToString("\n")
        updateLastSeen()
    }

    private fun updateLastSeen() {
        if (!::lastSeenText.isInitialized) return
        val last = prefs.getLong("last_disconnect", -1L)
        lastSeenText.text = if (last > 0) {
            val fmt = SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", Locale("pt", "BR"))
            "Última desconexão: ${fmt.format(Date(last))}"
        } else "Última desconexão: ainda não registrada"
    }

    private fun runDiagnostics() {
        val adapter = bluetoothAdapter
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val connected = try {
            adapter?.isEnabled == true &&
                (adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED ||
                 adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED)
        } catch (_: SecurityException) { false }
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val btAudio = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        val result = "Bluetooth: ${if (connected) "conectado" else "sem conexão ativa"}\nSaída Bluetooth: ${if (btAudio) "detectada" else "não detectada"}\nBateria: não disponibilizada pelo FN-B48/Android\nMicrofone e alto-falantes: exigem teste físico."
        diagnosticText.text = result
        showAppMessage("Diagnóstico concluído")
    }

    private fun playReaderToggleSound(enabled: Boolean) {
        val tone = android.media.ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        tone.startTone(
            if (enabled) android.media.ToneGenerator.TONE_PROP_ACK
            else android.media.ToneGenerator.TONE_PROP_NACK,
            140
        )
        android.os.Handler(mainLooper).postDelayed({ tone.release() }, 250L)
    }

    private fun speak(text: String) {
        if (ttsReady) {
            val rate = prefs.getInt("reader_speed", 10).coerceIn(5, 15) / 10f
            tts?.setSpeechRate(rate)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fnb48")
        }
    }

    private fun activeMediaController(): android.media.session.MediaController? {
        if (!NotificationReaderService.isListenerEnabled(this)) return null
        return try {
            val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as android.media.session.MediaSessionManager
            val sessions = manager.getActiveSessions(android.content.ComponentName(this, NotificationReaderService::class.java))
            sessions.firstOrNull { isPlaybackActive(it.playbackState?.state) }
                ?: sessions.firstOrNull()
        } catch (_: Exception) { null }
    }

    private fun isPlaybackActive(state: Int?): Boolean {
        return state == android.media.session.PlaybackState.STATE_PLAYING ||
            state == android.media.session.PlaybackState.STATE_BUFFERING ||
            state == android.media.session.PlaybackState.STATE_CONNECTING
    }

    private fun sendMediaCommand(command: String) {
        val controller = activeMediaController()
        if (controller == null) {
            showAppMessage("Nenhum player ativo. Ative o acesso às notificações e inicie uma música.", error = true)
            return
        }
        try {
            val state = controller.playbackState
            if (command == "previous" &&
                (state == null || state.actions and android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS == 0L)) {
                showAppMessage("Este player não permite voltar para a faixa anterior neste momento.", error = true)
                updatePlayPauseIcon(isPlaybackActive(state?.state))
                return
            }
            when (command) {
                "previous" -> controller.transportControls.skipToPrevious()
                "next" -> controller.transportControls.skipToNext()
                "play" -> controller.transportControls.play()
                "pause" -> controller.transportControls.pause()
            }
            // Spotify Free can reject the previous-track request. Do not let that
            // request make the play/pause control appear paused when playback continues.
            android.os.Handler(mainLooper).postDelayed({
                refreshNowPlaying(updatePlaybackIcon = command != "previous")
            }, 500L)
        } catch (_: Exception) {
            showAppMessage("O player não aceitou esse comando.", error = true)
            refreshNowPlaying(updatePlaybackIcon = command != "previous")
        }
    }

    private fun showAppMessage(message: String, error: Boolean = false) {
        val root = findViewById<FrameLayout>(android.R.id.content) ?: return
        // Keep only the latest app message, like a compact native banner.
        for (i in root.childCount - 1 downTo 0) {
            val child = root.getChildAt(i)
            if (child.tag == "fn_b48_message") {
                child.animate().cancel()
                root.removeView(child)
            }
        }
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bannerBgColor = if (dark) android.graphics.Color.rgb(38, 44, 54) else android.graphics.Color.rgb(255, 255, 255)
        val messageTextColor = if (dark) android.graphics.Color.rgb(244, 247, 251) else android.graphics.Color.rgb(27, 35, 45)
        val messageAccentColor = if (error) android.graphics.Color.rgb(220, 83, 83) else accentColor(prefs.getString("accent_color", "blue") ?: "blue")
        val banner = LinearLayout(this).apply {
            tag = "fn_b48_message"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(13), dp(18), dp(13))
            elevation = dp(10).toFloat()
            background = GradientDrawable().apply {
                setColor(bannerBgColor)
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), if (dark) android.graphics.Color.rgb(65, 74, 88) else android.graphics.Color.rgb(226, 230, 236))
            }
            alpha = 0f
            translationY = -dp(22).toFloat()
        }
        val mark = TextView(this).apply {
            text = if (error) "!" else "✓"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(messageAccentColor)
            }
        }
        banner.addView(mark, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) })
        banner.addView(TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(messageTextColor)
            maxLines = 3
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(16)
        })
        banner.animate().alpha(1f).translationY(0f).setDuration(260L)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f)).start()
        android.os.Handler(mainLooper).postDelayed({
            if (banner.parent === root) {
                banner.animate().alpha(0f).translationY(-dp(16).toFloat()).setDuration(190L)
                    .withEndAction { if (banner.parent === root) root.removeView(banner) }.start()
            }
        }, 2600L)
    }

    // Player controls use the same press feedback as every other button.
    private fun animatePlayerTap(view: View) = animateButtonTap(view)

    private fun updatePlayPauseIcon(playing: Boolean) {
        if (!::btnPlayPause.isInitialized) return
        val icon = if (playing) R.drawable.ic_pause else R.drawable.ic_play
        if (btnPlayPause.tag != icon) {
            // Play and pause use the exact same symmetric morph sequence.
            btnPlayPause.animate().cancel()
            btnPlayPause.animate().alpha(0f).scaleX(0.72f).scaleY(0.72f)
                .setDuration(110L)
                .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                .withEndAction {
                    btnPlayPause.setImageResource(icon)
                    btnPlayPause.tag = icon
                    btnPlayPause.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.25f))
                        .start()
                }.start()
        }
        btnPlayPause.contentDescription = if (playing) "Pausar" else "Reproduzir"
    }

    private fun formatMediaTime(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0L) / 1000L
        return String.format(Locale.getDefault(), "%d:%02d", seconds / 60L, seconds % 60L)
    }

    private fun updateMediaProgress() {
        if (!::mediaProgress.isInitialized) return
        val controller = activeMediaController()
        val duration = controller?.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val state = controller?.playbackState
        var position = state?.position?.coerceAtLeast(0L) ?: 0L
        if (state != null && isPlaybackActive(state.state) && state.lastPositionUpdateTime > 0L) {
            position += ((android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong().coerceAtLeast(0L)
        }
        position = if (duration > 0L) position.coerceIn(0L, duration) else 0L
        mediaElapsed.text = formatMediaTime(position)
        mediaDuration.text = formatMediaTime(duration)
        mediaProgress.isEnabled = duration > 0L && controller != null && state != null && (state.actions and android.media.session.PlaybackState.ACTION_SEEK_TO) != 0L
        if (!isTrackingMediaProgress) {
            mediaProgress.progress = if (duration > 0L) ((position * 1000L) / duration).toInt() else 0
        }
    }

    private fun refreshNowPlaying(updatePlaybackIcon: Boolean = true) {
        if (!NotificationReaderService.isListenerEnabled(this)) {
            nowPlayingTitle.text = "Ative o acesso às notificações para ver a mídia"
            nowPlayingArtist.text = "O Android exige essa permissão para ler a sessão de mídia"
            nowPlayingArt.setImageResource(R.drawable.ic_launcher_art)
            return
        }
        try {
            val manager=getSystemService(Context.MEDIA_SESSION_SERVICE) as android.media.session.MediaSessionManager
            val sessions=manager.getActiveSessions(android.content.ComponentName(this,NotificationReaderService::class.java))
            val controller=sessions.firstOrNull { isPlaybackActive(it.playbackState?.state) } ?: sessions.firstOrNull()
            val metadata=controller?.metadata
            val title = metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = (metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
            nowPlayingTitle.text=title.ifBlank { "Nenhuma mídia em reprodução" }
            nowPlayingArtist.text=artist.ifBlank { "O título e a capa aparecerão aqui" }
            val art=metadata?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)
            if(art!=null) nowPlayingArt.setImageBitmap(art) else nowPlayingArt.setImageResource(R.drawable.ic_launcher_art)
            if (updatePlaybackIcon) updatePlayPauseIcon(isPlaybackActive(controller?.playbackState?.state))
            updateMediaProgress()
            if (lyricsVisible && title.isNotBlank() && artist.isNotBlank()) {
                loadLyrics(title, artist, metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L)
            }
        } catch (_: Exception) {
            nowPlayingArt.setImageResource(R.drawable.ic_launcher_art)
        }
    }

    private fun loadLyrics(title: String, artist: String, durationMs: Long) {
        if (title.isBlank() || artist.isBlank()) {
            showLyricsMessage("Inicie uma música para procurar as letras.")
            return
        }
        val key = "$title|$artist"
        if (key == lyricsTrackKey && (lyricLines.isNotEmpty() || lyricsRequestToken > 0)) return
        lyricsTrackKey = key
        val token = ++lyricsRequestToken
        lyricLines = emptyList()
        activeLyricIndex = -1
        showLyricsMessage("Procurando letras…")
        Thread {
            var connection: HttpURLConnection? = null
            try {
                var query = "track_name=" + URLEncoder.encode(title, "UTF-8") + "&artist_name=" + URLEncoder.encode(artist, "UTF-8")
                if (durationMs > 0L) query += "&duration=" + (durationMs / 1000.0)
                connection = URL("https://lrclib.net/api/get?$query").openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("User-Agent", "AlphaConnect/1.03 (Android)")
                if (connection.responseCode !in 200..299) throw IllegalStateException("Lyrics request failed")
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val parsed = parseSyncedLyrics(json.optString("syncedLyrics"))
                val plain = json.optString("plainLyrics")
                runOnUiThread {
                    if (token != lyricsRequestToken || isFinishing) return@runOnUiThread
                    if (parsed.isNotEmpty()) {
                        lyricLines = parsed
                        renderLyrics(parsed.map { it.second })
                        updateSynchronizedLyrics()
                    } else if (plain.isNotBlank()) {
                        lyricLines = emptyList()
                        renderLyrics(plain.lines().filter { it.isNotBlank() })
                    } else {
                        lyricsTrackKey = ""
                        showLyricsMessage("Letras não encontradas para esta música.")
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (token == lyricsRequestToken && !isFinishing) {
                        lyricsTrackKey = ""
                        showLyricsMessage("Não foi possível encontrar as letras desta faixa.")
                    }
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun parseSyncedLyrics(raw: String): List<Pair<Long, String>> {
        val result = mutableListOf<Pair<Long, String>>()
        val pattern = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]\\s*(.*)")
        raw.lineSequence().forEach { line ->
            val match = pattern.find(line) ?: return@forEach
            val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
            val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
            val millis = match.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            val text = match.groupValues[4].trim()
            if (text.isNotBlank()) result.add((minutes * 60000L + seconds * 1000L + millis) to text)
        }
        return result.sortedBy { it.first }
    }

    private fun renderLyrics(lines: List<String>) {
        lyricsContainer.removeAllViews()
        lyricViews.clear()
        activeLyricIndex = -1
        if (lines.isEmpty()) {
            showLyricsMessage("Letras indisponíveis.")
            return
        }
        lines.forEach { line ->
            val view = TextView(this).apply {
                text = line
                textSize = 19f
                setTextColor(ContextCompat.getColor(this@MainActivity,R.color.text_secondary))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(13), dp(12), dp(13))
                setLineSpacing(dp(3).toFloat(), 1f)
                setTypeface(null, android.graphics.Typeface.BOLD)
                alpha = 1f
            }
            lyricsContainer.addView(view, LinearLayout.LayoutParams(-1, -2))
            lyricViews.add(view)
        }
    }

    private fun showLyricsMessage(message: String) {
        lyricsContainer.removeAllViews()
        lyricViews.clear()
        activeLyricIndex = -1
        lyricsContainer.addView(TextView(this).apply {
            text = message
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(if ((resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
                android.graphics.Color.LTGRAY else android.graphics.Color.DKGRAY)
            setPadding(dp(18), dp(30), dp(18), dp(30))
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun updateSynchronizedLyrics() {
        if (!lyricsVisible || lyricLines.isEmpty() || lyricViews.isEmpty()) return
        val state = activeMediaController()?.playbackState ?: return
        var position = state.position.coerceAtLeast(0L)
        if (isPlaybackActive(state.state) && state.lastPositionUpdateTime > 0L) {
            position += ((android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong().coerceAtLeast(0L)
        }

        var index = -1
        for (i in lyricLines.indices) {
            if (lyricLines[i].first <= position) index = i else break
        }

        val previousIndex = activeLyricIndex
        activeLyricIndex = index
        val darkMode = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        // The sung portion must always have strong contrast: white on dark surfaces,
        // near-black on light surfaces. The unsung portion remains softly muted.
        val activeFillColor = if (darkMode) android.graphics.Color.WHITE else android.graphics.Color.rgb(23, 33, 43)
        val dimColor = androidx.core.graphics.ColorUtils.blendARGB(activeFillColor, ContextCompat.getColor(this, R.color.card), 0.72f)
        val activeBaseColor = dimColor

        lyricViews.forEachIndexed { i, view ->
            // A TextView may wrap one lyric into multiple visual rows. Never leave
            // a previous row's shader attached: only the current timed lyric is filled.
            if (i != index) view.paint.shader = null
            when {
                i == index -> {
                    val startMs = lyricLines[i].first
                    val nextMs = lyricLines.getOrNull(i + 1)?.first
                    val lineDuration = ((nextMs ?: (startMs + 3500L)) - startMs).coerceAtLeast(700L)
                    val progress = ((position - startMs).toFloat() / lineDuration.toFloat()).coerceIn(0f, 1f)
                    val lineWidth = view.paint.measureText(lyricLines[i].second).coerceAtLeast(1f)
                    val startX = ((view.width - lineWidth) / 2f).coerceAtLeast(0f)
                    val endX = startX + lineWidth
                    val feather = (lineWidth * 0.055f).coerceAtLeast(dp(5).toFloat())
                    val edge = (startX + lineWidth * progress).coerceIn(startX, endX)
                    val left = ((edge - feather) / view.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val right = ((edge + feather) / view.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    // Filled text advances from left to right, with a soft feathered edge.
                    val colors = intArrayOf(activeFillColor, activeFillColor, activeBaseColor, dimColor)
                    val stops = floatArrayOf(0f, left, right.coerceAtLeast(left + 0.001f).coerceAtMost(1f), 1f)
                    view.paint.shader = android.graphics.LinearGradient(
                        0f, 0f, view.width.toFloat().coerceAtLeast(1f), 0f,
                        colors, stops, android.graphics.Shader.TileMode.CLAMP
                    )
                    view.setTextColor(activeFillColor)
                    view.alpha = 1f
                    if (previousIndex != index) {
                        view.scaleX = 0.99f
                        view.scaleY = 0.99f
                        view.animate().scaleX(1.02f).scaleY(1.02f).setDuration(420L).setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
                    }
                    view.invalidate()
                }
                i < index -> {
                    view.paint.shader = null
                    view.setTextColor(dimColor)
                    if (previousIndex != index) { view.animate().cancel(); view.scaleX = 1f; view.scaleY = 1f }
                    view.alpha = 1f
                }
                else -> {
                    view.paint.shader = null
                    view.setTextColor(dimColor)
                    if (previousIndex != index) { view.animate().cancel(); view.scaleX = 1f; view.scaleY = 1f }
                    view.alpha = 1f
                }
            }
        }

        if (index >= 0 && previousIndex != index &&
            android.os.SystemClock.uptimeMillis() >= lyricsAutoFollowPausedUntil) {
            followActiveLyric()
        }
    }

    private fun followActiveLyric() {
        val index = activeLyricIndex
        if (!lyricsVisible || index !in lyricViews.indices) return
        val activeView = lyricViews[index]
        val targetY = (activeView.top - (lyricsScroll.height - activeView.height) / 2).coerceAtLeast(0)
        val maxScroll = (lyricsContainer.height - lyricsScroll.height).coerceAtLeast(0)
        val clampedTarget = targetY.coerceAtMost(maxScroll)
        if (kotlin.math.abs(lyricsScroll.scrollY - clampedTarget) > dp(18)) {
            lyricsScroll.smoothScrollTo(0, clampedTarget)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("ui_selected_tab", activeTabIndex)
        outState.putInt("ui_activity_scroll_y", activityScrollView?.scrollY ?: 0)
        outState.putInt("ui_settings_scroll_y", settingsScrollView?.scrollY ?: 0)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (::toggleNotifReader.isInitialized) {
            val enabled = NotificationReaderService.isListenerEnabled(this)
            toggleNotifReader.isChecked = enabled && prefs.getBoolean("notif_reader_on", false)
            notificationAccessAction?.visibility = if (enabled) View.GONE else View.VISIBLE
        }
        if (::btStatus.isInitialized) checkConnectedDevices()
        refreshDashboard()
        refreshNowPlaying()
        mediaProgressHandler.removeCallbacks(mediaProgressTicker)
        mediaProgressHandler.post(mediaProgressTicker)
    }

    override fun onPause() {
        mediaProgressHandler.removeCallbacks(mediaProgressTicker)
        super.onPause()
    }

    override fun onDestroy() {
        mediaProgressHandler.removeCallbacks(mediaProgressTicker)
        lyricsHandler.removeCallbacks(lyricsTicker)
        lyricsRequestToken++
        if (receiverRegistered) unregisterReceiver(btReceiver)
        if (nowPlayingReceiverRegistered) unregisterReceiver(nowPlayingReceiver)
        try { unregisterReceiver(updateDownloadReceiver) } catch (_: IllegalArgumentException) {}
        tts?.shutdown()
        super.onDestroy()
    }
}