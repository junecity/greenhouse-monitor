package studio.junecity.greenhouse.cloud

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.data.SpatialInterpolator
import studio.junecity.greenhouse.model.GreenhouseConfig
import studio.junecity.greenhouse.model.GoveeSensor

class WifiSensorSetupTest {
    private val pairing = WifiSensorPairing("fixture", "wss://example.test/dev?sensor=fixture&key=example")

    @Test fun provisionsLocalWifiAndCertificateCheckedDirectReporting() {
        val calls = mutableMapOf<String, JSONObject>()
        WifiSensorSetup.configureDevice(pairing, "Greenhouse", "garden-fixture") { method, params ->
            calls[method] = params
            when (method) {
                "Shelly.GetDeviceInfo" -> JSONObject().put("id", "shellyhtg3-001122334455")
                "Ws.SetConfig" -> JSONObject().put("restart_required", true)
                else -> JSONObject()
            }
        }
        assertEquals(listOf("Shelly.GetDeviceInfo", "Cloud.SetConfig", "Ws.SetConfig", "Wifi.SetConfig", "Shelly.Reboot"),
            calls.keys.toList())
        assertFalse(calls.getValue("Cloud.SetConfig").getJSONObject("config").getBoolean("enable"))
        val webSocket = calls.getValue("Ws.SetConfig").getJSONObject("config")
        assertEquals(pairing.endpoint, webSocket.getString("server"))
        assertEquals("ca.pem", webSocket.getString("ssl_ca"))
        val wifi = calls.getValue("Wifi.SetConfig").getJSONObject("config").getJSONObject("sta")
        assertEquals("Greenhouse", wifi.getString("ssid"))
        assertEquals("garden-fixture", wifi.getString("pass"))
    }

    @Test fun doesNotConfigureOtherShellyModels() {
        val calls = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) {
            WifiSensorSetup.configureDevice(pairing, "Greenhouse", "garden-fixture") { method, _ ->
                calls += method
                JSONObject().put("id", "shellyplusht-001122334455")
            }
        }
        assertEquals(listOf("Shelly.GetDeviceInfo"), calls)
    }

    @Test fun wifiAndBluetoothShareTheSameFreshnessWindowAndHouseScope() {
        val now = 1_800_000_000_000L
        val house = GreenhouseConfig(id = "north")
        val row = JSONObject().put("id", "fixture").put("name", "North wall").put("zone", "Zone 1")
            .put("observedAt", now - 300_000).put("temperatureF", "71.87").put("humidity", "58.3")
        val wifi = wifiSensors(JSONArray().put(row), house.id).single()
        val bluetooth = GoveeSensor("ble-fixture", "H5179", "Bench", 72.0, 57.0, true, now, house.id)
        assertEquals(2, SpatialInterpolator.currentContributors(listOf(wifi, bluetooth), house, now).size)
        assertEquals(1, SpatialInterpolator.currentContributors(
            listOf(wifi.copy(updatedAtEpochMs = now - 601_000), bluetooth), house, now).size)
        assertEquals(0, SpatialInterpolator.currentContributors(listOf(wifi, bluetooth), GreenhouseConfig(id = "south"), now).size)
        assertEquals(71.87, wifiHistory(row, house.id).temperatureF, 0.0)
    }
}
