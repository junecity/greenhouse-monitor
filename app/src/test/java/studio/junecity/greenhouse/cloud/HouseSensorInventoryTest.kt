package studio.junecity.greenhouse.cloud

import org.junit.Assert.assertEquals
import org.junit.Test
import studio.junecity.greenhouse.model.*

class HouseSensorInventoryTest {
    @Test fun countsAssignedSensorsOnceAndSeparatesFreshReadingsByHouse() {
        val now = 1_000_000L
        fun sensor(id: String, time: Long = now) =
            GoveeSensor(id, "sku", id, 72.0, 50.0, online = true, updatedAtEpochMs = time)
        val prefs = AppPreferences(greenhouses = listOf(GreenhouseConfig(), GreenhouseConfig("annex", "A-Frame"),
            GreenhouseConfig("empty", "Empty")), sensorGreenhouseIds = mapOf("ble" to "annex", "old" to "annex", "loose" to ""))
        val sensors = listOf(sensor("main-sensor"), sensor("ble"), sensor("ble"), sensor("old", 100), sensor("loose"))
        assertEquals(mapOf("main" to HouseSensorCount(1, 1), "annex" to HouseSensorCount(1, 2),
            "empty" to HouseSensorCount(0, 0)), prefs.houseSensorCounts(sensors, now))
    }
}
