package studio.junecity.greenhouse.cloud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import studio.junecity.greenhouse.data.EnergyUnit
import studio.junecity.greenhouse.backup.supportsCloudRecovery
import studio.junecity.greenhouse.model.GoveeSensor
import studio.junecity.greenhouse.sensors.ShellyAdvertisement
import studio.junecity.greenhouse.sensors.ShellyBluetooth
import studio.junecity.greenhouse.settings.CloudEnrollment
import studio.junecity.greenhouse.ui.DashboardTokens
import studio.junecity.greenhouse.ui.CloudRecoveryPanel
import studio.junecity.greenhouse.ui.ShellySensorPicker

internal class QuickStartData(val zip: String, val length: Double, val width: Double, val height: Double?,
    val unit: EnergyUnit, val key: String, val shellySensors: List<GoveeSensor> = emptyList())

@Composable
internal fun QuickStartScreen(
    owner: CloudEnrollment,
    dismiss: () -> Unit,
    onCloudRestored: () -> Unit = {},
    save: (QuickStartData) -> Unit
) = QuickStartScreen(owner, dismiss, save, onCloudRestored) { ShellyBluetooth.advertisements(it, true) }

@Composable
internal fun QuickStartScreen(
    owner: CloudEnrollment,
    dismiss: () -> Unit,
    save: (QuickStartData) -> Unit,
    onCloudRestored: () -> Unit = {},
    discoverShelly: (android.content.Context) -> kotlinx.coroutines.flow.Flow<ShellyAdvertisement>
) {
    val viewer = owner.role == CloudDeviceRole.ViewerClient
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var step by rememberSaveable { mutableIntStateOf(if (viewer) 0 else 1) }
    var zip by rememberSaveable { mutableStateOf("") }
    var length by rememberSaveable { mutableStateOf("") }
    var width by rememberSaveable { mutableStateOf("") }
    var height by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(EnergyUnit.Kwh) }
    var apiKey by remember { mutableStateOf("") }
    val shellySensors = remember(owner.deviceId) { mutableStateListOf<GoveeSensor>() }
    var sensorPanel by remember { mutableStateOf<String?>(null) }
    var showRecovery by remember { mutableStateOf(false) }
    val first = if (viewer) 0 else 1
    BackHandler { if (step > first && step != 3) step-- else if (step == 3) step = 0 else dismiss() }
    val title = listOf("Quick start", "Your greenhouse", "Sensors and energy", "Greenhouse server")[step]
    val subtitle = listOf("How will you monitor your greenhouse?", "Enter the dimensions in feet. You can refine the shape later in Settings.",
        "Choose your heating fuel. Sensors are optional.", "Readings and the floor plan come from your paired greenhouse.")[step]
    CloudSetupShell(title, subtitle, compact = step == 2) {
        val wide = Modifier.fillMaxWidth()
        when (step) {
            0 -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Use this phone only", wide, false) { step = 1 }
                    SecondaryButton("Use a greenhouse server", wide, false) { step = 3 }
                }
            }
            1 -> {
                CloudField(zip, { zip = it }, "Greenhouse ZIP code", KeyboardType.Number)
                CloudField(length, { length = it }, "Length (ft)", KeyboardType.Decimal)
                CloudField(width, { width = it }, "Width (ft)", KeyboardType.Decimal)
                CloudField(height, { height = it }, "Peak height (ft, optional)", KeyboardType.Decimal)
                fun dimension(text: String) = text.toDoubleOrNull()?.let { it in 0.1..480.0 } == true
                val valid = zip.matches(Regex("[0-9]{5}")) && dimension(length) && dimension(width) &&
                    (height.isBlank() || dimension(height))
                PrimaryButton("Continue", wide, !valid) {
                    focus.clearFocus(force = true)
                    keyboard?.hide()
                    step = 2
                }
            }
            2 -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SecondaryButton("Add sensors", wide, false) { sensorPanel = "choices" }
                        val summary = buildList {
                            if (shellySensors.isNotEmpty()) add("${shellySensors.size} Shelly selected")
                            if (apiKey.isNotBlank()) add("Govee key added")
                        }
                        if (summary.isNotEmpty()) Text(summary.joinToString(" · "), color = DashboardTokens.Muted,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    FuelGrid(unit) { unit = it }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Finish setup", wide, false) {
                            save(QuickStartData(zip, length.toDouble(), width.toDouble(), height.toDoubleOrNull(),
                                unit, apiKey.trim(), shellySensors.toList()))
                            apiKey = ""
                        }
                        SecondaryButton("Skip for now", wide, false, dismiss)
                    }
                }
            }
            3 -> {
                Text(if (owner.greenhouseId.isBlank()) "On this phone, open Settings → Connectivity to pair a server. On the greenhouse phone, scan the pairing code."
                    else "Your account already has a greenhouse. Open Dashboard to see its readings.", color = DashboardTokens.White)
                PrimaryButton("Open dashboard", wide, false, dismiss)
            }
        }
        if (step != 2 && step != 3) {
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Skip for now", wide, false, dismiss)
            if (step == first && supportsCloudRecovery(owner)) {
                TextButton(onClick = { showRecovery = true }, modifier = wide) { Text("Restore existing setup") }
            }
        }
    }
    var recovered by remember { mutableStateOf(false) }
    if (showRecovery) AlertDialog(
        onDismissRequest = { showRecovery = false },
        containerColor = DashboardTokens.PanelRaised,
        title = { Text("Restore existing setup", color = DashboardTokens.White) },
        text = {
            CloudRecoveryPanel(owner, allowSaves = false, onRestored = { recovered = true; onCloudRestored() })
        },
        confirmButton = { TextButton(enabled = recovered, onClick = { showRecovery = false; dismiss() }) { Text("Open dashboard") } },
        dismissButton = { TextButton(onClick = { showRecovery = false }) { Text("Back") } }
    )
    when (sensorPanel) {
        "choices" -> SensorSetupDialog("Add sensors", { sensorPanel = null }) {
            val wide = Modifier.fillMaxWidth()
            ShellySensorPicker(
                title = "Scan for Shelly sensors",
                existingIds = { shellySensors.mapTo(mutableSetOf()) { it.id } },
                onAdd = { sensor ->
                    if (shellySensors.none { it.id == sensor.id }) shellySensors.add(sensor)
                    true
                },
                trigger = { onScan -> SecondaryButton("Scan for Shelly", wide, false, onScan) },
                discover = discoverShelly
            )
            SecondaryButton("Connect Govee", wide, false) { sensorPanel = "govee" }
            TextButton(onClick = { sensorPanel = null }, modifier = wide) { Text("Done", color = DashboardTokens.Amber) }
        }
        "govee" -> {
            var draft by remember { mutableStateOf(apiKey) }
            SensorSetupDialog("Connect Govee", { sensorPanel = "choices" }) {
                Text("Enter your Govee API key, or add it later in Settings.", color = DashboardTokens.Muted,
                    style = MaterialTheme.typography.bodySmall)
                CloudField(draft, { draft = it }, "Govee API key", KeyboardType.Password, password = true)
                PrimaryButton("Save key", Modifier.fillMaxWidth(), draft.isBlank()) {
                    apiKey = draft.trim()
                    sensorPanel = "choices"
                }
                TextButton(onClick = { sensorPanel = "choices" }, modifier = Modifier.fillMaxWidth()) {
                    Text("Back", color = DashboardTokens.Amber)
                }
            }
        }
    }
}

@Composable
private fun FuelGrid(selected: EnergyUnit, select: (EnergyUnit) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Heating fuel", color = DashboardTokens.White, style = MaterialTheme.typography.titleSmall)
        for (choices in EnergyUnit.entries.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { choice ->
                    val active = selected == choice
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(11.dp),
                        color = if (active) DashboardTokens.Amber else DashboardTokens.PanelRaised,
                        border = androidx.compose.foundation.BorderStroke(1.dp,
                            if (active) DashboardTokens.Amber else DashboardTokens.PanelEdge)
                    ) {
                        Box(Modifier.selectable(active, role = Role.RadioButton, onClick = { select(choice) })
                            .heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center) {
                            Text(choice.fuel, color = if (active) DashboardTokens.Background else DashboardTokens.White,
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SensorSetupDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close) {
        Surface(shape = RoundedCornerShape(18.dp), color = DashboardTokens.PanelRaised) {
            Column(Modifier.fillMaxWidth().imePadding().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, color = DashboardTokens.White, style = MaterialTheme.typography.titleLarge)
                content()
            }
        }
    }
}
