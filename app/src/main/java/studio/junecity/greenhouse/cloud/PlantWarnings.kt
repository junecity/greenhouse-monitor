package studio.junecity.greenhouse.cloud

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.edit
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import kotlin.math.roundToInt
import studio.junecity.greenhouse.R
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*

internal object PlantWarnings {
    private const val channel = "plant_range_warnings"
    private const val notice = 183
    private fun prefs(c: Context) = c.getSharedPreferences(channel, Context.MODE_PRIVATE)
    fun source(owner: CloudEnrollment, house: String) = JSONArray(listOf(owner.tenantId,owner.deviceId,house)).toString()
    fun viewerProfile(c: Context, source: String, floor: String): PlantProfiles? =
        prefs(c).getString("profile/$source", null)?.let { JSONObject(it).optJSONObject(floor) }?.let(PlantProfiles::decode)
    fun hasViewerProfiles(c: Context, source: String) = prefs(c).contains("profile/$source")
    @Synchronized fun saveViewerProfile(c: Context, source: String, floor: String, profile: PlantProfiles?) {
        val store = prefs(c)
        val floors = JSONObject(store.getString("profile/$source","{}") ?: "{}")
        if (profile == null) floors.remove(floor) else floors.put(floor,profile.json())
        store.edit { putString("profile/$source",floors.toString().takeIf { floors.length() > 0 }); remove("upload/$source") }
    }
    fun needsSnapshot(c: Context, source: String, upload: Long?, generation: String) =
        upload != null && prefs(c).getString("upload/$source", null) != "$generation/$upload"

    fun collectorEvidence(c: Context, owner: CloudEnrollment, floor: String): JSONObject {
        val key = source(owner,"local/$floor")
        val rows = JSONObject(prefs(c).getString("episodes/$key","{}") ?: "{}")
        return JSONObject().apply {
            for (id in rows.keys()) {
                val row = rows.getJSONObject(id)
                put(id,JSONObject().put("sig",row.optString("sig")).put("start",row.optLong("start")).put("last",row.optLong("last")))
            }
        }
    }

    fun fromSnapshot(c: Context, owner: CloudEnrollment, server: AccountDevice, snapshot: JSONObject?,
        delivery: NotificationPreferences, fahrenheit: Boolean, now: Long) {
        val remote = server.device.greenhouseId ?: return
        val key = source(owner, remote)
        val data = snapshot?.optJSONObject("preferences")
        val health = snapshot?.serverHealth(remote)
        val valid = snapshot != null && snapshot.optInt("schema") in 1..2 && !snapshot.optBoolean("monitoringPaused") &&
            health != null && health.sourceDeviceId == server.device.id &&
            health.reportedAt in maxOf(now - CURRENT_READING_MAX_AGE_MS, server.enrollmentEpochMs)..now
        if (valid && data != null) {
            val local = AppPreferencesStore(c).decode(data)
            val house = local.greenhouses.find { it.id == data.optString("active") } ?: return
            val rows = CurrentSensorCodec.decode(snapshot.optJSONArray("sensors") ?: return)
                .filter { local.sensorHouse(it) == house.id && it.updatedAtEpochMs >= server.enrollmentEpochMs }
            evaluate(c, key, house.name, viewerProfile(c,key,house.id) ?: house.plantProfiles, rows, delivery,
                local.forAlertsIn(house.id), fahrenheit, now, "${server.device.id}/${server.enrollmentEpochMs}/${house.id}",
                data.optJSONObject("plantObservations"), server.enrollmentEpochMs)
        } else clear(c,key)
        val generation = "${server.device.id}/${server.enrollmentEpochMs}"
        prefs(c).edit { putString("upload/$key","$generation/${server.lastDataUploadEpochMs}") }
    }

    @Synchronized fun evaluate(c: Context, key: String, house: String, profile: PlantProfiles, sensors: List<GoveeSensor>,
        delivery: NotificationPreferences, limits: NotificationPreferences, fahrenheit: Boolean, now: Long, generation: String = "",
        evidence: JSONObject? = null, earliest: Long = 1L) {
        val store = prefs(c)
        val old = JSONObject(store.getString("episodes/$key","{}") ?: "{}")
        val next = JSONObject()
        val manager = c.getSystemService(NotificationManager::class.java)
        val zone = ZoneId.of(profile.clock)
        if (delivery.masterEnabled && delivery.snoozedUntilEpochMs <= now) for (sensor in sensors) {
            val t = profile.forZone(sensor.zone) ?: continue
            if (!sensor.online || sensor.updatedAtEpochMs !in (now - CURRENT_READING_MAX_AGE_MS)..now) continue
            for (humidity in listOf(false,true)) {
                val value = (if (humidity) sensor.humidityPercent else sensor.temperatureF) ?: continue
                if (!value.isFinite() || humidity && value !in 0.0..100.0) continue
                val id = JSONArray(listOf(sensor.id,humidity)).toString()
                val prior = old.optJSONObject(id)
                if (prior != null && sensor.updatedAtEpochMs < prior.optLong("last")) {
                    if (prior.optLong("last") in (now - CURRENT_READING_MAX_AGE_MS)..now) next.put(id,prior)
                    continue
                }
                val band = t.band(sensor.updatedAtEpochMs, zone, humidity)
                if (band != t.band(now,zone,humidity)) continue
                if (value >= band.first && value <= band.last) continue
                val critical = if (humidity) limits.humidityAlerts && (value <= limits.lowHumidity || value >= limits.highHumidity)
                    else limits.temperatureAlerts && (value <= limits.lowTemperatureF || value >= limits.highTemperatureF)
                if (critical) continue
                val condition = JSONArray(listOf(sensor.zone, t.crop.name, profile.clock, band.toString(),
                    humidity || t.isDay(sensor.updatedAtEpochMs,zone), value < band.first)).toString()
                val signature = if (generation.isEmpty()) condition else "$generation/$condition"
                val prev = prior?.let { PlantEpisode(it.optString("sig"),it.optLong("start"),it.optLong("last")) }
                val observed = nextPlantEpisode(prev,signature,sensor.updatedAtEpochMs)
                val server = evidence?.optJSONObject(id)
                val first = server?.optLong("start") ?: 0L
                val last = server?.optLong("last") ?: 0L
                // Only bridge a viewer gap with collector evidence for this exact sensor, band, period and enrollment.
                val episode = if (server?.optString("sig") == condition && first in earliest..last &&
                    last in (sensor.updatedAtEpochMs-CURRENT_READING_MAX_AGE_MS)..sensor.updatedAtEpochMs)
                    observed.copy(start=first) else observed
                val posted = prior?.optBoolean("posted") == true && prev?.start == episode.start && prev.signature == signature
                val active = episode.qualifies
                var text = prior?.optString("text").orEmpty()
                val tag = "$channel/$key/$id"
                if (active) {
                    fun display(v: Double) = if (humidity) "${v.roundToInt()}%" else if (fahrenheit) "${v.roundToInt()}°F"
                        else "${((v-32)*5/9).roundToInt()}°C"
                    val metric = if (humidity) "Humidity" else "Temperature"
                    val direction = if (value < band.first) "below" else "above"
                    val description = "$metric ${display(value)} · $direction ${t.crop.label.lowercase()} target " +
                        "${display(band.first.toDouble())}–${display(band.last.toDouble())} for ${(episode.last-episode.start)/60000} min"
                    text = "${sensor.zone} · ${sensor.name} · $description"
                    if (manager.areNotificationsEnabled() && (!posted || prev.last != episode.last)) {
                        manager.createNotificationChannel(NotificationChannel(channel,"Plant range warnings",NotificationManager.IMPORTANCE_LOW))
                        manager.notify(tag,notice,NotificationCompat.Builder(c,channel)
                            .setSmallIcon(R.drawable.ic_notification_greenhouse).setContentTitle("$house · ${sensor.name}")
                            .setContentText(description).setStyle(NotificationCompat.BigTextStyle().bigText("${sensor.zone} · $description"))
                            .setOnlyAlertOnce(true).setSilent(true).setTimeoutAfter(maxOf(1,episode.last+CURRENT_READING_MAX_AGE_MS-now)).build())
                    }
                }
                if (!active && prior?.optBoolean("posted") == true) manager.cancel(tag,notice)
                next.put(id,JSONObject().put("sig",signature).put("start",episode.start).put("last",episode.last).put("posted",active).put("text",text))
            }
        }
        for (id in old.keys()) if (!next.has(id) && old.optJSONObject(id)?.optBoolean("posted") == true)
            manager.cancel("$channel/$key/$id",notice)
        if (next.length()>0) {
            val encoded = next.toString()
            if(encoded != old.toString()) store.edit { putString("episodes/$key",encoded) }
        } else if (old.length()>0) store.edit { remove("episodes/$key") }
    }

    fun active(c: Context, key: String, now: Long): List<String> {
        val rows = JSONObject(prefs(c).getString("episodes/$key","{}") ?: "{}")
        return rows.keys().asSequence().mapNotNull { id -> rows.optJSONObject(id)?.takeIf {
            it.optBoolean("posted") && it.optLong("last") in (now-CURRENT_READING_MAX_AGE_MS)..now
        }?.optString("text") }.filter { it.isNotBlank() }.sorted().toList()
    }

    @Synchronized fun clear(c: Context, key: String) {
        val store = prefs(c)
        val old = JSONObject(store.getString("episodes/$key","{}") ?: "{}")
        val manager = c.getSystemService(NotificationManager::class.java)
        for (id in old.keys()) manager.cancel("$channel/$key/$id",notice)
        store.edit { remove("episodes/$key"); remove("upload/$key") }
    }

    @Synchronized fun prune(c: Context, owner: CloudEnrollment, remote: Boolean, allowed: Set<String>) {
        val stored = prefs(c).all.keys.filter { it.startsWith("episodes/") }
        for (entry in stored) {
            val key = entry.removePrefix("episodes/")
            val parts = runCatching { JSONArray(key) }.getOrNull() ?: continue
            if (parts.optString(0) == owner.tenantId && parts.optString(1) == owner.deviceId &&
                parts.optString(2).startsWith("local/") != remote && key !in allowed) clear(c,key)
        }
    }

    @Synchronized fun forget(c: Context) {
        val store = prefs(c)
        store.all.keys.filter { it.startsWith("episodes/") }.forEach { clear(c,it.removePrefix("episodes/")) }
        store.edit { clear() }
    }
}
