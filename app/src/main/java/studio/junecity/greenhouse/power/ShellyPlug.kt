package studio.junecity.greenhouse.power

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

internal fun localPlugAddress(value: String): String? {
    val address = value.trim()
    val host = address.substringBefore(':')
    if (':' in address && address.substringAfter(':').toIntOrNull()?.let { it in 1..65535 && it.toString() == address.substringAfter(':') } != true) return null
    val octets = host.split('.')
    if (octets.size != 4 || octets.any { it.toIntOrNull()?.let { n -> n in 0..255 && n.toString() == it } != true }) return null
    val (a,b) = octets.map(String::toInt)
    return value.trim().takeIf { a == 10 || a == 192 && b == 168 || a == 172 && b in 16..31 }
}

internal fun plugKey(id: String, password: String): String = hash("admin:$id:$password")
internal fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

internal class PlugLoginRequired : IOException("Enter the plug’s device password.")
internal class ShellyPlug(private val host: String, private val id: String = "", private val key: String? = null,
                         private val client: OkHttpClient = localClient, private val bluetooth: PlugBluetooth? = null) {
    init { require(localPlugAddress(host) != null || bluetooth != null && isBluetoothPlug(host)) { "Enter the plug’s local Wi-Fi address." } }

    private fun call(method: String, params: JSONObject = JSONObject()): JSONObject {
        if (bluetooth != null) return bluetoothPlugCall(method, params, id, key, bluetooth::exchange)
        val payload = JSONObject().put("id", 1).put("method", method).put("params", params)
        val request = Request.Builder().url("http://$host/rpc").header("Connection","close").post(payload.toString().toRequestBody(json)).build()
        var next = request
        repeat(2) { attempt ->
            client.newCall(next).execute().use { response ->
                if (response.code == 401) {
                    val challenge = response.challenges().firstOrNull { it.scheme.equals("Digest", true) }
                    val nonce = challenge?.authParams?.get("nonce")
                    if (key == null || attempt > 0 || nonce == null || id.isEmpty() || challenge.realm != id ||
                        !nonce.matches(Regex("[a-zA-Z0-9+/=._:-]{1,256}"))) throw PlugLoginRequired()
                    val cn = UUID.randomUUID().toString()
                    val digest = hash("$key:$nonce:00000001:$cn:auth:"+hash("POST:/rpc"))
                    val auth = """Digest username="admin", realm="$id", nonce="$nonce", uri="/rpc", algorithm=SHA-256, qop=auth, nc=00000001, cnonce="$cn", response="$digest"""".trim()
                    next = request.newBuilder().header("Authorization",auth).build()
                } else {
                    if (!response.isSuccessful) throw IOException("Plug returned HTTP ${response.code}.")
                    val body = response.body.source()
                    require(!body.request(128L * 1024)) { "Unexpected plug response." }
                    val result = JSONObject(body.readUtf8())
                    if (id.isNotEmpty()) require(result.optString("src").equals(id,true)) { "Different device at this address." }
                    result.optJSONObject("error")?.let { throw IOException(it.optString("message","Plug declined the request.").take(160)) }
                    return result.getJSONObject("result")
                }
            }
        }
        throw PlugLoginRequired()
    }

    fun identity(): String {
        val info = call("Shelly.GetDeviceInfo")
        val device = info.getString("id")
        require(info.optString("model") == "S4PL-00116US" && device.matches(Regex("(?i)shellyplugusg4-[0-9a-f]{12}"))) {
            "Choose a Shelly Plug US Gen4."
        }
        return device
    }
    fun prepareBluetooth() {
        val radio = bluetooth ?: return
        // Older firmware exposes RPC directly. Newer firmware requires a persistent bond.
        val config = call("BLE.GetConfig")
        if (config.optJSONObject("rpc")?.optBoolean("enable") == false) {
            val changed = call("BLE.SetConfig", JSONObject().put("config", JSONObject().put("rpc", JSONObject().put("enable",true))))
            check(!changed.optBoolean("restart_required")) { "Bluetooth enabled. Restart the plug when safe, then connect again." }
        }
        val firmware = call("Shelly.GetDeviceInfo").optString("ver").substringBefore('.').toIntOrNull() ?: 0
        if (firmware >= 2 && !radio.bonded()) {
            call("BLE.StartPairing", JSONObject().put("timeout", 60))
            radio.bond()
        }
    }

    fun status(): JSONObject {
        val all = call("Shelly.GetStatus")
        val sw = all.getJSONObject("switch:0")
        val total = sw.getJSONObject("aenergy").getDouble("total")
        require(total.isFinite() && total >= 0)
        return JSONObject().put("wh", total).put("on",sw.getBoolean("output")).apply {
            for ((name,field) in mapOf("watts" to "apower","volts" to "voltage","amps" to "current")) {
                sw.optDouble(field).takeIf { it.isFinite() }?.let { put(name,it) }
            }
            sw.optJSONObject("temperature")?.optDouble("tF")?.takeIf(Double::isFinite)?.let { put("internalF",it) }
            all.optJSONObject("illuminance:0")?.optString("illumination")?.takeIf { it in listOf("dark","twilight","bright") }?.let { put("light",it) }
            val timerStart = sw.optLong("timer_started_at")
            val duration = sw.optLong("timer_duration")
            if (timerStart > 0 && duration > 0) put("timerEnds", (timerStart + duration) * 1000)
            sw.optJSONArray("errors")?.let { put("faults",it) }
            put("time",System.currentTimeMillis())
        }
    }
    fun switch(on: Boolean, seconds: Int? = null) {
        identity()
        val params=JSONObject().put("id",0).put("on",on)
        if(seconds!=null) { require(seconds in 1..86400); params.put("toggle_after",seconds) }
        call("Switch.Set",params)
    }
    fun schedules(): JSONArray = call("Schedule.List").getJSONArray("jobs")
    fun schedule(spec: String, on: Boolean) {
        identity()
        if (bluetooth != null && call("Sys.GetStatus").optLong("unixtime") <= 0) {
            call("Sys.SetTime", JSONObject().put("unixtime", System.currentTimeMillis() / 1000))
        }
        val action=JSONObject().put("method","Switch.Set").put("params",JSONObject().put("id",0).put("on",on))
        call("Schedule.Create",JSONObject().put("enable",true).put("timespec",spec).put("calls",JSONArray().put(action)))
    }
    fun enableSchedule(job:Int, enabled:Boolean) {
        identity()
        call("Schedule.Update",JSONObject().put("id",job).put("enable",enabled))
    }
    fun removeSchedule(job:Int) { identity(); call("Schedule.Delete",JSONObject().put("id",job)) }

    companion object {
        private val json="application/json".toMediaType()
        private val localClient=OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(5,TimeUnit.SECONDS).build()
    }
}
