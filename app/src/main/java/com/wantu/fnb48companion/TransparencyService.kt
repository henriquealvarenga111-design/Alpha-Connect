package com.wantu.fnb48companion

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.IBinder
import androidx.core.content.ContextCompat

class TransparencyService : Service() {
    @Volatile private var isRunning = false
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var processingThread: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isRunning) {
            isRunning = true
            startForeground(101, buildSelfNotification())
            startAudioStream()
        }
        return START_NOT_STICKY
    }

    private fun buildSelfNotification(): android.app.Notification {
        val channelId = "transparency_channel"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val manager = getSystemService(android.app.NotificationManager::class.java)
            manager.createNotificationChannel(
                android.app.NotificationChannel(channelId, "Modo transparência", android.app.NotificationManager.IMPORTANCE_LOW)
            )
        }
        return android.app.Notification.Builder(this, channelId)
            .setContentTitle("Transparência")
            .setContentText("Serviço de áudio")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
    }

    private fun startAudioStream() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }
        val sampleRate = 44100
        val channelIn = AudioFormat.CHANNEL_IN_MONO
        val channelOut = AudioFormat.CHANNEL_OUT_MONO
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelIn, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) {
            stopSelf()
            return
        }
        audioRecord = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, channelIn,
            AudioFormat.ENCODING_PCM_16BIT, minBuffer * 2)
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(channelOut).build())
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(minBuffer * 2).build()

        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val bluetoothOutput = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        if (bluetoothOutput != null) audioTrack?.preferredDevice = bluetoothOutput
        audioTrack?.setVolume(1.0f)
        audioRecord?.startRecording()
        audioTrack?.play()
        processingThread = Thread {
            val input = ShortArray(1024)
            val output = ShortArray(1024)
            val gain = 2.2f
            while (isRunning) {
                val count = try { audioRecord?.read(input, 0, input.size) ?: 0 } catch (_: Exception) { -1 }
                if (count > 0) {
                    for (i in 0 until count) {
                        output[i] = (input[i].toInt() * gain)
                            .coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()
                    }
                    audioTrack?.write(output, 0, count)
                } else if (count < 0) {
                    isRunning = false
                }
            }
            releaseAudio()
            stopSelf()
        }.also { it.start() }
    }

    private fun releaseAudio() {
        try { audioRecord?.stop() } catch (_: Exception) {}
        audioRecord?.release()
        audioRecord = null
        try { audioTrack?.stop() } catch (_: Exception) {}
        audioTrack?.release()
        audioTrack = null
    }

    override fun onDestroy() {
        isRunning = false
        processingThread?.join(500)
        releaseAudio()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}