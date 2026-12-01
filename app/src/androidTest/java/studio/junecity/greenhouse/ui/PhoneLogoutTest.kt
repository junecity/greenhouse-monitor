package studio.junecity.greenhouse.ui

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.cloud.CloudOnboardingGate
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.cloud.CognitoAuthManager
import studio.junecity.greenhouse.cloud.CognitoConfiguration
import studio.junecity.greenhouse.settings.CloudEnrollment
import studio.junecity.greenhouse.settings.SecureSettingsStore

class PhoneLogoutTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun viewerCanCancelThenLogOutAndOnlySameAccountCanResume() {
        checkLogout(CloudDeviceRole.ViewerClient)
    }

    @Test fun serverWithPairingCredentialCanLogOutWithoutACognitoUser() {
        checkLogout(CloudDeviceRole.GreenhouseServer)
    }

    private fun checkLogout(role: CloudDeviceRole) {
        compose.waitForIdle()
        val context = compose.activity.applicationContext
        val store = SecureSettingsStore(context)
        val owner = CloudEnrollment(store.cloudDeviceId(), "logout-test-house", role,
            deviceSecret = if (role == CloudDeviceRole.GreenhouseServer) "fixture" else null,
            localSensors = role == CloudDeviceRole.ViewerClient, tenantId = "logout-test-tenant")
        val config = CognitoConfiguration("us-east-1", "us-east-1_FixturePool", "fixtureclientid0123456789", "https://fixture.invalid")
        compose.activityRule.scenario.onActivity { activity ->
            activity.setGreenhouseContent {
                LogOutSetting(role) {
                    CognitoAuthManager(activity, config).also { it.initialize() }.signOut()
                    store.logOut(owner)
                }
            }
        }
        compose.onNodeWithText("Log out").assertIsDisplayed()
        store.acceptCloudEnrollment(owner)
        compose.onNodeWithText("Log out").performClick()
        assertTrue(amberFraction(compose.onNodeWithText("Cancel")) > 0.001)
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(owner, store.cloudEnrollment())
        compose.onNodeWithText("Log out").performClick()
        compose.onNodeWithText("Log out of this phone?").assertIsDisplayed()
        val confirm = compose.onNode(hasText("Log out") and hasAnyAncestor(isDialog()))
        assertTrue(amberFraction(confirm) > 0.001)
        confirm.performClick()
        compose.waitUntil(8000) { store.cloudEnrollment() == null }
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { relaunched ->
            relaunched.setGreenhouseContent {
                CloudOnboardingGate(config, null, onEnrolled = {}, onSetup = {}) {
                    androidx.compose.material3.Text("Private dashboard")
                }
            }
        }
        compose.onNodeWithText("Sign in").assertIsDisplayed()
        compose.onNodeWithText("Private dashboard").assertDoesNotExist()
        val reopened = SecureSettingsStore(context)
        assertTrue(reopened.requiresSignIn())
        reopened.saveCloudEnrollment(owner)
        assertNull(reopened.cloudEnrollment())
        val signedOutId = reopened.cloudDeviceId()
        assertNotEquals(owner.deviceId, signedOutId)
        assertNull(reopened.returningViewer(owner.copy(tenantId = "other")))
        if (role == CloudDeviceRole.ViewerClient) {
            assertEquals(owner.deviceId, reopened.viewerDeviceId(owner.tenantId))
            assertEquals(signedOutId, reopened.viewerDeviceId("other"))
            assertEquals(owner, reopened.returningViewer(owner.copy(localSensors = false)))
        } else {
            assertNull(reopened.returningViewer(owner))
        }
    }
}
