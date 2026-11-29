package studio.junecity.greenhouse.sensors

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import studio.junecity.greenhouse.cloud.GreenhouseBackupStore
import studio.junecity.greenhouse.data.HistoryStore
import studio.junecity.greenhouse.model.GoveeSensor

class ShellyLightHistoryTest {
    @Test fun displayPacketsReachLocalAndSyncedHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sensor = GoveeSensor("shelly:fixture", ShellyModel.Display.sku, "Bench display")
        val stamp = System.currentTimeMillis() - 120_000
        val source = "_test_display_light_source"
        val viewer = "_test_display_light_viewer"
        HistoryStore(context, source).use { local ->
            local.clear()
            try {
                listOf(0, 1, 2).forEachIndexed { i, level ->
                    val bytes = byteArrayOf(0x40, 0x1e, level.toByte(), 0x2e, 50, 0x45, 100, 0)
                    val beacon = requireNotNull(ShellyBeacon.parse(bytes))
                    val packet = ShellyAdvertisement(sensor.id, ShellyModel.Display, beacon, stamp + 60_000L * i)
                    local.insert(requireNotNull(packet.update(sensor)))
                }
                val expected = listOf("Bright", "Twilight", "Dark")
                assertEquals(expected, local.recent().map { it.lightLevel })
                val snapshot = GreenhouseBackupStore(context, source).snapshot()
                val historyOnly = org.json.JSONObject().put("schema", 2).put("history", snapshot.getJSONArray("history"))
                HistoryStore(context, viewer).use { remote ->
                    remote.clear()
                    try {
                        GreenhouseBackupStore(context, viewer).restore(historyOnly)
                        assertEquals(expected, remote.recent().map { it.lightLevel })
                    } finally { remote.clear() }
                }
            } finally { local.clear() }
        }
    }
}
