package studio.junecity.greenhouse.power

import androidx.test.platform.app.InstrumentationRegistry
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.cloud.GreenhouseBackupStore
import studio.junecity.greenhouse.settings.AppPreferencesStore
import studio.junecity.greenhouse.settings.CloudEnrollment
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class PlugBluetoothRadioTest {
    @Test fun discoversAndControlsEmulatedOutletOverGatt() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("plugRadio") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val address = runBlocking {
            withTimeout(20000) { nearbyBluetoothPlugs(context).first { it.first == "ShellyPlugUSG4-QA" }.second }
        }
        val house = AppPreferencesStore(context).load().activeGreenhouse
        val server = CloudEnrollment("server-plug-radio", "qa-house", CloudDeviceRole.GreenhouseServer, tenantId = "radio-qa")
        val viewer = server.copy(deviceId = "viewer-plug-radio", role = CloudDeviceRole.ViewerClient)
        val meter = PlugMeter(context, powerScope(context, server, house.id))
        val remote = PlugMeter(context, powerScope(context, viewer, house.id))
        val id = meter.api(address).identity()
        assertEquals("shellyplugusg4-c12100000048", id)
        val plug = meter.api(address, id)
        plug.prepareBluetooth()
        try {
            plug.switch(true)
            meter.connect(address, id, null, plug.status(), ZoneOffset.UTC)
            meter.poll(requireNotNull(meter.link()), ZoneOffset.UTC)
            val snapshot = GreenhouseBackupStore(context).snapshot(server)
            val readings = snapshot.getJSONObject("powerMeters").getJSONObject(house.id)
            assertFalse(readings.toString().contains(address))
            remote.importRemote(readings)
            assertNull(remote.link())
            assertEquals(125.0, remote.remote().getJSONObject("last").getDouble("watts"), 0.0)
            plug.switch(false)
            assertFalse(plug.status().getBoolean("on"))
        } finally {
            meter.disconnect()
            remote.importRemote(null)
            plug.switch(false)
        }
    }
}
