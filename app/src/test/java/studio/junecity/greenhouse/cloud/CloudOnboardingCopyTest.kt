package studio.junecity.greenhouse.cloud

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudOnboardingCopyTest {
    @Test fun verifiedAccountSignsInBeforeRegistration() = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<String>()
        signInAfterVerification({ calls += "sign in"; true }, { calls += "register" })
        assertEquals(listOf("sign in", "register"), calls)
    }

    @Test fun additionalChallengeOrSignInErrorPreventsRegistration() = kotlinx.coroutines.runBlocking {
        var registered = false
        val unavailable = java.io.IOException("offline")
        assertTrue(runCatching {
            signInAfterVerification({ false }, { registered = true })
        }.exceptionOrNull() is IllegalStateException)
        assertEquals(unavailable, runCatching {
            signInAfterVerification({ throw unavailable }, { registered = true })
        }.exceptionOrNull())
        assertFalse(registered)
    }

    @Test fun unconfirmedSignInOpensVerificationEvenWhenWrapped() {
        class UserNotConfirmedException : Exception()
        assertTrue(requiresEmailConfirmation(UserNotConfirmedException()))
        assertTrue(requiresEmailConfirmation(Exception("Sign in failed", Exception("User is not confirmed."))))
        assertTrue(requiresEmailConfirmation(Exception("Cognito UserNotConfirmedException")))
    }

    @Test fun otherSignInFailuresStayOnSignIn() {
        assertFalse(requiresEmailConfirmation(Exception("Incorrect username or password.")))
        assertFalse(requiresEmailConfirmation(Exception("Password reset required")))
        assertFalse(requiresEmailConfirmation(Exception("Network timeout")))
        assertFalse(requiresEmailConfirmation(kotlinx.coroutines.CancellationException("not confirmed")))
    }

    @Test
    fun settingsUsesPortraitWhileMonitoringScreensRemainLandscape() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, monitoringOrientation(monitoring = true, portraitMonitoringScreen = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, monitoringOrientation(monitoring = true, portraitMonitoringScreen = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, monitoringOrientation(monitoring = false, portraitMonitoringScreen = false))
    }

    @Test
    fun invalidPasswordExplainsHowToCreateAnAccountWithoutProviderBranding() {
        val message = accountErrorMessage(IllegalArgumentException("Incorrect username or password."))

        assertTrue(message.contains("Forgot password"))
        assertFalse(message.contains("AWS", ignoreCase = true))
        assertFalse(message.contains("Cognito", ignoreCase = true))
    }

    @Test
    fun existingAccountDirectsCustomerToPasswordRecovery() {
        val message = accountErrorMessage(IllegalStateException("UsernameExistsException"))

        assertTrue(message.contains("already exists"))
        assertTrue(message.contains("Forgot password"))
    }

    @Test
    fun passwordPolicyIsPresentedInCustomerFriendlyLanguage() {
        val message = accountErrorMessage(IllegalArgumentException("The password given is invalid."))

        assertTrue(message.contains("10 characters"))
    }

    @Test
    fun newAccountPasswordIsValidatedBeforeNetworkSubmission() {
        assertTrue(newAccountPasswordIssue("short") != null)
        assertTrue(newAccountPasswordIssue("ninechars") != null)
        assertTrue(newAccountPasswordIssue("greenhouse") == null)
        assertTrue(newAccountPasswordIssue("ValidPassword1!") == null)
    }

    @Test
    fun staleSignedInSessionGetsActionableRecoveryCopy() {
        val message = accountErrorMessage(IllegalStateException("There is already a signed in user."))

        assertTrue(message.contains("older app session", ignoreCase = true))
        assertTrue(message.contains("Sign in"))
    }

    @Test
    fun nestedAuthenticationCauseIsNotHiddenByGenericWrapper() {
        val message = accountErrorMessage(
            IllegalStateException("Sign in failed", IllegalArgumentException("Incorrect username or password."))
        )

        assertTrue(message.contains("Forgot password"))
    }
}
