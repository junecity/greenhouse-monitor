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
        assertEquals(72.0, requireNotNull(result.typicalLow), 0.0)
        assertEquals(76.0, requireNotNull(result.typicalHigh), 0.0)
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

    private fun shared(rows: List<HistoryReading>, values: List<Double>, forecast: WeatherReading? = null,
                       low: Double = 45.0, high: Double = 95.0): List<TemperatureDeparture> {
        val sensors = values.mapIndexed { index, value -> sensor(value).copy(id = "s$index") }
        val history = sensors.associate { s -> s.id to rows.map { it.copy(sensorId = s.id) } }
        return greenhouseDepartures(sensors, history, forecast, now, low, high)
    }

    @Test fun fiveSensorsCoolingTogetherWarnBeforeTheFurnaceLimitWithoutMatchingWeather() {
        val reports = shared(recent(-30 to 64.0, -15 to 61.0), listOf(57.0, 58.0, 59.0, 60.0, 64.0))
        assertEquals(4, reports.size)
        assertTrue(reports.all { it.cooling && it.sharedMovement && it.outside == null && it.temperature > it.limit })
        assertEquals(3, reports.first().recent.size)
        assertNotNull(reports.first().minutesToLimit)
    }

    @Test fun warmingWithSparseHistoryAndMinorityInTheOppositeDirection() {
        val reports = shared(recent(-20 to 77.0, -10 to 79.0), listOf(82.0, 81.0, 75.0), weather())
        assertEquals(2, reports.size)
        assertTrue(reports.all { !it.cooling && it.outside == 38.0 && it.limit == 95.0 })
    }

    @Test fun gentleMovementCloseToALimitWarnsInBothDirections() {
        val cool = shared(recent(-30 to 53.0, -15 to 52.2), listOf(51.5, 51.3))
        val warm = shared(recent(-30 to 89.0, -15 to 89.8), listOf(90.6, 91.0))
        assertEquals(2, cool.size)
        assertEquals(2, warm.size)
    }

    @Test fun routineDaytimeOrNighttimeMovementWithinLearnedBandStaysQuiet() {
        assertTrue(shared(training() + recent(-30 to 78.0, -15 to 76.0), listOf(74.0, 74.0), weather()).isEmpty())
        assertTrue(shared(training() + recent(-30 to 70.0, -15 to 72.0), listOf(74.0, 74.0), weather()).isEmpty())
    }

    @Test fun sharedWarningNeedsMajorityContinuityAndMultipleIndependentObservations() {
        val falling = recent(-30 to 67.0, -15 to 64.0)
        assertTrue(shared(falling, listOf(60.0, 60.0, 67.0, 67.0)).isEmpty())
        assertTrue(shared(falling, listOf(45.0, 44.0)).isEmpty())
        assertTrue(shared(recent(-35 to 70.0, -30 to 65.0), listOf(57.0, 56.0)).isEmpty())
        assertTrue(shared(recent(-30 to 68.0, -15 to 68.0), listOf(57.0, 56.0)).isEmpty())
        val same = sensor(60.0)
        assertTrue(greenhouseDepartures(listOf(same, same), mapOf("top" to falling), null, now, 45.0, 95.0).isEmpty())
    }
}
