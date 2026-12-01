package studio.junecity.greenhouse.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.cloud.PlantWarnings
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*

@Composable
internal fun PlantPresetSettings(state: GreenhouseUiState, onPrefs: ((AppPreferences)->AppPreferences)->Unit,
    onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = SecureSettingsStore(context).cloudEnrollment()
    val viewer = owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient() && !state.standalone
    val house = state.preferences.activeGreenhouse
    val key = owner?.let { PlantWarnings.source(it, if (viewer) it.greenhouseId else "local/" + house.id) }
    var override by remember(key,house.id) { mutableStateOf(if (viewer && key != null) PlantWarnings.viewerProfile(context,key,house.id) else null) }
    val stored = override ?: house.plantProfiles
    val profile = if (stored.targets.isEmpty()) stored.copy(clock=state.weather.zone.id) else stored
    val zones = ((1..4).map { "Zone $it" } + state.sensors.filter { state.preferences.sensorHouse(it) == house.id }
        .map { it.zone } + profile.targets.keys).filter { it.isNotBlank() && it != "Unassigned" }.distinct()
    key(key,house.id) {
        PlantPresetEditor(house.name,profile,zones,viewer,state.preferences.temperatureFahrenheit,onBack) { scope,target ->
            fun change(previous: PlantProfiles): PlantProfiles {
                val clock = if (previous.targets.isEmpty()) state.weather.zone.id else previous.clock
                return previous.updated(scope,target).copy(clock=clock)
            }
            if (viewer && key != null) {
                val result = change(profile)
                SecureSettingsStore(context).withCurrentEnrollment(owner) {
                    PlantWarnings.saveViewerProfile(context,key,house.id,result)
                    override = result
                }
            } else onPrefs { old -> old.copy(greenhouses=old.greenhouses.map {
                if (it.id == house.id) it.copy(plantProfiles=change(it.plantProfiles)) else it
            }) }
        }
        if (key != null) {
            var warnings by remember(key) { mutableStateOf(emptyList<String>()) }
            LaunchedEffect(key) {
                while (true) {
                    warnings = PlantWarnings.active(context,key,System.currentTimeMillis())
                    kotlinx.coroutines.delay(5_000)
                }
            }
            if (warnings.isNotEmpty()) {
                Text("Current plant warnings",color=DashboardTokens.Amber,fontWeight=FontWeight.Bold)
                warnings.forEach { Text(it,color=Color.White,fontSize=14.sp) }
            }
        }
        if (viewer && override != null && key != null) PanelAction("Use server presets") {
            SecureSettingsStore(context).withCurrentEnrollment(owner) {
                PlantWarnings.saveViewerProfile(context,key,house.id,null)
                override = null
            }
        }
    }
}

@Composable
internal fun PlantPresetEditor(house: String, profile: PlantProfiles, zones: List<String>, viewer: Boolean,
    fahrenheit: Boolean, onBack: () -> Unit, save: (String,PlantTarget?)->Unit) {
    var scope by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var draft by rememberSaveable(scope) { mutableStateOf<String?>(null) }
    var message by rememberSaveable(scope) { mutableStateOf<String?>(null) }
    val selected = profile.targets[scope]
    val effective = profile.forZone(scope)
    val crop = Crop.entries.find { it.name == draft }
    fun back() { if (draft != null) draft=null else onBack() }
    BackHandler { back() }
    Column(Modifier.fillMaxWidth().padding(4.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Plant presets",Modifier.weight(1f),color=Color.White,fontWeight=FontWeight.Bold,fontSize=23.sp)
            PanelAction("Back") { back() }
        }
        Text(if (viewer) "$house · Warnings on this phone" else house,color=DashboardTokens.Muted)
        Box {
            PanelAction((scope.ifEmpty { "Greenhouse default" }) + " ▾",Modifier.fillMaxWidth()) { menu=true }
            DropdownMenu(menu,{menu=false},containerColor=DashboardTokens.PanelRaised) {
                (listOf("")+zones).forEach { zone ->
                    DropdownMenuItem(text={Text(zone.ifEmpty { "Greenhouse default" },color=Color.White)},onClick={
                        scope=zone; draft=null; message=null; menu=false
                    })
                }
            }
        }
        if (crop != null) {
            val initial = selected?.takeIf { it.crop == crop } ?: PlantTarget(crop)
            val fields = listOf("Day low","Day high","Night low","Night high","Humidity low","Humidity high")
            // Editing uses the same physical units as the previews. Keep canonical Fahrenheit values on an untouched Celsius field.
            val unit = if (fahrenheit) "°F" else "°C"
            fun display(i:Int) = if (i >= 4 || fahrenheit) initial.values[i].toString()
                else java.lang.String.format(java.util.Locale.US,"%.1f",(initial.values[i]-32)*5/9.0)
            var texts by rememberSaveable(crop,scope) { mutableStateOf(ArrayList(fields.indices.map(::display))) }
            val values = texts.mapIndexed { i,s ->
                if (s==display(i)) initial.values[i] else s.toDoubleOrNull()?.takeIf { it.isFinite() && it in -200.0..300.0 }?.let {
                    kotlin.math.round(if (i<4 && !fahrenheit) it*9/5+32 else it).toInt()
                }
            }
            val target = values.filterNotNull().takeIf { it.size==6 }?.let { PlantTarget(crop,it) }?.takeIf { it.valid() }
            Text(crop.label,color=Color.White,fontWeight=FontWeight.Bold,fontSize=18.sp)
            Text("Day 7 AM–7 PM · ${profile.clock.replace('_',' ')}",color=DashboardTokens.Muted,fontSize=13.sp)
            fields.indices.chunked(2).forEach { pair ->
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    pair.forEach { i ->
                        OutlinedTextField(texts[i],{ value -> texts=ArrayList(texts).apply { set(i,value) } },
                            Modifier.weight(1f),singleLine=true,label={Text(fields[i]+" "+if (i<4) unit else "%")},
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),
                            colors=OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White,unfocusedTextColor=Color.White,
                                focusedBorderColor=DashboardTokens.Amber,focusedLabelColor=DashboardTokens.Amber,unfocusedLabelColor=DashboardTokens.Muted))
                    }
                }
            }
            if (target==null) Text("Enter a low below each high. Humidity is 0–100%.",color=DashboardTokens.Amber)
            Button(onClick={target?.let { save(scope,it); draft=null; message="Saved for "+scope.ifEmpty { house } }},enabled=target!=null,
                modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=DashboardTokens.Amber,contentColor=Color.Black)) {
                Text("Apply preset")
            }
        } else {
            if (scope.isNotEmpty() && selected==null) Text("Greenhouse default · "+(effective?.crop?.label ?: "Off"),color=DashboardTokens.Amber)
            Crop.entries.forEach { item ->
                val isSelected=selected?.crop==item
                val t=if (isSelected) requireNotNull(selected) else PlantTarget(item)
                Surface(modifier=Modifier.fillMaxWidth().clickable { draft=item.name; message=null },shape=RoundedCornerShape(12.dp),
                    color=DashboardTokens.Panel,border=BorderStroke(1.dp,if(isSelected) DashboardTokens.AmberDark else DashboardTokens.PanelEdge)) {
                    Column(Modifier.padding(horizontal=14.dp,vertical=10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(item.label,Modifier.weight(1f),color=Color.White,fontWeight=FontWeight.Bold)
                            if(isSelected) Text("Selected",color=DashboardTokens.Amber,fontSize=13.sp)
                        }
                        Text(item.examples,color=DashboardTokens.Muted,fontSize=13.sp)
                        if(item!=Crop.Custom || isSelected) {
                            fun temp(i:Int) = if(fahrenheit) "${t.values[i]}" else "${kotlin.math.round((t.values[i]-32)*5/9.0).toInt()}"
                            val u=if(fahrenheit) "°F" else "°C"
                            Text("Day ${temp(0)}–${temp(1)}$u · Night ${temp(2)}–${temp(3)}$u · ${t.values[4]}–${t.values[5]}% RH",
                                color=DashboardTokens.Muted,fontSize=13.sp)
                        }
                    }
                }
            }
            if(selected!=null) PanelAction(if(scope.isEmpty()) "Turn off greenhouse preset" else "Use greenhouse default") {
                save(scope,null); message=if(scope.isEmpty()) "Greenhouse preset off" else "Using greenhouse default"
            }
            message?.let { Text(it,color=DashboardTokens.Green) }
            Text("Each sensor warns after 20 minutes outside its target. Critical alarms use your alert limits.",color=DashboardTokens.Muted,fontSize=13.sp)
        }
    }
}
