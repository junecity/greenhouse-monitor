package studio.junecity.greenhouse.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import studio.junecity.greenhouse.backup.*
import studio.junecity.greenhouse.cloud.CloudApiException
import studio.junecity.greenhouse.settings.CloudEnrollment
import java.io.IOException
import java.text.DateFormat
import java.util.Date

@Composable
internal fun CloudRecoveryPanel(owner: CloudEnrollment, allowSaves: Boolean = true, onRestored: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val recovery = remember(context, owner) { CloudRecovery(context, owner) }
    CloudRecoveryPanel(recovery, allowSaves, onRestored)
}

@Composable
internal fun CloudRecoveryPanel(recovery: CloudRecovery, allowSaves: Boolean, onRestored: () -> Unit) {
    val scope = rememberCoroutineScope()
    var targets by remember(recovery) { mutableStateOf(recovery.cachedTargets()) }
    var selected by remember(recovery) { mutableStateOf(targets.firstOrNull()) }
    var status by remember(recovery) { mutableStateOf<RecoveryStatus?>(null) }
    var progress by remember(recovery) { mutableStateOf<String?>(null) }
    val busy = progress != null
    var message by remember(recovery) { mutableStateOf("") }
    var action by remember(recovery) { mutableStateOf("") }
    var restoredRevision by remember(recovery, selected) { mutableLongStateOf(selected?.id?.let(recovery::restoredRevision) ?: 0L) }
    var menu by remember(recovery) { mutableStateOf(false) }

    suspend fun runCloud(label: String, task: suspend () -> Unit) {
        progress = label
        message = ""
        try { task() }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: IOException) { message = "Cloud backup is unreachable. Your data stays on this phone." }
        catch (error: CloudApiException) {
            message = when {
                error.statusCode == 404 -> "Cloud backup is not currently available."
                error.statusCode == 403 -> "This phone is not authorized to back up that greenhouse."
                error.message == "recovery_collector_confirmation_required" ->
                    "Sign in again, then restore and confirm this phone as the backup device."
                error.statusCode == 409 -> "The backup changed. Check for the latest version and try again."
                else -> "The cloud backup couldn't be updated. Please try again."
            }
        }
        catch (error: Exception) {
            message = error.message?.takeIf { it.startsWith("Restore") || it.startsWith("A saved sensor") ||
                it.startsWith("This greenhouse") } ?: "Cloud backup couldn't finish. Check your setup and try again."
        }
        finally { progress = null }
    }

    suspend fun reload() {
        targets = recovery.targets()
        selected = targets.find { it.id == selected?.id } ?: targets.firstOrNull()
        status = selected?.id?.let { recovery.status(it) }
        if (selected == null) message = "No eligible greenhouse yet. Finish setup or pair your greenhouse server."
    }

    LaunchedEffect(recovery) { runCloud("Checking cloud backup…") { reload() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Cloud backup", color = Color.White, fontWeight = FontWeight.Bold)
        Text("Save greenhouse setup and up to seven days of readings. Photos and passwords aren't included.",
            color = DashboardTokens.Muted)
        if (targets.size > 1) Box {
            OutlinedButton(onClick = { menu = true }, enabled = !busy) { Text(selected?.name ?: "Choose greenhouse") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                targets.forEach { target -> DropdownMenuItem(text = { Text(target.name) }, onClick = {
                    menu = false
                    selected = target
                    status = null
                    scope.launch { runCloud("Checking cloud backup…") { status = recovery.status(target.id) } }
                }) }
            }
        }
        val id = selected?.id
        if (id != null) {
            val confirmed = status?.lastSavedAtMs ?: recovery.lastSaved(id)
            val line = when {
                confirmed != null -> "Last saved · " + DateFormat.getDateTimeInstance().format(Date(confirmed))
                status?.revision == 0L -> "No cloud backup yet"
                else -> "Cloud backup status not confirmed"
            }
            Text(line, color = Color.White)
            if (!busy && (recovery.waiting(id) || (status == null && recovery.autoEnabled(id))) &&
                (status == null || status?.thisCollector == true))
                Text("New changes stay on this phone until cloud backup can reconnect.", color = DashboardTokens.Muted)
            if (recovery.autoEnabled(id) && status?.thisCollector == true)
                Text("Automatic backup is on", color = DashboardTokens.Muted)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (allowSaves && status != null && (status?.revision == 0L || status?.thisCollector == true))
                    Button(onClick = { action = "save" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (recovery.autoEnabled(id)) "Back up now" else "Turn on cloud backup")
                    }
                if ((status?.revision ?: 0L) > 0)
                    OutlinedButton(onClick = { action = "restore" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Restore from cloud") }
                if (allowSaves && status?.thisCollector == false && restoredRevision > 0L && restoredRevision == status?.revision)
                    Button(onClick = { action = "replace" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Back up from this phone") }
            }
        }
        if (!busy && (selected == null || status == null || message.isNotEmpty()))
            OutlinedButton(onClick = { scope.launch { runCloud("Checking cloud backup…") { reload() } } }, modifier = Modifier.fillMaxWidth()) { Text("Check again") }
        progress?.let { label ->
            Text(label, color = DashboardTokens.Muted)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (message.isNotBlank()) Text(message, color = Color.White)
    }

    val id = selected?.id ?: return
    val expected = status ?: return
    if (action.isNotEmpty()) AlertDialog(
        onDismissRequest = { action = "" }, containerColor = DashboardTokens.PanelRaised,
        title = { Text(when (action) {
            "restore" -> "Restore ${selected?.name}?"
            "replace" -> "Use this phone for backup?"
            else -> "Save ${selected?.name} to the cloud?"
        }, color = Color.White) },
        text = { Text(when (action) {
            "restore" -> "Replace the saved greenhouse settings on this phone with the cloud copy. Readings will be merged with existing history."
            "replace" -> "This phone will replace the previous backup device. The last restored setup and recent readings will be saved from here."
            else -> "Automatically save this greenhouse's setup and the latest seven days of readings when this phone is online."
        }, color = Color.White) },
        dismissButton = { TextButton(onClick = { action = "" }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = {
            val command = action
            action = ""
            val progressLabel = if (command == "restore") "Restoring cloud backup…" else "Saving cloud backup…"
            scope.launch { runCloud(progressLabel) {
                when (command) {
                    "restore" -> {
                        val count = recovery.restore(id, expected.revision)
                        restoredRevision = expected.revision
                        onRestored()
                        message = "Greenhouse restored · $count readings merged."
                    }
                    "replace" -> { status = recovery.useThisCollector(id, expected.revision); message = "Cloud backup saved." }
                    else -> { status = recovery.saveNow(id); message = "Cloud backup saved." }
                }
            } }
        }) { Text("Confirm") } })
}
