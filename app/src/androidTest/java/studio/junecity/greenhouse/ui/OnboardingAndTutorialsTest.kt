package studio.junecity.greenhouse.ui

import androidx.core.view.descendants
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.sp
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.cloud.CloudOnboardingGate
import studio.junecity.greenhouse.cloud.CognitoConfiguration
import studio.junecity.greenhouse.settings.SecureSettingsStore

class OnboardingAndTutorialsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun welcomeSeparatesSignInAndAccountCreation() {
        compose.activityRule.scenario.onActivity { activity ->
            check(SecureSettingsStore(activity).cloudEnrollment() == null) { "Run on a fresh test profile." }
            activity.setContent {
                CloudOnboardingGate(CognitoConfiguration("us-east-1", "us-east-1_FixturePool",
                    "fixtureclientid0123456789", "https://fixture.invalid"), null, onEnrolled = {}, onSetup = {}) {}
            }
        }
        compose.onNodeWithText("Create free account").performClick()
        compose.onNodeWithText("Create your free account").assertIsDisplayed()
        compose.onNodeWithText("Use 10 characters or more.").assertIsDisplayed()
        compose.onNodeWithText("Email").performTextInput("grower@example.test")
        compose.onNodeWithText("Password").performTextInput("short")
        compose.onNodeWithText("Create account").performClick()
        compose.onNodeWithText("Use at least 10 characters.").assertExists()
        compose.onNodeWithText("Already have an account? Sign in").performClick()
        compose.onNodeWithText("Forgot password?").assertIsDisplayed()
    }

    @Test fun compactCardShowsInstallationLessonsWithoutOpeningASection() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                Box(Modifier.size(354.dp, 160.dp).testTag("tutorial-card")) { VideoTutorials() }
            }
        }
        compose.onNodeWithContentDescription("Installation, 2 videos").assertIsDisplayed()
        compose.onNodeWithText("Install Greenhouse Studio on Android").assertIsDisplayed()
        compose.onNodeWithText("Greenhouse Studio overview").assertIsDisplayed()
        val card = compose.onNodeWithTag("tutorial-card").captureToImage().asAndroidBitmap()
        compose.activity.openFileOutput("tutorial-sections.png", android.content.Context.MODE_PRIVATE).use {
            check(card.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun everyBundledTutorialPlaysFromTheFreeLibrary() {
        compose.activityRule.scenario.onActivity {
            it.setContent { Box(Modifier.size(354.dp, 154.dp)) { VideoTutorials() } }
        }
        for (section in tutorialSections) {
            compose.onNodeWithContentDescription("${section.title}, ${section.lessons.size} videos").performScrollTo().assertIsDisplayed()
            for (tutorial in section.lessons) {
                compose.onNode(hasText(tutorial.title) and hasClickAction()).performScrollTo().performClick()
                compose.onNodeWithText("Close").assertIsDisplayed()
                compose.waitUntil(10000) {
                    compose.runOnIdle {
                        android.view.inspector.WindowInspector.getGlobalWindowViews()
                            .filterIsInstance<android.view.ViewGroup>()
                            .flatMap { it.descendants.toList() }
                            .filterIsInstance<android.widget.VideoView>()
                            .any { it.isPlaying && it.currentPosition > 0 }
                    }
                }
                compose.onNodeWithText("Close").performClick()
                compose.onNodeWithText(tutorial.title).assertIsDisplayed()
            }
        }
    }

    @Test fun tutorialsStayVisibleWithoutAccessAndReturnAfterStopping() {
        var allowed = false
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                TimedLiveView(Modifier.fillMaxSize(), { it.sp }, { _, _ -> },
                    tutorials = true, authorize = { allowed }) {
                    Text("Test camera feed")
                }
            }
        }
        compose.onNodeWithText("Tutorials").assertIsDisplayed()
        compose.onNodeWithText("Install Greenhouse Studio on Android").assertIsDisplayed()
        compose.onNodeWithText("Live View").performClick()
        compose.onNodeWithText("Tutorials").assertIsDisplayed()
        compose.onNodeWithText("Test camera feed").assertDoesNotExist()
        compose.runOnIdle { allowed = true }
        compose.onNodeWithText("Live View").performClick()
        compose.onNodeWithText("Test camera feed").assertIsDisplayed()
        compose.onNodeWithText("Stop").performClick()
        compose.onNodeWithText("Tutorials").assertIsDisplayed()
    }
}
