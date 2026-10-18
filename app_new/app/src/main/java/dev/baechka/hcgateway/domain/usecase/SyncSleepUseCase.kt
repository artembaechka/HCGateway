package dev.baechka.hcgateway.domain.usecase

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

import dev.baechka.hcgateway.data.repository.SleepRepository

class SyncSleepUseCase(
    private val sleepRepository: SleepRepository
) {
    suspend fun syncRecent(): Result<Int> {
        val lastSync = sleepRepository.getLastSyncTime()
        val startTime = if (lastSync != null) {
            Instant.ofEpochMilli(lastSync)
        } else {
            Instant.now().minus(30, ChronoUnit.DAYS)
        }
        val endTime = Instant.now()

        return sleepRepository.syncHealthData(startTime, endTime, lastSync?.let(Instant::ofEpochMilli))
    }

    suspend fun syncPeriod(startDate: Long, endDate: Long): Result<Int> {
        val zoneId = ZoneId.systemDefault()
        val startTime = Instant.ofEpochMilli(startDate)
            .atZone(zoneId)
            .toLocalDate()
            .atStartOfDay(zoneId)
            .toInstant()

        val endTime = Instant.ofEpochMilli(endDate)
            .atZone(zoneId)
            .toLocalDate()
            .plusDays(1)
            .atStartOfDay(zoneId)
            .toInstant()

        return sleepRepository.syncHealthData(startTime, endTime, advanceLastSync = false)
    }
}
