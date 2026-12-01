package studio.junecity.greenhouse.data

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.model.*

class PlantTargetTest {
    @Test fun defaultsZonesAndLocalDayBoundary() {
        val clock = ZoneId.of("America/New_York")
        val before = Instant.parse("2026-11-29T11:59:00Z").toEpochMilli()
        val p = PlantProfiles().updated("",PlantTarget(Crop.Greens)).updated("Zone 1",PlantTarget(Crop.Tropical))
        val tropical = requireNotNull(p.forZone("Zone 1"))
        assertEquals(60..70,tropical.band(before,clock,false))
        assertEquals(70..75,tropical.band(before+60_000,clock,false))
        assertEquals(40..60,tropical.band(before,clock,true))
        assertEquals(Crop.Greens,p.forZone("New zone")?.crop)
        assertEquals(Crop.Greens,p.updated("Zone 1",null).forZone("Zone 1")?.crop)
        assertNull(PlantProfiles().forZone("Zone 1"))
        assertTrue(Crop.entries.all { PlantTarget(it).valid() })
        assertFalse(PlantTarget(Crop.Custom,listOf(60,60,50,55,0,101)).valid())
    }
    @Test fun onlyContinuousFreshObservationsAdvance() {
        val first = nextPlantEpisode(null,"low",1000)
        val middle = nextPlantEpisode(first,"low",601000)
        val reached = nextPlantEpisode(middle,"low",1201000)
        assertFalse(nextPlantEpisode(middle,"low",601000).qualifies)
        assertTrue(reached.qualifies)
        assertFalse(nextPlantEpisode(reached,"high",1261000).qualifies)
        assertFalse(nextPlantEpisode(reached,"low",1801001).qualifies)
    }
}
