package studio.junecity.greenhouse.cloud

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import studio.junecity.greenhouse.model.AppPreferences
import studio.junecity.greenhouse.model.GoveeSensor
import studio.junecity.greenhouse.model.sensorHouse
import studio.junecity.greenhouse.settings.*

internal data class HouseSensorCount(val connected: Int, val total: Int)

internal fun AppPreferences.houseSensorCounts(sensors: List<GoveeSensor>, now: Long): Map<String, HouseSensorCount> {
    val assigned = sensors.distinctBy { it.id }.groupBy { sensorHouse(it) }
    return greenhouses.associate { house ->
        val devices = assigned[house.id].orEmpty()
        house.id to HouseSensorCount(devices.count { house.isMonitoring(now) && it.isFresh(now) }, devices.size)
    }
}

internal object HouseSensorInventory {
    private val lock = Mutex()

    suspend fun report(context: Context, owner: CloudEnrollment, api: AuthenticatedCloudGateway) = withContext(Dispatchers.IO) {
        lock.withLock {
            val secure = SecureSettingsStore(context)
            if (secure.cloudEnrollment() != owner) return@withLock
            val collector = if (owner.role == CloudDeviceRole.GreenhouseServer) owner
                else GreenhousePlanCache.localCollector(context, owner) ?: return@withLock
            val suffix = if (collector.isStandaloneClient()) "_standalone" else ""
            val store = AppPreferencesStore(context, suffix)
            if (!store.hasSavedSettings) return@withLock
            val prefs = store.loadForMonitoring(collector)
            val cache = GreenhousePlanCache(context, collector)
            val now = System.currentTimeMillis()
            val counts = prefs.houseSensorCounts(CurrentSensorStore(context, suffix).load(), now)
            val houses = JSONObject()
            for (house in prefs.greenhouses) {
                val id = cache.canonicalId(house, null)
                if (houses.has(id) || house.setupOnly) continue
                val count = counts.getValue(house.id)
                houses.put(id, JSONObject().put("connected", count.connected).put("total", count.total))
            }
            val scope = JSONArray(listOf(owner.tenantId, owner.deviceId, collector.role.name, collector.greenhouseId)).toString()
            val sent = context.getSharedPreferences("house_sensor_reports", Context.MODE_PRIVATE)
            val snapshot = houses.toString()
            if (snapshot == sent.getString(scope, null) && now - sent.getLong("at:$scope", 0) in 0 until 900_000) return@withLock
            if (secure.cloudEnrollment() != owner) return@withLock
            api.reportHouseSensors(houses, now)
            sent.edit().putString(scope, snapshot).putLong("at:$scope", now).apply()
        }
    }
}
