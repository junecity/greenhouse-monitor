package studio.junecity.greenhouse.data

import studio.junecity.greenhouse.model.GoveeSensor
import studio.junecity.greenhouse.model.HistoryReading
import studio.junecity.greenhouse.model.WeatherReading
import java.time.Instant
import kotlin.math.abs
import kotlin.math.ceil

private const val MINUTE = 60_000L
internal const val TREND_FRESHNESS = 10 * MINUTE
internal const val TEMPERATURE_TREND_BUILD = 99

internal data class TemperatureDeparture(
    val sensorId: String, val name: String, val time: Long, val temperature: Double,
    val typicalLow: Double, val typicalHigh: Double, val outside: Double, val similarDays: Int,
    val cooling: Boolean, val minutesToLimit: Int?, val limit: Double,
    val recent: List<Pair<Long, Double>> = emptyList()
)

internal fun trendHistoryWindows(weather: WeatherReading, now: Long): List<LongRange> {
    val time = Instant.ofEpochMilli(now).atZone(weather.zone)
    return listOf((now - 90 * MINUTE)..now) + (1L..7L).map {
        val earlier = time.minusDays(it).toInstant().toEpochMilli()
        (earlier - 70 * MINUTE)..(earlier + 30 * MINUTE)
    }
}

private fun WeatherReading.outsideAt(time: Long): Double? {
    val hour = time / HEATING_HOUR * HEATING_HOUR
    val start = hourlyOutdoorF[hour]?.takeIf(Double::isFinite) ?: return null
    val end = hourlyOutdoorF[hour + HEATING_HOUR]?.takeIf(Double::isFinite)
    return if (end == null) start else start + (end - start) * (time - hour) / HEATING_HOUR
}

private fun WeatherReading.daylight(time: Long): Boolean? {
    val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val solar = solarDays[day] ?: return null
    val rise = solar.sunriseMs ?: return null
    val set = solar.sunsetMs ?: return null
    return time in rise until set
}

private data class TypicalTemperature(val low: Double, val high: Double, val days: Int)

/** Match independent days before looking at the indoor temperatures. Never train on this day's excursion. */
private fun typicalTemperature(
    time: Long, weather: WeatherReading, timeline: SensorTimeline
): TypicalTemperature? {
    val hour = Instant.ofEpochMilli(time).atZone(weather.zone)
    val outside = weather.outsideAt(time) ?: return null
    val priorOutside = weather.outsideAt(time - 2 * HEATING_HOUR) ?: return null
    val isDaylight = weather.daylight(time) ?: return null
    val analogs = (1L..7L).mapNotNull { day ->
        val at = hour.minusDays(day).toInstant().toEpochMilli()
        val previous = weather.outsideAt(at - 2 * HEATING_HOUR) ?: return@mapNotNull null
        val comparable = weather.outsideAt(at) ?: return@mapNotNull null
        if (abs(outside - comparable) > 5 || abs((outside - priorOutside) - (comparable - previous)) > 3 ||
            weather.daylight(at) != isDaylight) return@mapNotNull null
        val observations = timeline.rows.filter {
            abs(it.timestampEpochMs - at) <= 20 * MINUTE && weather.daylight(it.timestampEpochMs) == isDaylight
        }
        if (observations.size < 2 || observations.last().timestampEpochMs - observations.first().timestampEpochMs < 8 * MINUTE)
            return@mapNotNull null
        observations.map { it.temperatureF }.sorted().let { it[it.size / 2] }
    }.sorted()
    if (analogs.size < 3) return null
    val typical = analogs[analogs.size / 2]
    val trim = if (analogs.size >= 5) 1 else 0
    return TypicalTemperature(minOf(typical - 2, analogs[trim]),
        maxOf(typical + 2, analogs[analogs.lastIndex - trim]), analogs.size)
}

internal fun temperatureDeparture(
    sensor: GoveeSensor, records: List<HistoryReading>, weather: WeatherReading, now: Long,
    lowLimit: Double, highLimit: Double
): TemperatureDeparture? {
    if (!sensor.isFresh(now) || weather.currentTimeMs?.let { now - it !in -15 * MINUTE..45 * MINUTE } == true || weather.stale || now - weather.updatedAtEpochMs !in 0L..45 * MINUTE ||
        !lowLimit.isFinite() || !highLimit.isFinite() || lowLimit >= highLimit) return null
    val actual = sensor.temperatureF ?: return null
    // An actual limit crossing belongs to the existing critical alarm.
    if (actual <= lowLimit || actual >= highLimit) return null
    val time = sensor.updatedAtEpochMs
    val timeline = SensorTimeline(records.filter { it.sensorId == sensor.id })
    val recent = timeline.rows.filter { it.timestampEpochMs in (time - 60 * MINUTE) until time } +
        HistoryReading(sensor.id, sensor.name, actual, requireNotNull(sensor.humidityPercent), time)
    val continuous = recent.zipWithNext().indexOfLast { (a, b) -> b.timestampEpochMs - a.timestampEpochMs > 18 * MINUTE }
    val series = recent.drop(continuous + 1)
    val earlier = series.lastOrNull { it.timestampEpochMs in (time - 35 * MINUTE)..(time - 18 * MINUTE) } ?: return null
    val middle = series.firstOrNull { it.timestampEpochMs in (earlier.timestampEpochMs + 1) until time } ?: return null
    val range = typicalTemperature(time, weather, timeline) ?: return null
    val before = typicalTemperature(earlier.timestampEpochMs, weather, timeline) ?: return null
    val cooling = actual < range.low - 2 && earlier.temperatureF < before.low - 2
    val warming = actual > range.high + 2 && earlier.temperatureF > before.high + 2
    if ((!cooling && !warming) || (cooling && middle.temperatureF >= range.low) ||
        (warming && middle.temperatureF <= range.high)) return null

    val delta = actual - earlier.temperatureF
    val limit = if (cooling) lowLimit else highLimit
    val minutes = if ((cooling && delta <= -1.5 && actual <= middle.temperatureF) ||
        (warming && delta >= 1.5 && actual >= middle.temperatureF)) {
        ceil((limit - actual) / delta * (time - earlier.timestampEpochMs) / MINUTE).toInt().takeIf { it in 1..60 }
    } else null
    return TemperatureDeparture(sensor.id, sensor.name, time, actual, range.low, range.high,
        weather.outsideAt(time) ?: return null, range.days, cooling, minutes, limit,
        series.takeLast(25).map { it.timestampEpochMs to it.temperatureF })
}
