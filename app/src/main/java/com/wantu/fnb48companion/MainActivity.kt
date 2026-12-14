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
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.KeyEvent
import android.Manifest.permission.RECORD_AUDIO
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var btStatus: TextView
    private lateinit var batteryText: TextView
    private lateinit var lastSeenText: TextView
    private lateinit var toggleTransparency: ToggleButton
    private lateinit var toggleNotifReader: ToggleButton
    private lateinit var btnSpeakBattery: Button
    private lateinit var btnAlarm: Button
    private lateinit var btnPrevious: Button
    private lateinit var btnPlayPause: Button
    private lateinit var btnNext: Button
    private lateinit var btnTestNotification: Button

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var alarmThread: Thread? = null
    @Volatile private var alarmPlaying = false
    private var receiverRegistered = false

    private val prefs by lazy { getSharedPreferences("fnb48", Context.MODE_PRIVATE) }
    private var bluetoothAdapter: BluetoothAdapter? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { checkConnectedDevices() }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startTransparency()
        else {
            toggleTransparency.isChecked = false
            Toast.makeText(this, "Permissão de microfone necessária para o áudio ambiente.", Toast.LENGTH_LONG).show()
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
                    btStatus.text = device?.name?.let { "$it conectado" } ?: "Fone conectado"
                    batteryText.text = "Indisponível"
                    if (Build.VERSION.SDK_INT >= 33 && device != null) {
                        try {
                            val level = device.batteryLevel
                            if (level in 0..100) {
                                prefs.edit().putInt("battery_level", level).apply()
                                batteryText.text = "$level%"
                            }
                        } catch (_: SecurityException) {
                            batteryText.text = "Permissão Bluetooth necessária"
                        }
                    }
                    speak("Fone conectado")
                    updateLastSeen()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    btStatus.text = "Fone desconectado"
                    batteryText.text = "Desconectado"
                    prefs.edit().remove("battery_level").putLong("last_disconnect", System.currentTimeMillis()).apply()
                    updateLastSeen()
                    speak("Fone desconectado")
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
        toggleTransparency = findViewById(R.id.toggleTransparency)
        toggleNotifReader = findViewById(R.id.toggleNotifReader)
        btnSpeakBattery = findViewById(R.id.btnSpeakBattery)
        btnAlarm = findViewById(R.id.btnAlarm)
        btnPrevious = findViewById(R.id.btnPrevious)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNext = findViewById(R.id.btnNext)
        btnTestNotification = findViewById(R.id.btnTestNotification)

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("pt", "BR"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        btnSpeakBattery.setOnClickListener {
            val level = prefs.getInt("battery_level", -1)
            if (level in 0..100) speak("A bateria do fone está em $level por cento.")
            else speak("O nível de bateria do fone não está disponível pelo Android.")
        }
        btnAlarm.setOnClickListener { toggleAlarm() }
        btnPrevious.setOnClickListener { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        btnPlayPause.setOnClickListener { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        btnNext.setOnClickListener { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }
        btnTestNotification.setOnClickListener { speak("Este é um teste do leitor de notificações do FN-B48 Companion.") }

        toggleTransparency.isChecked = false
        toggleTransparency.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (ContextCompat.checkSelfPermission(this, RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startTransparency()
                } else {
                    micPermissionLauncher.launch(RECORD_AUDIO)
                }
            } else {
                stopService(Intent(this, TransparencyService::class.java))
            }
        }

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

        updateLastSeen()
        val savedBattery = prefs.getInt("battery_level", -1)
        batteryText.text = if (savedBattery in 0..100) "$savedBattery%" else "Indisponível"
        registerBluetoothReceiver()
        checkPermissions()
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
            return
        }
        try {
            val a2dp = adapter.getProfileConnectionState(BluetoothProfile.A2DP)
            val headset = adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
            val connected = a2dp == BluetoothProfile.STATE_CONNECTED || headset == BluetoothProfile.STATE_CONNECTED
            btStatus.text = if (connected) "Fone conectado via Bluetooth" else "Nenhum fone conectado"
            if (!connected) batteryText.text = "Indisponível"
        } catch (_: SecurityException) {
            btStatus.text = "Permissão Bluetooth necessária"
        }
    }

    private fun startTransparency() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, TransparencyService::class.java))
            Toast.makeText(this, "Áudio ambiente iniciado. Use volume baixo no primeiro teste.", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            toggleTransparency.isChecked = false
            Toast.makeText(this, "Não foi possível iniciar o áudio ambiente.", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateLastSeen() {
        val last = prefs.getLong("last_disconnect", -1L)
        lastSeenText.text = if (last > 0) {
            val fmt = java.text.SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", Locale("pt", "BR"))
            "Última desconexão: ${fmt.format(java.util.Date(last))}"
        } else "Última desconexão: nunca"
    }

    private fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fnb48")
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun toggleAlarm() {
        if (alarmPlaying) {
            alarmPlaying = false
            btnAlarm.text = "Tocar alarme de busca"
            return
        }
        alarmPlaying = true
        btnAlarm.text = "Parar alarme"
        alarmThread = Thread {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            try {
                while (alarmPlaying) {
                    tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 450)
                    Thread.sleep(650)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                tone.release()
                runOnUiThread { btnAlarm.text = "Tocar alarme de busca" }
            }
        }.also { it.start() }
    }

    override fun onResume() {
        super.onResume()
        if (::toggleNotifReader.isInitialized) {
            val enabled = NotificationReaderService.isListenerEnabled(this)
            toggleNotifReader.isChecked = enabled && prefs.getBoolean("notif_reader_on", false)
        }
        if (::btStatus.isInitialized) checkConnectedDevices()
    }

    override fun onDestroy() {
        alarmPlaying = false
        if (receiverRegistered) unregisterReceiver(btReceiver)
        tts?.shutdown()
        super.onDestroy()
    }
}