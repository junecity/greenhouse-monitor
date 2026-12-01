package studio.junecity.greenhouse.cloud

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.backup.CloudRecovery
import studio.junecity.greenhouse.data.*
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*
import java.util.UUID

class CloudRecoveryTest {
    @Test fun newPhoneRecoversSetupAndHistoryOnlyAfterExplicitRestore() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val secure = SecureSettingsStore(context)
        assumeTestDevice()
        val previous = secure.cloudEnrollment()
        val owner = CloudEnrollment("test-device-${UUID.randomUUID()}", "", CloudDeviceRole.ViewerClient,
            localSensors = true, tenantId = "test-tenant-${UUID.randomUUID()}")
        val suffix = "_standalone"
        val prefs = AppPreferencesStore(context, suffix)
        val original = prefs.load()
        val id = "restore-${UUID.randomUUID()}"
        val sensor = "shelly:$id"
        val time = System.currentTimeMillis() - 1500
        val target = PlanHouse(id, "Test greenhouse", active = true, free = true)
        val state = JSONObject().put("revision", 3).put("lastSavedAtMs", time).put("thisCollector", false)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("Bearer device-test-token", request.header("Authorization"))
            assertEquals(owner.deviceId, request.header("x-greenhouse-device-id"))
            val body = when (request.url.encodedPath) {
                "/v1/greenhouse-plan" -> """{"houses":[{"id":"$id","name":"Test greenhouse","active":true,"free":true}],"extraSlots":0,"maxExtraSlots":10,"revision":4}"""
                "/v1/recovery/$id/status" -> state.toString()
                "/v1/recovery/$id/restore" -> JSONObject(state.toString()).put("setup", JSONObject()
                    .put("name", "Recovered greenhouse").put("lengthFeet", 21).put("widthFeet", 13).put("heightFeet", 9)
                    .put("fuel", "Propane").put("sensors", JSONArray().put(JSONObject().put("id", sensor)
                        .put("model", "Shelly").put("name", "North").put("zone", "Upper").put("position", JSONArray(listOf(3, 5, 1))))))
                    .put("readings", JSONArray().put(JSONArray(listOf(sensor, time, 69.7, 47.5, "Bright")))).toString()
                else -> error("Unexpected request ${request.method} ${request.url.encodedPath}")
            }
            Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        try {
            secure.acceptCloudEnrollment(owner)
            GreenhousePlanCache.resetLocalCollectorOwner(context, owner)
            val gateway = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", owner.deviceId),
                tokens = { "device-test-token" }, client = client)
            val recovery = CloudRecovery(context, owner, gateway)
            assertEquals(target.id, recovery.targets().single().id)
            assertEquals(time, recovery.status(id).lastSavedAtMs)
            assertFalse(prefs.load().greenhouses.any { it.billingHouseId == id })
            assertEquals(1, recovery.restore(id, 3))
            val house = prefs.load().activeGreenhouse
            assertEquals(id, house.billingHouseId)
            assertEquals(target.name, house.name)
            assertEquals(21.0, house.lengthFeet, 0.0)
            assertEquals(9.0, requireNotNull(house.heightFeet), 0.0)
            assertEquals(SensorPosition(3.0, 5.0, 1.0), house.sensorPositions[sensor])
            assertEquals(EnergyUnit.Propane, HeatingStore(context, owner, house.id).settings().unit)
            assertEquals("Upper", ZoneAssignmentStore(context, suffix).exportAssignments()[sensor])
            assertEquals(id, CurrentSensorStore(context, suffix).load().single { it.id == sensor }.greenhouseId)
            HistoryStore(context, suffix).use {
                assertEquals(HistoryReading(sensor, "North", 69.7, 47.5, time, "Bright"),
                    it.sensorReadingsSince(sensor, 0).single())
            }
            assertFalse(recovery.autoEnabled(id))
            assertEquals(3L, CloudRecovery(context, owner, gateway).restoredRevision(id))
        } finally {
            prefs.restore(original)
            if (previous != null) {
                secure.acceptCloudEnrollment(previous)
                GreenhousePlanCache.resetLocalCollectorOwner(context, previous)
            } else secure.clearCloudEnrollment()
        }
    }

    private fun assumeTestDevice() {
        org.junit.Assume.assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
    }
}
