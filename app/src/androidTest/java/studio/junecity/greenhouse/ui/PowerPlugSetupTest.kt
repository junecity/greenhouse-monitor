package studio.junecity.greenhouse.ui

import android.content.pm.ActivityInfo
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.data.HeatingStore
import studio.junecity.greenhouse.model.GreenhouseUiState

class PowerPlugSetupTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun selectNearbyPlugInPortrait() = checkSetup(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
    @Test fun selectNearbyPlugInLandscape() = checkSetup(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)

    private fun checkSetup(orientation: Int) {
        val state = GreenhouseUiState(standalone = true)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = HeatingStore(context, null, "plug-setup-ui-test")
        val address = "AA:BB:CC:DD:EE:FF"
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = orientation
            activity.setContent {
                PowerPlugDialog(state, store, {}) {
                    flowOf("ShellyPlugUSG4-AABBCCDDEEFF" to address)
                }
            }
        }
        compose.onNodeWithText("Add power plug").performClick()
        val monitor = compose.onNodeWithText("Monitor power")
        monitor.assertIsNotEnabled()
        val device = compose.onNodeWithText("Shelly Plug US Gen4")
        device.performScrollTo().assertIsNotSelected().performClick()
        device.assertIsSelected()
        monitor.performScrollTo().assertIsDisplayed().assertIsEnabled()
        val pixels = monitor.captureToImage().toPixelMap()
        org.junit.Assert.assertEquals(DashboardTokens.Amber, pixels[pixels.width / 4, pixels.height / 2])
        compose.onNodeWithText("Device password (optional)").performScrollTo().performClick()
        compose.onNodeWithText("Plug password").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Back").performScrollTo().performClick()
        compose.onNodeWithText("Electric power").assertIsDisplayed()
    }
}
