package studio.junecity.greenhouse.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorTrendChartTest {
    @Test fun shellyHistoryCoversTheTwoHourBatteryReportingIntervalWithDeliveryTime() {
        assertEquals(125 * minute, trendGapLimit(daily = false, shellyWifi = true))
    }

    @Test fun otherSensorsAndDailyHistoryKeepTheirExistingGapLimits() {
        assertEquals(10 * minute, trendGapLimit(daily = false, shellyWifi = false))
        assertEquals(1440 * minute, trendGapLimit(daily = true, shellyWifi = true))
    }

    private val minute = 60_000L
}
