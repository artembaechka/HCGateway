package dev.baechka.hcgateway.data.repository

import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalBodyTemperatureRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.CervicalMucusRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.IntermenstrualBleedingRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.MenstruationFlowRecord
import androidx.health.connect.client.records.MenstruationPeriodRecord
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OvulationTestRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PlannedExerciseSessionRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SexualActivityRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter

import dev.baechka.hcgateway.data.api.ApiService
import dev.baechka.hcgateway.data.api.HealthRecordSerializer
import dev.baechka.hcgateway.data.api.model.SyncRequest
import dev.baechka.hcgateway.data.local.SyncPreferences

@OptIn(ExperimentalMindfulnessSessionApi::class)
class SleepRepository(
    private val context: Context,
    private val apiService: ApiService,
    private val syncPreferences: SyncPreferences
) {
    private val lookbackDuration = Duration.ofDays(30)

    private val streamRecordTypes: Set<KClass<out Record>> = setOf(
        ActiveCaloriesBurnedRecord::class,
        CyclingPedalingCadenceRecord::class,
        DistanceRecord::class,
        ElevationGainedRecord::class,
        FloorsClimbedRecord::class,
        HeartRateRecord::class,
        PowerRecord::class,
        SpeedRecord::class,
        StepsCadenceRecord::class,
        StepsRecord::class,
        TotalCaloriesBurnedRecord::class,
        WheelchairPushesRecord::class
    )

    private val healthConnectClient by lazy {
        HealthConnectClient.getOrCreate(context)
    }

    private val recordDefinitions = listOf(
        RecordDefinition("ActiveCaloriesBurned", ActiveCaloriesBurnedRecord::class),
        RecordDefinition("BasalBodyTemperature", BasalBodyTemperatureRecord::class),
        RecordDefinition("BasalMetabolicRate", BasalMetabolicRateRecord::class),
        RecordDefinition("BloodGlucose", BloodGlucoseRecord::class),
        RecordDefinition("BloodPressure", BloodPressureRecord::class),
        RecordDefinition("BodyFat", BodyFatRecord::class),
        RecordDefinition("BodyTemperature", BodyTemperatureRecord::class),
        RecordDefinition("BodyWaterMass", BodyWaterMassRecord::class),
        RecordDefinition("BoneMass", BoneMassRecord::class),
        RecordDefinition("CervicalMucus", CervicalMucusRecord::class),
        RecordDefinition("CyclingPedalingCadence", CyclingPedalingCadenceRecord::class),
        RecordDefinition("Distance", DistanceRecord::class),
        RecordDefinition("ElevationGained", ElevationGainedRecord::class),
        RecordDefinition("ExerciseSession", ExerciseSessionRecord::class),
        RecordDefinition("FloorsClimbed", FloorsClimbedRecord::class),
        RecordDefinition("HeartRate", HeartRateRecord::class),
        RecordDefinition("HeartRateVariabilityRmssd", HeartRateVariabilityRmssdRecord::class),
        RecordDefinition("Height", HeightRecord::class),
        RecordDefinition("Hydration", HydrationRecord::class),
        RecordDefinition("IntermenstrualBleeding", IntermenstrualBleedingRecord::class),
        RecordDefinition("LeanBodyMass", LeanBodyMassRecord::class),
        RecordDefinition("MenstruationFlow", MenstruationFlowRecord::class),
        RecordDefinition("MenstruationPeriod", MenstruationPeriodRecord::class),
        RecordDefinition(
            "MindfulnessSession",
            MindfulnessSessionRecord::class,
            HealthConnectFeatures.FEATURE_MINDFULNESS_SESSION
        ),
        RecordDefinition("Nutrition", NutritionRecord::class),
        RecordDefinition("OvulationTest", OvulationTestRecord::class),
        RecordDefinition("OxygenSaturation", OxygenSaturationRecord::class),
        RecordDefinition(
            "PlannedExerciseSession",
            PlannedExerciseSessionRecord::class,
            HealthConnectFeatures.FEATURE_PLANNED_EXERCISE
        ),
        RecordDefinition("Power", PowerRecord::class),
        RecordDefinition("RespiratoryRate", RespiratoryRateRecord::class),
        RecordDefinition("RestingHeartRate", RestingHeartRateRecord::class),
        RecordDefinition("SexualActivity", SexualActivityRecord::class),
        RecordDefinition(
            "SkinTemperature",
            SkinTemperatureRecord::class,
            HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE
        ),
        RecordDefinition("SleepSession", SleepSessionRecord::class),
        RecordDefinition("Speed", SpeedRecord::class),
        RecordDefinition("StepsCadence", StepsCadenceRecord::class),
        RecordDefinition("Steps", StepsRecord::class),
        RecordDefinition("TotalCaloriesBurned", TotalCaloriesBurnedRecord::class),
        RecordDefinition("Vo2Max", Vo2MaxRecord::class),
        RecordDefinition("Weight", WeightRecord::class),
        RecordDefinition("WheelchairPushes", WheelchairPushesRecord::class)
    )

    suspend fun isHealthConnectAvailable(): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    suspend fun hasPermissions(): Boolean {
        return try {
            val granted = healthConnectClient.permissionController.getGrantedPermissions()
            val supportedPermissions = getSupportedRecordDefinitions().map {
                HealthPermission.getReadPermission(it.recordType)
            }
            supportedPermissions.any { granted.contains(it) }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun isBackgroundReadAvailable(): Boolean {
        return isFeatureAvailable(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)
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
        val recordPermissions = getSupportedRecordDefinitions()
            .mapTo(mutableSetOf()) { definition ->
                HealthPermission.getReadPermission(definition.recordType)
            }

        return if (isFeatureAvailable(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)) {
            recordPermissions + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
        } else {
            recordPermissions
        }
    }

    suspend fun getRequiredAutoSyncPermissions(): Set<String> {
        return if (isBackgroundReadAvailable()) {
            getRequiredReadPermissions() + HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        } else {
            getRequiredReadPermissions()
        }
    }

    suspend fun syncHealthData(
        startTime: Instant,
        endTime: Instant,
        changedSince: Instant? = null,
        advanceLastSync: Boolean = true
    ): Result<Int> {
        if (!startTime.isBefore(endTime)) {
            return Result.failure(IllegalArgumentException("Начало периода должно быть раньше конца"))
        }

        val grantedPermissions = try {
            healthConnectClient.permissionController.getGrantedPermissions()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        val definitionsToSync = getSupportedRecordDefinitions().filter { definition ->
            grantedPermissions.contains(HealthPermission.getReadPermission(definition.recordType))
        }

        if (definitionsToSync.isEmpty()) {
            return Result.failure(Exception("Нет выданных разрешений для чтения данных"))
        }

        val failedRecordTypes = mutableListOf<String>()
        var syncedRecordCount = 0

        definitionsToSync.forEach { definition ->
            try {
                val effectiveStartTime = if (definition.recordType in streamRecordTypes) {
                    startTime
                } else {
                    minOf(startTime, endTime.minus(lookbackDuration))
                }
                val count = syncRecordType(definition, effectiveStartTime, endTime, changedSince)
                syncedRecordCount += count
            } catch (exception: Exception) {
                val reason = exception.message ?: exception.javaClass.simpleName
                failedRecordTypes += "${definition.apiType}: $reason"
            }
        }

        if (failedRecordTypes.isNotEmpty()) {
            return Result.failure(
                Exception(
                    "Не удалось синхронизировать: ${failedRecordTypes.joinToString()}"
                )
            )
        }

        if (advanceLastSync) {
            syncPreferences.saveLastSyncTime(endTime.toEpochMilli())
        }
        if (syncedRecordCount > 0) {
            syncPreferences.saveLastSuccessfulUploadTime(System.currentTimeMillis())
        }

        return Result.success(syncedRecordCount)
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

    @Suppress("UNCHECKED_CAST")
    private suspend fun syncRecordType(
        definition: RecordDefinition,
        startTime: Instant,
        endTime: Instant,
        changedSince: Instant?
    ): Int {
        val recordType = definition.recordType as KClass<Record>
        var pageToken: String? = null
        var syncedRecordCount = 0

        do {
            val response = healthConnectClient.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
                    pageSize = READ_PAGE_SIZE,
                    pageToken = pageToken
                )
            )

            val records = response.records.filter { record ->
                changedSince == null || !record.metadata.lastModifiedTime.isBefore(changedSince)
            }
            if (records.isNotEmpty()) {
                val syncRequest = SyncRequest(
                    data = records.map(HealthRecordSerializer::serialize)
                )
                val apiResponse = apiService.syncRecords(definition.apiType, syncRequest)

                if (!apiResponse.isSuccessful) {
                    throw Exception("сервер вернул HTTP ${apiResponse.code()}")
                }

                syncedRecordCount += records.size
            }

            pageToken = response.pageToken
        } while (pageToken != null)

        return syncedRecordCount
    }

    private fun getSupportedRecordDefinitions(): List<RecordDefinition> {
        return recordDefinitions.filter { definition ->
            definition.requiredFeature?.let(::isFeatureAvailable) ?: true
        }
    }

    private fun isFeatureAvailable(feature: Int): Boolean {
        return try {
            healthConnectClient.features.getFeatureStatus(feature) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        } catch (_: Exception) {
            false
        }
    }

    private data class RecordDefinition(
        val apiType: String,
        val recordType: KClass<out Record>,
        val requiredFeature: Int? = null
    )

    private companion object {
        const val READ_PAGE_SIZE = 500
    }
}
