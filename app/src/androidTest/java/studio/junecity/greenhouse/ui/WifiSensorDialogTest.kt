package studio.junecity.greenhouse.ui

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.cloud.AuthenticatedCloudGateway
import studio.junecity.greenhouse.cloud.CloudApiConfig
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.cloud.CloudRuntime
import studio.junecity.greenhouse.cloud.WIFI_SENSOR_SKU
import studio.junecity.greenhouse.model.AppScreen
import studio.junecity.greenhouse.model.DeviceStatus
import studio.junecity.greenhouse.model.GoveeSensor
import studio.junecity.greenhouse.model.GreenhouseUiState
import studio.junecity.greenhouse.settings.CloudEnrollment
import studio.junecity.greenhouse.settings.SecureSettingsStore
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class WifiSensorDialogTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val requests = LinkedBlockingQueue<Pair<String, JSONObject>>()
    private val gateway = AuthenticatedCloudGateway(
        CloudApiConfig("https://fixture.invalid", "client-fixture"), tokens = { "fixture" },
        client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val data = Buffer().apply { request.body?.writeTo(this) }.readUtf8()
            requests.add(request.url.encodedPath to JSONObject(data))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"id":"fixture","endpoint":"wss://fixture.invalid/dev"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build(),
    )

    @Test fun pairsToTheSelectedHouseAndKeepsTheWifiPasswordLocal() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent { WifiSensorDialog(gateway, "north-floor", "North greenhouse", {}, {}) }
        }
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("Wi-Fi network name").performScrollTo().performTextInput("Greenhouse")
        compose.onNodeWithText("Wi-Fi password").performScrollTo().performTextInput("greenhouse-fixture")
        compose.onNodeWithText("Continue").performClick()
        val (path, data) = checkNotNull(requests.poll(5, TimeUnit.SECONDS))
        assertEquals("/v1/greenhouses/north-floor/wifi-sensors", path)
        assertEquals(setOf("name", "zone"), data.keys().asSequence().toSet())
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Open Wi-Fi settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Open Wi-Fi settings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Connect sensor").assertIsEnabled()
    }

    @Test fun devicesOpensWifiSetupForStandaloneAndPairedViewers() {
        assumeTrue(CloudRuntime.configurationOrNull()?.apiBaseUrl == "https://fixture.invalid")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val secure = SecureSettingsStore(instrumentation.targetContext)
        assumeTrue(secure.cloudEnrollment() == null)
        try {
            for (standalone in listOf(true, false)) {
                secure.acceptCloudEnrollment(CloudEnrollment(
                    deviceId = "client-wifi-fixture",
                    greenhouseId = if (standalone) "" else "paired-fixture",
                    role = CloudDeviceRole.ViewerClient,
                    tenantId = "tenant-wifi-fixture",
                ))
                compose.activityRule.scenario.onActivity { activity ->
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    activity.setContent {
                        StageScreen(GreenhouseUiState(screen = AppScreen.Settings, standalone = standalone),
                            DeviceStatus(68, false, true), LocalDateTime.now(),
                            {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> }, {}, {}, { _, _, _ -> }, {},
                            Modifier.fillMaxSize(), openSensors = true)
                    }
                }
                val row = compose.onNodeWithText("Add Shelly Wi-Fi sensor")
                row.performScrollTo().assertIsDisplayed()
                if (standalone) {
                    compose.onNodeWithText("Add Shelly Bluetooth sensors").assertIsDisplayed()
                    capture("devices")
                }
                row.performClick()
                compose.onNodeWithText("Add Shelly H&T (Wi-Fi)").assertIsDisplayed()
                if (standalone) capture("setup")
                compose.onNodeWithText("Cancel").performClick()
            }
        } finally {
            secure.clearCloudEnrollment()
        }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("wifiPreview") != "true") return
        compose.waitForIdle()
        android.os.SystemClock.sleep(400)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(instrumentation.targetContext.cacheDir, "wifi-$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()
    }

    @Test fun assignsZoneUsingWifiSensorRegistration() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                WifiSensorDetailsDialog(gateway, "paired-floor",
                    GoveeSensor("shelly-wifi:fixture", WIFI_SENSOR_SKU, "North wall"), {}, {})
            }
        }
        compose.onNodeWithText("Unassigned").performScrollTo().performClick()
        compose.onNodeWithText("Zone 3").performClick()
        compose.onNodeWithText("Save").performClick()
        val (path, data) = checkNotNull(requests.poll(5, TimeUnit.SECONDS))
        assertEquals("/v1/greenhouses/paired-floor/wifi-sensors/fixture", path)
        assertEquals("Zone 3", data.getString("zone"))
    }
}
