package studio.junecity.greenhouse.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.os.Build
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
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
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.cloud.AuthenticatedCloudGateway
import studio.junecity.greenhouse.cloud.CloudApiConfig
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.cloud.CloudRuntime
import studio.junecity.greenhouse.cloud.WIFI_SENSOR_SKU
import studio.junecity.greenhouse.cloud.WifiNetworkScan
import studio.junecity.greenhouse.cloud.WifiSetupNetworkUnavailable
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
import java.util.concurrent.atomic.AtomicBoolean

class WifiSensorDialogTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val wifiPermission: GrantPermissionRule = if (Build.VERSION.SDK_INT >= 33) {
        GrantPermissionRule.grant(Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    } else {
        GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    private val failFirstReadingCheck = AtomicBoolean(false)
    private val requests = LinkedBlockingQueue<Pair<String, JSONObject>>()
    private val gateway = AuthenticatedCloudGateway(
        CloudApiConfig("https://fixture.invalid", "client-fixture"), tokens = { "fixture" },
        client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val data = Buffer().apply { request.body?.writeTo(this) }.readUtf8()
            requests.add(request.url.encodedPath to (data.takeIf { it.isNotEmpty() }?.let(::JSONObject) ?: JSONObject()))
            val response = if (request.method == "GET") {
                """{"sensors":[{"id":"fixture","name":"Shelly H&T","zone":"Unassigned","observedAt":1780000000000,"temperatureF":72.5,"humidity":57.0}]}"""
            } else {
                """{"id":"fixture","endpoint":"wss://fixture.invalid/dev"}"""
            }
            val code = if (request.method == "GET" && failFirstReadingCheck.getAndSet(false)) 503 else 200
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
                .body(response.toResponseBody("application/json".toMediaType()))
                .build()
        }.build(),
    )

    @Test fun pairsToSelectedHouseAndChecksForReadingsWithoutAnotherTap() {
        var settingsSent = false
        failFirstReadingCheck.set(true)
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                WifiSensorDialog(gateway, "north-floor", "North greenhouse", {}, {},
                    scanNetworks = { WifiNetworkScan(listOf("Greenhouse", "Workshop"), fresh = true) },
                ) { _, ticket, ssid, password, manual ->
                    assertEquals("fixture", ticket.id)
                    assertEquals("Greenhouse", ssid)
                    assertEquals("greenhouse-fixture", password)
                    assertFalse(manual)
                    settingsSent = true
                }
            }
        }
        enterWifiDetails(pickScannedNetwork = true)
        compose.onNodeWithText("Open Wi-Fi settings").assertDoesNotExist()
        compose.onNodeWithText("Connect sensor").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText("Shelly H&T is sending readings to North greenhouse.").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle { check(settingsSent) }
        val (path, payload) = checkNotNull(requests.poll(5, TimeUnit.SECONDS))
        assertEquals("/v1/greenhouses/north-floor/wifi-sensors", path)
        assertEquals(setOf("name", "zone"), payload.keys().asSequence().toSet())
        assertEquals(path, checkNotNull(requests.poll(5, TimeUnit.SECONDS)).first)
        assertEquals(path, checkNotNull(requests.poll(5, TimeUnit.SECONDS)).first)
    }

    @Test fun listsAndSelectsAnAccessPointFromAndroidScanResults() {
        val accessPoint = InstrumentationRegistry.getArguments().getString("wifiFixtureSsid")
        assumeTrue(!accessPoint.isNullOrBlank())
        val ssid = checkNotNull(accessPoint)
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent { WifiSensorDialog(gateway, "north-floor", "North greenhouse", {}, {}) }
        }
        compose.onNodeWithText("Choose Wi-Fi network").performScrollTo().performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText(ssid).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(ssid).performScrollTo().performClick()
        compose.onNodeWithText("Add Shelly H&T (Wi-Fi)").assertIsDisplayed()
        compose.onNodeWithText(ssid).assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsEnabled()
        check(requests.isEmpty()) { "Choosing Wi-Fi must not start cloud registration." }
    }

    @Test fun declinedConnectionOffersManualSetupWithoutRegisteringAgain() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                WifiSensorDialog(gateway, "north-floor", "North greenhouse", {}, {}) { _, _, _, _, manual ->
                    if (!manual) throw WifiSetupNetworkUnavailable()
                }
            }
        }
        enterWifiDetails()
        compose.onNodeWithText("Connect sensor").performClick()
        compose.onNodeWithText("Set up manually").performScrollTo().performClick()
        compose.onNodeWithText("Open Wi-Fi settings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Connect sensor").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Shelly H&T is sending readings to North greenhouse.").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(2, requests.size)
        assertEquals(1, requests.count { it.second.has("name") })
    }

    @Test fun androidShowsWifiApprovalAndReturnsToSetupWhenCancelled() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent { WifiSensorDialog(gateway, "north-floor", "North greenhouse", {}, {}) }
        }
        enterWifiDetails()
        compose.onNodeWithText("Connect sensor").performClick()
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        var cancelled = false
        compose.waitUntil(15_000) {
            val root = ui.rootInActiveWindow
            val windowPackage = root?.packageName?.toString().orEmpty()
            if (windowPackage.startsWith("com.android.settings") || windowPackage.contains("wifi")) {
                val cancel = root?.findAccessibilityNodeInfosByText("Cancel")
                    ?.firstOrNull { it.isClickable && it.text?.toString()?.equals("Cancel", ignoreCase = true) == true }
                cancelled = cancel?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true
            }
            cancelled
        }
        compose.waitUntil(10_000) { ui.rootInActiveWindow?.packageName?.toString() == compose.activity.packageName }
        // Older Settings builds can close a no-results dialog without immediately notifying the app.
        if (compose.onAllNodesWithText("Stop").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Stop").performClick()
        }
        compose.onNodeWithText("Set up manually").performScrollTo().assertIsDisplayed()
    }

    private fun enterWifiDetails(pickScannedNetwork: Boolean = false) {
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("Choose Wi-Fi network").performScrollTo().performClick()
        if (pickScannedNetwork) {
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Greenhouse").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Greenhouse").performScrollTo().performClick()
        } else {
            compose.onNodeWithText("Enter manually").performClick()
            compose.onNodeWithText("Wi-Fi network name").performScrollTo().performTextInput("Greenhouse")
        }
        val password = compose.onNodeWithText("Wi-Fi password")
        password.performScrollTo().performTextInput("greenhouse-fixture")
        if (pickScannedNetwork) {
            val original = AnnotatedString("greenhouse-fixture")
            val masked = AnnotatedString("•".repeat(original.length))
            password.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, masked))
            compose.onNodeWithText("Show").performClick()
            password.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, original))
            compose.onNodeWithText("Hide").performClick()
            password.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, masked))
        }
        compose.onNodeWithText("Continue").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Connect sensor").fetchSemanticsNodes().isNotEmpty()
        }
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
