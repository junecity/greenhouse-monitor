package studio.junecity.greenhouse.ui

import studio.junecity.greenhouse.BuildConfig
import kotlinx.coroutines.launch
import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import studio.junecity.greenhouse.camera.CameraPairing
import studio.junecity.greenhouse.camera.CameraPairingStore
import studio.junecity.greenhouse.camera.CameraStreamServer
import studio.junecity.greenhouse.cloud.ManagedServerUpdate
import studio.junecity.greenhouse.cloud.ServerUpdateSettings
import studio.junecity.greenhouse.cloud.CloudDeviceManagementPanel
import studio.junecity.greenhouse.cloud.CloudServerPairingPanel
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.cloud.CloudRuntime
import studio.junecity.greenhouse.cloud.gatewayForEnrollment
import studio.junecity.greenhouse.cloud.isWifiSensor
import studio.junecity.greenhouse.settings.GreenhousePlanCache
import studio.junecity.greenhouse.settings.CurrentSensorStore
import studio.junecity.greenhouse.settings.SecureSettingsStore
import studio.junecity.greenhouse.data.AlertNotifier
import studio.junecity.greenhouse.settings.ZoneAssignmentStore
import studio.junecity.greenhouse.data.SpatialInterpolator
import studio.junecity.greenhouse.model.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable fun StageScreen(state:GreenhouseUiState,status:DeviceStatus,now:LocalDateTime,onNavigate:(AppScreen)->Unit,onMetric:(Metric)->Unit,onRefresh:()->Unit,onSaveKey:(String)->Unit,onMoveSensor:(String,Double,Double)->Unit,onAssignZone:(String,String)->Unit,onSaveZip:(String)->Unit,onRefreshWeather:()->Unit,onUpdateGreenhouse:(String,Double,Double)->Unit,onUpdatePreferences:((AppPreferences)->AppPreferences)->Unit,modifier:Modifier=Modifier,openSensors:Boolean=false,onRestored:()->Unit={},onVolume:()->Unit={},onHistoryDay:suspend (Long)->List<HistoryReading> = { emptyList() },onSensorsChanged:()->Unit={}){ApprovedFrame(state.screen,status,now,onNavigate,modifier,state=state){d,t->val stageText:(Float)->androidx.compose.ui.unit.TextUnit={value->t(value*.72f)};when(state.screen){AppScreen.Zones->ZonesContent(state,d,stageText,onMetric,onMoveSensor,onVolume,onUpdatePreferences);AppScreen.History->HistoryContent(state,d,stageText,onMetric,onHistoryDay);AppScreen.Cameras->CameraContent(state,d,stageText){quality->onUpdatePreferences{it.copy(cameraStreamQuality=quality)}};AppScreen.Settings->SettingsContent(state,d,t,onRefresh,onSaveKey,onAssignZone,onSaveZip,onRefreshWeather,onUpdateGreenhouse,onUpdatePreferences,openSensors,onRestored,onSensorsChanged) { onNavigate(AppScreen.Dashboard) };else->Unit}}}

@Composable private fun MetricControls(active: Metric?, d: (Float)->androidx.compose.ui.unit.Dp,
    t: (Float)->androidx.compose.ui.unit.TextUnit, onMetric: (Metric)->Unit, onElectricity: (() -> Unit)? = null) {
    val labels = buildList<Triple<Metric?, String, DashboardIcon>> {
        add(Triple(Metric.Temperature, "Temperature", DashboardIcon.Thermometer))
        add(Triple(Metric.Humidity, "Humidity", DashboardIcon.Droplet))
        add(Triple(Metric.Vpd, "VPD", DashboardIcon.Gauge))
        add(Triple(Metric.DewPoint, "Dew Point", DashboardIcon.Droplet))
        if (onElectricity != null) add(Triple(null, "Electricity", DashboardIcon.Plug))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d(if (onElectricity == null) 16f else 8f))) {
        labels.forEach { (metric, label, icon) ->
            val selected = metric == active
            val shape = RoundedCornerShape(d(28f))
            Row(Modifier.weight(1f).height(d(72f))
                .background(if (selected) DashboardTokens.Amber else Color(0x90001317), shape)
                .border(d(2f), if (selected) DashboardTokens.AmberBright else DashboardTokens.PanelEdge, shape)
                .clickable { if (metric != null) onMetric(metric) else onElectricity?.invoke() },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                DashboardIconView(icon, if (selected) DashboardTokens.Background else if (metric == Metric.Humidity || metric == Metric.DewPoint) DashboardTokens.Blue else Color.White, Modifier.size(d(26f)))
                Spacer(Modifier.width(d(if (onElectricity == null) 10f else 6f)))
                Text(label, color = if (selected) DashboardTokens.Background else Color.White, fontSize = t(18f), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable private fun ZonesContent(state:GreenhouseUiState,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onMetric:(Metric)->Unit,onMove:(String,Double,Double)->Unit,onVolume:()->Unit,onPrefs:((AppPreferences)->AppPreferences)->Unit){
    var plantEditor by remember { mutableStateOf(false) }
    if (plantEditor) androidx.compose.ui.window.Dialog(onDismissRequest = { plantEditor = false }) {
        Surface(color=DashboardTokens.PanelRaised, shape=RoundedCornerShape(16.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                PlantPresetSettings(state, onPrefs) { plantEditor = false }
            }
        }
    }
    var insight by remember { mutableStateOf<Insight?>(null) };insight?.let { InsightsDialog(it,state,d,t){insight=null} };val g=state.preferences.activeGreenhouse;val fresh=state.sensors.filter{it.greenhouseId==g.id&&it.isFresh()};val samples=SpatialInterpolator.samples(fresh,g,state.metric);val center=SpatialInterpolator.center(samples,g);val shapeLabel=g.areaLabel();val editable=state.standalone || state.preferences.cameraMode!=CameraMode.ViewerClient;Column(Modifier.fillMaxSize()){Row(Modifier.height(d(74f)),horizontalArrangement=Arrangement.spacedBy(d(18f))){NeonPanel(Modifier.weight(.30f).fillMaxHeight()){Row(Modifier.fillMaxSize().padding(horizontal=d(25f)),verticalAlignment=Alignment.CenterVertically){DashboardIconView(DashboardIcon.HeatMap,Color.White,Modifier.size(d(30f)));Spacer(Modifier.width(d(20f)));Text("${g.name} · $shapeLabel",color=Color.White,fontSize=t(18f),fontWeight=FontWeight.Bold)}};Box(Modifier.weight(.70f)){MetricControls(state.metric,d,t,onMetric)}};Spacer(Modifier.height(d(14f)));Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(d(14f))){Column(Modifier.weight(.18f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(d(12f))){ZoneStat("Avg Temp",formatTemp(SpatialInterpolator.greenhouseAverage(fresh,g,Metric.Temperature)),DashboardIcon.Thermometer,Color.White,d,t,Modifier.weight(1f));ZoneStat("Avg Humidity",formatHumidity(SpatialInterpolator.greenhouseAverage(fresh,g,Metric.Humidity)),DashboardIcon.Droplet,DashboardTokens.Blue,d,t,Modifier.weight(1f));ZoneStat("Sensors","${fresh.size} Online",DashboardIcon.Wifi,DashboardTokens.Green,d,t,Modifier.weight(1f))};NeonPanel(Modifier.weight(.51f).fillMaxHeight()){Column(Modifier.fillMaxSize().padding(d(18f))){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(editable) "Zone Heat Map" else "Zone Heat Map · Server layout",color=Color.White,fontSize=t(23f),fontWeight=FontWeight.Bold);Text("Center ${formatMetric(center,state.metric)}  ·  ${g.dimensionsLabel()} footprint",color=Color.White,fontSize=t(15f),fontWeight=FontWeight.Bold)};Spacer(Modifier.height(d(10f)));HeatMap(samples,state.metric,g,fresh,d,t,onMove,Modifier.weight(1f).fillMaxWidth(),editable=editable,showFans=true)}};NeonPanel(Modifier.weight(.31f).fillMaxHeight()){Column(Modifier.fillMaxSize().padding(7.dp)) {
    PanelAction("Plant presets",Modifier.fillMaxWidth()) { plantEditor=true }
    ZoneTools(onVolume, { insight = Insight.Compare }, { insight = Insight.Replay })
    if (fresh.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
        Text("No fresh sensor readings",color=DashboardTokens.Muted,fontSize=t(16f))
    } else LazyColumn(Modifier.fillMaxWidth().weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        items(fresh,key={it.id}) { sensor ->
            SensorReadingRow(sensor.id, sensor.zone, sensor.name,
                formatMetric(SpatialInterpolator.value(sensor, state.metric), state.metric))
        }
    }
}}}}}

@Composable private fun ZoneStat(label:String,value:String,icon:DashboardIcon,tint:Color,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,modifier:Modifier){NeonPanel(modifier){Row(Modifier.fillMaxSize().padding(d(18f)),verticalAlignment=Alignment.CenterVertically){DashboardIconView(icon,tint,Modifier.size(d(46f)));Spacer(Modifier.width(d(18f)));Column{Text(label,color=Color.White,fontSize=t(15f),fontWeight=FontWeight.Bold);Text(value,color=tint,fontSize=t(27f),fontWeight=FontWeight.Bold)}}}}

@Composable internal fun HeatMap(samples:List<studio.junecity.greenhouse.data.SpatialSample>,metric:Metric,g:GreenhouseConfig,sensors:List<GoveeSensor>,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onMove:(String,Double,Double)->Unit,modifier:Modifier,editable:Boolean=true,showFans:Boolean=false){
    val scale = ZoneHeatScale.forMetric(metric)
    val field = remember(samples, g.planLengthFeet, g.planWidthFeet, scale) {
        planHeatLayer(g, samples, scale)?.asImageBitmap()
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF061D20),RoundedCornerShape(d(18f))).border(d(2f),Color.White,RoundedCornerShape(d(18f))).padding(d(8f)),contentAlignment=Alignment.Center){
            val footprintAspect=(g.planLengthFeet/g.planWidthFeet).toFloat()
            val availableAspect=maxWidth.value/maxHeight.value
            val plotModifier=if(footprintAspect>=availableAspect)Modifier.fillMaxWidth().aspectRatio(footprintAspect) else Modifier.fillMaxHeight().aspectRatio(footprintAspect)
            BoxWithConstraints(plotModifier){
                Canvas(Modifier.fillMaxSize()){
                    val outline=Path()
                    g.outline().forEachIndexed { i,p ->
                        val x=(p.x*size.width).toFloat()
                        val y=(p.y*size.height).toFloat()
                        if(i==0) outline.moveTo(x,y) else outline.lineTo(x,y)
                    }
                    outline.close()
                    clipPath(outline) {
                        drawRect(zoneFloorColor)
                        if (field != null) drawImage(field, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            filterQuality = FilterQuality.Low)
                        val gridColor=Color.White.copy(alpha=.12f)
                        val gridStroke=d(.5f).toPx()
                        for (foot in 1 until kotlin.math.ceil(g.planLengthFeet).toInt()) {
                            val x=size.width*foot/g.planLengthFeet.toFloat()
                            drawLine(gridColor,Offset(x,0f),Offset(x,size.height),gridStroke)
                        }
                        for (foot in 1 until kotlin.math.ceil(g.planWidthFeet).toInt()) {
                            val y=size.height*foot/g.planWidthFeet.toFloat()
                            drawLine(gridColor,Offset(0f,y),Offset(size.width,y),gridStroke)
                        }
                    }
                    drawPath(outline,Color.White,style=Stroke(d(2f).toPx(),cap=StrokeCap.Round))
                    if(g.hasStem){
                        val junctionY=(g.widthFeet/g.planWidthFeet*size.height).toFloat()
                        val junctionLeft=(g.stemLeftFeet/g.planLengthFeet*size.width).toFloat()
                        val junctionRight=((g.stemLeftFeet+g.attachedWidthFeet)/g.planLengthFeet*size.width).toFloat()
                        drawLine(Color.White,Offset(junctionLeft,junctionY),Offset(junctionRight,junctionY),d(2f).toPx(),StrokeCap.Round)
                    }
                }
                Text(if(g.shape==GreenhouseShape.Circle) "Ø ${planNumber(g.lengthFeet)} ft" else "${planNumber(g.lengthFeet)} × ${planNumber(g.widthFeet)} ft",color=Color.White.copy(alpha=.72f),fontSize=t(12f),fontWeight=FontWeight.Bold,modifier=Modifier.align(Alignment.TopCenter).offset(y=maxHeight*(g.widthFeet/g.planWidthFeet/2.0).toFloat()-d(10f)).background(Color.Black.copy(alpha=.35f),RoundedCornerShape(d(8f))).padding(horizontal=d(8f),vertical=d(3f)))
                if(g.hasStem)Text("${planNumber(g.attachedLengthFeet)} × ${planNumber(g.attachedWidthFeet)} ft",color=Color.White.copy(alpha=.72f),fontSize=t(12f),fontWeight=FontWeight.Bold,modifier=Modifier.align(Alignment.Center).offset(y=maxHeight*((g.widthFeet+g.attachedLengthFeet/2.0)/g.planWidthFeet-.5).toFloat()).graphicsLayer{rotationZ=90f}.background(Color.Black.copy(alpha=.35f),RoundedCornerShape(d(8f))).padding(horizontal=d(8f),vertical=d(3f)))
                if (showFans) {
                    val fans = remember(g) { g.airCirculation().placed }
                    FanMapOverlay(fans) { x, y, _ ->
                        Offset((size.width * x / g.planLengthFeet).toFloat(),
                            (size.height * y / g.planWidthFeet).toFloat())
                    }
                }
                sensors.forEachIndexed { index, sensor ->
                    key(g.id, sensor.id) {
                        val stored = g.sensorPositions[sensor.id] ?: g.coercePoint(
                            g.planLengthFeet * (if (index % 2 == 0) .2 else .8),
                            g.planWidthFeet * (if (index < 2) .2 else .7))
                        DraggableSensor(sensor, stored.normalized(g), metric, d, t, maxWidth.value, maxHeight.value, editable) { x, y ->
                            onMove(sensor.id, x, y)
                        }
                    }
                }
            }
        }
        ZoneHeatLegend(scale)
    }
}
@Composable private fun DraggableSensor(sensor:GoveeSensor, initial:NormalizedPosition, metric:Metric,
    d:(Float)->androidx.compose.ui.unit.Dp, t:(Float)->androidx.compose.ui.unit.TextUnit,
    widthDp:Float, heightDp:Float, editable:Boolean, onMove:(Double,Double)->Unit) {
    var dragging by remember(sensor.id) { mutableStateOf<NormalizedPosition?>(null) }
    val saved by rememberUpdatedState(initial)
    val commit by rememberUpdatedState(onMove)
    val display = dragging ?: initial
    val value = when(metric) {
        Metric.Temperature -> formatTemp(sensor.temperatureF)
        Metric.Humidity -> formatHumidity(sensor.humidityPercent)
        Metric.Vpd -> sensor.vpdKpa?.let{"%.1f".format(it)} ?: "—"
        Metric.DewPoint -> formatTemp(sensor.dewPointF)
    }
    Column(Modifier.offset {
        IntOffset((display.x * widthDp.dp.toPx() - d(42f).toPx()).roundToInt(),
            (display.y * heightDp.dp.toPx() - d(42f).toPx()).roundToInt())
    }.size(d(84f)).background(Color(0xCC082326),CircleShape).border(d(2f),LocalSensorSlots.current.accent(sensor.id),CircleShape)
        .pointerInput(sensor.id,widthDp,heightDp,editable) {
            if (!editable) return@pointerInput
            try {
                detectDragGestures(onDragStart = { dragging = saved },
                    onDragCancel = { dragging = null },
                    onDragEnd = { dragging?.let { commit(it.x,it.y) }; dragging = null }) { change, delta ->
                    change.consume()
                    val p = dragging ?: saved
                    dragging = NormalizedPosition((p.x + delta.x / widthDp.dp.toPx()).coerceIn(.04,.96),
                        (p.y + delta.y / heightDp.dp.toPx()).coerceIn(.08,.92))
                }
            } finally { dragging = null }
        },horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Text(sensor.zone.removePrefix("Zone ").let{"S$it"},color=Color.White,fontSize=t(14f),fontWeight=FontWeight.Bold)
        Text(value,color=Color.White,fontSize=t(16f),fontWeight=FontWeight.Bold)
        Box(Modifier.size(d(8f)).background(if(sensor.online)DashboardTokens.Green else Color.Gray,CircleShape))
    }
}

@Composable private fun HistoryContent(state: GreenhouseUiState, d: (Float)->androidx.compose.ui.unit.Dp,
    t: (Float)->androidx.compose.ui.unit.TextUnit, onMetric: (Metric)->Unit,
    onHistoryDay: suspend (Long) -> List<HistoryReading>) {
    var overnight by remember { mutableStateOf(false) }
    if (overnight) InsightsDialog(Insight.Overnight,state,d,t){ overnight = false }
    var electricity by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.height(d(72f)),horizontalArrangement=Arrangement.spacedBy(d(18f))) {
            NeonPanel(Modifier.weight(.23f).fillMaxHeight()) {
                Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                    DashboardIconView(DashboardIcon.Calendar,Color.White,Modifier.size(d(28f)))
                    InsightButton("Overnight report"){ overnight=true }
                }
            }
            Box(Modifier.weight(.77f)) {
                MetricControls(if (electricity) null else state.metric, d, t, { electricity = false; onMetric(it) },
                    onElectricity = { electricity = true })
            }
        }
        Spacer(Modifier.height(d(12f)))
        if (electricity) ElectricityHistory(state) else ClimateHistory(state, d, onHistoryDay)
    }
}

@Composable private fun ClimateHistory(state: GreenhouseUiState, d: (Float)->androidx.compose.ui.unit.Dp, onHistoryDay: suspend (Long) -> List<HistoryReading>) {
    var hours by remember { mutableIntStateOf(24) }
    val exportHistory = historyExporter(state)
    var inspectDay by remember(hours, state.preferences.activeGreenhouseId) { mutableStateOf<Long?>(null) }
    val detail by produceState(emptyList<HistoryReading>(), inspectDay, state.history, state.dailyHistory) {
        value = emptyList()
        inspectDay?.let { value = onHistoryDay(it) }
    }
    val daily = hours > 168 && inspectDay == null
    val source = if (inspectDay != null) detail else if (daily) state.dailyHistory else state.history
    val end = inspectDay?.let { (it + 1) * DAY_MS - 1 } ?: remember(source) { System.currentTimeMillis() }
    val start = if (inspectDay != null) inspectDay!! * DAY_MS else if (daily) (end / DAY_MS - hours / 24 + 1) * DAY_MS else end - hours * 3_600_000L
    val slots = LocalSensorSlots.current
    val series = remember(slots, source, start, state.preferences, state.sensors) {
        val house = state.preferences.activeGreenhouseId
        val inventory = state.sensors.associateBy { it.id }
        source.filter { row ->
            (row.greenhouseId ?: inventory[row.sensorId]?.greenhouseId ?: state.preferences.sensorGreenhouseIds[row.sensorId] ?: "main") == house
        }.filter { it.timestampEpochMs in start..end }.groupBy { it.sensorId }.toSortedMap()
            .entries.map { (id, rows) ->
                val timeline = studio.junecity.greenhouse.data.SensorTimeline(rows)
                TrendSensor(id, inventory[id]?.name ?: rows.maxBy { it.timestampEpochMs }.sensorName,
                    timeline, slots.accent(id), shellyWifi = rows.first().isWifiSensor)
            }
    }
    var cursor by remember(hours, state.metric, inspectDay) { mutableStateOf<Long?>(null) }
    val metric = state.metric
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(d(14f))) {
            NeonPanel(Modifier.weight(.7f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().padding(horizontal=12.dp, vertical=6.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(metric.displayName(), color=Color.White, fontSize=18.sp, fontWeight=FontWeight.Bold, modifier=Modifier.weight(1f))
                        var choose by remember { mutableStateOf(false) }
                        val ranges = listOf(6 to "6h", 24 to "24h", 168 to "7d", 720 to "30d", 2160 to "90d", HISTORY_DAYS * 24 to "180d")
                        if (inspectDay != null) InsightButton("‹ " + utcDay(start)) { inspectDay = null }
                        Box {
                            PanelAction(ranges.first { it.first == hours }.second + " ▾") { choose = true }
                            DropdownMenu(expanded = choose, onDismissRequest = { choose = false }) {
                                ranges.forEach { (value, label) ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = { hours = value; inspectDay = null; choose = false })
                                }
                                DropdownMenuItem(text = { Text("Export saved readings") }, onClick = { choose = false; exportHistory() })
                            }
                        }
                    }
                    key(hours) {
                        SensorTrendChart(series,metric,start,end,cursor,{ cursor=it },Modifier.fillMaxWidth().weight(1f), daily = daily)
                    }
                    if (metric == Metric.Temperature && !daily) LightHistoryStrip(state, series, start, end) { cursor = it }
                }
            }
            NeonPanel(Modifier.weight(.30f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().padding(9.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(cursor?.let { if (daily) utcDay(it) else chartTime(it,"MMM d, h:mm a") } ?: if (daily) "Daily closing readings · UTC" else "Latest readings", color=DashboardTokens.Muted,
                            fontSize=13.sp, modifier=Modifier.weight(1f))
                        if (daily && cursor != null) InsightButton("View day") { inspectDay = cursor!! / DAY_MS }
                        if (cursor != null && !daily) InsightButton("Latest"){ cursor=null }
                    }
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        items(series,key={it.id}) { sensor ->
                            val stats = remember(sensor,metric) { sensor.timeline.rows.map { historyMetric(it,metric) }.filter { it.isFinite() } }
                            val row = cursor?.let { sensor.timeline.chartReading(it, daily) } ?: if(cursor==null) sensor.timeline.rows.lastOrNull() else null
                            SensorReadingRow(sensor.id, sensor.name,
                                "${formatMetric(stats.minOrNull(),metric)} – ${formatMetric(stats.maxOrNull(),metric)}",
                                formatMetric(row?.let { historyMetric(it,metric) },metric))
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun CameraMessage(title:String,body:String,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onClick:(()->Unit)?=null){Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){DashboardIconView(DashboardIcon.Camera,Color.White,Modifier.size(d(72f)));Text(title,color=Color.White,fontSize=t(22f),fontWeight=FontWeight.Bold);Text(body,color=DashboardTokens.Muted,fontSize=t(14f),textAlign=TextAlign.Center,modifier=Modifier.padding(d(12f)));if(onClick!=null)ActionButton("Allow Camera",d,t,onClick)}}}
@Composable internal fun CameraControls(active:Int,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onSelect:(Int)->Unit){val tabs=listOf(Triple("Live View",DashboardIcon.Video,0),Triple("Playback",DashboardIcon.Play,1),Triple("Timelapse",DashboardIcon.Calendar,2),Triple("Settings",DashboardIcon.Settings,3));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(d(16f))){tabs.forEach{(label,icon,i)->val selected=i==active;Row(Modifier.weight(1f).height(d(72f)).background(if(selected)DashboardTokens.Amber else Color(0x90001317),RoundedCornerShape(d(28f))).border(d(2f),if(selected)DashboardTokens.AmberBright else DashboardTokens.PanelEdge,RoundedCornerShape(d(28f))).clickable{onSelect(i)},horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){DashboardIconView(icon,if(selected)DashboardTokens.Background else Color.White,Modifier.size(d(27f)));Spacer(Modifier.width(d(10f)));Text(label,color=if(selected)DashboardTokens.Background else Color.White,fontSize=t(18f),fontWeight=FontWeight.Bold)}}}}

private enum class SettingsCategory(val icon:DashboardIcon,val label:String?=null){General(DashboardIcon.Sliders),Greenhouses(DashboardIcon.House),Energy(DashboardIcon.Flame),Connectivity(DashboardIcon.Wifi),Camera(DashboardIcon.Camera),Alerts(DashboardIcon.Bell),Devices(DashboardIcon.Signal),Shop(DashboardIcon.Thermometer,"Sensor shop"),Display(DashboardIcon.Resize),Backup(DashboardIcon.Download),}
@Composable private fun visibleCategories(state:GreenhouseUiState):List<SettingsCategory>{
    val context=LocalContext.current
    val role=remember(state.standalone,state.preferences.cameraMode){SecureSettingsStore(context).cloudEnrollment()?.role}
    return SettingsCategory.entries.filter {
        when(it){
            SettingsCategory.Camera -> !state.standalone && role!=CloudDeviceRole.ViewerClient
            SettingsCategory.Connectivity -> state.standalone || role==CloudDeviceRole.ViewerClient ||
                (role == CloudDeviceRole.GreenhouseServer && BuildConfig.DIRECT_SERVER_UPDATES &&
                    (ManagedServerUpdate.canEnableDirectUpdates(context) ||
                        ManagedServerUpdate.enabled(context)))
            else -> true
        }
    }
}

@Composable private fun SettingsContent(state:GreenhouseUiState,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onRefresh:()->Unit,onSaveKey:(String)->Unit,onAssignZone:(String,String)->Unit,onSaveZip:(String)->Unit,onWeather:()->Unit,onUpdateGreenhouse:(String,Double,Double)->Unit,onUpdatePreferences:((AppPreferences)->AppPreferences)->Unit,openSensors:Boolean=false,onRestored:()->Unit,onSensorsChanged:()->Unit,onOpenDashboard:()->Unit){
    var category by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(if(openSensors || (state.standalone && state.sensors.isEmpty() && state.preferences.activeGreenhouse.isMonitoring())) SettingsCategory.Devices else SettingsCategory.General)}
    androidx.activity.compose.BackHandler(enabled = category == SettingsCategory.Greenhouses) {
        category = SettingsCategory.General
    }
    BoxWithConstraints(Modifier.fillMaxSize()){
        val portrait=maxHeight>maxWidth
        if(portrait){
            Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(d(10f))){
                SettingsMenuBar(category,visibleCategories(state),d,t){category=it}
                NeonPanel(Modifier.fillMaxWidth().weight(1f)){SettingsDetail(category,state,d,t,onRefresh,onSaveKey,onAssignZone,onSaveZip,onWeather,onUpdateGreenhouse,onUpdatePreferences,onRestored,onSensorsChanged,onOpenDashboard)}
            }
        }else{
            Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(d(18f))){
                NeonPanel(Modifier.weight(.23f).fillMaxHeight()){
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(d(12f)),verticalArrangement=Arrangement.spacedBy(d(7f))){
                        visibleCategories(state).forEach{c->SettingsCategoryButton(c,c==category,false,d,t,Modifier.fillMaxWidth()){category=c}}
                    }
                }
                NeonPanel(Modifier.weight(.77f).fillMaxHeight()){SettingsDetail(category,state,d,t,onRefresh,onSaveKey,onAssignZone,onSaveZip,onWeather,onUpdateGreenhouse,onUpdatePreferences,onRestored,onSensorsChanged,onOpenDashboard)}
            }
        }
    }
}

@Composable private fun SettingsMenuBar(selected:SettingsCategory,categories:List<SettingsCategory>,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onSelect:(SettingsCategory)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Box(Modifier.fillMaxWidth()){
        Row(
            Modifier.fillMaxWidth().heightIn(min=d(58f)).background(DashboardTokens.PanelRaised,RoundedCornerShape(d(18f))).border(d(1f),DashboardTokens.PanelEdge,RoundedCornerShape(d(18f))).clickable{expanded=true}.padding(horizontal=d(10f),vertical=d(7f)),
            verticalAlignment=Alignment.CenterVertically
        ){
            Box(
                Modifier.size(d(46f)).background(DashboardTokens.Amber,RoundedCornerShape(d(13f))).border(d(1f),DashboardTokens.AmberBright,RoundedCornerShape(d(13f))),
                contentAlignment=Alignment.Center
            ){HamburgerIcon(DashboardTokens.Background,Modifier.size(d(24f)))}
            Spacer(Modifier.width(d(12f)))
            DashboardIconView(selected.icon,Color.White,Modifier.size(d(22f)))
            Spacer(Modifier.width(d(9f)))
            Column(Modifier.weight(1f)){
                Text(selected.label ?: selected.name,color=Color.White,fontSize=t(16f),fontWeight=FontWeight.ExtraBold,maxLines=1)

            }

        }
        DropdownMenu(
            expanded=expanded,
            onDismissRequest={expanded=false},
            modifier=Modifier.widthIn(min=d(270f)).background(DashboardTokens.PanelRaised)
        ){
            categories.forEach{category->
                val active=category==selected
                DropdownMenuItem(
                    text={Text(category.label ?: category.name,fontSize=t(15f),fontWeight=FontWeight.ExtraBold)},
                    leadingIcon={DashboardIconView(category.icon,if(active)DashboardTokens.Background else Color.White,Modifier.size(d(22f)))},
                    onClick={onSelect(category);expanded=false},
                    modifier=Modifier.background(if(active)DashboardTokens.Amber else DashboardTokens.PanelRaised),
                    colors=MenuDefaults.itemColors(textColor=if(active)DashboardTokens.Background else Color.White,leadingIconColor=if(active)DashboardTokens.Background else Color.White)
                )
            }
        }
    }
}

@Composable private fun HamburgerIcon(color:Color,modifier:Modifier=Modifier){
    Canvas(modifier){
        val stroke=(size.minDimension*.11f).coerceAtLeast(2f)
        listOf(.24f,.50f,.76f).forEach{fraction->
            drawLine(color,Offset(size.width*.14f,size.height*fraction),Offset(size.width*.86f,size.height*fraction),strokeWidth=stroke,cap=StrokeCap.Round)
        }
    }
}

@Composable private fun SettingsCategoryButton(category:SettingsCategory,selected:Boolean,compact:Boolean,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,modifier:Modifier=Modifier,onClick:()->Unit){
    Row(modifier.heightIn(min=d(48f)).widthIn(min=if(compact)d(118f) else d(0f)).background(if(selected)DashboardTokens.Amber else DashboardTokens.PanelRaised,RoundedCornerShape(d(16f))).border(d(1f),if(selected)DashboardTokens.AmberBright else DashboardTokens.PanelEdge,RoundedCornerShape(d(16f))).clickable(onClick=onClick).padding(horizontal=d(14f)),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
        DashboardIconView(category.icon,if(selected)DashboardTokens.Background else Color.White,Modifier.size(d(21f)))
        Spacer(Modifier.width(d(8f)))
        Text(category.label ?: category.name,color=if(selected)DashboardTokens.Background else Color.White,fontSize=t(if(compact)13f else 17f),fontWeight=FontWeight.ExtraBold,maxLines=1)
    }
}

@Composable private fun SettingsDetail(category:SettingsCategory,state:GreenhouseUiState,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onRefresh:()->Unit,onSaveKey:(String)->Unit,onAssignZone:(String,String)->Unit,onSaveZip:(String)->Unit,onWeather:()->Unit,onUpdateGreenhouse:(String,Double,Double)->Unit,onUpdatePreferences:((AppPreferences)->AppPreferences)->Unit,onRestored:()->Unit,onSensorsChanged:()->Unit,onOpenDashboard:()->Unit){
    when(category){
        SettingsCategory.General -> Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                GeneralSettings(state,d,t,onSaveZip,onWeather,onUpdatePreferences)
            }
            var news by remember { mutableStateOf(false) }
            if (news) androidx.compose.material3.AlertDialog(onDismissRequest = { news = false },
                containerColor = DashboardTokens.PanelRaised,
                title = { Text("What’s new", color = Color.White) },
                text = {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("${BuildConfig.VERSION_NAME} • Greenhouse Studio now takes up less space on your phone. The Welcome screen has evenly spaced buttons.", color = DashboardTokens.White)
                        Text("2.50.20 • Returning users go straight to the Dashboard. Only new accounts see Quick start.", color = DashboardTokens.White)
                        Text("2.50.19 • After you verify your email, you’re signed in automatically.", color = DashboardTokens.White)
                    }
                },
                confirmButton = { PanelAction("Done") { news = false } })
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                PanelAction("What’s new") { news = true }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "junecity.studio  ·  v${BuildConfig.VERSION_NAME}",
                    modifier = Modifier.padding(end = 4.dp, bottom = 4.dp),
                    color = DashboardTokens.Muted.copy(alpha = .78f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }
        SettingsCategory.Greenhouses -> {
            val owner = SecureSettingsStore(LocalContext.current).cloudEnrollment()
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(d(20f)),
                verticalArrangement = Arrangement.spacedBy(d(12f))
            ) {
                var presets by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                if (presets) {
                    PlantPresetSettings(state,onUpdatePreferences) { presets=false }
                    return@Column
                }
                Text("Your greenhouses", color = Color.White, fontSize = t(25f), fontWeight = FontWeight.Bold)
                PanelAction("Plant presets · ${state.preferences.activeGreenhouse.name}", Modifier.fillMaxWidth()) { presets=true }
                GreenhouseManager(state.preferences, state.sensors,
                    editable = owner?.role != CloudDeviceRole.ViewerClient || state.standalone,
                    onPrefs = onUpdatePreferences, onSelect = onOpenDashboard, onCreated = onOpenDashboard,
                    owner = owner)
            }
        }
        SettingsCategory.Shop -> SensorShop()
        SettingsCategory.Connectivity->ConnectivitySettings(state,d,t,onRefresh,onSaveKey)
        SettingsCategory.Camera->CameraRoleSettings(state,d,t,onUpdatePreferences)
        SettingsCategory.Alerts->AlertSettings(state,onUpdatePreferences)
        SettingsCategory.Devices->DevicesSettings(state,d,t,onAssignZone,onRefresh,onSaveKey,onSensorsChanged,onUpdatePreferences)
        SettingsCategory.Energy -> EnergySettings(state)
        SettingsCategory.Backup -> BackupPanel(onRestored)
        SettingsCategory.Display->DisplaySettings(state,d,t,onUpdatePreferences)
    }
}

@Composable private fun CameraRoleSettings(state:GreenhouseUiState,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onPrefs:((AppPreferences)->AppPreferences)->Unit){
    val context=LocalContext.current
    val cloudEnrollment=remember{SecureSettingsStore(context).cloudEnrollment()}
    val store=remember{CameraPairingStore(context)}
    var pairing by remember{mutableStateOf(store.load())}
    var serverStatus by remember{mutableStateOf(CameraStreamServer.status)}
    var pairingMessage by remember{mutableStateOf<String?>(null)}
    val scanLauncher=rememberLauncherForActivityResult(ScanContract()){result->
        val parsed=result.contents?.let(CameraPairing::parse)
        if(parsed==null)pairingMessage="That QR code is not a Greenhouse camera pairing code"
        else{store.save(parsed);pairing=parsed;pairingMessage="Viewer paired securely";onPrefs{it.copy(cameraMode=CameraMode.ViewerClient)}}
    }
    LaunchedEffect(state.preferences.cameraMode){while(true){pairing=store.load();serverStatus=CameraStreamServer.status;kotlinx.coroutines.delay(1_000)}}
    Column(Modifier.fillMaxSize().padding(d(20f))){
        Text("Camera",color=Color.White,fontSize=t(28f),fontWeight=FontWeight.ExtraBold)
        Text(if(cloudEnrollment==null)"Local camera pairing" else "Camera access is included automatically when the greenhouse server is paired.",color=DashboardTokens.Muted,fontSize=t(17f),lineHeight=t(22f))
        Spacer(Modifier.height(d(16f)))
        if(cloudEnrollment!=null){
            val isServer=cloudEnrollment.role==CloudDeviceRole.GreenhouseServer
            SettingsRow("Assigned role"){Text(if(isServer)"Greenhouse Server" else "Authorized Client",color=DashboardTokens.Green,fontSize=t(17f),fontWeight=FontWeight.ExtraBold)}
            Spacer(Modifier.height(d(14f)))
            Column(
                Modifier.fillMaxWidth().weight(1f).background(DashboardTokens.PanelRaised,RoundedCornerShape(d(18f))).border(d(1f),DashboardTokens.PanelEdge,RoundedCornerShape(d(18f))).padding(d(20f)),
                verticalArrangement=Arrangement.spacedBy(d(12f))
            ){
                DashboardIconView(DashboardIcon.Camera,DashboardTokens.Amber,Modifier.size(d(44f)))
                Text(if(isServer)"Camera linked to this server" else "Camera linked to the paired server",color=Color.White,fontSize=t(22f),fontWeight=FontWeight.ExtraBold)
                Text(
                    if(isServer)"No separate camera QR code is needed. When an authorized client opens Live View, this phone starts an encrypted camera session automatically."
                    else "No separate camera scan is needed. Open Cameras → Live View to connect to the greenhouse server automatically.",
                    color=DashboardTokens.Muted,fontSize=t(16f),lineHeight=t(22f)
                )
                if(isServer){
                    Text("Stream quality",color=Color.White,fontSize=t(17f),fontWeight=FontWeight.Bold)
                    Row(horizontalArrangement=Arrangement.spacedBy(d(8f))){CameraStreamQuality.entries.forEach{quality->val label=when(quality){CameraStreamQuality.DataSaver->"Data saver";CameraStreamQuality.Balanced->"Balanced";CameraStreamQuality.High->"High"};ActionButton(if(state.preferences.cameraStreamQuality==quality)"$label selected" else label,d,t){onPrefs{it.copy(cameraStreamQuality=quality)}}}}
                    Text("The camera stays off until an authorized client requests Live View.",color=DashboardTokens.Green,fontSize=t(15f),fontWeight=FontWeight.Bold)
                }
            }
        }else{
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(d(14f))){
                CameraRoleCard("Greenhouse Server","Shares this phone's front camera using an encrypted, authenticated feed.",DashboardIcon.Camera,state.preferences.cameraMode==CameraMode.CameraServer,d,t,Modifier.weight(1f)){onPrefs{it.copy(cameraMode=CameraMode.CameraServer)}}
                CameraRoleCard("Viewer Client","Shows a locally paired greenhouse camera.",DashboardIcon.Wifi,state.preferences.cameraMode==CameraMode.ViewerClient,d,t,Modifier.weight(1f)){onPrefs{it.copy(cameraMode=CameraMode.ViewerClient)}}
            }
            Spacer(Modifier.height(d(14f)))
            if(state.preferences.cameraMode==CameraMode.CameraServer){
                val active=pairing
                Row(Modifier.fillMaxWidth().weight(1f),horizontalArrangement=Arrangement.spacedBy(d(18f)),verticalAlignment=Alignment.CenterVertically){
                    if(active!=null)PairingQrCode(active.pairingUri(),Modifier.size(d(180f)))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(d(7f))){
                        Text("Legacy local viewer pairing",color=Color.White,fontSize=t(19f),fontWeight=FontWeight.ExtraBold)
                        Text(serverStatus.message,color=if(serverStatus.running)DashboardTokens.Green else DashboardTokens.Amber,fontSize=t(14f))
                        Text("Local: ${serverStatus.localAddress?:active?.localHost?:"starting"}:${active?.port?:CameraStreamServer.DEFAULT_PORT}",color=DashboardTokens.Muted,fontSize=t(12f))
                        Text("Stream quality",color=Color.White,fontSize=t(13f),fontWeight=FontWeight.Bold)
                        Row(horizontalArrangement=Arrangement.spacedBy(d(7f))){CameraStreamQuality.entries.forEach{quality->val label=when(quality){CameraStreamQuality.DataSaver->"480×270 · 4 fps";CameraStreamQuality.Balanced->"640×360 · 7 fps";CameraStreamQuality.High->"1280×720 · 10 fps"};ActionButton(if(state.preferences.cameraStreamQuality==quality)"$label selected" else label,d,t){onPrefs{it.copy(cameraStreamQuality=quality)}}}}
                    }
                }
            }else{
                Column(Modifier.fillMaxWidth().weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    DashboardIconView(DashboardIcon.Camera,DashboardTokens.Amber,Modifier.size(d(54f)))
                    Text(if(pairing==null)"No local camera paired" else "Paired to greenhouse ${pairing!!.id.take(6)}",color=Color.White,fontSize=t(19f),fontWeight=FontWeight.ExtraBold)
                    pairingMessage?.let{Text(it,color=DashboardTokens.Green,fontSize=t(13f))}
                    Spacer(Modifier.height(d(12f)))
                    ActionButton(if(pairing==null)"Scan local camera QR" else "Scan a different local camera",d,t){scanLauncher.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Scan the QR shown on the greenhouse phone").setBeepEnabled(false).setOrientationLocked(false))}
                }
            }
        }
    }
}

@Composable private fun CameraRoleCard(title:String,body:String,icon:DashboardIcon,selected:Boolean,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,modifier:Modifier,onClick:()->Unit){Column(modifier.height(d(180f)).clip(RoundedCornerShape(d(22f))).background(if(selected)DashboardTokens.Amber.copy(alpha=.16f) else DashboardTokens.PanelRaised).border(d(2f),if(selected)DashboardTokens.Amber else DashboardTokens.PanelEdge,RoundedCornerShape(d(22f))).clickable(onClick=onClick).padding(d(18f))){DashboardIconView(icon,if(selected)DashboardTokens.Amber else DashboardTokens.Muted,Modifier.size(d(36f)));Text(title,color=Color.White,fontSize=t(19f),fontWeight=FontWeight.ExtraBold,modifier=Modifier.padding(top=d(10f)));Text(body,color=DashboardTokens.Muted,fontSize=t(12f),modifier=Modifier.padding(top=d(7f)))}}
@Composable private fun GeneralSettings(state:GreenhouseUiState,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onSaveZip:(String)->Unit,onWeather:()->Unit,onPrefs:((AppPreferences)->AppPreferences)->Unit){
    val context=LocalContext.current
    val viewer=remember(context){SecureSettingsStore(context).cloudEnrollment()?.role==CloudDeviceRole.ViewerClient}
    val g=state.preferences.activeGreenhouse
    var zip by remember(state.preferences.zipCode){mutableStateOf(state.preferences.zipCode)}
    var layoutExpanded by remember(g.id){mutableStateOf(false)}
    val editable=!viewer || state.standalone
    if (layoutExpanded && editable) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(d(20f)),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                Text("Floor plan", color=Color.White, fontSize=t(25f), fontWeight=FontWeight.Bold)
                TextButton(onClick={ layoutExpanded=false }) { Text("Cancel", color=DashboardTokens.Muted) }
            }
            FloorPlanEditor(g,state.sensors.filter{it.greenhouseId==g.id}){saved->
                onPrefs { prefs -> prefs.copy(greenhouses=prefs.greenhouses.map { current ->
                    if(current.id!=g.id) current else saved.copy(
                        refreshMinutes=current.refreshMinutes,
                        sensorPositions=current.sensorPositions.mapValues { (_,position)->saved.reproject(position,current) } + saved.sensorPositions
                    )
                }) }
                if (saved.name != g.name) {
                    val owner = SecureSettingsStore(context).cloudEnrollment()
                    if (owner != null) {
                        studio.junecity.greenhouse.settings.GreenhousePlanCache(context,owner).queueName(saved)
                        studio.junecity.greenhouse.cloud.GreenhousePlanWorker.schedule(context)
                    }
                }
                layoutExpanded=false
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(d(20f)),verticalArrangement=Arrangement.spacedBy(d(12f))){
        item {
            Text(g.name, color = Color.White, fontSize = t(27f), fontWeight = FontWeight.ExtraBold)
        }
        item {
            Text("${if (state.standalone) "Standalone · This phone" else if (viewer || SecureSettingsStore(context).cloudEnrollment()?.role == CloudDeviceRole.GreenhouseServer) "Server greenhouse" else "This phone"} · ${g.dimensionsLabel()} · ${g.areaLabel()}",
                color = DashboardTokens.Muted, fontSize = t(15f))
        }
        if (editable) item { GeneralSettingRow("Floor plan", "Edit layout") { layoutExpanded = true } }
        item {
            var open by remember { mutableStateOf(false) }
            Box {
                GeneralSettingRow("Dashboard refresh", intervalLabel(g.refreshMinutes)) { open = true }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(DashboardTokens.PanelRaised)) {
                    DataSyncIntervals.minutes.forEach { minutes ->
                        DropdownMenuItem(text = { Text(intervalLabel(minutes), color = Color.White) }, onClick = {
                            onPrefs { prefs -> prefs.copy(greenhouses = prefs.greenhouses.map {
                                if (it.id == g.id) it.copy(refreshMinutes = minutes) else it
                            }) }
                            open = false
                        })
                    }
                }
            }
        }
        item {
            var weatherOpen by remember { mutableStateOf(false) }
            GeneralSettingRow("Outdoor weather", state.preferences.zipCode.ifBlank { "Set ZIP" }) { zip = state.preferences.zipCode; weatherOpen = true }
            if (weatherOpen) AlertDialog(onDismissRequest = { weatherOpen = false },
                containerColor = DashboardTokens.PanelRaised,
                title = { Text("Outdoor weather", color = Color.White) },
                text = { OutlinedTextField(zip, { zip = it.filter(Char::isDigit).take(5) }, singleLine = true,
                    label = { Text("ZIP code") }, colors = darkFieldColors()) },
                confirmButton = { TextButton(enabled = zip.length == 5, onClick = {
                    if (zip == state.preferences.zipCode) onWeather() else onSaveZip(zip)
                    weatherOpen = false
                }) { Text(if (zip == state.preferences.zipCode) "Refresh weather" else "Save ZIP") } },
                dismissButton = { TextButton(onClick = { zip = state.preferences.zipCode; weatherOpen = false }) { Text("Cancel") } })
        }
        item { PrivacyEntry() }
        item {
            val secure = remember { SecureSettingsStore(context) }
            val owner = secure.cloudEnrollment()
            if (owner != null) {
                LogOutSetting(owner.role) {
                    val config = requireNotNull(studio.junecity.greenhouse.cloud.CloudRuntime.configurationOrNull())
                    val auth = studio.junecity.greenhouse.cloud.CognitoAuthManager(context, config)
                    auth.initialize()
                    auth.signOut()
                    secure.logOut(owner)
                }
            }
        }
    }
}

@Composable internal fun LogOutSetting(role: CloudDeviceRole, logOut: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    PanelAction("Log out", Modifier.fillMaxWidth()) { failed = false; confirm = true }
    if (confirm) AlertDialog(
        onDismissRequest = { if (!working) confirm = false },
        containerColor = DashboardTokens.PanelRaised,
        title = { Text("Log out of this phone?", color = Color.White) },
        text = {
            val message = if (role == CloudDeviceRole.GreenhouseServer)
                "This phone will stop monitoring the greenhouse. Pair it again to resume."
            else "Greenhouse alerts on this phone will stop until you sign in again."
            Text(if (failed) "Couldn’t log out. Please try again." else message, color = DashboardTokens.White)
        },
        dismissButton = { TextButton(enabled = !working, onClick = { confirm = false }) { Text("Cancel") } },
        confirmButton = {
            TextButton(enabled = !working, onClick = {
                working = true
                scope.launch {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { logOut() }
                        confirm = false
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (_: Exception) { failed = true }
                    finally { working = false }
                }
            }) { Text(if (working) "Logging out…" else "Log out") }
        }
    )
}

@Composable private fun ConnectivitySettings(state:GreenhouseUiState,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onRefresh:()->Unit,onSave:(String)->Unit){
    val context = LocalContext.current
    val enrollment = remember(context) { SecureSettingsStore(context).cloudEnrollment() }
    LazyColumn(Modifier.fillMaxSize().padding(d(16f)),verticalArrangement=Arrangement.spacedBy(d(12f))){
        if (enrollment?.role == CloudDeviceRole.GreenhouseServer) {
            item { ServerUpdateSettings(enrollment, d, t) }
            return@LazyColumn
        }
        if (state.standalone) item { Text("Add a greenhouse phone for live video, short clips and timelapses. Your sensors already work on this phone.", color=DashboardTokens.Muted, fontSize=16.sp) }
        item { CloudServerPairingPanel(d, t, Modifier.fillMaxWidth(), state.serverStatus) }
        if(!state.standalone)item { ActionButton("Sync readings",d,t,onRefresh) }
    }
}

@Composable internal fun DevicesSettings(state:GreenhouseUiState,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onAssign:(String,String)->Unit,onRefresh:()->Unit,onSave:(String)->Unit,onSensorsChanged:()->Unit,onPrefs:(((AppPreferences)->AppPreferences)->Unit)?=null){
    val context=LocalContext.current
    val secure = remember(context) { SecureSettingsStore(context) }
    val owner = secure.cloudEnrollment()
    val viewer = owner?.role == CloudDeviceRole.ViewerClient
    val local=state.standalone || !viewer
    val house = state.preferences.activeGreenhouse
    val wifiGateway = remember(context, owner) {
        owner?.let { enrollment -> CloudRuntime.configurationOrNull()?.let {
            gatewayForEnrollment(context, it, enrollment)
        } }
    }
    val wifiHouse = owner?.let { GreenhousePlanCache(context, it).canonicalId(house, null) }
    var addingWifi by remember(owner, wifiHouse) { mutableStateOf(false) }
    var editingWifi by remember(owner, wifiHouse) { mutableStateOf<GoveeSensor?>(null) }
    if (wifiGateway != null && wifiHouse != null) {
        if (addingWifi) WifiSensorDialog(wifiGateway, wifiHouse, house.name, { addingWifi = false }, onSensorsChanged)
        editingWifi?.let { sensor ->
            WifiSensorDetailsDialog(wifiGateway, wifiHouse, sensor, { editingWifi = null }, onSensorsChanged)
        }
    }
    var powerOpen by remember(owner, state.preferences.activeGreenhouse.id) { mutableStateOf(false) }
    if (powerOpen) {
        val heat = remember(owner, state.preferences.activeGreenhouse.id) {
            studio.junecity.greenhouse.data.HeatingStore(context, owner, state.preferences.activeGreenhouse.id)
        }
        PowerPlugDialog(state, heat, { powerOpen = false })
    }
    var editKey by remember(owner, local) { mutableStateOf(false) }
    var expanded by remember{mutableStateOf<String?>(null)}
    val store = remember(state.standalone, owner) { CurrentSensorStore(context, if (state.standalone) "_standalone" else "") }
    var removed by remember(store) { mutableStateOf(store.removed()) }
    var showRemoved by remember(store) { mutableStateOf(false) }
    var editing by remember(store) { mutableStateOf<GoveeSensor?>(null) }
    var positioning by remember(store) { mutableStateOf<GoveeSensor?>(null) }
    var forgetting by remember(store) { mutableStateOf<GoveeSensor?>(null) }
    var searchingGovee by remember(store) { mutableStateOf(false) }
    var forgotten by remember(store) { mutableStateOf(store.forgottenGovee()) }
    positioning?.let { sensor ->
        state.preferences.greenhouses.find { it.id==sensor.greenhouseId }?.let { house ->
            SensorPositionDialog(house,sensor,{positioning=null}) { point ->
                if(local && secure.cloudEnrollment()==owner) onPrefs?.invoke { prefs ->
                    prefs.copy(greenhouses=prefs.greenhouses.map {
                        if(it.id==house.id) it.copy(sensorPositions=it.sensorPositions+(sensor.id to point)) else it
                    })
                }
                positioning=null
            }
        }
    }
    fun change(action: () -> Unit) {
        if (local && secure.cloudEnrollment() == owner) {
            action()
            removed = store.removed()
            forgotten = store.forgottenGovee()
            onSensorsChanged()
        }
    }
    forgetting?.let { sensor ->
        AlertDialog(onDismissRequest = { forgetting = null }, containerColor = DashboardTokens.PanelRaised,
            title = { Text("Permanently remove ${sensor.name}?", color = Color.White) },
            text = { Text("This clears its label, zone and map position. Past readings stay in History. You can set it up again in Devices.", color = DashboardTokens.Muted) },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Cancel") } },
            confirmButton = { TextButton(onClick = {
                change {
                    store.forget(sensor)
                    val suffix = if (state.standalone) "_standalone" else ""
                    ZoneAssignmentStore(context, suffix).forget(sensor.id)
                    AlertNotifier(context, suffix).forgetSensor(sensor.id)
                    onPrefs?.invoke { prefs ->
                        prefs.copy(sensorGreenhouseIds = prefs.sensorGreenhouseIds - sensor.id,
                            greenhouses = prefs.greenhouses.map { it.copy(sensorPositions = it.sensorPositions - sensor.id) })
                    }
                }
                expanded = null
                forgetting = null
            }) { Text("Permanently remove", color = DashboardTokens.Danger) } })
    }
    if (searchingGovee) GoveeReenrollment(secure.sensorKey(owner), forgotten, { searchingGovee = false }) { sensor ->
        change { store.enroll(sensor.copy(greenhouseId = state.preferences.activeGreenhouse.id)) }
        onRefresh()
    }
    editing?.let { sensor ->
        SensorLabelDialog(sensor.name, onForget = { editing = null; forgetting = sensor }, onClose = { editing = null },
            onSave = { label -> change { store.rename(sensor.id, label) }; editing = null },
            onRemove = { change { store.remove(sensor.id) }; expanded = null; editing = null })
    }
    var managePhones by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (viewer && managePhones) {
        androidx.activity.compose.BackHandler { managePhones = false }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            CloudDeviceManagementPanel(d, t, state.serverStatus, onBack = { managePhones = false })
        }
        return
    }
    if (local && editKey) {
        var key by remember(owner) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editKey = false },
            containerColor = DashboardTokens.PanelRaised,
            title = { Text("Connect your Govee H5179 sensors", color = Color.White) },
            text = {
                OutlinedTextField(key, { key = it }, label = { Text("Govee API key") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    colors = darkFieldColors(), modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(enabled = key.isNotBlank(), colors = ButtonDefaults.textButtonColors(contentColor = DashboardTokens.Amber),
                    onClick = { onSave(key.trim()); editKey = false }) {
                    Text("Connect sensors")
                }
            },
            dismissButton = { TextButton(onClick = { editKey = false }) { Text("Cancel", color = DashboardTokens.Muted) } }
        )
    }
    val showConnected = state.sensors.isNotEmpty() || !local
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Sensors", Modifier.weight(1f), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (viewer) TextButton(onClick = { managePhones = true }) {
                DashboardIconView(DashboardIcon.Phone, DashboardTokens.Amber, Modifier.size(18.dp), null)
                Spacer(Modifier.width(6.dp))
                Text("Phones", color = DashboardTokens.Amber)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val setupLimit = if (showConnected) maxHeight * .60f else maxHeight
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (local || wifiGateway != null) Column(
                    Modifier.fillMaxWidth().heightIn(max = setupLimit).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (local) ShellyConnections(house.id, house.name, { removed = store.removed(); onSensorsChanged() })
                    if (wifiGateway != null && house.isMonitoring()) {
                        GeneralSettingRow("Add Shelly Wi-Fi sensor", icon = DashboardIcon.Wifi) { addingWifi = true }
                    }
                    if (local) {
                        GeneralSettingRow("Shelly power plug", icon = DashboardIcon.Plug) { powerOpen = true }
                        EnvironmentalConnection(house.id) { removed = store.removed(); onSensorsChanged() }
                        GeneralSettingRow(if (state.goveeConnected) "Manage Govee" else "Add Govee sensors",
                            icon = DashboardIcon.Cloud) { editKey = true }
                        if (state.goveeConnected && forgotten.isNotEmpty()) TextButton(onClick = { searchingGovee = true }) { Text("Add a Govee sensor again", color = DashboardTokens.Amber) }
                        if (state.goveeConnected) TextButton(onClick = onRefresh) { Text("Find Govee sensors", color = DashboardTokens.Amber) }
                        state.message?.let { Text(it, color = DashboardTokens.Muted) }
                    }
                    if (local && removed.isNotEmpty()) {
                        TextButton(onClick = { showRemoved = !showRemoved }) {
                            Text(if (showRemoved) "Hide removed sensors" else "Add a removed sensor (${removed.size})",
                                color = DashboardTokens.Amber)
                        }
                        if (showRemoved) removed.forEach { sensor ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(sensor.name, Modifier.weight(1f), color = Color.White)
                                TextButton(onClick = { forgetting = sensor }) { Text("Forget", color = DashboardTokens.Danger) }
                                TextButton(onClick = { change { store.addBack(sensor.id) } }) { Text("Add back", color = DashboardTokens.Amber) }
                            }
                        }
                    }
                }
                if (showConnected) NeonPanel(Modifier.fillMaxWidth().weight(1f)) {
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Connected sensors", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f).testTag("connected-sensors"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.sensors.isEmpty()) item {
                                Text("No sensors reported by the greenhouse server yet.", color = DashboardTokens.Muted)
                            }
                            items(state.sensors,key={it.id}){sensor->
                                Column(Modifier.fillMaxWidth().background(DashboardTokens.PanelRaised,RoundedCornerShape(12.dp)).clickable(enabled=local && !sensor.isWifiSensor){expanded=if(expanded==sensor.id)null else sensor.id}.padding(14.dp)){
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(sensor.name,color=LocalSensorSlots.current.accent(sensor.id),fontSize=18.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                                        if (local && onPrefs!=null && state.preferences.greenhouses.any { it.id==sensor.greenhouseId }) TextButton(onClick={positioning=sensor}) { Text("Position",color=DashboardTokens.Amber) }
                                        if (sensor.isWifiSensor && wifiGateway != null) {
                                            TextButton(onClick = { editingWifi = sensor }) { Text("Edit", color = DashboardTokens.Amber) }
                                        } else if (local) TextButton(onClick = { editing = sensor }) { Text("Edit", color = DashboardTokens.Amber) }
                                    }
                                    SensorBatteryLabel(sensor, 14.sp)
                                    if (local && expanded == sensor.id && sensor.sku.equals("H5179", true)) {
                                        GoveeBatteryLink(sensor, store, { secure.cloudEnrollment() == owner }, onSensorsChanged)
                                    }
                                    sensor.lightLevel?.let { Text("Ambient light · $it" + if (sensor.isFresh()) "" else " (last reading)", color=DashboardTokens.Muted) }
                                    val assigned = state.preferences.greenhouses.firstOrNull { it.id == state.preferences.sensorHouse(sensor) }
                                    val readingStatus = when {
                                        assigned?.isMonitoring() == false -> "Monitoring off · See Settings → Greenhouses"
                                        sensor.isFresh() -> if (sensor.isWifiSensor) "Wi-Fi" else "Online"
                                        sensor.isWifiSensor && sensor.updatedAtEpochMs > 0 ->
                                            "Last read ${((System.currentTimeMillis() - sensor.updatedAtEpochMs) / 60_000L).coerceAtLeast(0)}m ago"
                                        sensor.isWifiSensor -> "Waiting for first reading"
                                        sensor.updatedAtEpochMs == 0L && sensor.id.startsWith("shelly:") -> "Waiting for first reading"
                                        else -> "Offline"
                                    }
                                    Text(
                                        listOfNotNull(assigned?.name ?: "Choose a greenhouse",
                                            sensor.zone.takeIf { assigned != null }, readingStatus).joinToString(" · "),
                                        color = DashboardTokens.Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        letterSpacing = 0.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if(local && expanded==sensor.id && sensor.greenhouseId!=state.preferences.activeGreenhouse.id) {
                                        ActionButton("Assign to ${state.preferences.activeGreenhouse.name}",d,t){onAssign(sensor.id,if (assigned == null) "Unassigned" else sensor.zone);expanded=null}
                                    }
                                    if(local && expanded==sensor.id)FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){(1..4).forEach{z->
                                        ActionButton("Zone $z",d,t){onAssign(sensor.id,"Zone $z");expanded=null}
                                    }}
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable internal fun SensorLabelDialog(name: String, onForget: () -> Unit, onClose: () -> Unit, onSave: (String) -> Unit, onRemove: () -> Unit) {
    var label by remember(name) { mutableStateOf(name) }
    var confirming by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onClose, containerColor = DashboardTokens.PanelRaised,
        title = { Text(if (confirming) "Pause $name?" else "Edit sensor", color = Color.White) },
        text = {
            if (confirming) Text("Monitoring and new alerts pause for this sensor. Its history is kept. Add it back in Devices when it’s ready.", color = DashboardTokens.Muted)
            else Column {
                OutlinedTextField(label, { label = it.take(64) }, singleLine = true, colors = darkFieldColors(),
                    label = { Text("Sensor label") }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = onForget) { Text("Permanently remove", color = DashboardTokens.Danger) }
                TextButton(onClick = { confirming = true }) { Text("Pause monitoring", color = DashboardTokens.Amber) }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = DashboardTokens.Muted) } },
        confirmButton = {
            TextButton(enabled = confirming || label.isNotBlank(), onClick = { if (confirming) onRemove() else onSave(label.trim()) }) {
                Text(if (confirming) "Pause" else "Save label", color = if (confirming) DashboardTokens.Danger else DashboardTokens.Amber)
            }
        })
}

@Composable
private fun DisplaySettings(state: GreenhouseUiState, d: (Float) -> androidx.compose.ui.unit.Dp,
    t: (Float) -> androidx.compose.ui.unit.TextUnit, onPrefs: ((AppPreferences) -> AppPreferences) -> Unit) {
    val context = LocalContext.current
    var showPickerHelp by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(d(22f)), verticalArrangement = Arrangement.spacedBy(d(8f))) {
        Text("Display", color = Color.White, fontSize = t(25f), fontWeight = FontWeight.Bold)
        ToggleRow("Keep Screen On", state.preferences.keepScreenOn, d, t) { onPrefs { it.copy(keepScreenOn = !it.keepScreenOn) } }
        ToggleRow("Auto Start (Run at Boot)", state.preferences.autoStart, d, t) { onPrefs { it.copy(autoStart = !it.autoStart) } }
        ActionButton("Add home-screen widget", d, t) {
            showPickerHelp = !studio.junecity.greenhouse.widget.ClimateWidget.requestPin(context)
        }
        if (showPickerHelp) Text("Press and hold your home screen, open Widgets, and choose Greenhouse Studio.",
            color = DashboardTokens.Muted, fontSize = t(15f))
        LockScreenReadingsSetting(t)
    }
}
@Composable private fun SettingsRow(label:String,modifier:Modifier=Modifier,content:@Composable ()->Unit){BoxWithConstraints(modifier.fillMaxWidth().background(Color(0x55082A2E),RoundedCornerShape(16.dp)).border(1.dp,Color(0xFF397A82),RoundedCornerShape(16.dp)).padding(14.dp)){if(maxWidth<520.dp)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){Text(label,color=Color.White,fontSize=18.sp,fontWeight=FontWeight.ExtraBold);FlowRow(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){content()}}else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(label,color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(.7f));FlowRow(Modifier.weight(1.3f),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){content()}}}}

@Composable private fun ResponsiveActionSetting(label:String,value:String,actionLabel:String,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,mutedValue:Boolean=false,onAction:()->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth().background(Color(0x55082A2E),RoundedCornerShape(16.dp)).border(1.dp,Color(0xFF397A82),RoundedCornerShape(16.dp)).padding(14.dp)){
        val compact=maxWidth<520.dp
        if(compact){
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(label,color=Color.White,fontSize=18.sp,fontWeight=FontWeight.ExtraBold)
                Text(value,color=if(mutedValue)DashboardTokens.Muted else Color.White,fontSize=t(15f),fontWeight=FontWeight.Bold,lineHeight=t(20f),modifier=Modifier.fillMaxWidth())
                ActionButton(actionLabel,d,t,Modifier.fillMaxWidth(),onAction)
            }
        }else{
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(d(12f))){
                Text(label,color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(.7f))
                Text(value,color=if(mutedValue)DashboardTokens.Muted else Color.White,fontSize=t(15f),fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                ActionButton(actionLabel,d,t,onClick=onAction)
            }
        }
    }
}

private fun intervalLabel(minutes: Int) = if (minutes == 1) "Every minute" else "Every $minutes minutes"

@Composable internal fun GeneralSettingRow(label: String, value: String? = null, expanded: Boolean? = null, icon: DashboardIcon? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DashboardTokens.PanelRaised)
        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
        .heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) DashboardIconView(icon, DashboardTokens.Amber, Modifier.size(20.dp), null)
        Text(label, color = Color.White, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
        if (value != null) Text(value, color = DashboardTokens.Muted, fontSize = 14.sp)
        Text(when (expanded) { true -> "⌃"; false -> "⌄"; null -> "›" }, color = DashboardTokens.Amber, fontSize = 20.sp)
    }
}
@Composable private fun CompactField(value:String,onChange:(String)->Unit,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,modifier:Modifier){OutlinedTextField(value,onChange,singleLine=true,modifier=modifier.heightIn(min=d(58f)),textStyle=LocalTextStyle.current.copy(color=Color.White,fontSize=t(15f)),colors=darkFieldColors())}
@Composable private fun ActionButton(label:String,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onClick:()->Unit)=ActionButton(label,d,t,Modifier,onClick)
@Composable private fun ActionButton(label:String,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,modifier:Modifier,onClick:()->Unit){val interaction=remember{MutableInteractionSource()};val pressed by interaction.collectIsPressedAsState();val pressDuration=accessibleMotionDuration(if(pressed)90 else 140);val scale by androidx.compose.animation.core.animateFloatAsState(if(pressed).98f else 1f,androidx.compose.animation.core.tween(pressDuration),label="button press");Button(onClick,interactionSource=interaction,modifier=modifier.heightIn(min=d(46f)).graphicsLayer{scaleX=scale;scaleY=scale},shape=RoundedCornerShape(d(14f)),colors=ButtonDefaults.buttonColors(containerColor=DashboardTokens.Amber,contentColor=DashboardTokens.Background),border=androidx.compose.foundation.BorderStroke(d(1f),DashboardTokens.AmberBright.copy(alpha=.75f)),contentPadding=PaddingValues(horizontal=d(16f),vertical=d(8f))){Text(label,fontSize=t(13f),fontWeight=FontWeight.ExtraBold,maxLines=1)}}
@Composable private fun ToggleRow(label:String,checked:Boolean,d:(Float)->androidx.compose.ui.unit.Dp,t:(Float)->androidx.compose.ui.unit.TextUnit,onChange:(Boolean)->Unit){Row(Modifier.fillMaxWidth().padding(vertical=d(7f)),verticalAlignment=Alignment.CenterVertically){Text(label,color=Color.White,fontSize=t(17f),modifier=Modifier.weight(1f));Switch(checked,onChange,colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=DashboardTokens.Amber))}}
@Composable internal fun darkFieldColors()=OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White,unfocusedTextColor=Color.White,focusedBorderColor=DashboardTokens.Amber,unfocusedBorderColor=DashboardTokens.PanelEdge,cursorColor=DashboardTokens.Amber)
internal fun formatMetric(v:Double?,m:Metric)=when(m){Metric.Humidity->formatHumidity(v);Metric.Vpd->v?.let{"%.1f kPa".format(it)}?:"—";else->formatTemp(v)}
internal fun historyMetric(r:HistoryReading,m:Metric):Double=when(m){Metric.Temperature->r.temperatureF;Metric.Humidity->r.humidityPercent;Metric.Vpd->{val c=(r.temperatureF-32)*5/9;.6108*kotlin.math.exp(17.27*c/(c+237.3))*(1-r.humidityPercent/100)};Metric.DewPoint->{val c=(r.temperatureF-32)*5/9;val a=17.625;val b=243.04;val gamma=kotlin.math.ln(r.humidityPercent.coerceAtLeast(.1)/100)+a*c/(b+c);(b*gamma/(a-gamma))*9/5+32}}
