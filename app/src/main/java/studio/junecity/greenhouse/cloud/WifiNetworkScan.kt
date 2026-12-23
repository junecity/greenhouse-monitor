package studio.junecity.greenhouse.cloud

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class WifiNetworkScan(val names: List<String>, val fresh: Boolean)

@Suppress("DEPRECATION")
internal suspend fun scanShellyWifiNetworks(context: Context): WifiNetworkScan = withContext(Dispatchers.IO) {
    val app = context.applicationContext
    val wifi = app.getSystemService(WifiManager::class.java)
    check(wifi.isWifiEnabled) { "Turn on Wi-Fi to scan for networks." }
    check(app.getSystemService(LocationManager::class.java).isLocationEnabled) {
        "Turn on Location to scan, or enter your Wi-Fi name manually."
    }
    if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        throw SecurityException("Wi-Fi scan permission unavailable")
    }

    val completed = CompletableDeferred<Boolean>()
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                completed.complete(intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false))
            }
        }
    }
    ContextCompat.registerReceiver(app, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
        ContextCompat.RECEIVER_NOT_EXPORTED)
    try {
        // A throttled or timed-out scan can still offer Android's most recent results.
        val fresh = wifi.startScan() && withTimeoutOrNull(8_000) { completed.await() } == true
        val names = wifi.scanResults.asSequence()
            .filter { it.frequency in 2401..2495 && it.SSID.isNotBlank() && !it.SSID.startsWith("ShellyHTG3-", ignoreCase = true) }
            .sortedByDescending { it.level }
            .map { it.SSID }
            .distinct()
            .toList()
        WifiNetworkScan(names, fresh)
    } finally {
        app.unregisterReceiver(receiver)
    }
}
