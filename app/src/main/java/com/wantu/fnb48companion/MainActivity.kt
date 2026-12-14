package com.wantu.fnb48companion

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.CompoundButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        private lateinit var btnPrevious: Button
    private lateinit var btnPlayPause: Button
    private lateinit var btnNext: Button
    private lateinit var btnTestNotification: Button
    private lateinit var btnDiagnostics: Button

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var receiverRegistered = false
    private val prefs by lazy { getSharedPreferences("fnb48", Context.MODE_PRIVATE) }
    private var bluetoothAdapter: BluetoothAdapter? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { checkConnectedDevices() }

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

    override fun onCreate(savedInstanceState: Bundle?) {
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
        btnTestNotification = findViewById(R.id.btnTestNotification)
        btnDiagnostics = findViewById(R.id.btnDiagnostics)

        // Monta a navegação somente depois de inicializar todas as views usadas por ela.
        installTabNavigation()

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("pt", "BR"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        btnPrevious.setOnClickListener { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        btnPlayPause.setOnClickListener { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        btnNext.setOnClickListener { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }
        btnTestNotification.setOnClickListener { speak("Este é um teste do leitor de notificações do FN-B48 Companion.") }
        btnDiagnostics.setOnClickListener { runDiagnostics() }

        toggleNotifReader.isChecked = prefs.getBoolean("notif_reader_on", false) &&
            NotificationReaderService.isListenerEnabled(this)
        toggleNotifReader.setOnCheckedChangeListener { button, checked ->
            if (checked && !NotificationReaderService.isListenerEnabled(this)) {
                button.isChecked = false
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                Toast.makeText(this, "Autorize o FN-B48 Companion em Acesso às notificações.", Toast.LENGTH_LONG).show()
            } else {
                prefs.edit().putBoolean("notif_reader_on", checked).apply()
                speak(if (checked) "Leitor de notificações ativado" else "Leitor de notificações desativado")
            }
        }

        checkReadApp.isChecked = prefs.getBoolean("reader_announce_app", true)
        checkReadMessage.isChecked = prefs.getBoolean("reader_announce_message", true)
        checkReadApp.setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("reader_announce_app", checked).apply() }
        checkReadMessage.setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("reader_announce_message", checked).apply() }
        speechRate.progress = prefs.getInt("reader_speed", 10).coerceIn(5, 20) - 5
        updateSpeechRateLabel()
        speechRate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val rate = progress + 5
                prefs.edit().putInt("reader_speed", rate).apply()
                updateSpeechRateLabel()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        updateLastSeen()
        refreshDashboard()
        registerBluetoothReceiver()
        checkPermissions()
    }

    private fun installTabNavigation() {
        val content = findViewById<FrameLayout>(android.R.id.content)
        val home = content.getChildAt(0) as View
        content.removeAllViews()

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.rgb(244, 245, 247))
        }
        val pages = FrameLayout(this)
        shell.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        pages.addView(home, FrameLayout.LayoutParams(-1, -1))

        fun pageScroll(): Pair<android.widget.ScrollView, LinearLayout> {
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(24, 28, 24, 28)
            }
            val scroll = android.widget.ScrollView(this).apply {
                isFillViewport = true
                visibility = View.GONE
                addView(column, android.widget.FrameLayout.LayoutParams(-1, -2))
            }
            pages.addView(scroll, FrameLayout.LayoutParams(-1, -1))
            return scroll to column
        }
        val (statsScroll, statsPage) = pageScroll()
        val (settingsScroll, settingsPage) = pageScroll()

        fun heading(parent: LinearLayout, title: String, subtitle: String) {
            parent.addView(TextView(this).apply {
                text = title; textSize = 29f
                setTextColor(android.graphics.Color.rgb(23, 33, 43))
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            parent.addView(TextView(this).apply {
                text = subtitle; textSize = 14f
                setTextColor(android.graphics.Color.rgb(83, 97, 113))
                setPadding(0, 6, 0, 22)
            })
        }
        fun card(parent: LinearLayout, title: String, value: String): TextView {
            val materialCard = com.google.android.material.card.MaterialCardView(this).apply {
                radius = 22f; cardElevation = 0f
                setCardBackgroundColor(android.graphics.Color.WHITE)
                strokeWidth = 1
                strokeColor = android.graphics.Color.rgb(217, 222, 229)
            }
            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(20, 18, 20, 18)
            }
            inner.addView(TextView(this).apply {
                text = title.uppercase(Locale.ROOT); textSize = 12f
                setTextColor(android.graphics.Color.rgb(83, 97, 113))
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            val valueView = TextView(this).apply {
                text = value; textSize = 16f
                setTextColor(android.graphics.Color.rgb(23, 33, 43))
                setPadding(0, 10, 0, 0)
            }
            inner.addView(valueView)
            materialCard.addView(inner)
            parent.addView(materialCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 14 })
            return valueView
        }

        heading(statsPage, "Sua atividade", "Acompanhe o uso e o estado da conexão Bluetooth.")
        val statUsage = card(statsPage, "Tempo conectado", usageStats.text.toString())
        val statHistory = card(statsPage, "Histórico de conexão", historyText.text.toString())
        val statDiagnostics = card(statsPage, "Diagnóstico do dispositivo", diagnosticText.text.toString())
        val refreshButton = com.google.android.material.button.MaterialButton(this).apply {
            text = "Atualizar atividade"; isAllCaps = false
            setOnClickListener {
                refreshDashboard()
                statUsage.text = usageStats.text
                statHistory.text = historyText.text
                statDiagnostics.text = diagnosticText.text
            }
        }
        statsPage.addView(refreshButton, LinearLayout.LayoutParams(-1, -2))

        heading(settingsPage, "Configurações", "Ajuste os recursos do aplicativo.")
        fun settingCard(title: String, description: String, key: String, default: Boolean,
                        onChanged: ((Boolean) -> Unit)? = null) {
            val item = com.google.android.material.card.MaterialCardView(this).apply {
                radius = 18f; cardElevation = 0f
                setCardBackgroundColor(android.graphics.Color.WHITE)
                strokeWidth = 1
                strokeColor = android.graphics.Color.rgb(217, 222, 229)
            }
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 12, 16, 12)
            }
            val sw = com.google.android.material.materialswitch.MaterialSwitch(this).apply {
                text = title; textSize = 15f
                setTextColor(android.graphics.Color.rgb(23, 33, 43))
                isChecked = prefs.getBoolean(key, default)
                setOnCheckedChangeListener { button, checked ->
                    if (key == "notif_reader_on" && checked && !NotificationReaderService.isListenerEnabled(this@MainActivity)) {
                        button.isChecked = false
                        prefs.edit().putBoolean(key, false).apply()
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        Toast.makeText(this@MainActivity, "Autorize o acesso às notificações.", Toast.LENGTH_LONG).show()
                    } else {
                        prefs.edit().putBoolean(key, checked).apply()
                        onChanged?.invoke(checked)
                        if (key == "notif_reader_on" && ::toggleNotifReader.isInitialized)
                            toggleNotifReader.isChecked = checked
                        if (key == "reader_announce_app" && ::checkReadApp.isInitialized)
                            checkReadApp.isChecked = checked
                        if (key == "reader_announce_message" && ::checkReadMessage.isInitialized)
                            checkReadMessage.isChecked = checked
                    }
                }
            }
            box.addView(sw)
            box.addView(TextView(this).apply {
                text = description; textSize = 12f
                setTextColor(android.graphics.Color.rgb(83, 97, 113))
                setPadding(0, 2, 0, 0)
            })
            item.addView(box)
            settingsPage.addView(item, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 })
        }
        settingCard("Leitor de notificações", "Lê notificações em voz alta quando o fone está conectado.", "notif_reader_on", false)
        settingCard("Anunciar nome do aplicativo", "Informa de qual aplicativo veio a notificação.", "reader_announce_app", true)
        settingCard("Ler conteúdo da mensagem", "Inclui o texto da mensagem na leitura.", "reader_announce_message", true)
        settingCard("Aviso por voz ao conectar", "Fala quando o fone é conectado. A desconexão permanece silenciosa.", "connection_voice_alerts", true)
        settingCard("Ignorar notificações de mídia", "Evita ler controles e cartões de reprodução.", "ignore_media_notifications", true)

        val rateLabel = TextView(this).apply {
            text = "Velocidade da fala"; textSize = 16f
            setTextColor(android.graphics.Color.rgb(23, 33, 43))
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(2, 14, 0, 4)
        }
        settingsPage.addView(rateLabel)
        val rate = SeekBar(this).apply {
            max = 15
            progress = prefs.getInt("reader_speed", 10).coerceIn(5, 20) - 5
            progressTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(38, 56, 74))
            thumbTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(38, 56, 74))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    prefs.edit().putInt("reader_speed", p + 5).apply()
                    if (::speechRate.isInitialized) speechRate.progress = p
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        settingsPage.addView(rate, LinearLayout.LayoutParams(-1, -2))
        fun actionButton(label: String, action: () -> Unit) {
            settingsPage.addView(com.google.android.material.button.MaterialButton(this).apply {
                text = label; isAllCaps = false; setOnClickListener { action() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        }
        actionButton("Permissão de acesso às notificações") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        actionButton("Configurações de Bluetooth") {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
        actionButton("Executar diagnóstico") {
            runDiagnostics()
            statDiagnostics.text = diagnosticText.text
            Toast.makeText(this, "Diagnóstico atualizado na aba Atividade.", Toast.LENGTH_SHORT).show()
        }
        actionButton("Zerar histórico e estatísticas") {
            prefs.edit().putLong("total_connected_ms", 0L).putInt("connection_count", 0)
                .putLong("active_session_start", 0L).putString("connection_history", "[]").apply()
            refreshDashboard()
            statUsage.text = usageStats.text
            statHistory.text = historyText.text
            Toast.makeText(this, "Histórico zerado.", Toast.LENGTH_SHORT).show()
        }

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(android.graphics.Color.WHITE)
            elevation = 10f
        }
        val buttons = mutableListOf<LinearLayout>()
        val labels = listOf("Início", "Atividade", "Ajustes")
        val glyphs = listOf("⌂", "◷", "⚙")
        fun selectTab(index: Int) {
            home.visibility = if (index == 0) View.VISIBLE else View.GONE
            statsScroll.visibility = if (index == 1) View.VISIBLE else View.GONE
            settingsScroll.visibility = if (index == 2) View.VISIBLE else View.GONE
            buttons.forEachIndexed { i, button ->
                val color = if (i == index) android.graphics.Color.rgb(38, 56, 74)
                    else android.graphics.Color.rgb(145, 153, 163)
                (button.getChildAt(0) as TextView).setTextColor(color)
                (button.getChildAt(1) as TextView).setTextColor(color)
                button.alpha = if (i == index) 1f else 0.72f
            }
            if (index == 1) {
                refreshDashboard()
                statUsage.text = usageStats.text
                statHistory.text = historyText.text
                statDiagnostics.text = diagnosticText.text
            }
        }
        labels.forEachIndexed { i, label ->
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(4, 7, 4, 6)
                addView(TextView(this@MainActivity).apply {
                    text = glyphs[i]; textSize = 22f; gravity = Gravity.CENTER
                    setTextColor(android.graphics.Color.GRAY)
                })
                addView(TextView(this@MainActivity).apply {
                    text = label; textSize = 11f; gravity = Gravity.CENTER
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(android.graphics.Color.GRAY)
                })
                setOnClickListener { selectTab(i) }
            }
            buttons.add(tab)
            nav.addView(tab, LinearLayout.LayoutParams(0, 62, 1f))
        }
        shell.addView(nav, LinearLayout.LayoutParams(-1, 62))
        content.addView(shell)
        selectTab(0)
    }

    private fun updateSpeechRateLabel() {
        speechRateLabel.text = "Velocidade da voz: ${((speechRate.progress + 5) / 10f).let { String.format(Locale.getDefault(), "%.1fx", it) }}"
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
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray()) else checkConnectedDevices()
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
        Toast.makeText(this, "Diagnóstico concluído", Toast.LENGTH_SHORT).show()
    }

    private fun speak(text: String) {
        if (ttsReady) {
            val rate = prefs.getInt("reader_speed", 10).coerceIn(5, 20) / 10f
            tts?.setSpeechRate(rate)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fnb48")
        }
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun onResume() {
        super.onResume()
        if (::toggleNotifReader.isInitialized) {
            val enabled = NotificationReaderService.isListenerEnabled(this)
            toggleNotifReader.isChecked = enabled && prefs.getBoolean("notif_reader_on", false)
        }
        if (::btStatus.isInitialized) checkConnectedDevices()
        refreshDashboard()
    }

    override fun onDestroy() {
        if (receiverRegistered) unregisterReceiver(btReceiver)
        tts?.shutdown()
        super.onDestroy()
    }
}