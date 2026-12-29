package studio.junecity.greenhouse.cloud

enum class AccountPlan { Free, Premium, Complimentary }
enum class EntitlementState { Active, Expired, Revoked, Pending }
enum class EntitlementFeature { RemoteLiveVideo }
enum class EntitlementSource { GooglePlayBackendVerification, BackendComplimentaryGrant, None }
enum class CloudDeviceRole { GreenhouseServer, ViewerClient }

data class CloudPrincipal(
    val accountId: String,
    val tenantId: String,
    val deviceId: String
)

data class RegisteredDevice(
    val id: String,
    val tenantId: String,
    val role: CloudDeviceRole,
    val enabled: Boolean = true,
    val greenhouseId: String? = null,
    val online: Boolean = false,
    val lastSeenAtEpochMs: Long? = null,
    val communicationSuspended: Boolean = false,
    val clientRole: String? = null,
    val appVersion: String? = null, val appVersionCode: Int? = null, val requestedUpdateCode: Int? = null,
    val managedUpdates: Boolean = false, val updateStatus: String? = null,
    val latestReleaseCode: Int? = null, val latestReleaseName: String? = null,
    val hasReleaseCatalog: Boolean = latestReleaseCode != null,
    val updateMode: String? = null,
    val requestedUpdateMode: String? = null
)

/** An account-level client can select among several greenhouse servers. */
internal suspend fun resolveClientGreenhouse(
    selected: String?, registered: String?, devices: suspend () -> List<AccountDevice>
): String {
    selected?.takeIf { it.isNotBlank() && it != "null" }?.let { return it }
    registered?.takeIf { it.isNotBlank() && it != "null" }?.let { return it }
    return devices().asSequence().map { it.device }
        .filter { it.role == CloudDeviceRole.GreenhouseServer && it.enabled && !it.communicationSuspended }
        .mapNotNull { it.greenhouseId }.firstOrNull { it.isNotBlank() && it != "null" }.orEmpty()
}

data class AccountDevice(
    val device: RegisteredDevice,
    val createdAtEpochMs: Long,
    val enrollmentEpochMs: Long = createdAtEpochMs,
    val lastDataUploadEpochMs: Long? = null,
    val sensorTemperatureMode: Boolean = false,
    val reportsEnrollmentTime: Boolean = true,
    val sensorHumidityMode: Boolean = false
)

data class CloudAccount(val accountId: String, val tenantId: String, val newlyCreated: Boolean = false) {
    fun needsQuickStart(afterSignUp: Boolean) = afterSignUp && newlyCreated
}

data class CloudGreenhouse(val id: String, val tenantId: String)

data class EntitlementSnapshot(
    val accountId: String,
    val plan: AccountPlan,
    val state: EntitlementState,
    val source: EntitlementSource,
    val features: Set<EntitlementFeature>,
    val expiresAtEpochMs: Long? = null,
    val verifiedAtEpochMs: Long
) {
    fun allows(feature: EntitlementFeature, nowEpochMs: Long): Boolean =
        state == EntitlementState.Active &&
            feature in features &&
            (expiresAtEpochMs == null || expiresAtEpochMs > nowEpochMs) &&
            source != EntitlementSource.None
}

enum class RemoteAccessDenial {
    Unauthenticated,
    DeviceDisabled,
    CrossTenant,
    WrongDeviceRole,
    PremiumRequired,
    EntitlementExpired,
    EntitlementRevoked
}

sealed interface RemoteAccessDecision {
    data object Allowed : RemoteAccessDecision
    data class Denied(val reason: RemoteAccessDenial) : RemoteAccessDecision
}

object RemoteAccessPolicy {
    fun authorizeViewer(
        principal: CloudPrincipal?,
        viewer: RegisteredDevice,
        server: RegisteredDevice,
        greenhouse: CloudGreenhouse,
        entitlement: EntitlementSnapshot,
        nowEpochMs: Long
    ): RemoteAccessDecision {
        principal ?: return RemoteAccessDecision.Denied(RemoteAccessDenial.Unauthenticated)
        if (!viewer.enabled || !server.enabled) return RemoteAccessDecision.Denied(RemoteAccessDenial.DeviceDisabled)
        if (principal.tenantId != viewer.tenantId || viewer.tenantId != server.tenantId || server.tenantId != greenhouse.tenantId) {
            return RemoteAccessDecision.Denied(RemoteAccessDenial.CrossTenant)
        }
        if (principal.deviceId != viewer.id || viewer.role != CloudDeviceRole.ViewerClient || server.role != CloudDeviceRole.GreenhouseServer) {
            return RemoteAccessDecision.Denied(RemoteAccessDenial.WrongDeviceRole)
        }
        if (entitlement.accountId != principal.accountId) return RemoteAccessDecision.Denied(RemoteAccessDenial.CrossTenant)
        if (entitlement.state == EntitlementState.Revoked) return RemoteAccessDecision.Denied(RemoteAccessDenial.EntitlementRevoked)
        if (entitlement.state == EntitlementState.Expired || entitlement.expiresAtEpochMs?.let { it <= nowEpochMs } == true) {
            return RemoteAccessDecision.Denied(RemoteAccessDenial.EntitlementExpired)
        }
        if (!entitlement.allows(EntitlementFeature.RemoteLiveVideo, nowEpochMs)) {
            return RemoteAccessDecision.Denied(RemoteAccessDenial.PremiumRequired)
        }
        return RemoteAccessDecision.Allowed
    }
}

data class PairingChallenge(
    val challengeId: String,
    val displayCode: String,
    val serverDeviceId: String,
    val expiresAtEpochMs: Long
)

data class ServerPairingInvitation(
    val invitationId: String,
    val displayCode: String,
    val greenhouseId: String,
    val greenhouseName: String,
    val expiresAtEpochMs: Long
)

data class ServerPairingRequest(
    val requestId: String,
    val serverDeviceId: String,
    val greenhouseId: String,
    val greenhouseName: String,
    val replaceServerDeviceId: String?,
    val state: String,
    val createdAtEpochMs: Long,
    val expiresAtEpochMs: Long
)

data class ServerPairingStatus(
    val requestId: String,
    val state: String,
    val expiresAtEpochMs: Long,
    val device: RegisteredDevice? = null
)

data class IceServer(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null
)

data class RemoteStreamingSession(
    val id: String,
    val greenhouseId: String,
    val serverDeviceId: String,
    val viewerDeviceId: String,
    val signalingChannelArn: String,
    val region: String,
    val iceServers: List<IceServer>,
    val expiresAtEpochMs: Long,
    val signalingWebSocketUrl: String? = null,
    val peerClientId: String? = null,
    val authorizationExpiresAtEpochMs: Long? = null
)

data class GreenhouseHeartbeat(
    val serverDeviceId: String,
    val greenhouseId: String,
    val recordedAtEpochMs: Long,
    val sensorConnectionHealthy: Boolean,
    val criticalTemperature: Boolean,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val networkType: String? = null,
    val wifiSignalStrength: Int? = null,
    val sensorCount: Int? = null,
    val sensorProvider: String? = null,
    val cameraStatus: String? = null,
    val lastSensorSyncEpochMs: Long? = null,
    val lastDataUploadEpochMs: Long? = null,
    val appVersion: String? = null,
    val managedUpdates: Boolean = false, val updateStatus: String? = null,
    val updateMode: String? = null, val updateStatusRequestId: String? = null,
    val temperatureEvaluated: Boolean? = null, val temperatureBreach: TemperatureBreach? = null,
    val alertRules: AlertRules? = null, val appliedAlertRulesRevision: Int? = null,
    val temperatureObservations: List<ClimateObservation>? = null,
    val remoteRecordingReady: Boolean = false,
    val humidityObservations: List<ClimateObservation>? = null,
    val humidityAlertsEnabled: Boolean? = null
)

data class ServerUpdateCommand(val versionCode: Int, val requestedMode: String? = null, val id: String? = null) {
    fun key(deviceId: String) = if (id == null) "$deviceId/$versionCode" else "$deviceId/$versionCode/$id"

    fun authorizes(mode: String) = when (mode) {
        "MANAGED" -> requestedMode == null || requestedMode == mode
        "SELF_UPDATE", "CONFIRM_ON_SERVER" -> requestedMode == mode && !id.isNullOrBlank()
        else -> false
    }
}

data class HeartbeatReply(val update: ServerUpdateCommand? = null, val alertRules: AlertRuleState? = null,
    val remoteRecordingPending: Boolean = false)

interface GreenhouseCloudGateway {
    suspend fun createPairingChallenge(serverDeviceId: String): PairingChallenge
    suspend fun claimPairingChallenge(displayCode: String, viewerDeviceId: String): RegisteredDevice
    suspend fun entitlement(): EntitlementSnapshot
    suspend fun createRemoteStreamingSession(greenhouseId: String, viewerDeviceId: String): RemoteStreamingSession
    suspend fun endRemoteStreamingSession(sessionId: String)
    suspend fun reportHeartbeat(heartbeat: GreenhouseHeartbeat): HeartbeatReply
}

