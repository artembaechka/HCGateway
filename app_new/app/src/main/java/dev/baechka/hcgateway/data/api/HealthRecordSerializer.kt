package dev.baechka.hcgateway.data.api

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.BloodGlucose
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import androidx.health.connect.client.units.TemperatureDelta
import androidx.health.connect.client.units.Velocity
import androidx.health.connect.client.units.Volume

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializer

internal object HealthRecordSerializer {
    private val gson: Gson = GsonBuilder()
        .registerTypeAdapter(
            Instant::class.java,
            JsonSerializer<Instant> { value, _, _ -> JsonPrimitive(value.toString()) }
        )
        .registerTypeAdapter(
            ZoneOffset::class.java,
            JsonSerializer<ZoneOffset> { value, _, _ -> JsonPrimitive(value.toString()) }
        )
        .registerTypeAdapter(
            LocalDate::class.java,
            JsonSerializer<LocalDate> { value, _, _ -> JsonPrimitive(value.toString()) }
        )
        .registerTypeAdapter(
            Duration::class.java,
            JsonSerializer<Duration> { value, _, _ -> JsonPrimitive(value.toString()) }
        )
        .registerTypeAdapter(Metadata::class.java, metadataSerializer())
        .registerTypeAdapter(Energy::class.java, energySerializer())
        .registerTypeAdapter(Temperature::class.java, temperatureSerializer())
        .registerTypeAdapter(TemperatureDelta::class.java, temperatureDeltaSerializer())
        .registerTypeAdapter(Power::class.java, powerSerializer())
        .registerTypeAdapter(BloodGlucose::class.java, bloodGlucoseSerializer())
        .registerTypeAdapter(Pressure::class.java, pressureSerializer())
        .registerTypeAdapter(Percentage::class.java, percentageSerializer())
        .registerTypeAdapter(Mass::class.java, massSerializer())
        .registerTypeAdapter(Length::class.java, lengthSerializer())
        .registerTypeAdapter(Volume::class.java, volumeSerializer())
        .registerTypeAdapter(Velocity::class.java, velocitySerializer())
        .create()

    fun serialize(record: Record): JsonObject {
        return gson.toJsonTree(record).asJsonObject
    }

    private fun metadataSerializer(): JsonSerializer<Metadata> {
        return JsonSerializer { metadata, _, context ->
            JsonObject().apply {
                addProperty("id", metadata.id)
                addProperty("dataOrigin", metadata.dataOrigin.packageName)
                addProperty("lastModifiedTime", metadata.lastModifiedTime.toString())
                add("clientRecordId", context.serialize(metadata.clientRecordId))
                addProperty("clientRecordVersion", metadata.clientRecordVersion)
                addProperty("recordingMethod", metadata.recordingMethod)
                add("device", context.serialize(metadata.device))
            }
        }
    }

    private fun energySerializer(): JsonSerializer<Energy> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inCalories", value.inCalories)
                addProperty("inKilocalories", value.inKilocalories)
                addProperty("inJoules", value.inJoules)
                addProperty("inKilojoules", value.inKilojoules)
            }
        }
    }

    private fun temperatureSerializer(): JsonSerializer<Temperature> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inCelsius", value.inCelsius)
                addProperty("inFahrenheit", value.inFahrenheit)
            }
        }
    }

    private fun temperatureDeltaSerializer(): JsonSerializer<TemperatureDelta> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inCelsius", value.inCelsius)
                addProperty("inFahrenheit", value.inFahrenheit)
            }
        }
    }

    private fun powerSerializer(): JsonSerializer<Power> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inWatts", value.inWatts)
                addProperty("inKilocaloriesPerDay", value.inKilocaloriesPerDay)
            }
        }
    }

    private fun bloodGlucoseSerializer(): JsonSerializer<BloodGlucose> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inMillimolesPerLiter", value.inMillimolesPerLiter)
                addProperty("inMilligramsPerDeciliter", value.inMilligramsPerDeciliter)
            }
        }
    }

    private fun pressureSerializer(): JsonSerializer<Pressure> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inMillimetersOfMercury", value.inMillimetersOfMercury)
            }
        }
    }

    private fun percentageSerializer(): JsonSerializer<Percentage> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("value", value.value)
            }
        }
    }

    private fun massSerializer(): JsonSerializer<Mass> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inGrams", value.inGrams)
                addProperty("inKilograms", value.inKilograms)
                addProperty("inMilligrams", value.inMilligrams)
                addProperty("inMicrograms", value.inMicrograms)
                addProperty("inOunces", value.inOunces)
                addProperty("inPounds", value.inPounds)
            }
        }
    }

    private fun lengthSerializer(): JsonSerializer<Length> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inMeters", value.inMeters)
                addProperty("inKilometers", value.inKilometers)
                addProperty("inMiles", value.inMiles)
                addProperty("inInches", value.inInches)
                addProperty("inFeet", value.inFeet)
            }
        }
    }

    private fun volumeSerializer(): JsonSerializer<Volume> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inLiters", value.inLiters)
                addProperty("inMilliliters", value.inMilliliters)
                addProperty("inFluidOuncesUs", value.inFluidOuncesUs)
            }
        }
    }

    private fun velocitySerializer(): JsonSerializer<Velocity> {
        return JsonSerializer { value, _, _ ->
            JsonObject().apply {
                addProperty("inMetersPerSecond", value.inMetersPerSecond)
                addProperty("inKilometersPerHour", value.inKilometersPerHour)
                addProperty("inMilesPerHour", value.inMilesPerHour)
            }
        }
    }
}
