package studio.junecity.greenhouse.ui

import android.net.Uri
import androidx.annotation.RawRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class VideoTutorial(val title: String, @RawRes val video: Int, val duration: String)

internal val tutorialTopics = listOf(
    VideoTutorial("Greenhouse Studio overview", R.raw.tutorial_overview, "1:57"),
    VideoTutorial("Set up your greenhouse", R.raw.tutorial_setup, "0:30"),
    VideoTutorial("Find a sensor in the shop", R.raw.tutorial_shop, "0:42"),
    VideoTutorial("Add and place sensors", R.raw.tutorial_sensors, "0:35"),
    VideoTutorial("Assign sensors to a zone", R.raw.tutorial_zones, "0:40"),
    VideoTutorial("Choose a greenhouse plant preset", R.raw.tutorial_plant_presets, "0:38"),
    VideoTutorial("Set zone presets and understand plant warnings", R.raw.tutorial_plant_zones, "0:38"),
    VideoTutorial("Set up fans and read airflow", R.raw.tutorial_fans, "0:53"),
    VideoTutorial("Do I need a greenhouse phone?", R.raw.tutorial_why_server, "0:37"),
    VideoTutorial("Govee and Shelly away from home", R.raw.tutorial_connections, "0:38"),
    VideoTutorial("Add a Shelly Bluetooth sensor", R.raw.tutorial_shelly, "0:53"),
    VideoTutorial("Add a Shelly H&T Wi-Fi sensor", R.raw.tutorial_shelly_wifi, "0:47"),
    VideoTutorial("Add a Govee sensor with an API key", R.raw.tutorial_govee, "1:04"),
    VideoTutorial("Pair a greenhouse server phone", R.raw.tutorial_pairing, "0:33"),
    VideoTutorial("Read History and Zones", R.raw.tutorial_history, "0:33"),
    VideoTutorial("Set up temperature alerts", R.raw.tutorial_alerts, "0:35"),
    VideoTutorial("Test alerts on your phone", R.raw.tutorial_sound, "0:49"),
    VideoTutorial("Connect a Shelly power plug", R.raw.tutorial_plug, "0:49"),
    VideoTutorial("Understand energy estimates", R.raw.tutorial_energy, "0:35"),
    VideoTutorial("Find your clips and timelapses", R.raw.tutorial_playback, "0:42")
)

@Composable
internal fun VideoTutorials(modifier: Modifier = Modifier, message: String? = null, action: (@Composable () -> Unit)? = null) {
    var playing by rememberSaveable { mutableStateOf<String?>(null) }
    tutorialTopics.firstOrNull { it.title == playing }?.let { tutorial ->
        val uri = Uri.parse("android.resource://${LocalContext.current.packageName}/${tutorial.video}")
        MoviePlayer(uri, tutorial.title) { playing = null }
    }
    Column(modifier.fillMaxSize().background(DashboardTokens.Background)
        .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tutorials", Modifier.weight(1f), color = DashboardTokens.White,
                fontSize = 18.sp, fontWeight = FontWeight.Bold)
            action?.invoke()
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            message?.let { Text(it, color = DashboardTokens.Amber, fontSize = 13.sp) }
            val shape = RoundedCornerShape(10.dp)
            for (topic in tutorialTopics) {
                Row(Modifier.fillMaxWidth().background(DashboardTokens.PanelRaised, shape)
                    .border(1.dp, DashboardTokens.PanelEdge, shape)
                    .clickable(role = Role.Button, onClickLabel = "Play tutorial") { playing = topic.title }
                    .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    DashboardIconView(DashboardIcon.Play, DashboardTokens.Amber, Modifier.size(16.dp), contentDescription = null)
                    Text(topic.title, Modifier.weight(1f), color = DashboardTokens.White, fontSize = 13.sp)
                    Text(topic.duration, color = DashboardTokens.Muted, fontSize = 13.sp)
                }
            }
        }
    }
}
