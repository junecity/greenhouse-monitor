package studio.junecity.greenhouse.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import studio.junecity.greenhouse.power.ShellyPlug
import java.util.Locale

internal fun scheduleLabel(spec:String):String {
    val fields=spec.split(' ')
    val period=when(fields.last()) {"1-5","MON-FRI"->"Weekdays";"0,6","SAT,SUN"->"Weekends";"*"->"Daily";else->return spec}
    if(fields.first() in listOf("@sunrise","@sunset")) return "${fields.first().drop(1).replaceFirstChar(Char::uppercase)} · $period"
    if(fields.size==6 && fields[0]=="0" && fields[3]=="*" && fields[4]=="*") {
        val h=fields[2].toIntOrNull() ?: return spec
        val m=fields[1].toIntOrNull() ?: return spec
        return "%02d:%02d · %s".format(Locale.US,h,m,period)
    }
    return spec
}

@Composable internal fun PlugAutomation(api:ShellyPlug,busy:Boolean,online:Boolean,control:(()->Unit)->Unit) {
    val ctx=LocalContext.current
    var timer by remember { mutableStateOf(false) }
    var schedules by remember { mutableStateOf(false) }
    var minutes by remember { mutableStateOf("30") }
    var time by remember { mutableStateOf("18:00") }
    var day by remember { mutableStateOf("*") }
    var whenTo by remember { mutableStateOf("Time") }
    var on by remember { mutableStateOf(false) }
    var jobs by remember { mutableStateOf(JSONArray()) }
    var scheduleError by remember { mutableStateOf(false) }
    LaunchedEffect(schedules,busy) {
        if(schedules && !busy) withContext(Dispatchers.IO) {runCatching {api.schedules()}}.fold(
            {jobs=it;scheduleError=false},{scheduleError=true})
    }
    Row {
        TextButton(onClick={timer=!timer;schedules=false}){Text("Off timer")}
        TextButton(onClick={schedules=!schedules;timer=false}){Text("Schedules")}
    }
    if(timer) {
        Text("Turn the outlet on now and off when the timer ends.")
        OutlinedTextField(minutes,{minutes=it},label={Text("Minutes")},singleLine=true)
        val duration=minutes.toIntOrNull()?.takeIf {it in 1..1440}
        Button(onClick={control {api.switch(true,requireNotNull(duration)*60)}},enabled=online&&!busy&&duration!=null){Text("Start timed run")}
    }
    if(schedules) {
        Text("Schedules run on the plug using its local time.")
        if(scheduleError) Text("Couldn’t read schedules.",color=DashboardTokens.Amber)
        else for(i in 0 until jobs.length()) {
            val job=jobs.getJSONObject(i)
            val calls=job.optJSONArray("calls")
            val action=calls?.optJSONObject(0)
            val params=action?.optJSONObject("params")
            val simple=calls?.length()==1 && action?.optString("method")=="Switch.Set" && params?.optInt("id",-1)==0 && params.has("on")
            Row {
                val status=if(!job.optBoolean("enable")) "Paused · " else ""
                val effect=if(simple && params.getBoolean("on")) "On" else if(simple) "Off" else "Custom action"
                Text("$status$effect · ${scheduleLabel(job.getString("timespec"))}",Modifier.weight(1f))
                if(simple) TextButton(onClick={control {api.enableSchedule(job.getInt("id"),!job.optBoolean("enable"))}},enabled=online&&!busy){Text(if(job.optBoolean("enable")) "Pause" else "Resume")}
                if(simple) TextButton(onClick={control {api.removeSchedule(job.getInt("id"))}},enabled=online&&!busy){Text("Remove")}
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            listOf("Time","Sunrise","Sunset").forEach {v-> FilterChip(selected=whenTo==v,onClick={whenTo=v},label={Text(v)}) }
        }
        if(whenTo=="Time") TextButton(onClick={
            val pieces=time.split(':')
            TimePickerDialog(ctx,{_,h,m->time="%02d:%02d".format(Locale.US,h,m)},pieces[0].toInt(),pieces[1].toInt(),false).show()
        }){Text("At $time")}
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            for((key,label) in listOf("*" to "Daily","1-5" to "Weekdays","0,6" to "Weekends"))
                FilterChip(selected=day==key,onClick={day=key},label={Text(label)})
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            FilterChip(selected=on,onClick={on=true},label={Text("On")})
            FilterChip(selected=!on,onClick={on=false},label={Text("Off")})
            Button(enabled=online&&!busy&&!scheduleError,onClick={
                val (h,m)=time.split(':')
                val spec=if(whenTo=="Time") "0 ${m.toInt()} ${h.toInt()} * * $day" else "@${whenTo.lowercase()} * * $day"
                control {api.schedule(spec,on)}
            }) {Text("Add schedule")}
        }
    }
}
