package studio.junecity.greenhouse.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.backup.CloudRecovery
import studio.junecity.greenhouse.cloud.*
import studio.junecity.greenhouse.settings.*

class BackupActionStyleTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun firstBackupIsAnAmberButtonAndTheDialogUsesAmberText() {
        org.junit.Assume.assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val context = compose.activity.applicationContext
        val store = SecureSettingsStore(context)
        val previous = store.cloudEnrollment()
        val owner = CloudEnrollment("style-device", "", CloudDeviceRole.ViewerClient, localSensors = true, tenantId = "style-fixture")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val body = when (chain.request().url.encodedPath) {
                "/v1/greenhouse-plan" -> """{"houses":[{"id":"style-house","name":"A-Frame","active":true,"free":true}],"extraSlots":0,"maxExtraSlots":10,"revision":1}"""
                "/v1/recovery/style-house/status" -> """{"revision":0,"thisCollector":false}"""
                else -> error("Unexpected backup request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body(body.toResponseBody()).build()
        }.build()
        try {
            store.acceptCloudEnrollment(owner)
            GreenhousePlanCache.resetLocalCollectorOwner(context, owner)
            val gateway = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", owner.deviceId),
                tokens = { "fixture-token" }, client = client)
            val recovery = CloudRecovery(context, owner, gateway)
            compose.activityRule.scenario.onActivity { activity ->
                activity.setGreenhouseContent { Surface { CloudRecoveryPanel(recovery, allowSaves = true) {} } }
            }
            val label = "Turn on cloud backup"
            compose.waitUntil(10_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            val primary = compose.onNodeWithText(label)
            primary.assertIsEnabled().assertHasClickAction()
            assertTrue("Enabled primary action should have an amber fill", amberFraction(primary) > 0.4)
            primary.performClick()
            compose.onNodeWithText("Save A-Frame to the cloud?").assertIsDisplayed()
            for (text in listOf("Cancel", "Confirm")) {
                val button = compose.onNodeWithText(text)
                assertTrue("Expected amber text on $text", amberFraction(button) > 0.001)
            }
            compose.onNodeWithText("Cancel").performClick()
            primary.assertIsEnabled()
        } finally {
            if (previous == null) store.clearCloudEnrollment() else {
                store.acceptCloudEnrollment(previous)
                GreenhousePlanCache.resetLocalCollectorOwner(context, previous)
            }
        }
    }
}

internal fun amberFraction(node: SemanticsNodeInteraction): Double {
    val pixels = node.captureToImage().toPixelMap()
    var amber = 0
    for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
        if (pixels[x, y].toArgb() == DashboardTokens.Amber.toArgb()) amber++
    }
    return amber.toDouble() / (pixels.width * pixels.height)
}
