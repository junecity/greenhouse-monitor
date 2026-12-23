package studio.junecity.greenhouse.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import studio.junecity.greenhouse.cloud.WifiNetworkScan
import studio.junecity.greenhouse.cloud.scanShellyWifiNetworks

@Composable
internal fun WifiNetworkPicker(
    selected: String,
    onSelect: (String) -> Unit,
    onManual: () -> Unit,
    onClose: () -> Unit,
    scan: suspend (Context) -> WifiNetworkScan = ::scanShellyWifiNetworks,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var networks by remember { mutableStateOf(emptyList<String>()) }
    var message by remember { mutableStateOf("Android requires precise location permission to list nearby Wi-Fi networks.") }

    fun canScan() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun startScan() {
        if (scanning) return
        scanning = true
        message = "Scanning for nearby Wi-Fi…"
        scope.launch {
            try {
                val result = scan(context)
                networks = result.names
                message = when {
                    networks.isEmpty() -> "No nearby 2.4 GHz networks found. Scan again or enter the network name."
                    result.fresh -> "Choose your greenhouse’s 2.4 GHz Wi-Fi."
                    else -> "Showing recently seen 2.4 GHz networks."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                networks = emptyList()
                message = "Allow precise location and turn on Location to scan, or enter the network name."
            } catch (error: IllegalStateException) {
                message = error.message ?: "Scan unavailable. Enter your network name manually."
            } finally {
                scanning = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) startScan()
        else message = "Wi-Fi scanning needs precise location. You can still enter your network name."
    }
    LaunchedEffect(Unit) { if (canScan()) startScan() }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = DashboardTokens.PanelRaised,
        title = { Text("Choose greenhouse Wi-Fi", color = DashboardTokens.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(message, color = DashboardTokens.Muted)
                networks.forEachIndexed { index, network ->
                    if (index > 0) HorizontalDivider(thickness = Dp.Hairline, color = DashboardTokens.PanelEdge)
                    GeneralSettingRow(network, value = "Selected".takeIf { network == selected }) { onSelect(network) }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onManual) { Text("Enter manually", color = DashboardTokens.Amber) }
        },
        confirmButton = {
            TextButton(enabled = !scanning, onClick = {
                if (canScan()) startScan()
                else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }) {
                Text(if (networks.isEmpty()) "Scan networks" else "Scan again", color = if (scanning) DashboardTokens.Muted else DashboardTokens.Amber)
            }
        },
    )
}
