package studio.junecity.greenhouse.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import studio.junecity.greenhouse.cloud.AuthenticatedCloudGateway
import studio.junecity.greenhouse.cloud.CloudApiException
import studio.junecity.greenhouse.cloud.WifiSensorPairing
import studio.junecity.greenhouse.cloud.WifiSensorSetup
import studio.junecity.greenhouse.cloud.wifiSensorId

@Composable
internal fun WifiSensorDialog(
    gateway: AuthenticatedCloudGateway,
    houseId: String,
    houseName: String,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("Shelly H&T") }
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf<WifiSensorPairing?>(null) }
    var configured by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    fun refresh(ticket: WifiSensorPairing) {
        scope.launch {
            busy = true
            try {
                repeat(6) { attempt ->
                    if (attempt > 0) delay(4_000)
                    val sensors = gateway.listWifiSensors(houseId, houseId)
                    val sensor = sensors.firstOrNull { it.id == wifiSensorId(ticket.id) }
                    if (sensor?.updatedAtEpochMs?.let { it > 0 } == true) {
                        onChanged()
                        onClose()
                        return@launch
                    }
                    if (sensor == null) {
                        pairing = null
                        configured = false
                        status = "Setup expired. Start again."
                        return@launch
                    }
                }
                onChanged()
                status = "Waiting for the first reading. It can take a few minutes."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "Reconnect your phone to the internet and check again."
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        containerColor = DashboardTokens.PanelRaised,
        title = { Text("Add Shelly H&T (Wi-Fi)", color = Color.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    pairing == null -> {
                        Text(houseName, color = DashboardTokens.Muted)
                        OutlinedTextField(name, { name = it.take(64) }, Modifier.fillMaxWidth(),
                            label = { Text("Sensor name") }, singleLine = true, colors = wifiSensorFieldColors())
                        OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(),
                            label = { Text("Wi-Fi network name") }, singleLine = true, colors = wifiSensorFieldColors())
                        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                            label = { Text("Wi-Fi password") }, singleLine = true, colors = wifiSensorFieldColors(),
                            visualTransformation = PasswordVisualTransformation())
                    }
                    !configured -> {
                        Text("Press the button behind the cover until SET appears. Join the ShellyHTG3 Wi-Fi network, then return here.",
                            color = DashboardTokens.Muted)
                        TextButton(enabled = !busy, onClick = {
                            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                        }) { Text("Open Wi-Fi settings", color = DashboardTokens.Amber) }
                    }
                    else -> Text("Return your phone to its usual network, then check for the first reading.",
                        color = DashboardTokens.Muted)
                }
                status?.let { Text(it, color = DashboardTokens.Muted) }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                if (configured) onChanged()
                onClose()
            }) { Text(if (configured) "Done" else "Cancel", color = DashboardTokens.Muted) }
        },
        confirmButton = {
            val ticket = pairing
            TextButton(
                enabled = !busy && (ticket != null || name.isNotBlank() && ssid.isNotBlank()),
                colors = ButtonDefaults.textButtonColors(contentColor = DashboardTokens.Amber,
                    disabledContentColor = DashboardTokens.Muted.copy(alpha = .65f)),
                onClick = {
                    status = null
                    if (ticket != null && configured) {
                        refresh(ticket)
                    } else scope.launch {
                        busy = true
                        try {
                            if (ticket == null) {
                                pairing = gateway.pairWifiSensor(houseId, name.trim(), "Unassigned")
                            } else {
                                WifiSensorSetup.configure(context, ticket, ssid, password)
                                password = ""
                                configured = true
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: CloudApiException) {
                            status = if (error.statusCode == 403) "Open an active greenhouse and try again."
                            else "Wi-Fi sensor pairing is unavailable. Try again."
                        } catch (error: IllegalStateException) {
                            status = error.message
                        } catch (_: Exception) {
                            status = if (ticket == null) "Check your internet connection and try again."
                            else "Couldn’t reach the sensor. Wake it and reconnect to its setup network."
                        } finally {
                            busy = false
                        }
                    }
                },
            ) {
                Text(when {
                    busy -> "Working…"
                    ticket == null -> "Continue"
                    configured -> "Check connection"
                    else -> "Connect sensor"
                })
            }
        },
    )
}

@Composable
internal fun WifiSensorDetailsDialog(
    gateway: AuthenticatedCloudGateway,
    houseId: String,
    sensor: studio.junecity.greenhouse.model.GoveeSensor,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember(sensor.id) { mutableStateOf(sensor.name) }
    var zone by remember(sensor.id) { mutableStateOf(sensor.zone) }
    var choosingZone by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun save() {
        scope.launch {
            busy = true
            failed = false
            try {
                if (removing) gateway.removeWifiSensor(houseId, sensor.id)
                else gateway.editWifiSensor(houseId, sensor.id, name.trim(), zone)
                onChanged()
                onClose()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        containerColor = DashboardTokens.PanelRaised,
        title = { Text(if (removing) "Remove Wi-Fi sensor?" else "Edit Wi-Fi sensor", color = Color.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (removing) {
                    Text("${sensor.name} will stop adding readings to this greenhouse.", color = DashboardTokens.Muted)
                } else {
                    OutlinedTextField(name, { name = it.take(64) }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Sensor name") }, singleLine = true, colors = wifiSensorFieldColors())
                    androidx.compose.foundation.layout.Box {
                        TextButton(enabled = !busy, onClick = { choosingZone = true }) {
                            Text(zone, color = DashboardTokens.Amber)
                        }
                        androidx.compose.material3.DropdownMenu(choosingZone, { choosingZone = false }) {
                            (listOf("Unassigned") + (1..4).map { "Zone $it" }).forEach { choice ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(choice) },
                                    onClick = { zone = choice; choosingZone = false },
                                )
                            }
                        }
                    }
                    TextButton(enabled = !busy, onClick = { removing = true }) {
                        Text("Remove sensor", color = DashboardTokens.Danger)
                    }
                }
                if (failed) Text("Couldn’t update the sensor. Try again.", color = DashboardTokens.Muted)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel", color = DashboardTokens.Muted) } },
        confirmButton = {
            TextButton(enabled = !busy && (removing || name.isNotBlank()), onClick = ::save) {
                Text(if (removing) "Remove" else "Save",
                    color = if (removing) DashboardTokens.Danger else DashboardTokens.Amber)
            }
        },
    )
}

@Composable
private fun wifiSensorFieldColors() = darkFieldColors().copy(
    focusedLabelColor = DashboardTokens.Amber,
    unfocusedLabelColor = DashboardTokens.Muted,
)
