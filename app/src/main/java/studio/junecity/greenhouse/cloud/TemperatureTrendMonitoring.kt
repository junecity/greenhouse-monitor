package studio.junecity.greenhouse.cloud

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import studio.junecity.greenhouse.data.HistoryStore
import studio.junecity.greenhouse.data.LiveWeatherProvider
import studio.junecity.greenhouse.data.TREND_FRESHNESS
import studio.junecity.greenhouse.data.TEMPERATURE_TREND_BUILD
import studio.junecity.greenhouse.data.TemperatureDeparture
import studio.junecity.greenhouse.data.greenhouseDepartures
import studio.junecity.greenhouse.data.hasTrendMajority
import studio.junecity.greenhouse.data.trendHistoryWindows
import studio.junecity.greenhouse.model.GoveeSensor
import studio.junecity.greenhouse.model.WeatherReading
import studio.junecity.greenhouse.model.forAlertsIn
import studio.junecity.greenhouse.model.sensorHouse
import studio.junecity.greenhouse.settings.AppPreferencesStore
import studio.junecity.greenhouse.settings.CloudEnrollment
import studio.junecity.greenhouse.settings.CurrentSensorCodec
import studio.junecity.greenhouse.settings.CurrentSensorStore
import studio.junecity.greenhouse.settings.GreenhousePlanCache
import studio.junecity.greenhouse.settings.SecureSettingsStore

internal data class GreenhouseTrend(val name: String, val departures: List<TemperatureDeparture>) {
    val stages get() = departures.associate { it.sensorId to (it.cooling to (it.minutesToLimit != null)) }

    fun current(sensors: List<GoveeSensor>, now: Long, low: Double, high: Double): GreenhouseTrend {
        val fresh = sensors.filter { it.isFresh(now) }.associateBy { it.id }
        val active = departures.filter { row ->
            val sensor = fresh[row.sensorId]
            val latest = sensor?.temperatureF
            sensor != null && latest != null && row.time >= now - TREND_FRESHNESS &&
                row.time <= sensor.updatedAtEpochMs && latest > low && latest < high &&
                (if (row.sharedMovement) {
                    row.limit == (if (row.cooling) low else high) &&
                        (if (row.cooling) latest <= row.temperature + 0.5 else latest >= row.temperature - 0.5)
                } else if (row.cooling) latest < requireNotNull(row.typicalLow) - 2
                else latest > requireNotNull(row.typicalHigh) + 2)
        }
        val includeShared = hasTrendMajority(active.count { it.sharedMovement }, fresh.size)
        return copy(departures = active.filter { includeShared || !it.sharedMovement })
    }

    fun toJson() = JSONObject().put("name", name).put("sensors", JSONArray().apply {
        departures.forEach { row ->
            put(JSONObject().put("id", row.sensorId).put("name", row.name).put("time", row.time)
                .put("sharedMovement", row.sharedMovement).put("temp", row.temperature).put("low", row.typicalLow).put("high", row.typicalHigh)
                .put("outside", row.outside).put("days", row.similarDays).put("cooling", row.cooling)
                .put("minutes", row.minutesToLimit).put("limit", row.limit)
                .put("recent", JSONArray().apply {
                    row.recent.forEach { (at, temp) -> put(JSONArray().put(at).put(temp)) }
                }))
        }
    })

    companion object {
        fun decode(json: JSONObject?, now: Long): GreenhouseTrend? {
            val sensors = json?.optJSONArray("sensors") ?: return null
            val departures = (0 until sensors.length()).mapNotNull { index ->
                val row = sensors.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val time = row.optLong("time").takeIf { it in (now - TREND_FRESHNESS)..now } ?: return@mapNotNull null
                val temp = row.optDouble("temp")
                val low = row.optDouble("low")
                val high = row.optDouble("high")
                val outside = row.optDouble("outside")
                val limit = row.optDouble("limit")
                val days = row.optInt("days")
                val shared = row.optBoolean("sharedMovement") && days == 0
                if (!temp.isFinite() || !limit.isFinite() ||
                    (!shared && (!listOf(low, high, outside).all(Double::isFinite) || low > high || days !in 3..7)))
                    return@mapNotNull null
                val points = row.optJSONArray("recent")
                val recent = (0 until minOf(points?.length() ?: 0, 25)).mapNotNull point@{ i ->
                    val pair = points?.optJSONArray(i) ?: return@point null
                    val at = pair.optLong(0)
                    val value = pair.optDouble(1)
                    if (at in (time - 3_600_000L)..time && value.isFinite()) at to value else null
                }.distinctBy { it.first }.sortedBy { it.first }
                if (shared && recent.size < 3) return@mapNotNull null
                TemperatureDeparture(id, row.optString("name", id).take(64), time, temp, low.takeIf(Double::isFinite), high.takeIf(Double::isFinite),
                    outside.takeIf(Double::isFinite), days, row.optBoolean("cooling"), row.optInt("minutes").takeIf { it in 1..60 }, limit, recent)
            }.distinctBy { it.sensorId }
            return GreenhouseTrend(json.optString("name", "Greenhouse").take(80), departures)
        }
    }
}

/** Weather and history queries run separately from the collector's critical-alert and heartbeat paths. */
internal suspend fun monitorTemperatureTrends(
    context: Context, owner: CloudEnrollment, suffix: String,
    onReports: (Map<String, GreenhouseTrend>) -> Unit = {}
) = withContext(Dispatchers.IO) {
    val secure = SecureSettingsStore(context)
    val preferences = AppPreferencesStore(context, suffix)
    val inventory = CurrentSensorStore(context, suffix)
    var weather: WeatherReading? = null
    var weatherZip: String? = null
    var requestedAt = 0L
    val displayed = mutableSetOf<String>()
    try {
        while (secure.cloudEnrollment() == owner) {
            try {
                val collector = if (suffix.isEmpty()) owner else GreenhousePlanCache.localCollector(context, owner)
                val prefs = preferences.loadForMonitoring(collector)
                val houses = if (suffix.isEmpty()) listOf(prefs.activeGreenhouse) else prefs.greenhouses
                val now = System.currentTimeMillis()
                val sensors = if (collector != null) inventory.load().filter { it.isFresh(now) } else emptyList()
                secure.withCurrentEnrollment(owner) {
                    PlantWarnings.prune(context,owner,false,houses.map { PlantWarnings.source(owner,"local/" + it.id) }.toSet())
                    val grouped = inventory.load().groupBy { prefs.sensorHouse(it) }
                    for (house in houses) {
                        val source = PlantWarnings.source(owner, "local/" + house.id)
                        PlantWarnings.evaluate(context,source,house.name,house.plantProfiles,
                            if (collector != null && house.isMonitoring(now)) grouped[house.id].orEmpty() else emptyList(),
                            prefs.notifications,prefs.forAlertsIn(house.id),prefs.temperatureFahrenheit,now)
                    }
                }
                val zip = prefs.zipCode
                if (zip != weatherZip) {
                    weather = null
                    requestedAt = 0L
                    weatherZip = zip
                }
                if (sensors.isNotEmpty() && now - requestedAt >= 900_000L) {
                    requestedAt = now
                    try { weather = LiveWeatherProvider().current(zip) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Retry using the same cadence. Existing critical alarms are independent. */ }
                }
                val current = weather
                val evaluatedAt = System.currentTimeMillis()
                val active = if (collector != null && sensors.isNotEmpty()) {
                    val grouped = inventory.load().filter { it.isFresh(evaluatedAt) }.groupBy { prefs.sensorHouse(it) }
                    val history = HistoryStore(context, suffix).use {
                        it.temperatureTrendReadings(trendHistoryWindows(current, evaluatedAt))
                    }
                    houses.filter { it.isMonitoring(evaluatedAt) }.associate { house ->
                        val limits = prefs.forAlertsIn(house.id)
                        val departures = greenhouseDepartures(grouped[house.id].orEmpty(), history, current,
                            evaluatedAt, limits.lowTemperatureF, limits.highTemperatureF)
                        house.id to GreenhouseTrend(house.name, departures)
                    }
                } else emptyMap()
                secure.withCurrentEnrollment(owner) {
                    onReports(active)
                    val reports = active.mapKeys { "local/${it.key}" }
                    (displayed - reports.keys).forEach { TemperatureTrendNotices.clear(context, it) }
                    reports.forEach { (key, report) ->
                        TemperatureTrendNotices.show(context, key, report, prefs.notifications, prefs.temperatureFahrenheit)
                    }
                    displayed.clear()
                    displayed.addAll(reports.keys)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("GreenhouseTrends", "Temperature trend processing deferred: ${e.javaClass.simpleName}")
            }
            delay(60_000L)
        }
    } finally {
        secure.withCurrentEnrollment(owner) { displayed.forEach { TemperatureTrendNotices.clear(context, it) } }
    }
}

internal fun trendSnapshot(source: AccountDevice, snapshot: JSONObject, now: Long): GreenhouseTrend? {
    if (snapshot.optBoolean("monitoringPaused") || snapshot.optInt("schema") !in 1..2) return null
    val health = snapshot.serverHealth() ?: return null
    if ((health.appVersionCode ?: 0) < TEMPERATURE_TREND_BUILD || health.sourceDeviceId != source.device.id || health.reportedAt < source.enrollmentEpochMs ||
        health.reportedAt !in (now - TREND_FRESHNESS)..now) return null
    val trend = GreenhouseTrend.decode(snapshot.optJSONObject("serverHealth")?.optJSONObject("temperatureTrend"), now)
        ?: return null
    val preferences = snapshot.optJSONObject("preferences") ?: return null
    val planId = preferences.optString("active")
    val plans = preferences.optJSONArray("greenhouses") ?: return null
    val plan = (0 until plans.length()).mapNotNull(plans::optJSONObject).find { it.optString("id") == planId } ?: return null
    val scoped = !plan.isNull("alertRules")
    val rules = (if (scoped) plan.optJSONObject("alertRules") else preferences.optJSONObject("notifications")) ?: return null
    val sensors = CurrentSensorCodec.decode(snapshot.optJSONArray("sensors") ?: return null)
        .filter { it.greenhouseId == planId && it.updatedAtEpochMs >= source.enrollmentEpochMs }
    return trend.current(sensors, now, rules.optDouble(if (scoped) "lowTemperatureF" else "lowT"),
        rules.optDouble(if (scoped) "highTemperatureF" else "highT"))
}
