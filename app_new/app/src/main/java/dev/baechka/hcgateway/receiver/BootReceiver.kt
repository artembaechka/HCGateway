package dev.baechka.hcgateway.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.baechka.hcgateway.data.local.SyncPreferences
import dev.baechka.hcgateway.notification.NotificationHelper
import dev.baechka.hcgateway.worker.SyncScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val syncPreferences = SyncPreferences(context.applicationContext)
            if (syncPreferences.isAutoSyncEnabled()) {
                NotificationHelper.createChannel(context.applicationContext)
                // Запускаем WorkManager-задачу для периодической синхронизации
                SyncScheduler.schedule(context.applicationContext)
                // Показываем постоянное уведомление через обычный NotificationManager
                NotificationHelper.show(context.applicationContext)
            }
        }
    }
}
