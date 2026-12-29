package studio.junecity.greenhouse.cloud

import okhttp3.RequestBody.Companion.asRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PlayCatalog(val productId: String, val basePlanId: String, val accountBinding: String, val licenseTest: Boolean)
data class VideoCheckout(val disabled: Boolean, val catalog: PlayCatalog?)

data class CloudApiConfig(val baseUrl: String, val deviceId: String) {
    init {
        require(baseUrl.startsWith("https://")) { "Cloud API must use HTTPS" }
        require(deviceId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._:-]{7,79}"))) { "Invalid cloud device ID" }
    }
}

fun interface CloudTokenProvider { suspend fun accessToken(): String }

class CloudApiException(val statusCode: Int, message: String) : IllegalStateException(message)

class AuthenticatedCloudGateway(
    private val config: CloudApiConfig,
    private val tokens: CloudTokenProvider? = null,
    private val deviceSecret: String? = null,
    private val client: OkHttpClient = OkHttpClient()
) : GreenhouseCloudGateway {
    init { require((tokens == null) != (deviceSecret == null)) { "Exactly one cloud credential is required" } }

    suspend fun bootstrap(): CloudAccount {
        // The body is identical for a newly created account (201) and an existing one (200).
        val (status, body) = requestWithStatus("POST", "/v1/bootstrap", null)
        val json = requireNotNull(body)
        return CloudAccount(json.getString("accountId"), json.getString("tenantId"), newlyCreated = status == 201)
    }

    suspend fun registerServerDevice(greenhouseId: String): RegisteredDevice = CloudJsonCodec.device(
        request(
            "POST", "/v1/devices",
            JSONObject().put("deviceId", config.deviceId).put("greenhouseId", greenhouseId).put("role", "GREENHOUSE_SERVER")
        )
    )

    suspend fun registerClientDevice(): RegisteredDevice = CloudJsonCodec.device(
        request("POST", "/v1/devices", JSONObject().put("deviceId", config.deviceId).put("role", "VIEWER_CLIENT"))
    )

    suspend fun requestServerUpdate(deviceId: String, versionCode: Int, requireManaged: Boolean, updateMode: String? = null) {
        request("POST", "/v1/devices/${segment(deviceId)}/update-request",
            JSONObject().put("versionCode", versionCode).put("requireManaged", requireManaged).putOpt("updateMode", updateMode))
    }

    internal suspend fun requestServerUpdate(device: RegisteredDevice, versionCode: Int) {
        val mode = device.installMode()
        requestServerUpdate(device.id, versionCode, mode == InstallMode.MANAGED, device.updateMode?.let { mode.name })
    }

    internal suspend fun serverUpdatePackage(): JSONObject =
        request("GET", "/v1/devices/${segment(config.deviceId)}/update-package")

    suspend fun currentDevice(): RegisteredDevice = CloudJsonCodec.device(request("GET", "/v1/devices/current"))

    suspend fun devices(): List<AccountDevice> {
        val json = request("GET", "/v1/devices")
        val values = json.optJSONArray("devices") ?: JSONArray()
        return (0 until values.length()).map { CloudJsonCodec.accountDevice(values.getJSONObject(it)) }
    }

    suspend fun setDeviceEnabled(deviceId: String, enabled: Boolean): RegisteredDevice = CloudJsonCodec.device(
        request("POST", "/v1/devices/${segment(deviceId)}/state", JSONObject().put("enabled", enabled))
    )

    suspend fun setDeviceConnected(deviceId: String, connected: Boolean): RegisteredDevice = CloudJsonCodec.device(
        request("POST", "/v1/devices/${segment(deviceId)}/connection", JSONObject().put("connected", connected))
    )

    suspend fun createServerInvitation(
        greenhouseId: String,
        greenhouseName: String,
        replaceServerDeviceId: String? = null,
        planHouseId: String? = null
    ): ServerPairingInvitation {
        val body = JSONObject().put("greenhouseId", greenhouseId).put("greenhouseName", greenhouseName)
        replaceServerDeviceId?.let { body.put("replaceServerDeviceId", it) }
        planHouseId?.let { body.put("planHouseId", it) }
        return CloudJsonCodec.serverInvitation(request("POST", "/v1/server-pairing/invitations", body))
    }

    suspend fun pendingServerPairings(): List<ServerPairingRequest> {
        val values = request("GET", "/v1/server-pairing/requests").optJSONArray("requests") ?: JSONArray()
        return (0 until values.length()).map { CloudJsonCodec.serverPairingRequest(values.getJSONObject(it)) }
    }

    suspend fun approveServerPairing(requestId: String) {
        request("POST", "/v1/server-pairing/requests/${segment(requestId)}/approve")
    }

    override suspend fun createPairingChallenge(serverDeviceId: String) =
        CloudJsonCodec.pairing(request("POST", "/v1/devices/${segment(serverDeviceId)}/pairing-challenges"))

    override suspend fun claimPairingChallenge(displayCode: String, viewerDeviceId: String) = CloudJsonCodec.device(
        request("POST", "/v1/pairing-challenges/claim", JSONObject().put("pairingCode", displayCode).put("viewerDeviceId", viewerDeviceId))
    )

    suspend fun archiveRequest(house: String, action: String, body: JSONObject? = null): JSONObject =
        request(if (body == null) "GET" else "POST", "/v1/greenhouses/${segment(house)}/recordings/${segment(action)}", body)

    internal suspend fun reportHouseSensors(houses: JSONObject, observedAt: Long) {
        request("POST", "/v1/greenhouse-plan/sensor-counts",
            JSONObject().put("houses", houses).put("observedAt", observedAt))
    }

    internal suspend fun greenhousePlanRequest(action: String? = null, body: JSONObject? = null): GreenhousePlanState {
        val path = if (action == null) "/v1/greenhouse-plan" else "/v1/greenhouse-plan/${segment(action)}"
        return GreenhousePlanState.parse(request(if (action == null) "GET" else "POST", path, body))
    }

    suspend fun uploadMovie(house: String, file: java.io.File) = withContext(Dispatchers.IO) {
        val digest = java.security.MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val bytes = ByteArray(65536)
            while (true) {
                val count = input.read(bytes)
                if (count < 0) break
                digest.update(bytes, 0, count)
            }
        }
        val md5 = android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP)
        val requestId = UUID.fromString(file.nameWithoutExtension.substringAfter("-Cloud-")).toString()
        val permit = archiveRequest(house, "upload", JSONObject().put("bytes", file.length())
            .put("md5", md5).put("requestId", requestId))
        if (permit.optBoolean("alreadyUploaded")) return@withContext
        val upload = Request.Builder().url(permit.getString("url")).header("Content-MD5", md5)
            .put(file.asRequestBody("video/mp4".toMediaType())).build()
        check(upload.url.isHttps)
        client.newCall(upload).execute().use { response ->
            if (!response.isSuccessful) throw CloudApiException(response.code, "Upload failed. Retry in Playback.")
        }
    }

    suspend fun verifyArchivePurchase(house: String, token: String) {
        check(archiveRequest(house, "verify", JSONObject().put("purchaseToken", token)).getBoolean("active"))
    }

    suspend fun videoCheckout(): VideoCheckout {
        val result = request("GET", "/v1/entitlement")
        val offer = result.optJSONObject("checkout")
        return VideoCheckout(
            result.optString("videoAccessMode") == "DISABLED",
            offer?.let { PlayCatalog(it.getString("productId"), it.getString("basePlanId"), it.getString("accountBinding"), licenseTest = true) }
        )
    }

    suspend fun verifyVideoPurchase(productId: String, token: String) {
        val result = request("POST", "/v1/subscriptions/google-play/verify",
            JSONObject().put("productId", productId).put("purchaseToken", token))
        check(result.getString("state") == "ACTIVE" && result.getString("source") == "GOOGLE_PLAY_VERIFIED")
    }

    override suspend fun entitlement() = CloudJsonCodec.entitlement(request("GET", "/v1/entitlement"))

    override suspend fun createRemoteStreamingSession(greenhouseId: String, viewerDeviceId: String) = CloudJsonCodec.streamingSession(
        request("POST", "/v1/greenhouses/${segment(greenhouseId)}/stream-sessions", JSONObject().put("requestId", UUID.randomUUID().toString()))
    )

    suspend fun pendingRemoteStreamingSession(serverDeviceId: String): RemoteStreamingSession? =
        requestOrNull("GET", "/v1/devices/${segment(serverDeviceId)}/stream-sessions")?.let(CloudJsonCodec::streamingSession)

    suspend fun refreshRemoteStreamingConnection(sessionId: String): RemoteStreamingSession =
        CloudJsonCodec.streamingSession(request("POST", "/v1/stream-sessions/${segment(sessionId)}/connection"))

    suspend fun renewRemoteStreamingLease(sessionId: String): Long =
        request("POST", "/v1/stream-sessions/${segment(sessionId)}/lease").getLong("authorizationExpiresAtEpochMs")

    override suspend fun endRemoteStreamingSession(sessionId: String) {
        requestOrNull("DELETE", "/v1/stream-sessions/${segment(sessionId)}")
    }

    override suspend fun reportHeartbeat(heartbeat: GreenhouseHeartbeat): HeartbeatReply {
        return requestOrNull(
            "POST", "/v1/devices/${segment(heartbeat.serverDeviceId)}/heartbeat",
            JSONObject().put("greenhouseId", heartbeat.greenhouseId)
                .put("recordedAtEpochMs", heartbeat.recordedAtEpochMs)
                .put("sensorConnectionHealthy", heartbeat.sensorConnectionHealthy)
                .put("criticalTemperature", heartbeat.criticalTemperature)
                .put("temperatureEvaluated", heartbeat.temperatureEvaluated)
                .put("temperatureObservations", heartbeat.temperatureObservations?.let { observations ->
                    JSONArray(observations.map { observation ->
                        JSONObject().put("sensorId", observation.sensorId).put("sensorName", observation.sensorName)
                            .put("temperatureF", observation.value).put("lowF", observation.low)
                            .put("highF", observation.high).put("measuredAtEpochMs", observation.measuredAtEpochMs)
                    })
                })
                .put("humidityAlertsEnabled", heartbeat.humidityAlertsEnabled)
                .put("humidityObservations", heartbeat.humidityObservations?.let { observations ->
                    JSONArray(observations.map { observation ->
                        JSONObject().put("sensorId", observation.sensorId).put("sensorName", observation.sensorName)
                            .put("humidityPercent", observation.value).put("lowHumidity", observation.low)
                            .put("highHumidity", observation.high).put("measuredAtEpochMs", observation.measuredAtEpochMs)
                    })
                })
                .put("alertRules", heartbeat.alertRules?.toJson() ?: JSONObject.NULL.takeIf { heartbeat.appliedAlertRulesRevision != null })
                .put("appliedAlertRulesRevision", heartbeat.appliedAlertRulesRevision)
                .put("temperatureBreach", heartbeat.temperatureBreach?.let { breach ->
                    JSONObject().put("sensorName", breach.sensorName)
                        .put("temperatureF", breach.temperatureF).put("limitF", breach.limitF)
                        .put("direction", breach.direction.name).put("measuredAt", breach.measuredAtEpochMs / 1000)
                })
                .put("batteryPercent", heartbeat.batteryPercent)
                .put("charging", heartbeat.charging)
                .put("networkType", heartbeat.networkType)
                .put("wifiSignalStrength", heartbeat.wifiSignalStrength)
                .put("sensorCount", heartbeat.sensorCount)
                .put("sensorProvider", heartbeat.sensorProvider)
                .put("cameraStatus", heartbeat.cameraStatus)
                .put("remoteRecordingReady", heartbeat.remoteRecordingReady)
                .put("lastSensorSyncEpochMs", heartbeat.lastSensorSyncEpochMs)
                .put("lastDataUploadEpochMs", heartbeat.lastDataUploadEpochMs)
                .put("managedUpdates", heartbeat.managedUpdates)
                .put("updateMode", heartbeat.updateMode)
                .put("updateStatusRequestId", heartbeat.updateStatusRequestId)
                .put("updateStatus", heartbeat.updateStatus)
                .put("appVersion", heartbeat.appVersion)
                .put("appVersionCode", studio.junecity.greenhouse.BuildConfig.VERSION_CODE)
        )?.let { response ->
            val command = response.optInt("requestedUpdateCode").takeIf { it > 0 }?.let {
                ServerUpdateCommand(it, response.optString("requestedUpdateMode").takeUnless { response.isNull("requestedUpdateMode") },
                    response.optString("requestedUpdateId").takeUnless { response.isNull("requestedUpdateId") })
            }
            HeartbeatReply(command, response.optJSONObject("alertRules")?.let(AlertRuleState::parse),
                response.optBoolean("remoteRecordingPending"))
        } ?: HeartbeatReply()
    }

    suspend fun pendingAlerts(viewer: Boolean): AlertInbox {
        val json = request("GET", if (viewer) "/v1/alerts?includeRecovered=true&includeHumidity=true&includeSensorOutageAlarms=true" else "/v1/alerts")
        val values = json.getJSONArray("alerts")
        val alerts = (0 until values.length()).map { CloudJsonCodec.alert(values.getJSONObject(it)) }
        val inventory = if (viewer && !json.optBoolean("offlineIncidentsVerified") &&
            alerts.any { it.type == MonitoringAlertType.ServerOffline }) {
            runCatching { devices().map { it.device } }.getOrNull()
        } else null
        val verified = json.optBoolean("criticalIncidentsVerified")
        val active = currentAlerts(alerts, inventory, verified)
        val visible = if (!viewer && !json.optBoolean("offlineIncidentsVerified") && ServerHeartbeatReceipt.recent(config.deviceId)) {
            active.filterNot { it.type == MonitoringAlertType.ServerOffline && it.serverId == config.deviceId }
        } else active
        return AlertInbox(visible, json.optBoolean("complete", alerts.size < 50),
            json.optBoolean("complete") && verified, json.optBoolean("sensorTemperatureInbox"), json.optBoolean("sensorHumidityInbox"))
    }

    suspend fun acknowledgeAlert(alertId: String) {
        requestOrNull("POST", "/v1/alerts/${segment(alertId)}/acknowledge")
    }

    suspend fun alertRules(greenhouseId: String): AlertRuleState = AlertRuleState.parse(
        request("GET", "/v1/greenhouses/${segment(greenhouseId)}/alert-rules")
    )

    suspend fun saveAlertRules(greenhouseId: String, expectedRevision: Int, rules: AlertRules): AlertRuleState {
        require(expectedRevision >= 0 && rules.valid())
        val body = JSONObject().put("expectedRevision", expectedRevision).put("rules", rules.toJson())
        return AlertRuleState.parse(request("POST", "/v1/greenhouses/${segment(greenhouseId)}/alert-rules", body))
    }

    suspend fun uploadGreenhouseBackup(greenhouseId: String, backup: JSONObject) {
        val path = "/v1/greenhouses/${segment(greenhouseId)}/backup"
        uploadSensorSnapshot(backup) { payload -> requestOrNull("POST", path, JSONObject().put("backup", payload)) }
    }

    suspend fun greenhouseBackup(greenhouseId: String): JSONObject? =
        requestOrNull("GET", "/v1/greenhouses/${segment(greenhouseId)}/backup")?.optJSONObject("backup")

    internal suspend fun temperatureBackup(greenhouseId: String): JSONObject? =
        requestOrNull("GET", "/v1/greenhouses/${segment(greenhouseId)}/backup?temperatureOnly=true&includeHumidity=true")?.optJSONObject("backup")

    internal suspend fun recovery(houseId: String, action: RecoveryAction, body: JSONObject? = null) =
        request(if (action == RecoveryAction.Save) "POST" else "GET",
            "/v1/recovery/${segment(houseId)}/${action.path}", body)

    internal suspend fun pairWifiSensor(houseId: String, name: String, zone: String): WifiSensorPairing {
        val result = request("POST", "/v1/greenhouses/${segment(houseId)}/wifi-sensors",
            JSONObject().put("name", name).put("zone", zone))
        return WifiSensorPairing(result.getString("id"), result.getString("endpoint"))
    }

    internal suspend fun listWifiSensors(houseId: String, localHouseId: String) =
        wifiSensors(request("GET", "/v1/greenhouses/${segment(houseId)}/wifi-sensors").getJSONArray("sensors"), localHouseId)

    internal suspend fun editWifiSensor(houseId: String, id: String, name: String, zone: String) {
        request("POST", "/v1/greenhouses/${segment(houseId)}/wifi-sensors/${segment(wifiRegistrationId(id))}",
            JSONObject().put("name", name).put("zone", zone))
    }

    internal suspend fun removeWifiSensor(houseId: String, id: String) {
        request("DELETE", "/v1/greenhouses/${segment(houseId)}/wifi-sensors/${segment(wifiRegistrationId(id))}")
    }

    internal suspend fun wifiSensorHistory(
        houseId: String,
        after: String,
        localHouseId: String,
    ): Pair<List<studio.junecity.greenhouse.model.HistoryReading>, String?> {
        val page = request("GET", "/v1/greenhouses/${segment(houseId)}/wifi-sensors?history=true&after=${after.replace("#", "%23")}")
        val rows = page.getJSONArray("readings")
        return List(rows.length()) { wifiHistory(rows.getJSONObject(it), localHouseId) } to
            rows.optJSONObject(rows.length() - 1)?.getString("cursor")?.takeIf { page.optBoolean("more") }
    }

    private suspend fun request(method: String, path: String, body: JSONObject? = null): JSONObject =
        requestOrNull(method, path, body) ?: JSONObject()

    private suspend fun requestOrNull(method: String, path: String, body: JSONObject? = null): JSONObject? =
        requestWithStatus(method, path, body).second

    private suspend fun requestWithStatus(method: String, path: String, body: JSONObject?): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val authenticatedPath = if (deviceSecret != null) "/v1/device" + path.removePrefix("/v1") else path
        val builder = Request.Builder().url(config.baseUrl.trimEnd('/') + authenticatedPath)
            .header("x-greenhouse-device-id", config.deviceId)
            .header("Accept", "application/json")
        if (deviceSecret != null) builder.header("x-greenhouse-device-secret", deviceSecret)
        else {
            val token = requireNotNull(tokens).accessToken().takeIf(String::isNotBlank) ?: error("Cloud access token unavailable")
            builder.header("Authorization", "Bearer $token")
        }
        val payload = body?.toString()?.toRequestBody(JSON) ?: EMPTY
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(payload)
            "DELETE" -> builder.delete(payload)
            else -> error("Unsupported HTTP method")
        }
        client.newCall(builder.build()).execute().use { response ->
            val content = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val reason = runCatching { JSONObject(content).optString("error") }.getOrNull().orEmpty()
                throw CloudApiException(response.code, reason.ifBlank { "Cloud request failed" })
            }
            response.code to (if (response.code == 204 || content.isBlank()) null else JSONObject(content))
        }
    }

    private fun segment(value: String): String {
        require(value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,79}"))) { "Invalid identifier" }
        return value
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val EMPTY = ByteArray(0).toRequestBody(null)
    }
}

internal enum class RecoveryAction(val path: String) {
    Status("status"), Restore("restore"), Save("save")
}

class ServerPairingGateway(
    private val baseUrl: String,
    private val client: OkHttpClient = OkHttpClient()
) {
    init { require(baseUrl.startsWith("https://")) }

    suspend fun requestPairing(pairingCode: String, serverDeviceId: String, deviceSecret: String): ServerPairingStatus =
        call("/v1/public-server-pairing/requests", JSONObject()
            .put("pairingCode", pairingCode).put("serverDeviceId", serverDeviceId).put("deviceSecret", deviceSecret))

    suspend fun status(requestId: String, serverDeviceId: String, deviceSecret: String): ServerPairingStatus =
        call("/v1/public-server-pairing/status", JSONObject()
            .put("requestId", requestId).put("serverDeviceId", serverDeviceId).put("deviceSecret", deviceSecret))

    private suspend fun call(path: String, body: JSONObject): ServerPairingStatus = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(baseUrl.trimEnd('/') + path)
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            val content = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val reason = runCatching { JSONObject(content).optString("error") }.getOrNull().orEmpty()
                throw CloudApiException(response.code, reason.ifBlank { "Server pairing request failed" })
            }
            CloudJsonCodec.serverPairingStatus(JSONObject(content))
        }
    }
}

object CloudJsonCodec {
    fun accountDevice(json: JSONObject) = AccountDevice(
        device(json), json.getLong("createdAtEpochMs"),
        maxOf(json.getLong("createdAtEpochMs"), json.optLong("enrollmentEpochMs")),
        json.optLongOrNull("lastDataUploadEpochMs")?.takeIf { it > 0 }, json.optBoolean("sensorTemperatureMode"),
        json.optLong("enrollmentEpochMs") > 0, json.optBoolean("sensorHumidityMode")
    )

    fun alert(json: JSONObject) = MonitoringAlert(
        id = json.getString("id"),
        greenhouseId = json.optString("greenhouseId"),
        type = when (json.getString("type")) {
            "CRITICAL_TEMPERATURE" -> MonitoringAlertType.CriticalTemperature
            "CRITICAL_HUMIDITY" -> MonitoringAlertType.CriticalHumidity
            "SERVER_OFFLINE" -> MonitoringAlertType.ServerOffline
            "SENSOR_COMMUNICATION_FAILURE" -> MonitoringAlertType.SensorCommunicationFailure
            else -> MonitoringAlertType.Information
        },
        priority = when (json.getString("priority")) {
            "CRITICAL" -> MonitoringAlertPriority.Critical
            "HIGH" -> MonitoringAlertPriority.High
            else -> MonitoringAlertPriority.Normal
        },
        message = json.getString("message"),
        occurredAtEpochMs = json.getLong("createdAtEpochMs"),
        requiresAcknowledgement = json.optBoolean("requiresAcknowledgement"),
        serverId = json.optNullableString("deviceId"),
        sensorId = json.optNullableString("sensorId"),
        resolvedAtEpochMs = json.optLong("resolvedAtEpochMs").takeIf { it > 0 },
    )

    fun pairing(json: JSONObject) = PairingChallenge(
        json.getString("challengeId"), json.getString("displayCode"), json.getString("serverDeviceId"),
        json.getLong("expiresAt") * 1000
    )

    fun serverInvitation(json: JSONObject) = ServerPairingInvitation(
        json.getString("invitationId"), json.getString("displayCode"), json.getString("greenhouseId"),
        json.getString("greenhouseName"), json.getLong("expiresAt") * 1000
    )

    fun serverPairingRequest(json: JSONObject) = ServerPairingRequest(
        json.getString("requestId"), json.getString("serverDeviceId"), json.getString("greenhouseId"),
        json.getString("greenhouseName"), json.optNullableString("replaceServerDeviceId"), json.getString("state"),
        json.getLong("createdAtEpochMs"), json.getLong("expiresAtEpochMs")
    )

    fun serverPairingStatus(json: JSONObject): ServerPairingStatus {
        val device = if (json.optString("state") == "APPROVED") device(json) else null
        return ServerPairingStatus(json.getString("requestId"), json.getString("state"), json.getLong("expiresAt") * 1000, device)
    }

    fun device(json: JSONObject) = RegisteredDevice(
        json.getString("id"), json.optString("tenantId"),
        CloudDeviceRole.valueOf(if (json.getString("role") == "GREENHOUSE_SERVER") "GreenhouseServer" else "ViewerClient"),
        json.optBoolean("enabled", true), json.optNullableString("greenhouseId"),
        json.optBoolean("online", false), json.optLongOrNull("lastSeenAtEpochMs"),
        json.optBoolean("communicationSuspended", false), json.optNullableString("clientRole"),
        json.optNullableString("appVersion"), json.optInt("appVersionCode").takeIf { it > 0 },
        json.optInt("requestedUpdateCode").takeIf { it > 0 }, json.optBoolean("managedUpdates"), json.optNullableString("updateStatus"),
        json.optInt("latestReleaseCode").takeIf { it > 0 }, json.optNullableString("latestReleaseName"),
        json.has("latestReleaseCode"), json.optNullableString("updateMode"), json.optNullableString("requestedUpdateMode")
    )

    fun entitlement(json: JSONObject): EntitlementSnapshot {
        val features = json.optJSONArray("features") ?: JSONArray()
        return EntitlementSnapshot(
            json.getString("accountId"), AccountPlan.valueOf(json.getString("plan").titleCase()),
            EntitlementState.valueOf(json.getString("state").titleCase()),
            when (json.getString("source")) {
                "GOOGLE_PLAY_VERIFIED" -> EntitlementSource.GooglePlayBackendVerification
                "COMPLIMENTARY_BACKEND_GRANT" -> EntitlementSource.BackendComplimentaryGrant
                else -> EntitlementSource.None
            },
            (0 until features.length()).mapNotNull { if (features.getString(it) == "REMOTE_LIVE_VIDEO") EntitlementFeature.RemoteLiveVideo else null }.toSet(),
            json.optLongOrNull("expiresAt")?.times(1000), json.getLong("verifiedAt") * 1000
        )
    }

    fun streamingSession(json: JSONObject): RemoteStreamingSession {
        val ice = json.getJSONArray("iceServers")
        return RemoteStreamingSession(
            json.getString("id"), json.getString("greenhouseId"), json.getString("serverDeviceId"), json.getString("viewerDeviceId"),
            json.getString("signalingChannelArn"), json.getString("region"),
            (0 until ice.length()).map { index ->
                val item = ice.getJSONObject(index); val urls = item.getJSONArray("urls")
                IceServer((0 until urls.length()).map(urls::getString), item.optString("username").ifBlank { null }, item.optString("credential").ifBlank { null })
            },
            json.getLong("expiresAtEpochMs"), json.getString("signalingWebSocketUrl"), json.optNullableString("peerClientId"),
            json.optLongOrNull("authorizationExpiresAtEpochMs")
        )
    }

    private fun String.titleCase() = lowercase().replaceFirstChar(Char::uppercase)
    private fun JSONObject.optLongOrNull(name: String) = if (has(name) && !isNull(name)) getLong(name) else null
    private fun JSONObject.optNullableString(name: String) = if (has(name) && !isNull(name)) getString(name).ifBlank { null } else null
}

/** Keep current readings and settings deliverable if verbose history exceeds the API size limit. */
internal suspend fun uploadSensorSnapshot(backup: JSONObject, send: suspend (JSONObject) -> Unit) {
    var payload = backup
    while (true) {
        try {
            send(payload)
            return
        } catch (error: CloudApiException) {
            val history = payload.optJSONArray("history")
            if (error.statusCode != 413 || history == null) throw error
            if (payload.has("dailyLast") && history.length() <= 128) {
                payload = JSONObject(payload.toString()).apply { remove("dailyLast") }
                continue
            }
            if (history.length() == 0) throw error
            val recent = org.json.JSONArray()
            for (index in (history.length() + 1) / 2 until history.length()) recent.put(history.get(index))
            payload = JSONObject().apply {
                payload.keys().forEach { key -> put(key, if (key == "history") recent else payload.get(key)) }
            }
        }
    }
}
