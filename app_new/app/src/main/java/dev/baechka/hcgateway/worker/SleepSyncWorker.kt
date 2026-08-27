package dev.baechka.hcgateway.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

import dev.baechka.hcgateway.di.AppModule
import dev.baechka.hcgateway.notification.NotificationHelper

class SleepSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Фиксируем фактическое время срабатывания таймера
        val syncPrefs = AppModule.provideSyncPreferences(applicationContext)
        syncPrefs.saveLastWorkerRunTime(System.currentTimeMillis())

        return try {
            val sleepRepository = AppModule.provideSleepRepository(applicationContext)
            if (!sleepRepository.hasPermissions() || !sleepRepository.hasBackgroundReadPermission()) {
                sleepRepository.setAutoSyncEnabled(false)
                NotificationHelper.hide(applicationContext)
                return Result.failure()
            }

            val syncSleepUseCase = AppModule.provideSyncSleepUseCase(applicationContext)

            val result = syncSleepUseCase.syncRecent()

            result.fold(
                onSuccess = {
                    // Обновляем постоянное уведомление с актуальными временами
                    NotificationHelper.show(applicationContext)
                    Result.success()
                },
                onFailure = { Result.retry() }
            )
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
