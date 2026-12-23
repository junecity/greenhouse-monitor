package studio.junecity.greenhouse.ui

import android.net.Uri
import androidx.annotation.RawRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
    TutorialSection("Installation", listOf(
        VideoTutorial("Install Greenhouse Studio on Android", R.raw.tutorial_install, "0:31"),
        VideoTutorial("Greenhouse Studio overview", R.raw.tutorial_overview, "1:57"),
    )),
    TutorialSection("Greenhouse setup", listOf(
        VideoTutorial("Set up your greenhouse", R.raw.tutorial_setup, "0:30"),
        VideoTutorial("Do I need a greenhouse phone?", R.raw.tutorial_why_server, "0:37"),
        VideoTutorial("Pair a greenhouse server phone", R.raw.tutorial_pairing, "0:33"),
    )),
    TutorialSection("Connect & place sensors", listOf(
        VideoTutorial("Find a sensor in the shop", R.raw.tutorial_shop, "0:42"),
        VideoTutorial("Add a Shelly Bluetooth sensor", R.raw.tutorial_shelly, "0:53"),
        VideoTutorial("Set up a Shelly H&T Wi-Fi sensor manually", R.raw.tutorial_shelly_wifi, "0:55"),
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
    var playing by rememberSaveable { mutableStateOf<Int?>(null) }
    tutorialSections.asSequence().flatMap { it.lessons.asSequence() }
        .firstOrNull { it.video == playing }?.let { tutorial ->
        val uri = Uri.parse("android.resource://${LocalContext.current.packageName}/${tutorial.video}")
        MoviePlayer(uri, tutorial.title) { playing = null }
    }
    Column(modifier.fillMaxSize().background(DashboardTokens.Background)
        .padding(horizontal = 13.dp, vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tutorials", Modifier.weight(1f), color = DashboardTokens.White,
                fontSize = 18.sp, fontWeight = FontWeight.Bold)
            action?.invoke()
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            message?.let { Text(it, color = DashboardTokens.Amber, fontSize = 13.sp) }
            for (section in tutorialSections) {
                TutorialDivider(section)
                for (lesson in section.lessons) {
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Play tutorial") {
                        playing = lesson.video
                    }.heightIn(min = 36.dp).padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(lesson.title, Modifier.weight(1f), color = DashboardTokens.White,
                            fontSize = 13.sp, lineHeight = 17.sp)
                        Text(lesson.duration, color = DashboardTokens.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TutorialDivider(section: TutorialSection) {
    val count = section.lessons.size
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {
        heading()
        contentDescription = "${section.title}, $count ${if (count == 1) "video" else "videos"}"
    }.padding(top = 8.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(section.title, color = DashboardTokens.Amber, fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp, lineHeight = 16.sp)
        Box(Modifier.border(Dp.Hairline, DashboardTokens.PanelEdge, CircleShape)
            .sizeIn(minWidth = 18.dp, minHeight = 18.dp), contentAlignment = Alignment.Center) {
            Text(count.toString(), Modifier.padding(horizontal = 3.dp), color = DashboardTokens.Muted,
                fontSize = 10.sp, lineHeight = 12.sp)
        }
        HorizontalDivider(Modifier.weight(1f), thickness = Dp.Hairline, color = DashboardTokens.PanelEdge)
    }
}
