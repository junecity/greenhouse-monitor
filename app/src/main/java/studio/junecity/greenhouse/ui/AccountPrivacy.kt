package studio.junecity.greenhouse.ui

import studio.junecity.greenhouse.BuildConfig
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import studio.junecity.greenhouse.cloud.*
import studio.junecity.greenhouse.settings.SecureSettingsStore
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PrivacyEntry() {
    val config = remember { CloudRuntime.configurationOrNull() } ?: return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Account and privacy", color = DashboardTokens.Amber) }
    if (!open) return
    if (BuildConfig.DEBUG) {
        AccountPrivacy(config) { open = false }
    } else {
        PublicPrivacyLinks(config.apiBaseUrl.trimEnd('/')) { open = false }
    }
}

@Composable
private fun PublicPrivacyLinks(base: String, close: () -> Unit) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val links = listOf(
        "Privacy policy" to "privacy-policy",
        "Terms of Service" to "terms-of-service",
        "Request account deletion" to "delete-account",
        "Request recording deletion" to "delete-data"
    )
    AlertDialog(
        onDismissRequest = close,
        containerColor = DashboardTokens.PanelRaised,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Account and privacy") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Send deletion requests by email. We’ll verify ownership before removing any data.")
                links.forEach { (label, path) ->
                    TextButton(onClick = {
                        failed = runCatching { context.browsePrivacy("$base/$path") }.isFailure
                    }) { Text(label, color = DashboardTokens.Amber) }
                }
                if (failed) Text("Contact andre@junecity.studio for help.")
            }
        },
        confirmButton = {
            TextButton(onClick = close) { Text("Close", color = DashboardTokens.Amber) }
        }
    )
}

private fun Context.browsePrivacy(url: String) {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

private fun RecordingChoice.label() = "$house · " +
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(timestamp)) +
    " · " + id.substringBeforeLast(".").takeLast(6)

@Composable
private fun AccountPrivacy(config: CognitoConfiguration, close: () -> Unit) {
    val context = LocalContext.current
    val auth = remember { CognitoAuthManager(context, config).also { it.initialize() } }
    val service = remember { PrivacyService(config, auth) }
    AccountPrivacyDialog(service, auth::isSignedIn, { email, password -> auth.signIn(email, password).isSignedIn },
        { auth.signOut() }, close)
}

@Composable
internal fun AccountPrivacyDialog(
    service: PrivacyService,
    signedIn: suspend () -> Boolean,
    signIn: suspend (String, String) -> Boolean,
    signOut: suspend () -> Unit,
    close: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val secure = remember { SecureSettingsStore(context) }
    val owner = remember { secure.cloudEnrollment() }
    var step by remember { mutableStateOf<PrivacyChoice?>(null) }
    var candidates by remember { mutableStateOf<List<RecordingChoice>?>(null) }
    var selected by remember { mutableStateOf(emptyList<String>()) }
    var review by remember { mutableStateOf<DeletionReview?>(null) }
    var state by remember { mutableStateOf("") }
    var receipt by remember { mutableStateOf(secure.privacyReceipt().orEmpty()) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var needLogin by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var acknowledged by remember { mutableStateOf(false) }
    var temporaryLogin by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    fun runRequest(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                operation()
                scroll.scrollTo(0)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = when {
                    failure is CloudApiException && failure.statusCode == 401 -> {
                        review = null
                        acknowledged = false
                        needLogin = true
                        "Sign in again to confirm your identity. Reviews expire in five minutes."
                    }
                    failure is CloudApiException && failure.message == "deletion_in_progress" ->
                        "A request is already in progress. Check your saved receipt."
                    failure is CloudApiException && failure.statusCode == 409 ->
                        "Your selection or request changed. Check your receipt, or cancel and review again."
                    failure is CloudApiException && failure.statusCode == 404 ->
                        "This receipt or service is unavailable. Check the code or use the help links below."
                    needLogin -> "Sign-in needs attention. Check your details or use the browser sign-in link below for recovery or additional verification."
                    else -> "Couldn’t verify the result. If you already confirmed, check your saved receipt before retrying."
                }
            } finally {
                busy = false
            }
        }
    }
    fun dismiss() {
        if (busy) return
        if (temporaryLogin) runRequest { signOut(); close() } else close()
    }
    suspend fun load(choice: PrivacyChoice) {
        if (choice == PrivacyChoice.Account) review = service.review(choice, emptyList())
        else candidates = service.list()
    }
    fun choose(choice: PrivacyChoice) {
        step = choice
        runRequest {
            if (owner?.role == CloudDeviceRole.GreenhouseServer || !signedIn()) needLogin = true
            else load(choice)
        }
    }
    fun link(url: String) {
        if (runCatching { context.browsePrivacy(url) }.isFailure) error = "No browser available."
    }
    val action = step
    val approved = review
    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnClickOutside = false,
        securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
        Surface(modifier = Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = DashboardTokens.PanelRaised, contentColor = Color.White) {
            Column(Modifier.verticalScroll(scroll).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Account and privacy", fontWeight = FontWeight.Bold, fontSize = 21.sp)
                if (state.isNotEmpty()) {
                    Text(when (state) {
                        "complete" -> "Requested cloud deletion complete"
                        "delayed" -> "Cleanup delayed. The service will retry. Contact support using the page below."
                        else -> "Request received. Deletion is still in progress."
                    }, color = DashboardTokens.Amber)
                } else if (action == null) {
                    Text("Greenhouse Studio · Junecity LLC")
                    Text("Select cloud camera recordings to remove, or permanently delete your account and its cloud data. You’ll review the request before confirming.")
                    if (owner?.role == CloudDeviceRole.GreenhouseServer) {
                        Text("A paired server credential cannot authorize deletion. Sign in as the account owner on a viewer or use the web links below.")
                    } else {
                        PrivacyButton(PrivacyChoice.Recordings.title, busy) { choose(PrivacyChoice.Recordings) }
                        PrivacyButton(PrivacyChoice.Account.title, busy) { choose(PrivacyChoice.Account) }
                    }
                } else {
                    Text(action.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (action == PrivacyChoice.Account) {
                        Text("This removes your login, all your greenhouses, paired device credentials, backups, readings, alerts, billing links and cloud recordings. Everyone using this account loses access. Monitoring and alerts stop. Other accounts keep their own data.")
                        Text("We’ll sign out this phone and clear its current account cache. Local recordings, exports and copies on other phones may remain. To erase local copies, clear Greenhouse Studio storage on each phone. Physical equipment stays as it is.")
                    } else {
                        Text("Only selected cloud camera recordings and their recording details will be erased. Your account, other clips, readings, devices and subscriptions stay active. Clips saved on phones must be removed there.")
                    }
                    Text("Deletion is permanent. Google Play subscriptions keep billing until canceled.", color = DashboardTokens.Amber)
                    TextButton(onClick = { link(PLAY_SUBSCRIPTIONS) }) { Text("Manage Google Play subscriptions") }
                    Text("Allow at least four minutes for existing media links and uploads. Failures retry. Database recovery copies may remain up to 35 days. Security logs and audit events expire separately. Check the web page below for retention details.", fontSize = 14.sp)
                    if (needLogin) {
                        if (owner != null) {
                            Text("For a fresh sign-in, log out of this phone and sign in again. Then return to Account and privacy.")
                            PrivacyButton("Log out to sign in again", busy) {
                                runRequest { signOut(); secure.logOut(owner); close() }
                            }
                        } else {
                            CloudField(email, { email = it }, "Email", KeyboardType.Email)
                            CloudField(password, { password = it }, "Password", KeyboardType.Password, password = true)
                            PrivacyButton("Sign in for deletion", busy || email.isBlank() || password.isBlank()) {
                                runRequest {
                                    val result = try { signIn(email, password) } finally { password = "" }
                                    check(result)
                                    temporaryLogin = true
                                    needLogin = false
                                    load(action)
                                }
                            }
                            Text("For password recovery or extra verification, use the web page below.")
                        }
                    } else if (approved != null) {
                        Text("Confirm for " + approved.email, fontWeight = FontWeight.Bold)
                        if (approved.choice == PrivacyChoice.Recordings) {
                            Text("Remove ${approved.selected.size} recording(s)")
                            candidates.orEmpty().filter { it.id in approved.selected }.forEach { Text(it.label()) }
                        }
                        Text("Save this private receipt to check status for 30 days after completion.")
                        SelectionContainer { Text(approved.receipt, color = DashboardTokens.Amber) }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(acknowledged, { acknowledged = it }, enabled = !busy)
                            Text("I saved my receipt and understand the deletion is permanent.", Modifier.weight(1f))
                        }
                        TextButton(enabled = !busy, onClick = ::dismiss) { Text("Cancel") }
                        Button(enabled = acknowledged && !busy, colors = ButtonDefaults.buttonColors(containerColor = DashboardTokens.Danger),
                            onClick = {
                                runRequest {
                                    check(secure.cloudEnrollment() == owner)
                                    secure.savePrivacyReceipt(approved.receipt)
                                    receipt = approved.receipt
                                    withContext(NonCancellable) {
                                        state = service.submit(approved)
                                        if (approved.choice == PrivacyChoice.Account && secure.cloudEnrollment() == owner) {
                                            runCatching { signOut() }
                                            secure.forgetDeletedAccount(owner)
                                            temporaryLogin = false
                                        }
                                    }
                                    review = null
                                    selected = emptyList()
                                    candidates = null
                                }
                            }) {
                            Text(if (action == PrivacyChoice.Account) "Delete account permanently" else "Delete selected recordings")
                        }
                    } else if (!busy) {
                        val clips = candidates
                        if (clips == null) PrivacyButton("Retry", false) { runRequest { load(action) } }
                        else if (clips.isEmpty()) {
                            Text("No cloud recordings found.")
                            PrivacyButton("Check again", false) { runRequest { load(action) } }
                        } else {
                            Text("Select up to 25 cloud recordings · ${selected.size} chosen")
                            Column(Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState())) {
                                clips.forEach { clip ->
                                    val checked = clip.id in selected
                                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Checkbox(checked, { selected = if (it) selected + clip.id else selected - clip.id },
                                            enabled = checked || selected.size < 25)
                                        Text(clip.label(), Modifier.weight(1f))
                                    }
                                }
                            }
                            PrivacyButton("Review selection", selected.isEmpty()) {
                                runRequest { review = service.review(action, selected.toList()) }
                            }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = DashboardTokens.Amber)
                if (approved == null || error.isNotBlank()) {
                    TextButton(enabled = !busy, onClick = ::dismiss) {
                        Text(if (action == null || state.isNotBlank()) "Close" else "Cancel")
                    }
                }
                if (approved == null || error.isNotBlank()) {
                    OutlinedTextField(receipt, { receipt = it.trim().take(43) }, singleLine = true,
                        label = { Text("Private receipt") }, colors = darkFieldColors())
                    TextButton(enabled = !busy && receipt.length == 43, onClick = {
                        runRequest { state = service.status(receipt) }
                    }) { Text("Check status") }
                }
                Text("Web access and support", color = DashboardTokens.Muted)
                PrivacyChoice.entries.forEach { choice ->
                    TextButton(onClick = { link(service.publicPage(choice)) }) {
                        Text(choice.title + " online", color = DashboardTokens.Amber)
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyButton(label: String, disabled: Boolean, action: () -> Unit) {
    Button(modifier = Modifier.fillMaxWidth(), enabled = !disabled, onClick = action,
        colors = ButtonDefaults.buttonColors(containerColor = DashboardTokens.Amber, contentColor = Color.Black)) {
        Text(label)
    }
}
