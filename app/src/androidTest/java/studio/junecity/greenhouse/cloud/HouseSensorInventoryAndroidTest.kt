package studio.junecity.greenhouse.cloud

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*

class HouseSensorInventoryAndroidTest {
    @Test fun standaloneCollectorReportsChangesIncludingLastSensorRemoval() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val secure = SecureSettingsStore(context)
        assumeTrue(android.os.Build.MODEL.contains("sdk", true) && secure.cloudEnrollment() == null)
        val owner = CloudEnrollment("fixture-" + java.util.UUID.randomUUID(), "", CloudDeviceRole.ViewerClient)
        val layouts = AppPreferencesStore(context, "_standalone")
        val sensors = CurrentSensorStore(context, "_standalone")
        val previous = layouts.exportJson()
        val hadLayouts = layouts.hasSavedSettings
        val priorSensors = sensors.load()
        val requests = mutableListOf<JSONObject>()
        val http = OkHttpClient.Builder().addInterceptor { call ->
            val request = call.request()
            assertEquals("/v1/greenhouse-plan/sensor-counts", request.url.encodedPath)
            requests.add(JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).getJSONObject("houses"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("{}".toResponseBody()).build()
        }.build()
        val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", owner.deviceId), {"fixture"}, client = http)
        try {
            secure.saveCloudEnrollment(owner)
            layouts.save(AppPreferences(greenhouses = listOf(GreenhouseConfig("annex", "A-Frame"))))
            sensors.save(listOf(GoveeSensor("a", "sku", "one", 72.0, 41.0, true, System.currentTimeMillis(), "annex")))
            HouseSensorInventory.report(context, owner, api)
            HouseSensorInventory.report(context, owner, api)
            assertEquals(1, requests.size)
            assertEquals(1, requests.single().getJSONObject("annex").getInt("connected"))
            sensors.save(emptyList())
            HouseSensorInventory.report(context, owner, api)
            assertEquals(0, requests.last().getJSONObject("annex").getInt("total"))
            assertEquals(0, requests.last().getJSONObject("annex").getInt("connected"))
        } finally {
            secure.clearCloudEnrollment()
            sensors.save(priorSensors)
            if (hadLayouts) layouts.importJson(previous) else layouts.clear()
        }
    }
}
