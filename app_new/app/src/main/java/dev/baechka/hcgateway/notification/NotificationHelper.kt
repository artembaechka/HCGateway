package dev.baechka.hcgateway.notification

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

import dev.baechka.hcgateway.MainActivity
import dev.baechka.hcgateway.R
import dev.baechka.hcgateway.data.local.SyncPreferences

object NotificationHelper {

    private const val CHANNEL_ID = "sleep_sync_status"
    private const val NOTIFICATION_ID = 1001

    // Создаём канал один раз при старте приложения
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Статус синхронизации",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Показывает, когда последний раз проверялись и отправлялись данные Health Connect"
                setShowBadge(false)
            }
            manager(context).createNotificationChannel(channel)
        }
    }

    // Показать или обновить постоянное уведомление
    fun show(context: Context) {
        val syncPrefs = SyncPreferences(context.applicationContext)
        val formatter = DateTimeFormatter
            .ofPattern("dd.MM.yyyy HH:mm")
            .withZone(ZoneId.systemDefault())

        val workerRunTime = syncPrefs.getLastWorkerRunTime()
        val uploadTime = syncPrefs.getLastSuccessfulUploadTime()

        val checkLine = if (workerRunTime != null) {
            "Проверка: ${formatter.format(Instant.ofEpochMilli(workerRunTime))}"
        } else {
            "Проверка: ещё не выполнялась"
        }

        val uploadLine = if (uploadTime != null) {
            "Отправка: ${formatter.format(Instant.ofEpochMilli(uploadTime))}"
        } else {
            "Отправка: ещё не было"
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("Health Sync активен")
            .setContentText(checkLine)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$checkLine\n$uploadLine")
            )
            .setSmallIcon(R.drawable.ic_stat_health_sync)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        manager(context).notify(NOTIFICATION_ID, notification)
    }

    // Скрыть уведомление (при выключении автосинха)
    fun hide(context: Context) {
        manager(context).cancel(NOTIFICATION_ID)
    }

    private fun manager(context: Context): NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
}
