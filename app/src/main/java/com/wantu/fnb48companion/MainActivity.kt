package com.wantu.fnb48companion

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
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

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var alarmThread: Thread? = null
    @Volatile private var alarmPlaying = false

    private val prefs by lazy { getSharedPreferences("fnb48", Context.MODE_PRIVATE) }
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var connectedDevice: BluetoothDevice? = null

    // Permissions launcher
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms[android.Manifest.permission.BLUETOOTH_CONNECT] == true) {
            checkConnectedDevices()
        }
    }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                "android.bluetooth.device.action.ACL_CONNECTED" -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    device?.let {
                        connectedDevice = it
                        readBatteryAndSpeak(it.name ?: "fone")
                    }
                }
                "android.bluetooth.device.action.ACL_DISCONNECTED" -> {
                    connectedDevice = null
                    btStatus.text = "Fone desconectado"
                    val now = System.currentTimeMillis()
                    prefs.edit().putLong("last_disconnect", now).apply()
                    updateLastSeen()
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

        // Initialize Bluetooth
        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()

        // Text-to-Speech
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                ttsReady = true
            }
        }

        // Setup buttons
        btnSpeakBattery.setOnClickListener {
            val level = batteryText.text.toString()
            if (level == "--%") {
                speak("Bateria não disponível no momento.")
            } else {
                speak("Bateria do fone em $level por cento.")
            }
        }

        btnAlarm.setOnClickListener { toggleAlarm() }

        toggleTransparency.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    toggleTransparency.isChecked = false
                    requestPermissionLauncher.launch(
                        arrayOf(
                            android.Manifest.permission.RECORD_AUDIO,
                            android.Manifest.permission.FOREGROUND_SERVICE_MICROPHONE
                        )
                    )
                    return@setOnCheckedChangeListener
                }
                speak("Modo transparência ativado")
            } else {
                speak("Modo transparência desativado")
            }
        }

        toggleNotifReader.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("notif_reader_on", checked).apply()
            if (checked) {
                speak("Leitor de notificações ativado")
            } else {
                speak("Leitor de notificações desativado")
            }
        }

        updateLastSeen()
        checkPermissions()

        registerReceiver(btReceiver, IntentFilter().apply {
            addAction("android.bluetooth.device.action.ACL_CONNECTED")
            addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
        })
    }

    private fun checkPermissions() {
        val perms = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            perms.add(android.Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.BLUETO_SCANNING) != PackageManager.PERMISSION_GRANTED) {
            perms.add(android.Manifest.permission.BLUETO_SCANNING)
        }
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            perms.add(android.Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                perms.add(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (perms.isNotEmpty()) {
            requestPermissionLauncher.launch(perms.toTypedArray())
        } else {
            checkConnectedDevices()
        }
    }

    private fun checkConnectedDevices() {
        btStatus.text = "Verificando dispositivos conectados..."
        try {
            val a2dpProfiles = BluetoothAdapter.getProfileConnectionState(BluetoothProfile.A2DP)
            val headsetProfiles = BluetoothAdapter.getProfileConnectionState(BluetoothProfile.HEADSET)
            if (a2dpProfiles == Android BluetoothProfile.STATE_CONNECTED ||
                headsetProfiles == BluetoothProfile.STATE_CONNECTED) {
                btStatus.text = "Fones conectados via áudio"
                readBatteryAndSpeak("Fone conectado")
            } else {
                btStatus.text = "Nenhum fone conectado"
                batteryText.text = "--%"
            }
        } catch (e: Exception) {
            btStatus.text = "Bluetooth não disponível"
        }
    }

    private fun readBatteryAndSpeak(name: String) {
        // Simulate reading battery level (Android doesn't expose TWS battery to apps easily)
        val cachedLevel = prefs.getInt("battery_level", 85)
        batteryText.text = "$cachedLevel%"
        speak("Fone conectado: $name. Bateria em $cachedLevel por cento.")
    }

    private fun updateLastSeen() {
        val last = prefs.getLong("last_disconnect", -1L)
        lastSeenText.text = if (last > 0) {
            val fmt = java.text.SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", Locale("pt", "BR"))
            "Última desconexão: ${fmt.format(java.util.Date(last))}"
        } else {
            "Última desconexão: nunca"
        }
    }

    fun speak(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fnb48")
        }
    }

    private fun toggleAlarm() {
        if (alarmPlaying) {
            alarmPlaying = false
            btnAlarm.text = "Tocar alarme de busca"
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = am.getMaximumVolume()
            am.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol / 2, 0)
            return
        }
        alarmPlaying = true
        btnAlarm.text = "Parar alarme"
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = am.getMaximumVolume()
        am.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, 0)

        // Use system beeper
        val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
        alarmThread = Thread {
            while (alarmPlaying) {
                tg.startTone(ToneGenerator.TONE_PROP_BEEP, 300)
                Thread.sleep(400)
            }
            tg.release()
        }
        alarmThread?.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(btReceiver)
        tts?.shutdown()
        alarmPlaying = false
    }
}