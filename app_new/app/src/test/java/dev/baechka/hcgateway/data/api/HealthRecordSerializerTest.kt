package dev.baechka.hcgateway.data.api

import java.time.Instant
import java.time.ZoneOffset

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass

import org.junit.Assert.assertEquals
import org.junit.Test

class HealthRecordSerializerTest {
    private val startTime = Instant.parse("2026-08-20T00:00:00Z")
    private val endTime = Instant.parse("2026-08-20T01:00:00Z")
    private val metadata = Metadata.autoRecorded(
        Device(
            type = Device.TYPE_WATCH,
            manufacturer = "Test",
            model = "Watch"
        )
    )

    @Test
    fun serializeIntervalRecordUsesApiCompatibleTimesAndUnits() {
        val record = ActiveCaloriesBurnedRecord(
            startTime = startTime,
            startZoneOffset = ZoneOffset.UTC,
            endTime = endTime,
            endZoneOffset = ZoneOffset.UTC,
            energy = Energy.kilocalories(42.0),
            metadata = metadata
        )

        val json = HealthRecordSerializer.serialize(record)

        assertEquals(startTime.toString(), json["startTime"].asString)
        assertEquals(endTime.toString(), json["endTime"].asString)
        assertEquals(42.0, json["energy"].asJsonObject["inKilocalories"].asDouble, 0.0)
        assertEquals(
            metadata.dataOrigin.packageName,
            json["metadata"].asJsonObject["dataOrigin"].asString
        )
    }

    @Test
    fun serializeSeriesRecordUsesIsoTimesForSamples() {
        val record = HeartRateRecord(
            startTime = startTime,
            startZoneOffset = ZoneOffset.UTC,
            endTime = endTime,
            endZoneOffset = ZoneOffset.UTC,
            samples = listOf(HeartRateRecord.Sample(startTime, 60)),
            metadata = metadata
        )

        val json = HealthRecordSerializer.serialize(record)

        assertEquals(
            startTime.toString(),
            json["samples"].asJsonArray[0].asJsonObject["time"].asString
        )
        assertEquals(
            60,
            json["samples"].asJsonArray[0].asJsonObject["beatsPerMinute"].asLong
        )
    }

    @Test
    fun serializeInstantRecordUsesApiCompatibleTime() {
        val record = WeightRecord(
            time = startTime,
            zoneOffset = ZoneOffset.UTC,
            weight = Mass.kilograms(75.0),
            metadata = metadata
        )

        val json = HealthRecordSerializer.serialize(record)

        assertEquals(startTime.toString(), json["time"].asString)
        assertEquals(75.0, json["weight"].asJsonObject["inKilograms"].asDouble, 0.0)
    }

    @Test
    fun serializeSleepSessionRecordIncludesMetadataTimesAndStages() {
        val stageStartTime = startTime.plusSeconds(600)
        val stageEndTime = endTime.minusSeconds(600)
        val record = SleepSessionRecord(
            startTime = startTime,
            startZoneOffset = ZoneOffset.UTC,
            endTime = endTime,
            endZoneOffset = ZoneOffset.UTC,
            title = "Night sleep",
            notes = "Good sleep",
            stages = listOf(
                SleepSessionRecord.Stage(
                    startTime = stageStartTime,
                    endTime = stageEndTime,
                    stage = SleepSessionRecord.STAGE_TYPE_DEEP
                )
            ),
            metadata = metadata
        )

        val json = HealthRecordSerializer.serialize(record)

        assertEquals(startTime.toString(), json["startTime"].asString)
        assertEquals(endTime.toString(), json["endTime"].asString)
        assertEquals("Night sleep", json["title"].asString)
        assertEquals("Good sleep", json["notes"].asString)
        assertEquals(
            metadata.dataOrigin.packageName,
            json["metadata"].asJsonObject["dataOrigin"].asString
        )
        val stageJson = json["stages"].asJsonArray[0].asJsonObject
        assertEquals(stageStartTime.toString(), stageJson["startTime"].asString)
        assertEquals(stageEndTime.toString(), stageJson["endTime"].asString)
        assertEquals(SleepSessionRecord.STAGE_TYPE_DEEP, stageJson["stage"].asInt)
    }
}
