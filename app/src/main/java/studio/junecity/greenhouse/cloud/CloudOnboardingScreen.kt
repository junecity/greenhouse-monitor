package studio.junecity.greenhouse.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.amplifyframework.auth.AuthException
import com.amplifyframework.auth.result.step.AuthSignInStep
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import studio.junecity.greenhouse.model.CameraMode
import studio.junecity.greenhouse.settings.CloudEnrollment
import studio.junecity.greenhouse.settings.SecureSettingsStore
import studio.junecity.greenhouse.ui.DashboardTokens
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

private enum class OnboardingStep { Welcome, Auth, Create, Confirm, ResetPassword, ServerApproval }

fun pairingCodeFromPayload(payload: String): String? {
    val value = payload.trim()
    if (value.length in 24..128 && !value.contains("://")) return value
    return runCatching {
        val uri = URI(value)
        if (uri.scheme != "greenhouse" || uri.host != "cloud-pair") null
        else uri.rawQuery.orEmpty().split('&').asSequence().mapNotNull { part ->
            val pieces = part.split('=', limit = 2)
            if (pieces.size == 2 && pieces[0] == "code") URLDecoder.decode(pieces[1], StandardCharsets.UTF_8.name()) else null
        }.firstOrNull()?.takeIf { it.length in 24..128 }
    }.getOrNull()
}

fun serverPairingCodeFromPayload(payload: String): String? {
    val value = payload.trim()
    if (value.length in 24..128 && !value.contains("://")) return value
    return runCatching {
        val uri = URI(value)
        if (uri.scheme != "greenhouse" || uri.host != "server-pair") null
        else uri.rawQuery.orEmpty().split('&').asSequence().mapNotNull { part ->
            val pieces = part.split('=', limit = 2)
            if (pieces.size == 2 && pieces[0] == "code") URLDecoder.decode(pieces[1], StandardCharsets.UTF_8.name()) else null
        }.firstOrNull()?.takeIf { it.length in 24..128 }
    }.getOrNull()
}

fun serverPairingPayload(code: String) = "greenhouse://server-pair?v=1&code=${URLEncoder.encode(code, StandardCharsets.UTF_8.name())}"

fun newDeviceSecret(): String = ByteArray(32).also(SecureRandom()::nextBytes).let {
    Base64.getUrlEncoder().withoutPadding().encodeToString(it)
}

@Composable
internal fun CloudOnboardingGate(
    configuration: CognitoConfiguration?,
    configurationError: String?,
    portraitMonitoringScreen: Boolean = false,
    rotateMonitoringScreen: Boolean = false,
    alarmOverlay: @Composable (showReadings: Boolean) -> Unit = {},
    onEnrolled: (CloudDeviceRole) -> Unit,
    onSetup: (QuickStartData) -> Unit,
    onReturnToAccount: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val secure = remember { SecureSettingsStore(context) }
    var enrollment by remember { mutableStateOf(secure.cloudEnrollment()) }
    var sessionValidated by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(secure) {
        val stop = secure.watchEnrollment {
            if (secure.cloudEnrollment() == null) {
                sessionValidated = false
                enrollment = null
            }
        }
        onDispose { stop() }
    }
    val showMonitoring = configurationError == null &&
        (configuration == null || (enrollment != null && sessionValidated))

    val guidePrefs = remember { context.getSharedPreferences("first_run_guide", Context.MODE_PRIVATE) }
    // Only a paired server resumes setup across launches. A viewer's guide belongs
    // to the new-account flow, never to a previous login on this phone.
    var pending by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(guidePrefs.getString("pending", null).takeIf {
            enrollment?.role == CloudDeviceRole.GreenhouseServer
        })
    }
    val showGuide = showMonitoring && pending != null && pending == enrollment?.deviceId
    fun finishGuide() {
        guidePrefs.edit().remove("pending").apply()
        pending = null
    }
    AppOrientation(showMonitoring && !showGuide, portraitMonitoringScreen, rotateMonitoringScreen)

    when {
        configurationError != null -> CloudSetupShell(
            "Service unavailable",
            "This build cannot connect to Greenhouse Studio account services."
        )
        showGuide -> QuickStartScreen(requireNotNull(enrollment), { finishGuide() }, onCloudRestored = onReturnToAccount) { data ->
            onSetup(data)
            finishGuide()
        }
        showMonitoring -> content()
        else -> CloudOnboarding(
            configuration = requireNotNull(configuration),
            secure = secure,
            existingEnrollment = enrollment,
            onAuthenticated = { sessionValidated = true },
            onComplete = { it, needsGuide ->
                val returning = secure.returningViewer(it)
                if (needsGuide && returning == null) {
                    pending = it.deviceId
                    if (it.role == CloudDeviceRole.GreenhouseServer) {
                        guidePrefs.edit().putString("pending", it.deviceId).apply()
                    } else {
                        guidePrefs.edit().remove("pending").apply()
                    }
                } else {
                    finishGuide()
                }
                val active = returning ?: it
                secure.acceptCloudEnrollment(active)
                enrollment = active
                sessionValidated = true
                if (returning == null) onEnrolled(it.role) else onReturnToAccount()
            }
        )
    }
    // A disconnected, returning viewer can silence the local alarm while session validation retries.
    alarmOverlay(showMonitoring && sessionValidated)
}

@Composable
private fun CloudOnboarding(
    configuration: CognitoConfiguration,
    secure: SecureSettingsStore,
    existingEnrollment: CloudEnrollment?,
    onAuthenticated: () -> Unit,
    onComplete: (CloudEnrollment, Boolean) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val authResult = remember(configuration) { runCatching { CognitoAuthManager(context, configuration).also(CognitoAuthManager::initialize) } }
    val auth = authResult.getOrNull()
    val deviceId = remember { secure.cloudDeviceId() }
    val gateway = remember(auth, deviceId) { auth?.gateway(deviceId) }
    val serverPairing = remember(configuration.apiBaseUrl) { ServerPairingGateway(configuration.apiBaseUrl) }
    var step by remember { mutableStateOf(OnboardingStep.Welcome) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmationCode by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var serverRequestId by remember { mutableStateOf<String?>(null) }
    var serverSecret by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(authResult.exceptionOrNull()?.let(::accountErrorMessage)) }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val code = result.contents?.let(::serverPairingCodeFromPayload)
        if (code == null) message = "That is not a valid Greenhouse Studio server pairing code"
        else {
            pairingCode = code
            serverSecret = newDeviceSecret()
            serverRequestId = null
            message = null
            step = OnboardingStep.ServerApproval
        }
    }
    val runAction: (suspend () -> Unit) -> Unit = { action ->
        scope.launch {
            busy = true
            message = null
            try { action() }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { message = accountErrorMessage(error) }
            finally { busy = false }
        }
    }

    suspend fun registerViewer(manager: CognitoAuthManager, api: AuthenticatedCloudGateway, afterSignUp: Boolean = false) {
        val account = api.bootstrap()
        val viewerId = secure.viewerDeviceId(account.tenantId)
        val viewerApi = manager.gateway(viewerId)
        val registered = viewerApi.registerClientDevice()
        val greenhouse = resolveClientGreenhouse(null, registered.greenhouseId, viewerApi::devices)
        val viewer = CloudEnrollment(viewerId, greenhouse, CloudDeviceRole.ViewerClient, tenantId = registered.tenantId)
        onComplete(viewer, account.needsQuickStart(afterSignUp))
    }

    var restoreAttempt by remember(existingEnrollment) { mutableIntStateOf(0) }
    suspend fun retryRestore(error: Throwable) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        val transient = generateSequence(error) { it.cause }.take(6).any {
            it is java.io.IOException || (it is CloudApiException && (it.statusCode == 429 || it.statusCode >= 500))
        }
        if (existingEnrollment != null && transient) {
            message = "Reconnecting to your greenhouse…"
            delay((2_000L shl restoreAttempt.coerceAtMost(4)).coerceAtMost(30_000L))
            restoreAttempt++
        }
    }
    LaunchedEffect(auth, gateway, existingEnrollment, restoreAttempt) {
        if (existingEnrollment?.role == CloudDeviceRole.GreenhouseServer && existingEnrollment.deviceSecret != null) {
            busy = true
            runCatching {
                val registered = gatewayForEnrollment(context, configuration, existingEnrollment).currentDevice()
                if (existingEnrollment.tenantId != registered.tenantId) secure.saveCloudEnrollment(existingEnrollment.copy(tenantId = registered.tenantId))
                onAuthenticated()
            }.onFailure {
                if (it is CloudApiException && it.statusCode == 403 &&
                    it.message in setOf("device_credential_invalid", "device_revoked", "device_disabled", "account_deleted")) {
                    if (it.message == "account_deleted") secure.forgetDeletedAccount(existingEnrollment)
                    else secure.clearCloudEnrollment()
                    message = "This server is no longer authorized. Scan a new pairing code."
                } else {
                    message = accountErrorMessage(it)
                    retryRestore(it)
                }
            }
            busy = false
        } else if (auth != null && gateway != null) {
            busy = true
            runCatching {
                if (!secure.requiresSignIn() && auth.isSignedIn()) {
                    if (existingEnrollment == null) {
                        registerViewer(auth, gateway)
                        return@runCatching
                    }
                    val registered = gateway.currentDevice()
                    val greenhouse = if(existingEnrollment.localSensors) existingEnrollment.greenhouseId else
                        resolveClientGreenhouse(existingEnrollment.greenhouseId, registered.greenhouseId, gateway::devices)
                    if (existingEnrollment.role == CloudDeviceRole.ViewerClient && existingEnrollment.tenantId.isNotBlank() &&
                        existingEnrollment.tenantId != registered.tenantId) {
                        val nextHouse = resolveClientGreenhouse(null,registered.greenhouseId,gateway::devices)
                        onComplete(CloudEnrollment(deviceId,nextHouse,CloudDeviceRole.ViewerClient,tenantId=registered.tenantId), false)
                    } else {
                        if (greenhouse.isNotBlank() && greenhouse != existingEnrollment.greenhouseId || existingEnrollment.tenantId != registered.tenantId) {
                            secure.saveCloudEnrollment(existingEnrollment.copy(greenhouseId = greenhouse, tenantId = registered.tenantId))
                        }
                        onAuthenticated()
                    }
                }
            }.onFailure {
                if (it is CloudApiException && it.statusCode == 403 && it.message == "account_deleted") {
                    secure.forgetDeletedAccount(existingEnrollment)
                    runCatching { auth.signOut() }
                    message = "This account was deleted or is being deleted."
                } else {
                    message = accountErrorMessage(it)
                    retryRestore(it)
                }
            }
            busy = false
        }
    }

    LaunchedEffect(step, pairingCode, serverSecret) {
        if (step != OnboardingStep.ServerApproval || pairingCode.isBlank() || serverSecret == null) return@LaunchedEffect
        busy = true
        runCatching {
            val initial = serverPairing.requestPairing(pairingCode, deviceId, requireNotNull(serverSecret))
            serverRequestId = initial.requestId
            busy = false
            message = "Waiting for approval on your client phone…"
            while (true) {
                delay(2_000)
                val status = serverPairing.status(initial.requestId, deviceId, requireNotNull(serverSecret))
                if (status.state == "APPROVED") {
                    val device = requireNotNull(status.device)
                    val completed = CloudEnrollment(deviceId, requireNotNull(device.greenhouseId), CloudDeviceRole.GreenhouseServer, serverSecret, tenantId = device.tenantId)
                    val deviceGateway = gatewayForEnrollment(context, configuration, completed)
                    val backup = deviceGateway.greenhouseBackup(completed.greenhouseId)
                    val previous = secure.previousLogout()
                    if (previous != null && (previous.role != completed.role ||
                            previous.tenantId != completed.tenantId || previous.greenhouseId != completed.greenhouseId)) {
                        studio.junecity.greenhouse.settings.AppPreferencesStore(context).clear()
                        studio.junecity.greenhouse.settings.ZoneAssignmentStore(context).clear()
                        studio.junecity.greenhouse.settings.CurrentSensorStore(context).clear()
                        studio.junecity.greenhouse.data.HistoryStore(context).use { it.clear() }
                        secure.clearGoveeApiKey()
                    }
                    backup?.let {
                        GreenhouseBackupStore(context).restore(it, CameraMode.CameraServer)
                    }
                    onComplete(completed, backup == null)
                    break
                }
                if (System.currentTimeMillis() >= status.expiresAtEpochMs) error("This pairing code expired. Generate a new code on the client phone.")
            }
        }.onFailure { message = accountErrorMessage(it); busy = false }
    }

    fun open(next: OnboardingStep) {
        step = next
        // Only the in-memory confirmation flow may reuse the submitted password.
        if (next != OnboardingStep.Confirm) password = ""
        confirmationCode = ""
        message = null
    }
    suspend fun finishAccount(manager: CognitoAuthManager, api: AuthenticatedCloudGateway) {
        val submittedPassword = password
        password = ""
        confirmationCode = ""
        message = "Signing in…"
        try {
            signInAfterVerification(
                signIn = { manager.signIn(email, submittedPassword).isSignedIn },
                register = { registerViewer(manager, api, afterSignUp = true) }
            )
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            // The code has already been consumed. Never ask for it again on retry.
            open(OnboardingStep.Auth)
            message = "Email verified. " + accountErrorMessage(error)
        }
    }
    CloudSetupShell(
        title = when (step) {
            OnboardingStep.Welcome -> "Welcome"
            OnboardingStep.Auth -> "Sign in"
            OnboardingStep.Create -> "Create your free account"
            OnboardingStep.Confirm -> "Verify your email"
            OnboardingStep.ResetPassword -> "Reset your password"
            OnboardingStep.ServerApproval -> "Pair greenhouse server"
        },
        subtitle = when (step) {
            OnboardingStep.Welcome -> "See your greenhouse readings, history, and alerts in one place."
            OnboardingStep.Auth -> "Use the email linked to your greenhouse."
            OnboardingStep.Create -> "Enter your email to get started."
            OnboardingStep.Confirm -> "Enter the verification code sent to your email."
            OnboardingStep.ResetPassword -> "Enter the code sent to your email and choose a new password."
            OnboardingStep.ServerApproval -> "Approve this phone in Settings → Connectivity on your signed-in client."
        },
        message = message,
        busy = busy,
        cardPadding = if (step == OnboardingStep.Welcome) {
            PaddingValues(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 8.dp)
        } else PaddingValues(24.dp)
    ) {
        when (step) {
            OnboardingStep.Welcome -> {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PrimaryButton("Create free account", Modifier.fillMaxWidth(), busy) { open(OnboardingStep.Create) }
                    SecondaryButton("Sign in", Modifier.fillMaxWidth(), busy) { open(OnboardingStep.Auth) }
                    studio.junecity.greenhouse.ui.PrivacyEntry()
                    TextButton(enabled = !busy, onClick = {
                        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Scan the server code shown on your client phone").setBeepEnabled(false).setOrientationLocked(false))
                    }) { Text("Set up a greenhouse phone", color = DashboardTokens.Amber, textAlign = TextAlign.Center) }
                }
            }
            OnboardingStep.Auth -> {
                CloudField(email, { if (!busy) email = it }, "Email", KeyboardType.Email)
                CloudField(password, { if (!busy) password = it }, "Password", KeyboardType.Password, password = true)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Sign in", Modifier.fillMaxWidth(), busy) {
                        val manager = auth ?: return@PrimaryButton
                        val api = gateway ?: return@PrimaryButton
                        runAction {
                            // Amplify can report the same Cognito state as a next step or a failure.
                            val result = try {
                                manager.signIn(email, password)
                            } catch (error: Exception) {
                                if (!requiresEmailConfirmation(error)) throw error
                                open(OnboardingStep.Confirm)
                                return@runAction
                            }
                            if (!result.isSignedIn) {
                                if (result.nextStep.signInStep == AuthSignInStep.CONFIRM_SIGN_UP) {
                                    open(OnboardingStep.Confirm)
                                    return@runAction
                                }
                                error("Additional account verification is required")
                            }
                            registerViewer(manager, api)
                        }
                    }
                    TextButton(enabled = !busy, onClick = forgot@{
                        val manager = auth ?: return@forgot
                        if (email.isBlank()) {
                            message = "Enter your email, then choose Forgot password."
                            return@forgot
                        }
                        runAction {
                            manager.resetPassword(email)
                            password = ""
                            confirmationCode = ""
                            step = OnboardingStep.ResetPassword
                            message = "We sent a password reset code to your email."
                        }
                    }) { Text("Forgot password?", color = DashboardTokens.Amber) }
                    TextButton(enabled = !busy, onClick = { open(OnboardingStep.Welcome) }) {
                        Text("Back", color = DashboardTokens.Muted)
                    }
                }
            }
            OnboardingStep.Create -> {
                CloudField(email, { if (!busy) email = it }, "Email", KeyboardType.Email)
                CloudField(password, { if (!busy) password = it }, "Password", KeyboardType.Password, password = true)
                PasswordHint()
                PrimaryButton("Create account", Modifier.fillMaxWidth(), busy) {
                    val manager = auth ?: return@PrimaryButton
                    if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
                        message = "Enter a valid email address."
                        return@PrimaryButton
                    }
                    newAccountPasswordIssue(password)?.let { message = it; return@PrimaryButton }
                    val api = gateway ?: return@PrimaryButton
                    runAction {
                        val result = manager.signUp(email.trim(), password)
                        if (result.isSignUpComplete) finishAccount(manager, api)
                        else open(OnboardingStep.Confirm)
                    }
                }
                TextButton(enabled = !busy, onClick = { open(OnboardingStep.Auth) }) {
                    Text("Already have an account? Sign in", color = DashboardTokens.Amber)
                }
                TextButton(enabled = !busy, onClick = { open(OnboardingStep.Welcome) }) {
                    Text("Back", color = DashboardTokens.Muted)
                }
            }
            OnboardingStep.Confirm -> {
                Text(email, color = DashboardTokens.Muted, fontSize = 16.sp)
                CloudField(confirmationCode, { if (!busy) confirmationCode = it }, "Verification code", KeyboardType.Number)
                PrimaryButton("Verify and sign in", Modifier.fillMaxWidth(), busy || confirmationCode.isBlank()) {
                    val manager = auth ?: return@PrimaryButton
                    val api = gateway ?: return@PrimaryButton
                    runAction {
                        if (manager.confirmSignUp(email, confirmationCode).isSignUpComplete) {
                            finishAccount(manager, api)
                        } else {
                            message = "Email verification is incomplete. Request a new code and try again."
                        }
                    }
                }
                TextButton(enabled = !busy, onClick = resend@{
                    val manager = auth ?: return@resend
                    runAction {
                        manager.resendSignUpCode(email)
                        message = "A new code was sent to your email."
                    }
                }) { Text("Resend code", color = DashboardTokens.Amber) }
                TextButton(enabled = !busy, onClick = { open(OnboardingStep.Auth) }) {
                    Text("Back to sign in", color = DashboardTokens.Muted)
                }
            }
            OnboardingStep.ResetPassword -> {
                Text(email, color = DashboardTokens.Muted, fontSize = 16.sp)
                CloudField(confirmationCode, { if (!busy) confirmationCode = it }, "Reset code", KeyboardType.Number)
                CloudField(password, { if (!busy) password = it }, "New password", KeyboardType.Password, password = true)
                PasswordHint()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Save new password", Modifier.fillMaxWidth(), busy) {
                        val manager = auth ?: return@PrimaryButton
                        newAccountPasswordIssue(password)?.let {
                            message = it
                            return@PrimaryButton
                        }
                        runAction {
                            manager.confirmResetPassword(email, password, confirmationCode)
                            confirmationCode = ""
                            step = OnboardingStep.Auth
                            message = "Password updated. Sign in with your new password."
                        }
                    }
                    SecondaryButton("Back to sign in", Modifier.fillMaxWidth(), busy) {
                        confirmationCode = ""
                        password = ""
                        message = null
                        step = OnboardingStep.Auth
                    }
                }
            }
            OnboardingStep.ServerApproval -> {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(color = DashboardTokens.Amber)
                    Text(
                        if (serverRequestId == null) "Sending secure pairing request…" else "Pairing request sent",
                        color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                    )
                    Text("On your client phone, open Settings → Connectivity to approve pairing.", color = DashboardTokens.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
                    SecondaryButton("Cancel", Modifier.fillMaxWidth(), disabled = false) {
                        pairingCode = ""; serverRequestId = null; serverSecret = null; open(OnboardingStep.Welcome)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CloudSetupShell(
    title: String,
    subtitle: String = "",
    message: String? = null,
    busy: Boolean = false,
    compact: Boolean = false,
    cardPadding: PaddingValues = PaddingValues(if (compact) 16.dp else 24.dp),
    content: @Composable ColumnScope.() -> Unit = {}
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(DashboardTokens.BackgroundDeep).imePadding()) {
        val portrait = maxHeight > maxWidth
        if (portrait) {
            val allowScroll = !compact || maxHeight < 590.dp ||
                androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f
            Column(
                Modifier.fillMaxSize()
                    .then(if (allowScroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = if (compact) 18.dp else 22.dp, vertical = if (compact) 14.dp else 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                OnboardingHeader(title, subtitle, Modifier.fillMaxWidth().widthIn(max = 480.dp).padding(horizontal = 6.dp),
                    if (compact) 27 else 31, compact)
                Spacer(Modifier.height(if (compact) 14.dp else 24.dp))
                OnboardingCard(Modifier.fillMaxWidth().widthIn(max = 480.dp), busy, message, cardPadding, content)
            }
        } else {
            val outer = if (maxWidth < 900.dp) 24.dp else 48.dp
            Row(Modifier.fillMaxSize().padding(outer), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                OnboardingHeader(title, subtitle, Modifier.weight(.42f).fillMaxHeight().padding(22.dp), 36)
                OnboardingCard(Modifier.weight(.58f).fillMaxHeight().verticalScroll(rememberScrollState()), busy, message, cardPadding, content)
            }
        }
    }
}

@Composable
private fun OnboardingHeader(title: String, subtitle: String, modifier: Modifier, titleSize: Int, compact: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        studio.junecity.greenhouse.ui.DashboardIconView(studio.junecity.greenhouse.ui.DashboardIcon.House,
            DashboardTokens.Amber, Modifier.size(if (compact) 34.dp else 42.dp))
        Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
        Text(androidx.compose.ui.res.stringResource(studio.junecity.greenhouse.R.string.app_name), color = DashboardTokens.Amber, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
        Text(title, color = Color.White, fontSize = titleSize.sp, lineHeight = (titleSize + 4).sp, fontWeight = FontWeight.Black)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
            Text(subtitle, color = DashboardTokens.Muted, fontSize = 17.sp, lineHeight = 23.sp)
        }
    }
}

@Composable
private fun OnboardingCard(
    modifier: Modifier,
    busy: Boolean,
    message: String?,
    cardPadding: PaddingValues,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(28.dp))
            .background(DashboardTokens.Panel).border(1.dp, DashboardTokens.PanelEdge, RoundedCornerShape(28.dp))
            .padding(cardPadding),
        verticalArrangement = Arrangement.Center
    ) {
        if (busy) CircularProgressIndicator(color = DashboardTokens.Amber, modifier = Modifier.size(34.dp))
        if (message != null) {
            Text(message, color = DashboardTokens.Amber, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 12.dp))
        }
        content()
    }
}

@Composable
private fun AppOrientation(monitoring: Boolean, portraitMonitoringScreen: Boolean, rotate: Boolean) {
    val activity = androidx.compose.ui.platform.LocalContext.current.findActivity()
    val orientation = if (monitoring && rotate) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR else monitoringOrientation(monitoring, portraitMonitoringScreen)
    SideEffect {
        if (activity != null && activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
    }
}

internal fun monitoringOrientation(monitoring: Boolean, portraitMonitoringScreen: Boolean): Int =
    if (!monitoring || portraitMonitoringScreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal suspend fun signInAfterVerification(
    signIn: suspend () -> Boolean,
    register: suspend () -> Unit
) {
    check(signIn()) { "Additional account verification is required" }
    register()
}

internal fun requiresEmailConfirmation(error: Throwable): Boolean {
    if (error is kotlinx.coroutines.CancellationException) return false
    return generateSequence(error) { it.cause }.take(6).any { cause ->
        cause.javaClass.simpleName == "UserNotConfirmedException" ||
            cause.message?.contains("UserNotConfirmedException", ignoreCase = true) == true ||
            cause.message?.contains("not confirmed", ignoreCase = true) == true ||
            (cause as? AuthException)?.recoverySuggestion?.contains("not confirmed", ignoreCase = true) == true
    }
}

internal fun accountErrorMessage(error: Throwable): String {
    val raw = generateSequence(error) { it.cause }
        .take(6)
        .flatMap { cause ->
            sequenceOf(
                cause.message,
                cause::class.simpleName,
                (cause as? AuthException)?.recoverySuggestion
            ).filterNotNull()
        }
        .joinToString(" ")
    return when {
        raw.contains("greenhouse_plan_required") -> "An additional greenhouse needs an active slot. Open Settings → Greenhouses."
        raw.contains("greenhouse_already_has_server") -> "This greenhouse already has a server. Choose Replace Server to change phones."
        raw.contains("greenhouse_plan_conflict") || raw.contains("greenhouse_plan_changed") -> "The greenhouse plan changed. Refresh it and try again."
        raw.contains("release_unavailable") -> "This release is unavailable. Refresh the server details to check for the latest version."
        raw.contains("server_enrollment_required") -> "Enroll the greenhouse phone as a dedicated device before requesting an unattended update."
        raw.contains("server_enrollment_changed") -> "The server’s update settings changed. Refresh its details and choose the update again."
        raw.contains("server_not_eligible") -> "The server’s version changed or it cannot receive this update. Refresh its details."
        raw.contains("already signed in", ignoreCase = true) ||
            raw.contains("signed in user", ignoreCase = true) ->
            "An older app session was cleared. Tap Sign in again."
        raw.contains("incorrect username or password", ignoreCase = true) ||
            raw.contains("user does not exist", ignoreCase = true) ||
            raw.contains("not authorized", ignoreCase = true) ||
            raw.contains("NotAuthorized", ignoreCase = true) ->
            "Email or password not recognized. Use Forgot password if this account already exists."
        raw.contains("password given is invalid", ignoreCase = true) ||
            raw.contains("password", ignoreCase = true) &&
            (raw.contains("policy", ignoreCase = true) || raw.contains("minimum", ignoreCase = true) || raw.contains("invalid", ignoreCase = true)) ->
            PASSWORD_HINT
        raw.contains("already exists", ignoreCase = true) || raw.contains("UsernameExists", ignoreCase = true) ->
            "An account already exists for this email. Sign in or use Forgot password."
        raw.contains("code", ignoreCase = true) &&
            (raw.contains("expired", ignoreCase = true) || raw.contains("mismatch", ignoreCase = true) || raw.contains("invalid", ignoreCase = true)) ->
            "That verification code is invalid or expired. Request a new code and try again."
        requiresEmailConfirmation(error) ->
            "Verify this email with the confirmation code, then sign in."
        raw.contains("limit exceeded", ignoreCase = true) || raw.contains("too many", ignoreCase = true) ->
            "Too many attempts were made. Wait a few minutes, then try again."
        raw.contains("network", ignoreCase = true) || raw.contains("timeout", ignoreCase = true) ||
            raw.contains("unable to resolve host", ignoreCase = true) || raw.contains("connection", ignoreCase = true) ->
            "Unable to connect. Check your internet connection and try again."
        else -> "We couldn't complete that request. Please try again."
    }
}

private const val PASSWORD_HINT = "Use at least 10 characters."

internal fun newAccountPasswordIssue(password: String): String? = PASSWORD_HINT.takeIf { password.length < 10 }

@Composable
private fun PasswordHint() {
    Text("Use 10 characters or more.", color = DashboardTokens.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 14.dp))
}

@Composable
internal fun CloudField(value: String, onValue: (String) -> Unit, label: String, keyboard: KeyboardType, password: Boolean = false) {
    var revealed by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onValue, label = { Text(label) }, singleLine = true,
        trailingIcon = if (password) {
            { TextButton(onClick = { revealed = !revealed }) { Text(if (revealed) "Hide" else "Show", color = DashboardTokens.Amber) } }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (password && !revealed) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = DashboardTokens.Amber, unfocusedBorderColor = DashboardTokens.PanelEdge,
            focusedLabelColor = DashboardTokens.Amber, unfocusedLabelColor = DashboardTokens.Muted,
            cursorColor = DashboardTokens.Amber
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)
    )
}

@Composable
internal fun PrimaryButton(label: String, modifier: Modifier, disabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = !disabled, modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(17.dp),
        colors = ButtonDefaults.buttonColors(containerColor = DashboardTokens.Amber, contentColor = DashboardTokens.Background)
    ) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold) }
}

@Composable
internal fun SecondaryButton(label: String, modifier: Modifier, disabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = !disabled, modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(17.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
        border = androidx.compose.foundation.BorderStroke(1.dp, DashboardTokens.PanelEdge)
    ) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun RoleButton(title: String, body: String, modifier: Modifier, disabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = !disabled, modifier = modifier.height(150.dp),
        shape = RoundedCornerShape(22.dp),
        colors = ButtonDefaults.buttonColors(containerColor = DashboardTokens.PanelRaised, contentColor = Color.White),
        border = androidx.compose.foundation.BorderStroke(1.dp, DashboardTokens.PanelEdge)
    ) {
        Column(horizontalAlignment = Alignment.Start) {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            Text(body, color = DashboardTokens.Muted, fontSize = 14.sp, textAlign = TextAlign.Start)
        }
    }
}

fun serverPairingQrBitmap(value: String, size: Int = 640): Bitmap {
    val matrix = MultiFormatWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { index -> if (matrix[index % size, index / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
