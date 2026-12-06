package studio.junecity.greenhouse.cloud

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import studio.junecity.greenhouse.data.TEMPERATURE_TREND_BUILD
import studio.junecity.greenhouse.model.sensorHouse
import studio.junecity.greenhouse.settings.AppPreferencesStore
import studio.junecity.greenhouse.settings.CloudEnrollment
import studio.junecity.greenhouse.settings.CurrentSensorCodec
import studio.junecity.greenhouse.settings.SecureSettingsStore

internal data class ServerTemperatures(
    val house: String,
    val server: String,
    val generation: Long,
    val evaluatedAt: Long,
    val observations: List<ClimateObservation>,
    val uploadTime: Long? = null,
    val humidityEnabled: Boolean? = null
)

internal data class ViewerReadingCheck(val readings: List<ServerTemperatures>, val complete: Boolean)

/** Read the collector's applied limits and inventory without changing the viewer's selected house or history. */
internal fun temperatureSnapshot(
    context: Context, source: AccountDevice, snapshot: JSONObject, now: Long
): ServerTemperatures? {
    if (snapshot.optBoolean("monitoringPaused")) return null
    val house = source.device.greenhouseId ?: return null
    val health = snapshot.serverHealth(house) ?: return null
    if (health.sourceDeviceId != source.device.id || health.reportedAt < source.enrollmentEpochMs ||
        health.reportedAt !in (now - 600_000L)..now || snapshot.optInt("schema") !in 1..2) return null
    val saved = snapshot.optJSONObject("preferences") ?: return null
    val planId = saved.optString("active")
    val plans = saved.optJSONArray("greenhouses") ?: return null
    val plan = (0 until plans.length()).mapNotNull(plans::optJSONObject).find { it.optString("id") == planId } ?: return null
    // The preferences decoder has UI defaults. Only use limits actually present in this snapshot.
    val scoped = !plan.isNull("alertRules")
    val rules = (if (scoped) plan.optJSONObject("alertRules") else saved.optJSONObject("notifications")) ?: return null
    val lowT = rules.optDouble(if (scoped) "lowTemperatureF" else "lowT")
    val highT = rules.optDouble(if (scoped) "highTemperatureF" else "highT")
    val lowH = rules.optDouble(if (scoped) "lowHumidity" else "lowH")
    val highH = rules.optDouble(if (scoped) "highHumidity" else "highH")
    val humidityEnabled = rules.opt(if (scoped) "humidityAlerts" else "humidity") as? Boolean
    if ((!lowT.isFinite() || !highT.isFinite() || lowT >= highT) &&
        (humidityEnabled == null || lowH !in 0.0..100.0 || highH !in 0.0..100.0 || lowH >= highH)) return null
    val preferences = AppPreferencesStore(context).decode(saved)
    val inventory = CurrentSensorCodec.decode(snapshot.optJSONArray("sensors") ?: return null)
        .filter { preferences.sensorHouse(it) == planId && it.updatedAtEpochMs >= source.enrollmentEpochMs }
    val observations = assessTemperature(inventory, lowT, highT, now).observations +
        assessHumidity(inventory, lowH, highH, humidityEnabled == true, now)
    return ServerTemperatures(house, source.device.id, source.enrollmentEpochMs, health.reportedAt, observations,
        source.lastDataUploadEpochMs, humidityEnabled)
}

internal suspend fun AuthenticatedCloudGateway.viewerReadingCheck(
    context: Context, enrollment: CloudEnrollment, inbox: AlertInbox?
): ViewerReadingCheck {
    val inventory = devices()
    try {
        studio.junecity.greenhouse.widget.WidgetSyncWorker.serverUploads(context, enrollment, inventory)
    } catch (e: RuntimeException) {
        android.util.Log.w("GreenhouseWidget", "Unable to schedule widget upload check", e)
    }
    val sources = ClientTemperatureAlarms.readingSources(context, enrollment, inventory, System.currentTimeMillis())
    val secure = SecureSettingsStore(context)
    val prefs = AppPreferencesStore(context).load()
    val delivery = prefs.notifications
    val trendEnabled = delivery.temperatureTrendWarnings && delivery.masterEnabled &&
        delivery.snoozedUntilEpochMs <= System.currentTimeMillis()
    val available = sources.associateWith { "cloud/${it.device.greenhouseId}/${it.device.id}/${it.enrollmentEpochMs}" }
    secure.withCurrentEnrollment(enrollment) {
        val enabledHouses = if (delivery.masterEnabled && delivery.snoozedUntilEpochMs <= System.currentTimeMillis())
            sources.mapNotNull { it.device.greenhouseId }.map { PlantWarnings.source(enrollment,it) }.toSet() else emptySet()
        PlantWarnings.prune(context,enrollment,true,enabledHouses)
        TemperatureTrendNotices.prune(context, "cloud/", if (trendEnabled) available.values.toSet() else emptySet())
    }
    val trendUploads = context.getSharedPreferences("temperature_trend_uploads", Context.MODE_PRIVATE)
    var complete = true
    val readings = mutableListOf<ServerTemperatures>()
    for (source in sources) {
        val temperatureHandled = inbox?.complete == true && inbox.sensorTemperatureInbox && source.sensorTemperatureMode
        val humidityHandled = inbox?.complete == true && inbox.sensorHumidityInbox && source.sensorHumidityMode
        val climateNeeded = !(temperatureHandled && humidityHandled) &&
            !ClientTemperatureAlarms.checkedUpload(context, enrollment, source)
        val key = available.getValue(source)
        val uploaded = source.lastDataUploadEpochMs
        val uploadKey = "${enrollment.tenantId}/${enrollment.deviceId}/$key"
        val trendNeeded = trendEnabled && (source.device.appVersionCode ?: 0) >= TEMPERATURE_TREND_BUILD &&
            uploaded != null && uploaded != trendUploads.getLong(uploadKey, 0)
        val plantKey = PlantWarnings.source(enrollment, requireNotNull(source.device.greenhouseId))
        val plantNeeded = ((source.device.appVersionCode ?: 0) >= 121 || PlantWarnings.hasViewerProfiles(context, plantKey)) &&
            PlantWarnings.needsSnapshot(context,plantKey,uploaded,"${source.device.id}/${source.enrollmentEpochMs}")
        if (!climateNeeded && !trendNeeded && !plantNeeded) continue
        try {
            val snapshot = temperatureBackup(requireNotNull(source.device.greenhouseId))
            if (trendNeeded && snapshot != null) {
                runCatching {
                    val report = trendSnapshot(source, snapshot, System.currentTimeMillis())
                    secure.withCurrentEnrollment(enrollment) {
                        if (report?.departures.isNullOrEmpty()) TemperatureTrendNotices.clear(context, key)
                        else TemperatureTrendNotices.show(context, key, requireNotNull(report), delivery, prefs.temperatureFahrenheit)
                        trendUploads.edit { putLong(uploadKey, requireNotNull(uploaded)) }
                    }
                }.onFailure { android.util.Log.w("GreenhouseTrends", "Unable to process greenhouse trend report", it) }
            }
            if (plantNeeded) secure.withCurrentEnrollment(enrollment) {
                try {
                    PlantWarnings.fromSnapshot(context,enrollment,source,snapshot,delivery,prefs.temperatureFahrenheit,System.currentTimeMillis())
                } catch (e: RuntimeException) {
                    android.util.Log.w("PlantWarnings","Plant warning processing deferred",e)
                }
            }
            if (snapshot == null || !climateNeeded) continue
            val batch = temperatureSnapshot(context, source, snapshot, System.currentTimeMillis()) ?: continue
            readings += batch.copy(observations = batch.observations.filter { observation ->
                if (observation.type == MonitoringAlertType.CriticalHumidity) !humidityHandled else !temperatureHandled
            }, humidityEnabled = batch.humidityEnabled.takeUnless { humidityHandled })
        } catch (c: CancellationException) {
            throw c
        } catch (failure: Exception) {
            if (failure.invalidViewerAuthorization()) throw failure
            if (climateNeeded) complete = false
        }
    }
    return ViewerReadingCheck(readings, complete)
}

internal fun Exception.invalidViewerAuthorization() = this is CloudApiException && statusCode == 403 &&
    message in setOf("device_disabled", "device_revoked", "device_missing", "account_missing",
        "account_identity_mismatch", "account_suspended", "device_credential_invalid")
