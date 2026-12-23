package studio.junecity.greenhouse.ui

import android.net.Uri
import androidx.annotation.RawRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import studio.junecity.greenhouse.R
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class VideoTutorial(val title: String, @RawRes val video: Int, val duration: String)

internal data class TutorialSection(val title: String, val lessons: List<VideoTutorial>)

internal val tutorialSections = listOf(
    TutorialSection("Install & get started", listOf(
        VideoTutorial("Install Greenhouse Studio on Android", R.raw.tutorial_install, "0:31"),
        VideoTutorial("Greenhouse Studio overview", R.raw.tutorial_overview, "1:57"),
    )),
    TutorialSection("Set up your greenhouse", listOf(
        VideoTutorial("Set up your greenhouse", R.raw.tutorial_setup, "0:30"),
        VideoTutorial("Do I need a greenhouse phone?", R.raw.tutorial_why_server, "0:37"),
        VideoTutorial("Pair a greenhouse server phone", R.raw.tutorial_pairing, "0:33"),
    )),
    TutorialSection("Connect & place sensors", listOf(
        VideoTutorial("Find a sensor in the shop", R.raw.tutorial_shop, "0:42"),
        VideoTutorial("Add a Shelly Bluetooth sensor", R.raw.tutorial_shelly, "0:53"),
        VideoTutorial("Add a Shelly H&T Wi-Fi sensor", R.raw.tutorial_shelly_wifi, "0:47"),
        VideoTutorial("Add a Govee sensor with an API key", R.raw.tutorial_govee, "1:04"),
        VideoTutorial("Add and place sensors", R.raw.tutorial_sensors, "0:35"),
        VideoTutorial("Assign sensors to a zone", R.raw.tutorial_zones, "0:40"),
    )),
    TutorialSection("Monitor & set alerts", listOf(
        VideoTutorial("Govee and Shelly away from home", R.raw.tutorial_connections, "0:38"),
        VideoTutorial("Read History and Zones", R.raw.tutorial_history, "0:33"),
        VideoTutorial("Set up temperature alerts", R.raw.tutorial_alerts, "0:35"),
        VideoTutorial("Test alerts on your phone", R.raw.tutorial_sound, "0:49"),
    )),
    TutorialSection("Tune your greenhouse", listOf(
        VideoTutorial("Choose a greenhouse plant preset", R.raw.tutorial_plant_presets, "0:38"),
        VideoTutorial("Set zone presets and understand plant warnings", R.raw.tutorial_plant_zones, "0:38"),
        VideoTutorial("Set up fans and read airflow", R.raw.tutorial_fans, "0:53"),
        VideoTutorial("Connect a Shelly power plug", R.raw.tutorial_plug, "0:49"),
        VideoTutorial("Understand energy estimates", R.raw.tutorial_energy, "0:35"),
        VideoTutorial("Find your clips and timelapses", R.raw.tutorial_playback, "0:42"),
    )),
)

@Composable
internal fun VideoTutorials(modifier: Modifier = Modifier, message: String? = null, action: (@Composable () -> Unit)? = null) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var playing by rememberSaveable { mutableStateOf<String?>(null) }
    val section = tutorialSections.firstOrNull { it.title == selected }
    val sectionScroll = rememberScrollState()
    BackHandler(enabled = section != null && playing == null) { selected = null }
    section?.lessons?.firstOrNull { it.title == playing }?.let { tutorial ->
        val uri = Uri.parse("android.resource://${LocalContext.current.packageName}/${tutorial.video}")
        MoviePlayer(uri, tutorial.title) { playing = null }
    }
    Column(modifier.fillMaxSize().background(DashboardTokens.Background)
        .padding(horizontal = 13.dp, vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tutorials", Modifier.weight(1f), color = DashboardTokens.White,
                fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (section != null) {
                Text("‹ Sections", Modifier.clickable(role = Role.Button) { selected = null }
                    .padding(horizontal = 8.dp, vertical = 5.dp), color = DashboardTokens.Amber, fontSize = 13.sp)
            }
            action?.invoke()
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val rowHeight = (maxHeight / tutorialSections.size).coerceIn(24.dp, 48.dp)
            key(section?.title) {
                val scroll = if (section == null) sectionScroll else rememberScrollState()
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    message?.let { Text(it, color = DashboardTokens.Amber, fontSize = 13.sp) }
                    if (section == null) {
                        tutorialSections.forEach {
                            TutorialRow(it.title, "›", rowHeight, true) { selected = it.title }
                        }
                    } else {
                        Text(section.title, Modifier.padding(vertical = 4.dp), color = DashboardTokens.Muted,
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        section.lessons.forEach {
                            TutorialRow(it.title, it.duration, rowHeight, false) { playing = it.title }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TutorialRow(label: String, trailing: String, height: Dp,
                        opensSection: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = Dp.Hairline, color = DashboardTokens.PanelEdge)
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button,
            onClickLabel = if (opensSection) "Open section" else "Play tutorial", onClick = onClick)
            .heightIn(min = height).padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = DashboardTokens.White, fontSize = 13.sp, lineHeight = 16.sp)
            Text(trailing, color = if (opensSection) DashboardTokens.Amber else DashboardTokens.Muted,
                fontSize = if (opensSection) 17.sp else 12.sp, lineHeight = 18.sp)
        }
    }
}
