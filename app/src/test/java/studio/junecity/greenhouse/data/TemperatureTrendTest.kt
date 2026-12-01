package studio.junecity.greenhouse.data

import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.model.GoveeSensor
import studio.junecity.greenhouse.model.HistoryReading
import studio.junecity.greenhouse.model.SolarDay
import studio.junecity.greenhouse.model.WeatherReading
import java.time.LocalDate
import java.time.ZoneId

class TemperatureTrendTest {
    private val zone = ZoneId.of("America/New_York")
    private val night = LocalDate.of(2026, 11, 23).atTime(21, 0).atZone(zone)
    private val now = night.toInstant().toEpochMilli()
    private val minute = 60_000L

    private fun weather(comparable: Double = 38.0, current: Double = 38.0) = WeatherReading(
        "06382", "Uncasville, CT", current, "Clear", now, zone = zone,
        hourlyOutdoorF = (-174L..2L).associate { offset -> now + offset * HEATING_HOUR to
            if (offset >= -4) current else comparable },
        solarDays = (0L..7L).associate { days ->
            val date = night.minusDays(days).toLocalDate()
            date to SolarDay(date.atTime(7, 0).atZone(zone).toInstant().toEpochMilli(),
                date.atTime(17, 0).atZone(zone).toInstant().toEpochMilli())
        }
    )

    private fun sensor(actual: Double) = GoveeSensor("top", "H5179", "Old Green Top", actual, 80.0, true, now)

    private fun training(days: Long = 7) = (1L..days).flatMap { day ->
        val at = night.minusDays(day).toInstant().toEpochMilli()
        listOf(-30, -20, -10, 0, 10).map { offset ->
            HistoryReading("top", "Old Green Top", 74.0, 80.0, at + offset * minute)
        }
    }

    private fun recent(vararg samples: Pair<Int, Double>) = samples.map { (minutes, temp) ->
        HistoryReading("top", "Old Green Top", temp, 80.0, now + minutes * minute)
    }

    @Test fun coolingWarnsBeforeCriticalAndForecastsCrossing() {
        val result = temperatureDeparture(sensor(64.0),
            training() + recent(-20 to 69.0, -10 to 66.0), weather(), now, 55.0, 95.0)
        requireNotNull(result)
        assertEquals("Old Green Top", result.name)
        assertTrue(result.cooling)
        assertEquals(72.0, result.typicalLow, 0.0)
        assertEquals(76.0, result.typicalHigh, 0.0)
        assertEquals(36, result.minutesToLimit)
        assertEquals(listOf(69.0, 66.0, 64.0), result.recent.map { it.second })
    }

    @Test fun warmingProducesItsOwnWarningAndUsesHighLimit() {
        val result = temperatureDeparture(sensor(85.0),
            training() + recent(-20 to 79.0, -10 to 82.0), weather(), now, 55.0, 95.0)
        requireNotNull(result)
        assertFalse(result.cooling)
        assertEquals(34, result.minutesToLimit)
        assertEquals(95.0, result.limit, 0.0)
    }

    @Test fun staysAtHeadsUpWithSustainedDepartureAndNoReliableCrossing() {
        val result = temperatureDeparture(sensor(64.0),
            training() + recent(-20 to 64.0, -10 to 63.7), weather(), now, 55.0, 95.0)
        assertTrue(requireNotNull(result).cooling)
        assertNull(result.minutesToLimit)
    }

    @Test fun ignoresSpikeGapStaleAndActualCriticalCrossing() {
        val sample = sensor(64.0)
        val cool = training() + recent(-20 to 69.0, -10 to 66.0)
        assertNull(temperatureDeparture(sample, training() + recent(-20 to 74.0, -10 to 73.0), weather(), now, 55.0, 95.0))
        assertNull(temperatureDeparture(sample, training() + recent(-30 to 69.0, -25 to 66.0), weather(), now, 55.0, 95.0))
        assertNull(temperatureDeparture(sample.copy(online = false), cool, weather(), now, 55.0, 95.0))
        assertNull(temperatureDeparture(sample.copy(updatedAtEpochMs = now - 11 * minute), cool, weather(), now, 55.0, 95.0))
        assertNull(temperatureDeparture(sensor(55.0), cool, weather(), now, 55.0, 95.0))
        assertNull(temperatureDeparture(sensor(74.0), cool, weather(), now, 55.0, 95.0))
    }

    @Test fun rejectsMismatchedWeatherAndInsufficientOrOtherSensorHistory() {
        val cool = recent(-20 to 69.0, -10 to 66.0)
        val sample = sensor(64.0)
        assertNull(temperatureDeparture(sample, training() + cool, weather(current = 27.0), now, 55.0, 95.0))
        val shift = weather().copy(hourlyOutdoorF = weather().hourlyOutdoorF + (now - 2 * HEATING_HOUR to 45.0))
        assertNull(temperatureDeparture(sample, training() + cool, shift, now, 55.0, 95.0))
        assertNull(temperatureDeparture(sample, training(2) + cool, weather(), now, 55.0, 95.0))
        assertNull(temperatureDeparture(sample, training().map { it.copy(sensorId = "bench") } + cool, weather(), now, 55.0, 95.0))
        assertNull(temperatureDeparture(sample, training() + cool, weather().copy(updatedAtEpochMs = now - 46 * minute), now, 55.0, 95.0))
    }
}
