package studio.junecity.greenhouse.cloud

import org.json.JSONArray
import org.json.JSONObject
import studio.junecity.greenhouse.model.GoveeSensor
import studio.junecity.greenhouse.model.HistoryReading

private const val WIFI_SENSOR_PREFIX = "shelly-wifi:"
internal const val WIFI_SENSOR_SKU = "Shelly H&T Gen3 Wi-Fi"
internal const val WIFI_SENSOR_HISTORY_MS = 7L * 24 * 60 * 60 * 1000
// A connected H&T on AA power reports at least every two hours, plus delivery time.
internal const val WIFI_SENSOR_REPORT_WINDOW_MS = 125 * 60_000L

internal val GoveeSensor.isWifiSensor: Boolean get() = sku == WIFI_SENSOR_SKU

internal fun lastWifiClimateReading(assignedSensors: List<GoveeSensor>, now: Long): GoveeSensor? =
    assignedSensors.filter { it.isWifiSensor && it.isFresh(now, WIFI_SENSOR_REPORT_WINDOW_MS) }
        .maxByOrNull { it.updatedAtEpochMs }

internal class WifiSensorReadings(val sensors: List<GoveeSensor>, val history: List<HistoryReading>)

internal fun wifiSensors(rows: JSONArray, houseId: String): List<GoveeSensor> = List(rows.length()) { index ->
    val row = rows.getJSONObject(index)
    val observed = row.optLong("observedAt")
    GoveeSensor(
        id = wifiSensorId(row.getString("id")),
        sku = WIFI_SENSOR_SKU,
        name = row.getString("name"),
        temperatureF = row.optDouble("temperatureF").takeIf(Double::isFinite),
        humidityPercent = row.optDouble("humidity").takeIf(Double::isFinite),
        online = observed > 0,
        updatedAtEpochMs = observed,
        greenhouseId = houseId,
        zone = row.getString("zone"),
        batteryPercent = row.optInt("battery", -1).takeIf { it in 0..100 },
        batteryObservedAt = observed.takeIf { row.has("battery") },
    )
}

internal fun wifiHistory(row: JSONObject, houseId: String) = HistoryReading(
    wifiSensorId(row.getString("id")), row.getString("name"), row.getDouble("temperatureF"),
    row.getDouble("humidity"), row.getLong("observedAt"), greenhouseId = houseId,
)

internal val HistoryReading.isWifiSensor: Boolean get() = sensorId.startsWith(WIFI_SENSOR_PREFIX)

internal fun wifiSensorId(id: String) = "$WIFI_SENSOR_PREFIX$id"
internal fun wifiRegistrationId(id: String) = id.removePrefix(WIFI_SENSOR_PREFIX)
