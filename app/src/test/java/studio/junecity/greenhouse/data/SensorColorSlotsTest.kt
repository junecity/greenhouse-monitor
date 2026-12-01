package studio.junecity.greenhouse.data

import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.model.assignSensorSlots
import studio.junecity.greenhouse.ui.sensorSlotColor
import androidx.compose.ui.graphics.toArgb

class SensorColorSlotsTest {
    @Test fun fixedAndGeneratedSensorLabelsStayOutsideThePurpleRange() {
        for (slot in 0 until 1450) {
            val color = sensorSlotColor(slot)
            // In the violet and magenta sector, green is lowest and blue is strong relative to red.
            val redAboveGreen = color.red - color.green
            val blueAboveGreen = color.blue - color.green
            val purple = redAboveGreen >= 0 && blueAboveGreen > 0 && blueAboveGreen >= redAboveGreen * (35f / 60f)
            assertFalse("Purple sensor label at slot $slot", purple)
        }
    }

    @Test fun fiftySensorsKeepDistinctColorsWhenAddedReorderedOrRemoved() {
        val ids = List(50) { "sensor-$it" }
        val first = assignSensorSlots(emptyMap(), ids.take(5))
        val all = assignSensorSlots(first, ids.reversed())
        assertTrue(first.all { (id, slot) -> all[id] == slot })
        assertEquals(50, all.values.map { sensorSlotColor(it).toArgb() }.distinct().size)
        assertEquals(all, assignSensorSlots(all, ids.drop(4)))
        assertEquals(all, assignSensorSlots(all, ids))
    }
}
