package studio.junecity.greenhouse.power

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.cloud.*
import studio.junecity.greenhouse.settings.*
import java.time.ZoneOffset

class PlugSyncTest {
    @Test fun snapshotSharesEnergyButKeepsAddressesAndCredentialsLocal() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val house=AppPreferencesStore(ctx).load().activeGreenhouse
        val server=CloudEnrollment("server-plug-test","plug-test",CloudDeviceRole.GreenhouseServer,tenantId="fixture")
        val viewer=server.copy(deviceId="viewer-plug-test",role=CloudDeviceRole.ViewerClient)
        val local=PlugMeter(ctx,powerScope(ctx,server,house.id))
        val remote=PlugMeter(ctx,powerScope(ctx,viewer,house.id))
        try {
            local.connect("192.168.32.91","shellyplugusg4-ffeeddccbbaa","fixture-secret",
                JSONObject().put("time",System.currentTimeMillis()).put("watts",540).put("wh",2450).put("on",true),ZoneOffset.UTC)
            val snapshot=GreenhouseBackupStore(ctx).snapshot(server)
            val public=snapshot.getJSONObject("powerMeters").getJSONObject(house.id)
            assertFalse(public.toString().contains("192.168.32.91"))
            assertFalse(public.toString().contains("fixture-secret"))
            remote.importRemote(public)
            assertEquals(540,remote.remote().getJSONObject("last").getInt("watts"))
            assertNull(remote.link())
            remote.importRemote(JSONObject().put("last","broken"))
            assertFalse(remote.remote().has("last"))
            local.disconnect()
            assertFalse(GreenhouseBackupStore(ctx).snapshot(server).getJSONObject("powerMeters").has(house.id))
        } finally {
            local.disconnect();remote.importRemote(null)
            ctx.getSharedPreferences("shelly_plug_meter",Context.MODE_PRIVATE).edit().remove("${local.scope}.data").commit()
        }
    }
}
