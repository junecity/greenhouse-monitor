package studio.junecity.greenhouse.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import studio.junecity.greenhouse.data.EnergyUnit
import studio.junecity.greenhouse.model.GreenhouseUiState
import studio.junecity.greenhouse.power.PlugMeter
import studio.junecity.greenhouse.power.powerScope
import studio.junecity.greenhouse.settings.SecureSettingsStore
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.settings.isStandaloneClient
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayLabel = DateTimeFormatter.ofPattern("MMM d")
internal data class UsageBar(val start: LocalDate, val end: LocalDate, val kwh: Double) {
    val gap get() = start != end
    val label get() = if (gap) "${start.format(dayLabel)} – ${end.format(dayLabel)}" else end.format(dayLabel)
    fun value(locale: Locale) = String.format(locale, "%.2f kWh", kwh)
}

internal fun usageBars(book: JSONObject, first: LocalDate, last: LocalDate): List<UsageBar> = buildList {
    for (table in listOf("days", "usageGaps")) {
        val rows = book.optJSONObject(table) ?: continue
        for (key in rows.keys()) {
            val end = runCatching { LocalDate.parse(key) }.getOrNull() ?: continue
            if (end !in first..last) continue
            val row = rows.optJSONObject(key) ?: continue
            val start = if (table == "days") end else runCatching { LocalDate.parse(row.optString("from")) }
                .getOrNull()?.takeIf { it < end } ?: continue
            val wh = row.optDouble("wh")
            if (wh.isFinite() && wh >= 0) add(UsageBar(start, end, wh / 1000))
        }
    }
}.sortedWith(compareBy({ it.end }, { it.start }))

@Composable
internal fun ElectricityHistory(state: GreenhouseUiState) {
    val context = LocalContext.current
    val house = state.preferences.activeGreenhouse
    val owner = SecureSettingsStore(context).cloudEnrollment()
    val scope = powerScope(context, owner, house.id)
    val remote = owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()
    key(scope, remote) {
        val books = remember(scope, remote) { PlugMeter(context, scope).historyBooks(remote) }
        val raw by books.collectAsState(initial = null)
        val book = remember(raw) { raw?.let(::JSONObject) ?: JSONObject() }
        val price = energyPrice(state, EnergyUnit.Kwh)
        ElectricityChart(book, LocalDate.now(state.weather.zone), price?.dollars, remote)
    }
}

@Composable
internal fun ElectricityChart(book: JSONObject, today: LocalDate, rate: Double?, remote: Boolean) {
    val locale = LocalConfiguration.current.locales[0]
    var days by remember { mutableIntStateOf(7) }
    var chooseRange by remember { mutableStateOf(false) }
    val first = today.minusDays(days - 1L)
    val bars = remember(book, first, today) { usageBars(book, first, today) }
    var selected by remember(first) { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    val current = bars.find { (it.start to it.end) == selected } ?: bars.lastOrNull()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonPanel(Modifier.weight(.70f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Electricity", Modifier.weight(1f), color = DashboardTokens.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Box {
                        PanelAction("${days}d ▾") { chooseRange = true }
                        DropdownMenu(chooseRange, { chooseRange = false }) {
                            listOf(7, 30).forEach { count ->
                                DropdownMenuItem(text = { Text("Last $count days") }, onClick = { days = count; chooseRange = false })
                            }
                        }
                    }
                }
                if (bars.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (book.has("last")) "No dated usage in this period" else if (remote)
                            "Waiting for power readings from the greenhouse phone" else "Connect a power plug in Devices to record electricity use",
                            color = DashboardTokens.Muted)
                    }
                } else {
                    val peak = bars.maxOf { it.kwh }.coerceAtLeast(0.01)
                    Text(String.format(locale, "%.2f kWh", peak), color = DashboardTokens.Muted, fontSize = 11.sp)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Canvas(Modifier.fillMaxSize()) {
                            for (fraction in listOf(0f, .5f, 1f)) drawLine(DashboardTokens.Divider, Offset(0f, size.height * fraction),
                                Offset(size.width, size.height * fraction), 1.dp.toPx())
                        }
                        Row(Modifier.fillMaxSize()) {
                            for (offset in 0 until days) {
                                val day = first.plusDays(offset.toLong())
                                val entries = bars.filter { it.end == day }
                                Row(Modifier.weight(1f).fillMaxHeight()) {
                                    entries.forEach { bar ->
                                        val color = if (bar.gap) DashboardTokens.Blue else DashboardTokens.Amber
                                        Canvas(Modifier.weight(1f).fillMaxHeight()
                                            .semantics { contentDescription = "${bar.label}, ${bar.value(locale)}" }
                                            .clickable { selected = bar.start to bar.end }) {
                                            val width = minOf(4.dp.toPx(), size.width * .48f)
                                            val base = size.height - width / 2
                                            val top = base - (size.height - width) * (bar.kwh / peak).toFloat()
                                            drawLine(color, Offset(center.x, base), Offset(center.x, top), width, StrokeCap.Round)
                                            if (bar == current || bar.kwh == 0.0) drawCircle(color, width / 2, Offset(center.x, top))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(first.format(dayLabel), color = DashboardTokens.Muted, fontSize = 11.sp)
                        Text(today.format(dayLabel), color = DashboardTokens.Muted, fontSize = 11.sp)
                    }
                }
            }
        }
        NeonPanel(Modifier.weight(.30f).fillMaxHeight()) {
            LazyColumn(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item {
                    Text(current?.label ?: "Recorded usage", color = DashboardTokens.White, fontWeight = FontWeight.Bold)
                    if (current != null) {
                        Text(current.value(locale), color = if (current.gap) DashboardTokens.Blue else DashboardTokens.Amber,
                            fontWeight = FontWeight.Bold, fontSize = 21.sp)
                        if (current.gap) Text("Across reading gap", color = DashboardTokens.Blue, fontSize = 12.sp)
                        if (rate != null) Text("${money(current.kwh * rate)} est.", color = DashboardTokens.Muted)
                        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = DashboardTokens.Divider)
                    }
                }
                val undatedWh = book.optDouble("legacyGapWh", book.optDouble("unallocatedWh", 0.0))
                if (undatedWh > 0) item {
                    Text(String.format(locale, "Earlier undated usage · %.2f kWh", undatedWh / 1000),
                        color = DashboardTokens.Muted, fontSize = 12.sp)
                }
                items(bars.asReversed()) { bar ->
                    Column(Modifier.fillMaxWidth().background(if (bar == current) DashboardTokens.PanelRaised else Color.Transparent,
                        RoundedCornerShape(8.dp)).clickable { selected = bar.start to bar.end }.padding(6.dp)) {
                        Text(bar.label, color = DashboardTokens.White, fontSize = 13.sp)
                        Text(bar.value(locale), color = if (bar.gap) DashboardTokens.Blue else DashboardTokens.Amber, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
