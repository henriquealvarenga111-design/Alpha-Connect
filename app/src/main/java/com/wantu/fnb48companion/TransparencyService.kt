package com.wantu.fnb48companion

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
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
        return android.app.Notification.Builder(this, "transparency_channel")
            .setContentTitle("Transparência Ativa")
            .setContentText("Escutando ambiente")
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

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            channelIn,
            AudioFormat.ENCODING_PCM_16BIT,
            AudioRecord.getMinBufferSize(sampleRate, channelIn, AudioFormat.ENCODING_PCM_16BIT) * 2
        )

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(channelOut)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioRecord?.startRecording()
        audioTrack?.play()

        processingThread = Thread {
            val buffer = ShortArray(1024)
            val outBuffer = ShortArray(1024)
            val gain = 1.8f

            while (isRunning) {
                val readBytes = audioRecord?.read(outBuffer, 0, buffer.size) ?: 0
                if (readBytes > 0) {
                    for (i in 0 until buffer.size) {
                        val sample = outBuffer[i].toInt() * gain
                        buffer[i] = sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt).toShort()
                    }
                    audioTrack?.write(buffer, 0, buffer.size)
                }
            }

            audioRecord?.stop()
            audioRecord?.release()
            audioTrack?.stop()
            audioTrack?.release()
        }
        processingThread?.start()
    }

    override fun onDestroy() {
        isRunning = false
        processingThread?.join(500)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}