package dev.baechka.hcgateway.data.repository

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dev.baechka.hcgateway.data.api.ApiService
import dev.baechka.hcgateway.data.api.model.SleepMetadata
import dev.baechka.hcgateway.data.api.model.SleepSyncItem
import dev.baechka.hcgateway.data.api.model.SyncRequest
import dev.baechka.hcgateway.data.local.SyncPreferences
import java.time.Instant

class SleepRepository(
    private val context: Context,
    private val apiService: ApiService,
    private val syncPreferences: SyncPreferences
) {
    private val awakeStageTypes = setOf(
        SleepSessionRecord.STAGE_TYPE_AWAKE,
        SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
        SleepSessionRecord.STAGE_TYPE_OUT_OF_BED
    )

    private val healthConnectClient by lazy {
        HealthConnectClient.getOrCreate(context)
    }

    suspend fun isHealthConnectAvailable(): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    suspend fun hasPermissions(): Boolean {
        return try {
            val granted = healthConnectClient.permissionController.getGrantedPermissions()
            granted.containsAll(getRequiredReadPermissions())
        } catch (_: Exception) {
            false
        }
    }

    suspend fun isBackgroundReadAvailable(): Boolean {
        return try {
            healthConnectClient.features.getFeatureStatus(
                HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND
            ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        } catch (_: Exception) {
            false
        }
    }

    suspend fun hasBackgroundReadPermission(): Boolean {
        return try {
            if (!isBackgroundReadAvailable()) {
                false
            } else {
                val granted = healthConnectClient.permissionController.getGrantedPermissions()
                granted.contains(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getRequiredReadPermissions(): Set<String> {
        return setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class)
        )
    }

    suspend fun getRequiredAutoSyncPermissions(): Set<String> {
        return if (isBackgroundReadAvailable()) {
            getRequiredReadPermissions() + HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        } else {
            getRequiredReadPermissions()
        }
    }

    suspend fun syncSleepData(startTime: Instant, endTime: Instant): Result<Int> {
        return try {
            val request = ReadRecordsRequest(
                recordType = SleepSessionRecord::class,
                timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
            )

            val response = healthConnectClient.readRecords(request)
            val records = response.records

            if (records.isEmpty()) {
                return Result.success(0)
            }

            if (records.any { !hasDefiniteWakeUp(it, endTime) }) {
                return Result.success(0)
            }

            val sleepItems = records.map { record ->
                SleepSyncItem(
                    metadata = SleepMetadata(
                        id = record.metadata.id,
                        dataOrigin = record.metadata.dataOrigin.packageName
                    ),
                    startTime = record.startTime.toString(),
                    endTime = record.endTime.toString()
                )
            }

            val syncRequest = SyncRequest(data = sleepItems)
            val apiResponse = apiService.syncSleepSession(syncRequest)

            if (apiResponse.isSuccessful) {
                val now = System.currentTimeMillis()
                syncPreferences.saveLastSyncTime(now)
                // Отдельно фиксируем время успешной отправки данных на сервер
                syncPreferences.saveLastSuccessfulUploadTime(now)
                Result.success(records.size)
            } else {
                Result.failure(Exception("Ошибка синхронизации: ${apiResponse.code()}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun getLastSyncTime(): Long? {
        return syncPreferences.getLastSyncTime()
    }

    fun getLastWorkerRunTime(): Long? {
        return syncPreferences.getLastWorkerRunTime()
    }

    fun getLastSuccessfulUploadTime(): Long? {
        return syncPreferences.getLastSuccessfulUploadTime()
    }

    fun isAutoSyncEnabled(): Boolean {
        return syncPreferences.isAutoSyncEnabled()
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        syncPreferences.setAutoSyncEnabled(enabled)
    }

    private fun hasDefiniteWakeUp(record: SleepSessionRecord, syncEndTime: Instant): Boolean {
        if (!record.endTime.isBefore(syncEndTime)) {
            return false
        }

        val lastStage = record.stages.maxByOrNull { it.endTime } ?: return false

        return lastStage.endTime == record.endTime && lastStage.stage in awakeStageTypes
    }
}
