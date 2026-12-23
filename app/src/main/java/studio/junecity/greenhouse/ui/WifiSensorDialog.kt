package studio.junecity.greenhouse.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import studio.junecity.greenhouse.cloud.AuthenticatedCloudGateway
import studio.junecity.greenhouse.cloud.CloudApiException
import studio.junecity.greenhouse.cloud.WifiNetworkScan
import studio.junecity.greenhouse.cloud.scanShellyWifiNetworks
import studio.junecity.greenhouse.cloud.WifiSensorPairing
import studio.junecity.greenhouse.cloud.WifiSensorSetup
import studio.junecity.greenhouse.cloud.WifiSetupNetworkUnavailable
import studio.junecity.greenhouse.cloud.wifiSensorId

private enum class WifiSetupStep { Details, Preparing, WakeSensor, Connecting, Waiting, Connected }

@Composable
internal fun WifiSensorDialog(
    gateway: AuthenticatedCloudGateway,
    houseId: String,
    houseName: String,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    scanNetworks: suspend (Context) -> WifiNetworkScan = ::scanShellyWifiNetworks,
    configureSensor: suspend (Context, WifiSensorPairing, String, String, Boolean) -> Unit = WifiSensorSetup::configure,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("Shelly H&T") }
    var ssid by remember { mutableStateOf("") }
    var choosingNetwork by remember { mutableStateOf(false) }
    var manualNetworkName by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf<WifiSensorPairing?>(null) }
    var step by remember { mutableStateOf(WifiSetupStep.Details) }
    var passwordVisible by remember(ssid, choosingNetwork, step) { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var offerManual by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var connection by remember { mutableStateOf<Job?>(null) }
    val dismiss = {
        if (step == WifiSetupStep.Waiting) onChanged()
        onClose()
    }

    fun prepare() {
        status = null
        step = WifiSetupStep.Preparing
        scope.launch {
            try {
                if (pairing == null) pairing = gateway.pairWifiSensor(houseId, name.trim(), "Unassigned")
                step = WifiSetupStep.WakeSensor
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: CloudApiException) {
                step = WifiSetupStep.Details
                status = if (error.statusCode == 403) "Open an active greenhouse and try again."
                    else "Wi-Fi sensor setup is unavailable. Try again."
            } catch (_: Exception) {
                step = WifiSetupStep.Details
                status = "Check your internet connection and try again."
            }
        }
    }

    fun connect() {
        if (step != WifiSetupStep.WakeSensor) return
        val ticket = checkNotNull(pairing)
        step = WifiSetupStep.Connecting
        status = null
        connection = scope.launch {
            try {
                configureSensor(context, ticket, ssid, password, manual)
                password = ""
                checking = true
                step = WifiSetupStep.Waiting
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                step = WifiSetupStep.WakeSensor
                offerManual = true
                status = when (error) {
                    is WifiSetupNetworkUnavailable -> "Couldn’t connect. Keep the sensor in setup mode and approve Android’s prompt."
                    is SecurityException -> "Android couldn’t connect to the sensor. Try manual setup."
                    is IllegalStateException -> error.message
                    else -> "Couldn’t reach the sensor. Wake it and try again."
                }
            }
        }
    }

    LaunchedEffect(step) {
        if (step != WifiSetupStep.Waiting) return@LaunchedEffect
        val sensorId = wifiSensorId(checkNotNull(pairing).id)
        var reachedServer = false
        repeat(12) { attempt ->
            if (attempt > 0) delay(5_000)
            val sensors = try {
                gateway.listWifiSensors(houseId, houseId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // On single-radio phones the normal internet connection may still be coming back.
                return@repeat
            }
            reachedServer = true
            val sensor = sensors.firstOrNull { it.id == sensorId }
            if (sensor == null) {
                pairing = null
                checking = false
                offerManual = false
                manual = false
                step = WifiSetupStep.Details
                status = "Setup expired. Connect the sensor again."
                return@LaunchedEffect
            }
            if (sensor.updatedAtEpochMs > 0) {
                checking = false
                step = WifiSetupStep.Connected
                onChanged()
                return@LaunchedEffect
            }
        }
        checking = false
        status = if (reachedServer) "The first reading can take a few minutes. Check Devices for an update."
            else "Reconnect your phone to the internet to see the first reading."
    }

    val connectionPermissions = if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    val wifiPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (step == WifiSetupStep.WakeSensor) {
            if (result[connectionPermissions.first()] == true) connect()
            else {
                offerManual = true
                status = "Allow Wi-Fi access to connect here, or use manual setup."
            }
        }
    }

    if (choosingNetwork) {
        WifiNetworkPicker(ssid, onSelect = { network ->
            if (network != ssid) password = ""
            ssid = network
            manualNetworkName = false
            choosingNetwork = false
        }, onManual = {
            manualNetworkName = true
            choosingNetwork = false
        }, onClose = { choosingNetwork = false }, scan = scanNetworks)
        return
    }

    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = DashboardTokens.PanelRaised,
        title = { Text("Add Shelly H&T (Wi-Fi)", color = Color.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (step) {
                    WifiSetupStep.Details, WifiSetupStep.Preparing -> {
                        Text(houseName, color = DashboardTokens.Muted)
                        val editable = step == WifiSetupStep.Details
                        OutlinedTextField(name, { name = it.take(64) }, Modifier.fillMaxWidth(),
                            enabled = editable && pairing == null,
                            label = { Text("Sensor name") }, singleLine = true, colors = wifiSensorFieldColors())
                        if (manualNetworkName) {
                            OutlinedTextField(ssid, {
                                if (it != ssid) password = ""
                                ssid = it
                            }, Modifier.fillMaxWidth(), enabled = editable,
                                label = { Text("Wi-Fi network name") }, singleLine = true, colors = wifiSensorFieldColors())
                            TextButton(enabled = editable, onClick = { choosingNetwork = true }) {
                                Text("Choose Wi-Fi network", color = DashboardTokens.Amber)
                            }
                        } else if (editable) {
                            GeneralSettingRow(ssid.ifBlank { "Choose Wi-Fi network" }, icon = DashboardIcon.Wifi) {
                                choosingNetwork = true
                            }
                        } else {
                            Text(ssid, color = DashboardTokens.White)
                        }
                        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), enabled = editable,
                            label = { Text("Wi-Fi password") }, singleLine = true, colors = wifiSensorFieldColors(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            trailingIcon = {
                                TextButton(enabled = editable, onClick = { passwordVisible = !passwordVisible }) {
                                    Text(if (passwordVisible) "Hide" else "Show", color = DashboardTokens.Amber)
                                }
                            },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation())
                    }
                    WifiSetupStep.WakeSensor -> {
                        val instructions = if (manual) "Join the ShellyHTG3 network in Wi-Fi settings, then come back here."
                            else "If the sensor is asleep, briefly press the button behind the cover to show SET. Tap Connect sensor and approve Android’s Wi-Fi prompt."
                        Text(instructions, color = DashboardTokens.Muted)
                        Text("If the sensor’s AP icon is off, hold the button for 5 seconds while SET is showing.", color = DashboardTokens.Muted)
                        if (manual) {
                            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }) {
                                Text("Open Wi-Fi settings", color = DashboardTokens.Amber)
                            }
                        } else if (offerManual) {
                            TextButton(onClick = { manual = true; status = null }) {
                                Text("Set up manually", color = DashboardTokens.Amber)
                            }
                        }
                    }
                    WifiSetupStep.Connecting -> Text(
                        if (manual) "Sending Wi-Fi details…" else "Connecting to the sensor. Choose its ShellyHTG3 network if Android asks.",
                        color = DashboardTokens.Muted,
                    )
                    WifiSetupStep.Waiting -> {
                        Text(if (checking) "Checking for the first reading…" else "Waiting for the first reading",
                            color = DashboardTokens.White)
                        if (manual) Text("If you joined the sensor’s network manually, return your phone to its usual Wi-Fi.",
                            color = DashboardTokens.Muted)
                    }
                    WifiSetupStep.Connected -> Text("$name is sending readings to $houseName.", color = DashboardTokens.White)
                }
                status?.let { Text(it, color = DashboardTokens.Muted) }
            }
        },
        dismissButton = {
            if (step == WifiSetupStep.Connecting) {
                TextButton(onClick = {
                    connection?.cancel()
                    step = WifiSetupStep.WakeSensor
                    offerManual = true
                }) { Text("Stop", color = DashboardTokens.Amber) }
            } else if (step != WifiSetupStep.Connected && step != WifiSetupStep.Waiting) {
                TextButton(onClick = dismiss) { Text("Cancel", color = DashboardTokens.Amber) }
            } else if (step == WifiSetupStep.Waiting && !checking) {
                TextButton(onClick = {
                    status = null
                    manual = false
                    step = WifiSetupStep.Details
                }) { Text("Try again", color = DashboardTokens.Amber) }
            }
        },
        confirmButton = {
            val enabled = when (step) {
                WifiSetupStep.Details -> name.isNotBlank() && ssid.isNotBlank()
                WifiSetupStep.Preparing, WifiSetupStep.Connecting -> false
                else -> true
            }
            TextButton(
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = DashboardTokens.Amber,
                    disabledContentColor = DashboardTokens.Muted.copy(alpha = .65f)),
                onClick = {
                    when (step) {
                        WifiSetupStep.Details -> prepare()
                        WifiSetupStep.WakeSensor -> {
                            if (manual || context.checkSelfPermission(connectionPermissions.first()) == PackageManager.PERMISSION_GRANTED) {
                                connect()
                            } else {
                                wifiPermission.launch(connectionPermissions)
                            }
                        }
                        WifiSetupStep.Waiting, WifiSetupStep.Connected -> dismiss()
                        else -> Unit
                    }
                },
            ) {
                Text(when (step) {
                    WifiSetupStep.Details -> "Continue"
                    WifiSetupStep.Preparing -> "Preparing…"
                    WifiSetupStep.WakeSensor -> "Connect sensor"
                    WifiSetupStep.Connecting -> "Connecting…"
                    WifiSetupStep.Waiting, WifiSetupStep.Connected -> "Done"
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
