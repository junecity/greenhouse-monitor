package studio.junecity.greenhouse.ui

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity

class SensorShopTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun opensExactLinkAndSuppressesExpiredPrice() {
        val sensor = ShopSensor("Bench sensor", "https://www.amazon.com/dp/B012345678?tag=test-20&ref_=demo%2Bvalue",
            null, "$24.99", System.currentTimeMillis() - 3_700_000)
        var opened: String? = null
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent { ShopList(listOf(sensor), false, false, {}) { opened = it.url } }
        }
        compose.onNodeWithText("Bench sensor").assertIsDisplayed()
        compose.onNodeWithText("$24.99").assertDoesNotExist()
        compose.onNodeWithText("View on Amazon ↗").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(sensor.url, opened) }
    }
}
