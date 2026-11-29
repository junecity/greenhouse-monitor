package studio.junecity.greenhouse.ui

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.power.*
import studio.junecity.greenhouse.settings.*
import java.time.LocalDate
import java.time.LocalDateTime

class ElectricityHistoryTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun standaloneReadsItsLocalMeter() = showHistory(false)
    @Test fun viewerReadsOnlyTheSelectedServersMeter() = showHistory(true)

    private fun showHistory(remote: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val secure = SecureSettingsStore(context)
        val original = secure.cloudEnrollment()
        val owner = CloudEnrollment("history-test", if (remote) "remote" else "", CloudDeviceRole.ViewerClient,
            tenantId = "energy-ui-test", localSensors = !remote)
        val state = GreenhouseUiState(screen = AppScreen.History, standalone = !remote)
        val today = LocalDate.now(state.weather.zone)
        val meter = PlugMeter(context, powerScope(context, owner, state.preferences.activeGreenhouseId))
        val prefs = context.getSharedPreferences("shelly_plug_meter", Context.MODE_PRIVATE)
        val book = JSONObject().put("id", "shellyplugusg4-ffeeddccbbaa")
            .put("last", JSONObject().put("time", System.currentTimeMillis()).put("wh", 22000))
            .put("days", JSONObject().also { days ->
                listOf(1850, 1020, 2400, 3020).forEachIndexed { i, wh ->
                    days.put(today.minusDays(6L - i).toString(), JSONObject().put("wh", wh))
                }
            })
            .put("usageGaps", JSONObject().put(today.toString(), JSONObject()
                .put("from", today.minusDays(2).toString()).put("wh", 6000)))
        try {
            secure.saveCloudEnrollment(owner)
            compose.activityRule.scenario.onActivity { activity ->
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                activity.setContent {
                    var metric by remember { mutableStateOf(Metric.Temperature) }
                    StageScreen(state.copy(metric = metric), DeviceStatus(80, true, true), LocalDateTime.now(),
                        {}, { metric = it }, {}, {}, { _, _, _ -> }, { _, _ -> }, {}, {}, { _, _, _ -> }, {})
                }
            }
            compose.onNodeWithText("Electricity").performClick()
            if (remote) meter.importRemote(book) else prefs.edit().putString("${meter.scope}.data", book.toString()).commit()
            val amount = compose.onNodeWithContentDescription("6.00 kWh", substring = true)
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription("6.00 kWh", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            amount.performClick()
            compose.onNodeWithText("Across reading gap").assertIsDisplayed()
            compose.onNodeWithText("7d ▾").performClick()
            compose.onNodeWithText("Last 30 days").performClick()
            compose.onNodeWithText("30d ▾").assertIsDisplayed()
            compose.onNodeWithText("Humidity").performClick()
            compose.onNodeWithText("Across reading gap").assertDoesNotExist()
        } finally {
            prefs.edit().remove("${meter.scope}.data").remove("${meter.scope}.remote").commit()
            if (original == null) secure.clearCloudEnrollment() else secure.saveCloudEnrollment(original)
        }
    }
}
