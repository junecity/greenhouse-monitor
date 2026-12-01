package studio.junecity.greenhouse.cloud

import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.data.TemperatureDeparture
import studio.junecity.greenhouse.model.GoveeSensor

class GreenhouseTrendTest {
    private val now = 1_795_484_000_000L
    private val top = TemperatureDeparture("a", "Top", now, 64.0, 72.0, 76.0, 38.0, 5,
        true, 35, 55.0, listOf(now - 600_000L to 67.0, now to 64.0))
    private val bench = top.copy(sensorId = "b", name = "Bench", minutesToLimit = null)
    private val group = GreenhouseTrend("Main Greenhouse", listOf(top, bench))
    private fun reading(id: String, temperature: Double = 64.0, online: Boolean = true) =
        GoveeSensor(id, "H5179", id, temperature, 80.0, online, now)

    @Test fun groupDropsOnlyInactiveRecoveredOrCriticalSensors() {
        assertEquals(listOf(bench), group.current(listOf(reading("b")), now, 55.0, 95.0).departures)
        for (a in listOf(reading("a", online = false), reading("a", 55.0), reading("a", 72.0))) {
            val result = group.current(listOf(a, reading("b")), now, 55.0, 95.0)
            assertEquals(mapOf("b" to (true to false)), result.stages)
        }
    }

    @Test fun reportRoundTripPreservesDistinctStagesAndExpires() {
        val json = group.toJson()
        assertEquals(group, GreenhouseTrend.decode(json, now))
        assertTrue(requireNotNull(GreenhouseTrend.decode(json, now + 600_001L)).departures.isEmpty())
    }
}
