package dev.baechka.hcgateway.domain.usecase

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSleepUseCaseTest {

    @Test
    fun periodCalculationMatchesLocalDateBoundaries() {
        val zoneId = ZoneId.systemDefault()
        val date = LocalDate.of(2026, 8, 20)
        val startMillis = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMillis = date.plusDays(2).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val startTime = Instant.ofEpochMilli(startMillis)
            .atZone(zoneId)
            .toLocalDate()
            .atStartOfDay(zoneId)
            .toInstant()

        val endTime = Instant.ofEpochMilli(endMillis)
            .atZone(zoneId)
            .toLocalDate()
            .plusDays(1)
            .atStartOfDay(zoneId)
            .toInstant()

        assertTrue(startTime.isBefore(endTime))
        assertEquals(date, startTime.atZone(zoneId).toLocalDate())
        assertEquals(date.plusDays(3), endTime.atZone(zoneId).toLocalDate())
    }
}
