package studio.junecity.greenhouse.data

import org.junit.Assert.assertEquals
import org.junit.Test
import studio.junecity.greenhouse.backup.RECOVERY_WEEK_MS
import studio.junecity.greenhouse.backup.RecoverySampler
import studio.junecity.greenhouse.model.HistoryReading

class RecoverySamplerTest {
    private val now = 1_800_000_000_000L
    private val interval = 900_000L
    private fun row(id: String, time: Long, temp: Double = 61.0) = HistoryReading(id, id, temp, 43.5, time, "Bright")

    @Test fun onlyKeepsNewestActualReadingInEachSlotForSelectedSensors() {
        val sampler = RecoverySampler(setOf("one", "two"), now)
        val recent = row("one", now - 1000)
        val earlier = row("one", now - 1000 - interval)
        val other = row("two", now - 3000)
        listOf(row("outside", now - 5), row("one", now + 1), row("one", now - RECOVERY_WEEK_MS),
            row("one", now - 2000), recent, earlier, other, row("one", now - 25, Double.NaN))
            .forEach(sampler::record)
        assertEquals(listOf(earlier, recent, other), sampler.readings())
    }

    @Test fun boundsDenseHistoryToOneWeek() {
        val sampler = RecoverySampler(setOf("one"), now)
        (0..900).forEach { i -> sampler.record(row("one", now - i * interval)) }
        assertEquals(672, sampler.readings().size)
        assertEquals(now, sampler.readings().last().timestampEpochMs)
        assertEquals(now - 671 * interval, sampler.readings().first().timestampEpochMs)
    }
}
