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
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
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
    private lateinit var batteryText: TextView
    private lateinit var lastSeenText: TextView
    private lateinit var connectionDetails: TextView
    private lateinit var usageStats: TextView
    private lateinit var historyText: TextView
    private lateinit var diagnosticText: TextView
    private lateinit var toggleNotifReader: ToggleButton
    private lateinit var checkReadApp: CheckBox
    private lateinit var checkReadMessage: CheckBox
    private lateinit var speechRate: SeekBar
    private lateinit var speechRateLabel: TextView
    private lateinit var btnSpeakBattery: Button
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
                    batteryText.text = "Indisponível"
                    registerConnection(true, device?.name ?: "Dispositivo Bluetooth")
                    speak("Fone conectado")
                    refreshDashboard()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    btStatus.text = "Fone desconectado"
                    batteryText.text = "Indisponível"
                    registerConnection(false, "FN-B48")
                    prefs.edit().putLong("last_disconnect", System.currentTimeMillis()).apply()
                    speak("Fone desconectado")
                    refreshDashboard()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btStatus = findViewById(R.id.btStatus)
        batteryText = findViewById(R.id.batteryText)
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
        btnSpeakBattery = findViewById(R.id.btnSpeakBattery)
        btnPrevious = findViewById(R.id.btnPrevious)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNext = findViewById(R.id.btnNext)
        btnTestNotification = findViewById(R.id.btnTestNotification)
        btnDiagnostics = findViewById(R.id.btnDiagnostics)

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("pt", "BR"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        btnSpeakBattery.setOnClickListener { speak("O nível de bateria do FN-B48 não está disponível pelo Android.") }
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
        batteryText.text = "Indisponível"
        registerBluetoothReceiver()
        checkPermissions()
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
            batteryText.text = "Indisponível"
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
            batteryText.text = "Indisponível"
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
        val total = prefs.getLong("total_connected_ms", 0L) +
            (System.currentTimeMillis() - prefs.getLong("active_session_start", 0L)).coerceAtLeast(0L)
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
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fnb48")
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