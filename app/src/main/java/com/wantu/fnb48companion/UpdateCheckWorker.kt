package com.wantu.fnb48companion

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class UpdateCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL("https://api.github.com/repos/henriquealvarenga111-design/fnb48-companion/releases/latest")
                .openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Alpha-Connect-Android")
            if (connection.responseCode !in 200..299) return Result.retry()

            val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val tag = release.optString("tag_name")
            val latestBuild = Regex("build-(\\d+)", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return Result.success()
            val info = applicationContext.packageManager.getPackageInfo(applicationContext.packageName, 0)
            val currentBuild = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            if (latestBuild <= currentBuild) return Result.success()

            val prefs = applicationContext.getSharedPreferences("fnb48", Context.MODE_PRIVATE)
            if (prefs.getLong("last_update_notification_build", -1L) != latestBuild) {
                if (showUpdateNotification(release.optString("name").ifBlank { "Nova versão disponível" })) {
                    prefs.edit().putLong("last_update_notification_build", latestBuild).apply()
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            connection?.disconnect()
        }
    }

    private fun showUpdateNotification(version: String): Boolean {
        val context = applicationContext
        val channelId = "app_updates"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Atualizações do Alpha Connect", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Avisos quando uma nova versão do aplicativo estiver disponível."
                }
            )
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(context, 4101, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Atualização disponível")
            .setContentText("Alpha Connect $version já pode ser instalado.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Uma nova versão do Alpha Connect ($version) está disponível. Abra o aplicativo e procure atualizações para baixar."))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(4101, notification)
            return true
        } catch (_: SecurityException) {
            // Android 13+ requires notification permission.
            return false
        }
    }
}
