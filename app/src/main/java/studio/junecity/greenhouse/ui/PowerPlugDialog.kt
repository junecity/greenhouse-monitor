package studio.junecity.greenhouse.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import studio.junecity.greenhouse.sensors.SensorBluetooth
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import studio.junecity.greenhouse.data.*
import studio.junecity.greenhouse.model.GreenhouseUiState
import studio.junecity.greenhouse.power.*
import studio.junecity.greenhouse.settings.SecureSettingsStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable internal fun PowerPlugDialog(state:GreenhouseUiState, store:HeatingStore, close:()->Unit,
    discover:(android.content.Context)->Flow<Pair<String,String>> = ::nearbyBluetoothPlugs) {
    val ctx=LocalContext.current
    val house=state.preferences.activeGreenhouse
    val owner=SecureSettingsStore(ctx).cloudEnrollment()
    val collector=(owner.canCollectPower() || state.standalone) && house.isMonitoring()
    val meter=remember(store.namespace){PlugMeter(ctx,store.namespace)}
    val zone=state.weather.zone
    val price=energyPrice(state,EnergyUnit.Kwh)
    key(store.namespace,collector) {
        var link by remember { mutableStateOf(meter.link()) }
        var book by remember { mutableStateOf(if(collector) meter.book() else meter.remote()) }
        var setup by remember { mutableStateOf(false) }
        var advanced by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val coroutine=rememberCoroutineScope()
        fun run(action:suspend ()->Unit) {
            if(busy) return
            busy=true
            message=""
            coroutine.launch {
                try { action() } catch(e:CancellationException) {throw e}
                catch(e:Exception) { message=when(e) {
                    is PlugLoginRequired -> e.message.orEmpty()
                    is java.net.SocketTimeoutException,is java.net.ConnectException -> "Plug unavailable. Check power and greenhouse Wi-Fi."
                    else -> e.localizedMessage?.take(140) ?: "Couldn’t reach the plug."
                } } finally {busy=false}
            }
        }
        LaunchedEffect(link,collector) {
            while(true) {
                if(!busy && collector && link!=null) {
                    val connected=link!!
                    withContext(Dispatchers.IO){runCatching {meter.poll(connected,zone)}}
                }
                if(collector) link=meter.link()
                book=if(collector) meter.book() else meter.remote()
                delay(if(collector) 15_000 else 5_000)
            }
        }
        Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
            MaterialTheme(colorScheme = greenhouseColors) {
                Surface(Modifier.padding(horizontal = 12.dp, vertical = 16.dp).widthIn(max = 560.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, DashboardTokens.PanelEdge),
                    color=DashboardTokens.Panel,contentColor=DashboardTokens.White) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DashboardIconView(DashboardIcon.Plug, DashboardTokens.Amber, Modifier.size(26.dp), contentDescription = null)
                            Column(Modifier.weight(1f)) {
                                Text(if (setup) "Add power plug" else "Electric power",fontSize=22.sp,fontWeight=FontWeight.Bold)
                                Text(house.name,color=DashboardTokens.Muted)
                            }
                            TextButton(onClick=close){Text("Close")}
                        }
                        HorizontalDivider(Modifier.padding(top = 8.dp), color = DashboardTokens.Divider)
                        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if(setup && collector) {
                                PlugSetup(busy,discover,{setup=false}) { address,password ->
                                    run {
                                        withContext(Dispatchers.IO) {
                                            val id=meter.api(address).identity()
                                            val secret=password.takeIf {it.isNotEmpty()}?.let {plugKey(id,it)}
                                            val plug=meter.api(address,id,secret)
                                            plug.prepareBluetooth()
                                            val sample=plug.status()
                                            check(SecureSettingsStore(ctx).cloudEnrollment()==owner)
                                            meter.connect(address,id,secret,sample,zone)
                                        }
                                        link=meter.link(); book=meter.book(); setup=false
                                        PlugMeterWorker.schedule(ctx,store.namespace,house.id,zone)
                                    }
                                }
                            } else {
                                if(book.has("last")) PowerSummary(book,zone,price,link!=null || !collector)
                                if(collector && link==null) {
                                    Text("Track day and night electricity use with a Shelly Plug US Gen4.",color=DashboardTokens.Muted)
                                    Button(onClick = { setup = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("Add power plug") }
                                } else if(!collector && !book.has("last")) Text("Power readings appear here after the greenhouse phone connects a plug.",color=DashboardTokens.Muted)
                                if(collector && link!=null) {
                                    val saved=link!!
                                    val api=remember(saved){meter.api(saved)}
                                    val last=book.optJSONObject("last")
                                    val available=last!=null && !book.optBoolean("failed") && System.currentTimeMillis()-last.optLong("time") in 0..1_200_000
                                    fun control(op:()->Unit) = run {
                                        withContext(Dispatchers.IO){
                                            check(meter.link()==saved && SecureSettingsStore(ctx).cloudEnrollment()==owner)
                                            op()
                                            meter.poll(saved,zone)
                                        }
                                        book=meter.book()
                                    }
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Button(onClick={control{api.switch(!last!!.getBoolean("on"))}},enabled=!busy&&available) {
                                            Text(if(last?.optBoolean("on")==true) "Turn outlet off" else "Turn outlet on")
                                        }
                                        TextButton(onClick={advanced=!advanced}){Text(if(advanced) "Less" else "Controls & details")}
                                    }
                                    if(advanced) {
                                        MeterDetails(last)
                                        PlugAutomation(api,busy,available,::control)
                                        if (!isBluetoothPlug(saved.address)) TextButton(onClick={ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("http://${saved.address}/")))}){Text("Open Shelly settings")}
                                        TextButton(onClick={setup=true},enabled=!busy){Text(if(isBluetoothPlug(saved.address)) "Reconnect plug" else "Connect over Bluetooth")}
                                        TextButton(onClick={
                                            meter.disconnect(); link=null; advanced=false
                                            androidx.work.WorkManager.getInstance(ctx).cancelUniqueWork("plug.${store.namespace}")
                                        },enabled=!busy){Text("Stop monitoring")}
                                    }
                                } else if(!collector) MeterDetails(book.optJSONObject("last"))
                            }
                            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if(message.isNotBlank()) Text(message,color=DashboardTokens.Amber)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun PlugSetup(busy:Boolean,discover:(android.content.Context)->Flow<Pair<String,String>>,back:()->Unit,connect:(String,String)->Unit) {
    val ctx=LocalContext.current
    val found=remember { mutableStateMapOf<String,String>() }
    var address by remember { mutableStateOf("") }
    var allowed by remember { mutableStateOf(SensorBluetooth.allowed(ctx)) }
    var password by remember { mutableStateOf("") }
    var passwordOpen by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scan by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = SensorBluetooth.allowed(ctx)
    }
    LaunchedEffect(allowed, scan) {
        if (!allowed) return@LaunchedEffect
        found.clear()
        address = ""
        searching = true
        scanError = null
        try {
            withTimeoutOrNull(15_000) { discover(ctx).collect { (name, mac) -> found[mac] = name } }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { scanError = error.localizedMessage ?: "Bluetooth scan failed." }
        finally { searching = false }
    }
    Text(
        if (SecureSettingsStore(ctx).cloudEnrollment()?.role == studio.junecity.greenhouse.cloud.CloudDeviceRole.GreenhouseServer)
            "Keep this server phone within Bluetooth range to share readings with your client phone."
        else "Keep this phone within Bluetooth range to monitor the plug.",
        color = DashboardTokens.Muted
    )
    if (!allowed) {
        Button(onClick = { permission.launch(SensorBluetooth.permissions) }, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)) { Text("Allow Bluetooth access") }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nearby plugs", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else TextButton(onClick = { scan++ }, enabled = !busy) { Text("Search again") }
        }
        if (found.isEmpty()) Text(scanError ?: if (searching) "Looking for nearby plugs…"
            else "No plugs found. Check the plug has power and Bluetooth is on.", color = DashboardTokens.Muted)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            found.toSortedMap().forEach { (mac, name) ->
                val selected = mac == address
                val label = if (name.startsWith("ShellyPlugUSG4", ignoreCase = true)) "Shelly Plug US Gen4" else name
                Surface(color = DashboardTokens.PanelRaised, shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (selected) DashboardTokens.Amber else DashboardTokens.PanelEdge)) {
                    Row(Modifier.fillMaxWidth().selectable(selected, enabled = !busy, role = Role.RadioButton,
                        onClick = { address = mac }).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DashboardIconView(DashboardIcon.Bluetooth, DashboardTokens.Amber, Modifier.size(22.dp), contentDescription = null)
                        Column(Modifier.weight(1f)) {
                            Text(label, color = DashboardTokens.White, fontWeight = FontWeight.SemiBold)
                            Text(mac, color = DashboardTokens.Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        RadioButton(selected = selected, onClick = null)
                    }
                }
            }
        }
        TextButton(onClick = { passwordOpen = !passwordOpen }) {
            Text(if (passwordOpen) "Hide device password" else "Device password (optional)")
        }
        if (passwordOpen) OutlinedTextField(password, { password = it }, label = { Text("Plug password") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    }
    if (allowed) Button(onClick = { connect(address, password) }, enabled = isBluetoothPlug(address) && !busy,
        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(disabledContainerColor = DashboardTokens.PanelRaised,
            disabledContentColor = DashboardTokens.Muted)) { Text("Monitor power", fontWeight = FontWeight.Bold) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = back, enabled = !busy) { Text("Back") }
    }
}

private fun num(v:Double)=String.format(Locale.US,"%.2f",v)
@Composable private fun PowerSummary(book:JSONObject,zone:ZoneId,price:FuelPrice?,active:Boolean) {
    val last=book.getJSONObject("last")
    val time=Instant.ofEpochMilli(last.getLong("time")).atZone(zone)
    val now=Instant.now().atZone(zone)
    val fresh=active&&!book.optBoolean("failed") && now.toInstant().toEpochMilli()-last.optLong("time") in 0..1_200_000
    val watts=last.optDouble("watts")
    Text(if(fresh && watts.isFinite()) "${num(watts).removeSuffix(".00")} W" else if(!active) "Monitoring stopped" else if(book.optBoolean("failed")) "Plug offline" else if(!fresh) "Reading delayed" else "Watts unavailable",fontSize=32.sp,fontWeight=FontWeight.Bold,color=DashboardTokens.Amber)
    Text("${if(fresh) "Outlet" else "Last outlet state"} ${if(last.optBoolean("on")) "on" else "off"} · ${time.format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))}",color=DashboardTokens.Muted)
    val day=now.toLocalDate()
    val days=book.optJSONObject("days") ?: JSONObject()
    val entries=days.keys().asSequence().map { java.time.LocalDate.parse(it) to days.getJSONObject(it) }.toList()
    val ranges=listOf("Today" to day,"Last 7 days" to day.minusDays(6),"This month" to day.withDayOfMonth(1))
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
      for((label,from) in ranges) {
        val rows=entries.filter { it.first in from..day }
        val kwh=rows.sumOf { it.second.optDouble("wh",0.0) }/1000.0
        Surface(color=DashboardTokens.PanelRaised,shape=androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(label,Modifier.weight(1f),color=DashboardTokens.White,fontWeight=FontWeight.SemiBold)
                if(rows.isEmpty()) Text("Awaiting readings",color=DashboardTokens.Muted)
                else {
                    Text("${num(kwh)} kWh",color=DashboardTokens.White)
                    price?.let {Text("${money(it.dollars*kwh)} est.",color=DashboardTokens.Amber)}
                }
            }
        }
      }
    }
    val complete=entries.filter { (d,row)->d<day && d>=day.minusDays(14) &&
        row.optLong("ms")>=.95*(d.plusDays(1).atStartOfDay(zone).toEpochSecond()-d.atStartOfDay(zone).toEpochSecond())*1000 }
    if(complete.size>=3) {
        val forecast=complete.map {it.second.getDouble("wh")}.average()*day.lengthOfMonth()/1000
        Text("Projected full month · ${num(forecast)} kWh · ${money(price?.dollars?.times(forecast))} est.",color=DashboardTokens.Amber)
    } else Text("Monthly projection starts after three recorded days with at least 95% coverage.",color=DashboardTokens.Muted)
    price?.let {Text("Estimated at ${money(it.dollars)}/kWh · ${it.area} average",color=DashboardTokens.Muted)}
    if(book.optDouble("unallocatedWh",0.0)>0) Text("${num(book.getDouble("unallocatedWh")/1000)} kWh recorded across gaps spanning multiple dates, excluded from daily totals.")
}
@Composable private fun MeterDetails(last:JSONObject?) {
    if(last==null) return
    val values=listOf("volts" to "V","amps" to "A","internalF" to "°F inside plug").mapNotNull { (key,unit)->
        last.optDouble(key).takeIf(Double::isFinite)?.let { "${num(it)} $unit" }
    }+listOfNotNull(last.optString("light").takeIf {it.isNotBlank()}?.let {"Light · $it"})
    if(last.optLong("timerEnds")>System.currentTimeMillis()) {
        Text("Timer ends at "+Instant.ofEpochMilli(last.getLong("timerEnds")).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a")))
    }
    Text(values.joinToString("   ·   "),color=DashboardTokens.Muted)
    last.optJSONArray("faults")?.takeIf {it.length()>0}?.let {Text("Plug reported · "+(0 until it.length()).joinToString {i->it.optString(i)},color=DashboardTokens.Amber)}
}
