package studio.junecity.greenhouse.cloud

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.PatternMatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

internal data class WifiSensorPairing(val id: String, val endpoint: String)

internal class WifiSetupNetworkUnavailable : IOException()

internal object WifiSensorSetup {
    private val setupUrl = URI("http://192.168.33.1/rpc").toURL()
    private val identity = Regex("shellyhtg3-[a-fA-F0-9]{12}", RegexOption.IGNORE_CASE)

    // A matching SSID still requires the user to choose the intended sensor in Android’s dialog.
    internal const val SETUP_SSID_PATTERN = "[Ss][Hh][Ee][Ll][Ll][Yy][Hh][Tt][Gg]3-[0-9a-fA-F]{12}"

    suspend fun configure(
        context: Context,
        pairing: WifiSensorPairing,
        ssid: String,
        password: String,
        manuallyJoined: Boolean,
    ) = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manuallyJoined) {
            val network = setupNetwork(manager) ?: error("Join the ShellyHTG3 network in Wi-Fi settings first.")
            configureDevice(pairing, ssid, password) { method, params ->
                ensureActive()
                call(network, method, params)
            }
        } else {
            val available = CompletableDeferred<Network>()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    available.complete(network)
                }

                override fun onUnavailable() {
                    available.completeExceptionally(WifiSetupNetworkUnavailable())
                }
            }
            val specifier = WifiNetworkSpecifier.Builder()
                .setSsidPattern(PatternMatcher(SETUP_SSID_PATTERN, PatternMatcher.PATTERN_ADVANCED_GLOB))
                .build()
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build()
            manager.requestNetwork(request, callback, 45_000)
            try {
                val network = available.await()
                configureDevice(pairing, ssid, password) { method, params ->
                    ensureActive()
                    call(network, method, params)
                }
            } finally {
                // The usual network remains the default where Android supports two Wi-Fi links.
                // Release the setup link before making any cloud calls, including on cancellation.
                manager.unregisterNetworkCallback(callback)
            }
        }
    }

    internal fun configureDevice(
        pairing: WifiSensorPairing,
        ssid: String,
        password: String,
        rpc: (String, JSONObject) -> JSONObject,
    ) {
        val endpoint = URI(pairing.endpoint)
        require(endpoint.scheme == "wss" && !endpoint.host.isNullOrBlank() && endpoint.userInfo == null)
        val info = rpc("Shelly.GetDeviceInfo", JSONObject())
        check(identity.matches(info.optString("id"))) { "This setup supports the Shelly H&T Gen3." }
        val cloud = rpc("Cloud.SetConfig", config(JSONObject().put("enable", false)))
        val websocket = rpc("Ws.SetConfig", config(JSONObject()
            .put("enable", true).put("server", pairing.endpoint).put("ssl_ca", "ca.pem")))
        val wifi = rpc("Wifi.SetConfig", config(JSONObject().put("sta", JSONObject()
            .put("ssid", ssid).put("pass", password).put("enable", true))))
        if (listOf(cloud, websocket, wifi).any { it.optBoolean("restart_required") }) {
            try {
                rpc("Shelly.Reboot", JSONObject())
            } catch (_: IOException) {
                // The sensor can close its setup connection as it restarts. Confirm through the first report.
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun setupNetwork(manager: ConnectivityManager): Network? {
        return manager.allNetworks.firstOrNull { network ->
            manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                manager.getLinkProperties(network)?.linkAddresses?.any {
                    it.address.hostAddress?.startsWith("192.168.33.") == true
                } == true
        }
    }

    private fun config(value: JSONObject) = JSONObject().put("config", value)

    private fun call(network: Network, method: String, params: JSONObject): JSONObject {
        val connection = network.openConnection(setupUrl, java.net.Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.connectTimeout = 4_000
            connection.readTimeout = 4_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            val request = JSONObject().put("id", 1).put("method", method).put("params", params)
            connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode == 401) error("This sensor has a local password. Unlock its setup page first.")
            check(connection.responseCode in 200..299) { "The sensor did not accept its setup settings." }
            val reply = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            check(!reply.has("error") && reply.has("result")) { "The sensor did not accept its setup settings." }
            return reply.optJSONObject("result") ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }
}
