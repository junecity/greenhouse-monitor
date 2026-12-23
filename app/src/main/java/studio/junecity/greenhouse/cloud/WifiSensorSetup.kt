package studio.junecity.greenhouse.cloud

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

internal data class WifiSensorPairing(val id: String, val endpoint: String)

internal object WifiSensorSetup {
    private val setupUrl = URI("http://192.168.33.1/rpc").toURL()
    private val identity = Regex("shellyhtg3-[a-fA-F0-9]{12}", RegexOption.IGNORE_CASE)

    suspend fun configure(
        context: Context,
        pairing: WifiSensorPairing,
        ssid: String,
        password: String,
    ) = withContext(Dispatchers.IO) {
        val network = setupNetwork(context)
            ?: error("Join the ShellyHTG3 Wi-Fi network first.")
        configureDevice(pairing, ssid, password) { method, params -> call(network, method, params) }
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
    private fun setupNetwork(context: Context): Network? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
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
