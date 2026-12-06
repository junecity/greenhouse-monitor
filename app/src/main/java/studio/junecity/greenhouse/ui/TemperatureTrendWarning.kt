package studio.junecity.greenhouse.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import studio.junecity.greenhouse.cloud.TemperatureTrendNotices
import studio.junecity.greenhouse.cloud.description
import studio.junecity.greenhouse.cloud.trendDegrees
import studio.junecity.greenhouse.data.TemperatureDeparture

@Composable
internal fun TemperatureTrendWarning(key: String, fahrenheit: Boolean, onDismiss: () -> Unit, onHistory: () -> Unit) {
    val context = LocalContext.current
    var report by remember(key) { mutableStateOf(TemperatureTrendNotices.read(context, key)) }
    DisposableEffect(context, key) {
        val unsubscribe = TemperatureTrendNotices.watch(context, key) { report = TemperatureTrendNotices.read(context, key) }
        onDispose { unsubscribe() }
    }
    LaunchedEffect(key) {
        while (true) {
            delay(30_000L)
            report = TemperatureTrendNotices.read(context, key)
        }
    }
    val departures = report?.departures.orEmpty().sortedBy { it.minutesToLimit ?: Int.MAX_VALUE }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DashboardTokens.Panel,
        title = { Text(report?.name ?: "Temperature trend", color = DashboardTokens.White) },
        text = {
            Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (departures.isEmpty()) Text("This warning has ended or the readings have expired.", color = DashboardTokens.Muted)
                for (row in departures) {
                    Column(Modifier.fillMaxWidth().background(DashboardTokens.PanelRaised, RoundedCornerShape(12.dp))
                        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(row.name, color = DashboardTokens.White, fontWeight = FontWeight.Bold)
                        Text(row.description(fahrenheit), color = DashboardTokens.Amber)
                        val outside = row.outside?.let { "${trendDegrees(it, fahrenheit)} outside · " }.orEmpty()
                        Text(outside + if (row.sharedMovement) "Multiple sensors moving together" else "${row.similarDays} similar days",
                            color = DashboardTokens.Muted, fontSize = 13.sp)
                        if (row.recent.size >= 2) DepartureChart(row)
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = DashboardTokens.Muted) } },
        confirmButton = { TextButton(onClick = onHistory) { Text("History", color = DashboardTokens.Amber) } }
    )
}

@Composable
private fun DepartureChart(row: TemperatureDeparture) {
    val start = row.recent.first().first
    val duration = (row.recent.last().first - start).coerceAtLeast(1)
    val lower = minOf(row.typicalLow ?: row.temperature, row.recent.minOf { it.second }) - 1
    val upper = maxOf(row.typicalHigh ?: row.temperature, row.recent.maxOf { it.second }) + 1
    Canvas(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(6.dp))
        .background(DashboardTokens.Background)
        .semantics { contentDescription = "Recent sensor temperatures" }) {
        fun y(temp: Double) = size.height * ((upper - temp) / (upper - lower)).toFloat()
        fun point(sample: Pair<Long, Double>) =
            Offset(size.width * ((sample.first - start).toDouble() / duration).toFloat(), y(sample.second))

        if (row.typicalLow != null && row.typicalHigh != null) drawRect(DashboardTokens.Blue.copy(alpha = 0.22f), topLeft = Offset(0f, y(row.typicalHigh)),
            size = Size(size.width, y(row.typicalLow) - y(row.typicalHigh)))
        row.recent.zipWithNext().forEach { (a, b) -> drawLine(DashboardTokens.Amber, point(a), point(b), 2.dp.toPx()) }
    }
    if (!row.sharedMovement) Text("Blue band shows usual temperature", color = DashboardTokens.Muted, fontSize = 12.sp)
}
