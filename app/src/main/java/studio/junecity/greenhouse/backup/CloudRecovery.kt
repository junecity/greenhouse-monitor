package studio.junecity.greenhouse.backup

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import studio.junecity.greenhouse.cloud.*
import studio.junecity.greenhouse.data.*
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal const val RECOVERY_WEEK_MS = 7L * 24 * 60 * 60 * 1000
private const val SLOT_MS = 15 * 60 * 1000L
private const val MAX_SENSORS = 50

internal data class RecoveryTarget(val id: String, val name: String)
internal data class RecoveryStatus(val revision: Long, val lastSavedAtMs: Long?, val thisCollector: Boolean) {
    constructor(json: JSONObject) : this(json.getLong("revision"),
        json.optLong("lastSavedAtMs").takeIf { it > 0 }, json.getBoolean("thisCollector"))
}

internal fun supportsCloudRecovery(owner: CloudEnrollment?) = owner != null && owner.tenantId.isNotBlank() &&
    (owner.role == CloudDeviceRole.GreenhouseServer || owner.isStandaloneClient())

internal class RecoverySampler(private val ids: Set<String>, private val now: Long) {
    private val samples = mutableMapOf<String, MutableMap<Long, HistoryReading>>()

    fun record(row: HistoryReading) {
        if (row.sensorId !in ids || row.timestampEpochMs <= now - RECOVERY_WEEK_MS || row.timestampEpochMs > now ||
            row.temperatureF !in -200.0..300.0 || row.humidityPercent !in 0.0..100.0) return
        val bins = samples.getOrPut(row.sensorId) { mutableMapOf() }
        val bin = row.timestampEpochMs / SLOT_MS
        if ((bins[bin]?.timestampEpochMs ?: 0) < row.timestampEpochMs) bins[bin] = row
    }

    fun readings() = samples.toSortedMap().values.flatMap { bins -> bins.toSortedMap().values.toList().takeLast(672) }
}

internal class CloudRecovery(private val context: Context, private val owner: CloudEnrollment,
                             private val gatewayOverride: AuthenticatedCloudGateway? = null) {
    private val secure = SecureSettingsStore(context)
    private val state = context.getSharedPreferences("greenhouse_recovery_state", Context.MODE_PRIVATE)
    private val scopeId = MessageDigest.getInstance("SHA-256")
        .digest(JSONArray(listOf(owner.tenantId, owner.deviceId, owner.greenhouseId, owner.role.name)).toString().toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val cache = GreenhousePlanCache(context, owner)
    private val suffix = if (owner.isStandaloneClient()) "_standalone" else ""
    private val preferences = AppPreferencesStore(context, suffix)
    private val sensors = CurrentSensorStore(context, suffix)
    private val api by lazy {
        gatewayOverride ?: gatewayForEnrollment(context, requireNotNull(CloudRuntime.configurationOrNull()), owner)
    }

    private fun guardedOwner() {
        check(supportsCloudRecovery(owner) && secure.cloudEnrollment() == owner &&
            (!owner.isStandaloneClient() || GreenhousePlanCache.localCollector(context, owner) == owner))
    }

    private fun key(id: String, field: String) = "$scopeId:$field:$id"
    private val enabledKey get() = "$scopeId:enabled"
    fun autoEnabled(id: String) = id in state.getStringSet(enabledKey, emptySet()).orEmpty()
    fun waiting(id: String) = state.getBoolean(key(id, "waiting"), false)
    fun lastSaved(id: String) = state.getLong(key(id, "saved"), 0).takeIf { it > 0 }
    fun restoredRevision(id: String) = state.getLong(key(id, "restored"), 0)

    private suspend fun plan(): GreenhousePlanState {
        guardedOwner()
        return api.getGreenhousePlan().also { guardedOwner() }
    }

    private fun allowed(house: PlanHouse): Boolean {
        val host = house.serverGreenhouseId ?: house.hostingGreenhouseId
        return if (owner.isStandaloneClient()) host == null else host == owner.greenhouseId
    }

    private val targetsKey get() = "$scopeId:targets"
    fun cachedTargets(): List<RecoveryTarget> = runCatching {
        JSONArray(state.getString(targetsKey, "[]") ?: "[]").objects().map {
            RecoveryTarget(it.getString("id"), it.getString("name"))
        }
    }.getOrDefault(emptyList())

    suspend fun targets(): List<RecoveryTarget> = plan().houses.filter(::allowed).map { RecoveryTarget(it.id, it.name) }.also { list ->
        secure.withCurrentEnrollment(owner) {
            state.edit().putString(targetsKey, JSONArray(list.map {
                JSONObject().put("id", it.id).put("name", it.name)
            }).toString()).apply()
        }
    }

    suspend fun status(id: String): RecoveryStatus {
        guardedOwner()
        return RecoveryStatus(api.recovery(id, RecoveryAction.Status)).also { remember(id, it) }
    }

    private fun remember(id: String, status: RecoveryStatus) {
        requireNotNull(secure.withCurrentEnrollment(owner) {
            state.edit().putLong(key(id, "saved"), status.lastSavedAtMs ?: 0L).apply()
            true
        })
    }

    private fun setAuto(id: String) {
        requireNotNull(secure.withCurrentEnrollment(owner) {
            val ids = state.getStringSet(enabledKey, emptySet()).orEmpty().toSet()
            check(state.edit().putStringSet(enabledKey, ids + id).commit())
            true
        })
        val request = PeriodicWorkRequestBuilder<CloudRecoveryWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf("scope" to scopeId)).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("greenhouse-recovery:$scopeId",
            ExistingPeriodicWorkPolicy.KEEP, request)
    }

    suspend fun syncEnabled(expectedScope: String): Boolean {
        if (scopeId != expectedScope) return true
        val enabled = state.getStringSet(enabledKey, emptySet()).orEmpty().toSet()
        if (enabled.isEmpty()) return true
        guardedOwner()
        enabled.forEach { id -> state.edit().putBoolean(key(id, "waiting"), true).apply() }
        val available = plan()
        for (id in enabled) {
            if (available.houses.none { it.id == id && allowed(it) }) continue
            val current = status(id)
            // Do not retry a replaced collector, or recreate a removed backup in the background.
            if (!current.thisCollector) continue
            save(id, available, current, false)
        }
        return true
    }

    suspend fun saveNow(id: String): RecoveryStatus = withContext(Dispatchers.IO) {
        guardedOwner()
        val available = plan()
        val current = status(id)
        check(current.revision == 0L || current.thisCollector) { "Restore the existing backup first." }
        state.edit().putBoolean(key(id, "waiting"), true).apply()
        save(id, available, current, false).also { setAuto(id) }
    }

    private suspend fun save(id: String, plan: GreenhousePlanState, current: RecoveryStatus, takeOver: Boolean): RecoveryStatus {
        guardedOwner()
        val target = plan.houses.single { it.id == id && allowed(it) }
        val prefs = preferences.load()
        // A plan row alone does not mean this phone has a configured local greenhouse.
        val house = prefs.greenhouses.singleOrNull { cache.canonicalId(it, plan) == target.id }
            ?: error("Restore this greenhouse on this phone first.")
        val body = payload(prefs, house)
            .put("revision", current.revision).put("takeOver", takeOver)
        guardedOwner()
        val saved = RecoveryStatus(api.recovery(id, RecoveryAction.Save, body))
        remember(id, saved)
        secure.withCurrentEnrollment(owner) { state.edit().putBoolean(key(id, "waiting"), false).apply() }
        return saved
    }

    private fun payload(prefs: AppPreferences, house: GreenhouseConfig): JSONObject {
        val assigned = sensors.load().filter { (prefs.sensorGreenhouseIds[it.id] ?: it.greenhouseId) == house.id }
            .distinctBy { it.id }.sortedBy { it.id }
        require(assigned.size <= MAX_SENSORS) { "This greenhouse exceeds the cloud backup sensor limit." }
        val zones = ZoneAssignmentStore(context, suffix).exportAssignments()
        val setup = JSONObject().put("name", house.name).put("lengthFeet", house.lengthFeet).put("widthFeet", house.widthFeet)
            .put("heightFeet", house.heightFeet).put("shape", house.shape.name)
            .put("attachedLengthFeet", house.attachedLengthFeet).put("attachedWidthFeet", house.attachedWidthFeet)
            .put("attachedHeightFeet", house.attachedHeightFeet)
            .put("fuel", HeatingStore(context, owner, house.id).settings().unit.name)
            .put("vertices", JSONArray(house.vertices.map { JSONArray(listOf(it.x, it.y)) }))
            .put("sensors", JSONArray(assigned.map { sensor ->
                JSONObject().put("id", sensor.id).put("name", sensor.name).put("model", sensor.sku)
                    .put("zone", zones[sensor.id] ?: sensor.zone)
                    .apply { house.sensorPositions[sensor.id]?.let { p ->
                        put("position", JSONArray(listOfNotNull(p.xFeet, p.yFeet, p.heightFeet)))
                    } }
            }))
        val now = System.currentTimeMillis()
        val sampler = RecoverySampler(assigned.map { it.id }.toSet(), now)
        if (assigned.isNotEmpty()) HistoryStore(context, suffix).use { it.visitRecoveryReadings(now - RECOVERY_WEEK_MS, now, sampler::record) }
        val readings = JSONArray(sampler.readings().map { row ->
            JSONArray(listOf(row.sensorId, row.timestampEpochMs, row.temperatureF, row.humidityPercent))
                .apply { row.lightLevel?.takeIf { it in setOf("Dark","Twilight","Bright") }?.let { put(it) } }
        })
        return JSONObject().put("setup", setup).put("readings", readings)
    }

    suspend fun restore(id: String, revision: Long): Int = withContext(Dispatchers.IO) {
        val available = plan()
        val target = available.houses.single { it.id == id && allowed(it) }
        val result = api.recovery(id, RecoveryAction.Restore)
        val status = RecoveryStatus(result)
        check(status.revision == revision) { "The backup changed. Check the latest backup and try again." }
        guardedOwner()
        val count = requireNotNull(secure.withCurrentEnrollment(owner) {
            applyRestore(target, available, result)
        })
        // Restore does not claim the other phone's backup. The customer can choose to do so later.
        remember(id, status)
        count
    }

    suspend fun useThisCollector(id: String, revision: Long) = withContext(Dispatchers.IO) {
        val available = plan()
        val current = status(id)
        check(current.revision == revision && current.revision > 0)
        check(restoredRevision(id) == revision) { "Restore the latest backup first." }
        save(id, available, current, true).also { setAuto(id) }
    }

    private fun applyRestore(target: PlanHouse, plan: GreenhousePlanState, result: JSONObject): Int {
        val setup = result.getJSONObject("setup")
        val old = preferences.load()
        val existing = old.greenhouses.singleOrNull { cache.canonicalId(it, plan) == target.id }
        val local = existing?.id ?: target.id
        val saved = setup.getJSONArray("sensors").objects()
        val current = sensors.load().associateBy { it.id }
        val assignments = old.sensorGreenhouseIds.toMutableMap()
        val zones = ZoneAssignmentStore(context, suffix).exportAssignments().toMutableMap()
        val positions = mutableMapOf<String, SensorPosition>()
        val restored = saved.map { sensor ->
            val id = sensor.getString("id")
            val destination = assignments[id] ?: current[id]?.greenhouseId
            require(destination == null || destination == local || destination.isEmpty()) {
                "A saved sensor belongs to another greenhouse on this phone."
            }
            val name = sensor.getString("name")
            val zone = sensor.optString("zone", "Unassigned")
            sensor.optJSONArray("position")?.let { position ->
                positions[id] = SensorPosition(position.getDouble(0), position.getDouble(1),
                    if (position.length() > 2) position.getDouble(2) else null)
            }
            assignments[id] = local
            zones[id] = zone
            current[id]?.copy(name = name, greenhouseId = local, zone = zone)
                ?: GoveeSensor(id, sensor.getString("model"), name, greenhouseId = local, zone = zone)
        }
        val names = restored.associate { it.id to it.name }
        val house = (existing ?: GreenhouseConfig(id = local)).copy(
            // The account directory is authoritative for the name; a backup may predate a rename.
            billingHouseId = target.id, name = target.name, lengthFeet = setup.getDouble("lengthFeet"),
            widthFeet = setup.getDouble("widthFeet"), heightFeet = setup.optDouble("heightFeet").takeIf { it.isFinite() },
            shape = GreenhouseShape.valueOf(setup.optString("shape", "Rectangle")),
            attachedLengthFeet = setup.optDouble("attachedLengthFeet", 16.0),
            attachedWidthFeet = setup.optDouble("attachedWidthFeet", 8.0),
            attachedHeightFeet = setup.optDouble("attachedHeightFeet").takeIf { it.isFinite() },
            vertices = setup.optJSONArray("vertices")?.let { array -> List(array.length()) {
                array.getJSONArray(it).let { point -> NormalizedPosition(point.getDouble(0), point.getDouble(1)) }
            } }.orEmpty(), sensorPositions = existing?.sensorPositions.orEmpty() + positions)
        val fuel = EnergyUnit.valueOf(setup.getString("fuel"))
        val rows = result.getJSONArray("readings")
        require(rows.length() <= MAX_SENSORS * 672)
        val readings = List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            val sensor = row.getString(0)
            HistoryReading(sensor, names.getValue(sensor), row.getDouble(2), row.getDouble(3), row.getLong(1),
                if (row.length() > 4) row.getString(4) else null)
        }
        cache.record(plan)
        HistoryStore(context, suffix).use { it.importReadings(readings, merge = true) }
        preferences.restore(old.copy(greenhouses = (old.greenhouses.filterNot { it.id == local } + house),
            activeGreenhouseId = local, sensorGreenhouseIds = assignments))
        sensors.update { currentRows -> currentRows.filterNot { it.id in names } + restored }
        ZoneAssignmentStore(context, suffix).replaceAssignments(zones)
        HeatingStore(context, owner, local).save(HeatingSettings(fuel))
        state.edit().putLong(key(target.id, "restored"), result.getLong("revision")).apply()
        return readings.size
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}

class CloudRecoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val owner = SecureSettingsStore(applicationContext).cloudEnrollment()
        if (owner == null || !supportsCloudRecovery(owner)) return@withContext Result.success()
        try {
            CloudRecovery(applicationContext, owner).syncEnabled(inputData.getString("scope").orEmpty())
            Result.success()
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: CloudApiException) {
            if (error.statusCode == 429 || error.statusCode >= 500) Result.retry() else Result.success()
        } catch (_: IOException) { Result.retry() }
        catch (_: Exception) { Result.success() }
    }
}
