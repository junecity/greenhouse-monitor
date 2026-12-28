package studio.junecity.greenhouse.settings

import android.content.Context
import studio.junecity.greenhouse.widget.widgetScope
import studio.junecity.greenhouse.widget.ClimateWidget
import studio.junecity.greenhouse.widget.LockScreenClimate
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject
import studio.junecity.greenhouse.cloud.ClientTemperatureAlarms
import studio.junecity.greenhouse.cloud.GreenhousePlanWorker
import studio.junecity.greenhouse.cloud.ManagedServerUpdate
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import java.util.UUID

data class CloudSession(
    val apiBaseUrl: String,
    val deviceId: String,
    val accessToken: String,
    val accessTokenExpiresAtEpochMs: Long,
    val refreshToken: String? = null
) {
    fun toJson() = JSONObject().put("apiBaseUrl", apiBaseUrl).put("deviceId", deviceId).put("accessToken", accessToken)
        .put("accessTokenExpiresAtEpochMs", accessTokenExpiresAtEpochMs).put("refreshToken", refreshToken).toString()
    companion object { fun parse(value: String) = JSONObject(value).let { CloudSession(it.getString("apiBaseUrl"), it.getString("deviceId"), it.getString("accessToken"), it.getLong("accessTokenExpiresAtEpochMs"), if(it.has("refreshToken")&&!it.isNull("refreshToken"))it.getString("refreshToken").ifBlank { null }else null) } }
}

data class CloudEnrollment(
    val deviceId: String,
    val greenhouseId: String,
    val role: CloudDeviceRole,
    val deviceSecret: String? = null,
    val localSensors: Boolean = false,
    val tenantId: String = ""
) {
    fun toJson() = JSONObject().put("deviceId", deviceId).put("greenhouseId", greenhouseId).put("role", role.name).put("deviceSecret", deviceSecret).put("localSensors",localSensors).put("tenantId",tenantId).toString()
    companion object {
        fun parse(value: String) = JSONObject(value).let {
            CloudEnrollment(
                it.getString("deviceId"),
                // Older clients persisted Android JSONObject.NULL as the literal "null".
                it.optString("greenhouseId").takeUnless { id -> id == "null" }.orEmpty(),
                CloudDeviceRole.valueOf(it.getString("role")),
                if (it.has("deviceSecret") && !it.isNull("deviceSecret")) it.getString("deviceSecret").ifBlank { null } else null,
                it.optBoolean("localSensors",false), it.optString("tenantId")
            )
        }
    }
}

fun CloudEnrollment?.isStandaloneClient() = this?.role == CloudDeviceRole.ViewerClient && (greenhouseId.isBlank() || localSensors)

class SecureSettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("secure_greenhouse_settings", Context.MODE_PRIVATE)
    private val alias = "greenhouse_govee_api_key"

    // A one-phone installation remains a viewer in the account's authorization model.
    fun sensorKey(enrollment: CloudEnrollment?): String? = when {
        enrollment.isStandaloneClient() -> loadEncrypted("standalone_govee")
        enrollment?.role == CloudDeviceRole.ViewerClient -> null
        enrollment == null && requiresSignIn() -> null
        else -> goveeApiKey()
    }
    fun saveSensorKey(enrollment: CloudEnrollment?, value: String) {
        if (enrollment.isStandaloneClient()) saveEncrypted("standalone_govee", value)
        else if (enrollment?.role != CloudDeviceRole.ViewerClient) saveGoveeApiKey(value)
    }
    fun clearStandaloneKey() = prefs.edit().remove("standalone_govee").apply()

    fun saveGoveeApiKey(value: String) {
        saveEncrypted("govee_key", value)
    }
    fun clearGoveeApiKey() = prefs.edit().remove("govee_key").apply()

    fun saveCameraPairing(value: String) = saveEncrypted("camera_pairing", value)
    fun cameraPairing(): String? = loadEncrypted("camera_pairing")
    fun clearCameraPairing() = prefs.edit().remove("camera_pairing").apply()
    fun saveCloudSession(value: CloudSession) = saveEncrypted("cloud_session", value.toJson())
    fun cloudSession(): CloudSession? = loadEncrypted("cloud_session")?.let { runCatching { CloudSession.parse(it) }.getOrNull() }
    fun clearCloudSession() = prefs.edit().remove("cloud_session").apply()
    private companion object { val enrollmentWrites = Any() }

    internal fun <T> withCurrentEnrollment(expected: CloudEnrollment, apply: () -> T): T? = synchronized(enrollmentWrites) {
        if (cloudEnrollment() == expected) apply() else null
    }

    fun requiresSignIn() = prefs.getBoolean("explicit_logout", false)

    fun acceptCloudEnrollment(value: CloudEnrollment) = synchronized(enrollmentWrites) {
        prefs.edit().remove("explicit_logout").apply()
        saveCloudEnrollment(value)
    }

    fun saveCloudEnrollment(value: CloudEnrollment) = synchronized(enrollmentWrites) {
        if (requiresSignIn()) return@synchronized
        val previous = cloudEnrollment()
        if (previous?.role == CloudDeviceRole.GreenhouseServer && previous != value)
            ManagedServerUpdate.forgetEnrollment(context)
        val sourceChanged = previous?.widgetScope() != value.widgetScope()
        if (sourceChanged)
            context.getSharedPreferences("widget_sync", 0).edit().clear().apply()
        val ownerChanged = previous?.tenantId != value.tenantId || previous.deviceId != value.deviceId || previous.role != value.role
        if (ownerChanged) studio.junecity.greenhouse.cloud.PlantWarnings.forget(context)
        if (ownerChanged)
            GreenhousePlanWorker.clearNotices(context)
        val updateLockScreen = sourceChanged && LockScreenClimate.configured(context)
        if (updateLockScreen) {
            if (ownerChanged) LockScreenClimate.forget(context) else LockScreenClimate.clear(context)
        }
        if (cloudDeviceId() != value.deviceId) saveEncrypted("cloud_device_id", value.deviceId)
        saveEncrypted("cloud_enrollment", value.toJson())
        prefs.edit().remove("last_logout_source").apply()
        if (ownerChanged || previous.localSensors != value.localSensors)
            studio.junecity.greenhouse.cloud.TemperatureTrendNotices.forget(context)
        ClientTemperatureAlarms.forgetIfOwnerChanged(context, previous, value)
        if (updateLockScreen) ClimateWidget.lockScreenChanged(context)
        ClimateWidget.changed(context)
    }
    fun cloudEnrollment(): CloudEnrollment? = loadEncrypted("cloud_enrollment")?.let { runCatching { CloudEnrollment.parse(it) }.getOrNull() }
    fun watchEnrollment(onChange: () -> Unit): () -> Unit {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
            if (key == "cloud_enrollment") onChange()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    // Only restore local data after the API has confirmed the same account on this device.
    internal fun previousLogout(): CloudEnrollment? =
        loadEncrypted("last_logout_source")?.let { CloudEnrollment.parse(it) }

    fun returningViewer(verified: CloudEnrollment): CloudEnrollment? =
        previousLogout()?.takeIf {
            it.role == CloudDeviceRole.ViewerClient &&
            verified.role == CloudDeviceRole.ViewerClient && verified.tenantId.isNotBlank() &&
                it.tenantId == verified.tenantId && it.deviceId == verified.deviceId
        }

    fun logOut(expected: CloudEnrollment) = synchronized(enrollmentWrites) {
        check(cloudEnrollment() == expected)
        if (expected.role == CloudDeviceRole.ViewerClient && expected.tenantId.isNotBlank()) {
            saveEncrypted("viewer_device.${expected.tenantId}", expected.deviceId)
        }
        saveEncrypted("last_logout_source", expected.copy(deviceSecret = null).toJson())
        clearCloudSession()
        prefs.edit().remove("cloud_device_id").apply()
        clearCloudEnrollment(explicitLogout = true)
        context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
    }

    internal fun privacyReceipt(): String? = loadEncrypted("privacy_receipt")

    internal fun savePrivacyReceipt(value: String) {
        require(value.matches(Regex("[A-Za-z0-9_-]{43}")))
        saveEncrypted("privacy_receipt", value)
    }

    // Only purge caches for the same enrollment that submitted the request.
    // Never erase a different collector's workspace or send hardware commands.
    internal fun forgetDeletedAccount(expected: CloudEnrollment?) = synchronized(enrollmentWrites) {
        if (expected == null || cloudEnrollment() != expected) return@synchronized
        val suffix = if (expected.isStandaloneClient()) "_standalone" else ""
        clearCloudSession()
        clearCloudEnrollment(explicitLogout = true)
        prefs.edit().remove("last_logout_source").remove("viewer_device.${expected.tenantId}")
            .remove("cloud_device_id").remove("cloud_greenhouse_id").commit()
        if (expected.isStandaloneClient()) clearStandaloneKey()
        if (expected.role == CloudDeviceRole.GreenhouseServer) {
            clearCameraPairing()
            clearGoveeApiKey()
        }
        val plans = context.getSharedPreferences("greenhouse_plan_access", Context.MODE_PRIVATE)
        val edit = plans.edit()
        plans.all.keys.filter { expected.tenantId.isNotBlank() && it.contains(JSONObject.quote(expected.tenantId)) }
            .forEach { edit.remove(it) }
        edit.apply()
        AppPreferencesStore(context, suffix).clear()
        ZoneAssignmentStore(context, suffix).clear()
        CurrentSensorStore(context, suffix).clear()
        val archive = if (expected.role == CloudDeviceRole.ViewerClient && !expected.isStandaloneClient())
            studio.junecity.greenhouse.data.viewerHistorySuffix(expected) else suffix
        studio.junecity.greenhouse.data.HistoryStore(context, archive).use { it.clear() }
        context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
    }

    fun clearCloudEnrollment(explicitLogout: Boolean = false) = synchronized(enrollmentWrites) {
        ManagedServerUpdate.forgetEnrollment(context)
        // Delayed widget or monitor work can start in a new process immediately after sign-out.
        val edit = prefs.edit().remove("cloud_enrollment")
        if (explicitLogout) edit.putBoolean("explicit_logout", true)
        check(edit.commit())
        if (LockScreenClimate.configured(context)) {
            LockScreenClimate.forget(context)
            ClimateWidget.lockScreenChanged(context)
        }
        ClientTemperatureAlarms.forget(context)
        studio.junecity.greenhouse.cloud.PlantWarnings.forget(context)
        studio.junecity.greenhouse.cloud.TemperatureTrendNotices.forget(context)
        GreenhousePlanWorker.clearNotices(context)
        context.getSharedPreferences("widget_sync", 0).edit().clear().apply()
        ClimateWidget.changed(context)
    }
    fun viewerDeviceId(tenantId: String): String = loadEncrypted("viewer_device.$tenantId") ?: cloudDeviceId()
    fun cloudDeviceId(): String = stableIdentifier("cloud_device_id", "device")
    fun cloudGreenhouseId(): String = stableIdentifier("cloud_greenhouse_id", "greenhouse")

    internal fun plugCredential(key: String): String? = loadEncrypted("plug.$key")
    internal fun savePlugCredential(key: String, value: String?) {
        if (value == null) prefs.edit().remove("plug.$key").apply() else saveEncrypted("plug.$key", value)
    }

    private fun saveEncrypted(preferenceKey: String, value: String) {
        if (value.isBlank()) { prefs.edit().remove(preferenceKey).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
        prefs.edit().putString(preferenceKey, packed).apply()
    }

    private fun loadEncrypted(preferenceKey: String): String? = runCatching {
        val pieces = prefs.getString(preferenceKey, null)?.split(":", limit = 2) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, Base64.decode(pieces[0], Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(pieces[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private fun stableIdentifier(preferenceKey: String, prefix: String): String {
        loadEncrypted(preferenceKey)?.takeIf { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._:-]{7,79}")) }?.let { return it }
        return "$prefix-${UUID.randomUUID()}".also { saveEncrypted(preferenceKey, it) }
    }

    fun goveeApiKey(): String? = loadEncrypted("govee_key")

    fun saveLocation(latitude: Double, longitude: Double) = prefs.edit().putLong("latitude", latitude.toBits()).putLong("longitude", longitude.toBits()).apply()
    fun location(): Pair<Double,Double>? = if (prefs.contains("latitude")) Double.fromBits(prefs.getLong("latitude",0)) to Double.fromBits(prefs.getLong("longitude",0)) else null

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }
}
