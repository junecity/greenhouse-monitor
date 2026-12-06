package studio.junecity.greenhouse.cloud

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import org.json.JSONObject
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.R
import studio.junecity.greenhouse.data.TREND_FRESHNESS
import studio.junecity.greenhouse.data.TemperatureDeparture
import studio.junecity.greenhouse.model.NotificationPreferences
import kotlin.math.roundToInt

internal object TemperatureTrendNotices {
    const val OPEN = "studio.junecity.greenhouse.OPEN_TEMPERATURE_TREND"
    private const val CHANNEL = "greenhouse_temperature_trend"
    private const val NOTICE = 180
    private const val REMIND_AFTER = 30 * 60_000L
    private fun tag(key: String) = "temperature-trend:$key"
    private fun store(context: Context) = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)

    fun show(context: Context, key: String, report: GreenhouseTrend, rules: NotificationPreferences, fahrenheit: Boolean) {
        val now = System.currentTimeMillis()
        if (!rules.masterEnabled || rules.snoozedUntilEpochMs > now || !rules.temperatureTrendWarnings || report.departures.isEmpty()) {
            clear(context, key)
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val store = store(context)
        val previous = stored(context, key)
        val unchanged = GreenhouseTrend.decode(previous?.optJSONObject("report"), now)?.stages == report.stages
        val last = previous?.optLong("reminded") ?: 0L
        val remind = !unchanged || now - last >= REMIND_AFTER
        val json = JSONObject().put("report", report.toJson()).put("reminded", if (remind) now else last)
        store.edit { putString(key, json.toString()) }
        val selected = report.departures.sortedWith(compareBy({ it.minutesToLimit ?: Int.MAX_VALUE }, { it.name }))
        val expires = selected.maxOf { it.time } + TREND_FRESHNESS
        if (expires <= now) return

        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Temperature trend warnings", NotificationManager.IMPORTANCE_LOW))
        val shared = selected.filter { it.sharedMovement }
        val title = if (shared.isNotEmpty()) {
            if (shared.first().cooling) "Greenhouse cooling steadily" else "Greenhouse warming steadily"
        } else if (selected.any { it.minutesToLimit != null }) "Temperature approaching a limit"
            else "Unusual greenhouse temperature"
        val summary = if (shared.isNotEmpty()) {
            val check = if (shared.first().cooling) "Check the heat" else "Check ventilation"
            "${report.name} · ${shared.size} sensors · $check"
        } else if (selected.size == 1) "${report.name} · ${selected.first().name}"
            else "${report.name} · ${selected.size} sensors"
        val details = selected.take(5).joinToString("\n") { "${it.name} · ${it.description(fahrenheit)}" } +
            if (selected.size > 5) "\nOpen to see all ${selected.size} sensors." else ""
        val tap = Intent(context, MainActivity::class.java).setAction(OPEN)
            .setData(Uri.Builder().scheme("greenhouse").authority("temperature-trend").appendPath(key).build())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        manager.notify(tag(key), NOTICE, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_greenhouse).setContentTitle(title).setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n$details"))
            .setContentIntent(PendingIntent.getActivity(context, 0, tap, PendingIntent.FLAG_IMMUTABLE))
            .setWhen(if (remind) now else last).setOnlyAlertOnce(!remind)
            .setAutoCancel(false).setTimeoutAfter(expires - now)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }

    private fun stored(context: Context, key: String) =
        store(context).getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun read(context: Context, key: String) =
        GreenhouseTrend.decode(stored(context, key)?.optJSONObject("report"), System.currentTimeMillis())

    fun watch(context: Context, key: String, changed: () -> Unit): () -> Unit {
        val preferences = store(context)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, name ->
            if (name == null || name == key) changed()
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun clear(context: Context, key: String) {
        val store = store(context)
        if (!store.contains(key)) return
        store.edit { remove(key) }
        context.getSystemService(NotificationManager::class.java).cancel(tag(key), NOTICE)
    }

    fun forget(context: Context) {
        prune(context, "")
        context.getSharedPreferences("temperature_trend_uploads", Context.MODE_PRIVATE).edit { clear() }
    }

    fun prune(context: Context, prefix: String, available: Set<String> = emptySet()) {
        store(context).all.keys.filter { it.startsWith(prefix) && it !in available }.forEach { clear(context, it) }
    }
}

internal fun trendDegrees(value: Double, fahrenheit: Boolean) =
    if (fahrenheit) "${value.roundToInt()}°F" else "${((value - 32) * 5 / 9).roundToInt()}°C"

internal fun TemperatureDeparture.description(fahrenheit: Boolean): String {
    val actual = trendDegrees(temperature, fahrenheit)

    val direction = if (cooling) "cooler" else "warmer"
    val projection = minutesToLimit?.let { " Could reach ${trendDegrees(limit, fahrenheit)} in about $it min at this rate." }.orEmpty()
    if (sharedMovement) {
        val earlier = recent.first()
        val minutes = (time - earlier.first) / 60_000
        return "${trendDegrees(earlier.second, fahrenheit)} to $actual in $minutes min.$projection"
    }
    val range = "${trendDegrees(requireNotNull(typicalLow), fahrenheit)}–${trendDegrees(requireNotNull(typicalHigh), fahrenheit)}"
    return "$actual, $direction than the usual $range.$projection"
}
