package studio.junecity.greenhouse.power

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONObject
import studio.junecity.greenhouse.cloud.CloudDeviceRole
import studio.junecity.greenhouse.data.HeatingStore
import studio.junecity.greenhouse.settings.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class PlugLink(val address:String,val id:String,val generation:String)
internal fun powerScope(context:Context, owner:CloudEnrollment?, house:String) = HeatingStore(context,owner,house).namespace
internal fun CloudEnrollment?.canCollectPower() = this != null && (role==CloudDeviceRole.GreenhouseServer || isStandaloneClient())

/** Counter differences survive collector downtime. Never invent a daily split across a long outage. */
internal fun recordEnergy(book: JSONObject, sample: JSONObject, zone: ZoneId) {
    val old=book.optJSONObject("last")
    val end=sample.getLong("time")
    if(old!=null && old.getLong("time")>=end) return
    val days=book.optJSONObject("days") ?: JSONObject().also { book.put("days",it) }
    if(old!=null) {
        val start=old.getLong("time")
        val delta=sample.getDouble("wh")-old.getDouble("wh")
        val date=Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        val next=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        fun add(day:LocalDate,wh:Double,millis:Long) {
            val row=days.optJSONObject(day.toString()) ?: JSONObject()
            row.put("wh",row.optDouble("wh",0.0)+wh)
            row.put("ms",row.optLong("ms")+millis)
            days.put(day.toString(),row)
        }
        if(delta >= 0) {
            if(end<=next) add(date,delta,end-start)
            else if(end-start<=3600000L) {
                val first=delta*(next-start)/(end-start)
                add(date,first,next-start)
                add(date.plusDays(1),delta-first,end-next)
            } else {
                val gaps = book.optJSONObject("usageGaps") ?: JSONObject().also {
                    book.put("legacyGapWh", book.optDouble("unallocatedWh", 0.0))
                    book.put("usageGaps", it)
                }
                val endDate = Instant.ofEpochMilli(end).atZone(zone).toLocalDate()
                gaps.put(endDate.toString(), JSONObject().put("from", date.toString()).put("wh", delta))
                book.put("unallocatedWh", book.optDouble("unallocatedWh", 0.0) + delta)
            }
        }
    }
    book.put("last",sample)
    val oldest=Instant.ofEpochMilli(end).atZone(zone).toLocalDate().minusDays(400).toString()
    book.optJSONObject("usageGaps")?.let { gaps ->
        gaps.keys().asSequence().filter { it < oldest }.toList().forEach(gaps::remove)
    }
    days.keys().asSequence().filter { it<oldest }.toList().forEach(days::remove)
}

internal class PlugMeter(private val ctx:Context,val scope:String) {
    private val prefs=ctx.getSharedPreferences("shelly_plug_meter",Context.MODE_PRIVATE)
    private val secure=SecureSettingsStore(ctx)
    fun link():PlugLink? = prefs.getString("$scope.link",null)?.let {
        val j=JSONObject(it); PlugLink(j.getString("address"),j.getString("id"),j.getString("generation"))
    }
    fun api(address: String, id: String = "", key: String? = null) =
        ShellyPlug(address, id, key, bluetooth = if (isBluetoothPlug(address)) PlugBluetooth(ctx, address) else null)
    fun api(link:PlugLink) = api(link.address,link.id,secure.plugCredential("$scope.${link.generation}"))
    fun book():JSONObject=JSONObject(prefs.getString("$scope.data","{}") ?: "{}")
    fun connect(address:String,id:String,credential:String?,sample:JSONObject,zone:ZoneId) = synchronized(lock) {
        val link=PlugLink(address,id,UUID.randomUUID().toString())
        val old=link()
        secure.savePlugCredential("$scope.${link.generation}",credential)
        val previous = book()
        val previousId = previous.optString("id")
        if (previousId.isNotEmpty() && previousId != id) {
            check(prefs.edit().putString("$scope.archive.$previousId", previous.toString()).commit())
        }
        val book = if (previousId == id) previous else JSONObject(prefs.getString("$scope.archive.$id", "{}") ?: "{}")
        if(old?.id!=id) book.remove("last")
        book.put("id",id)
        recordEnergy(book,sample,zone)
        book.remove("failed")
        val config=JSONObject().put("id",id).put("address",address).put("generation",link.generation)
        check(prefs.edit().putString("$scope.link",config.toString()).putString("$scope.data",book.toString()).commit())
        old?.let { secure.savePlugCredential("$scope.${it.generation}",null) }
    }
    fun disconnect()=synchronized(lock) {
        val old=link()
        prefs.edit().remove("$scope.link").commit()
        old?.let { secure.savePlugCredential("$scope.${it.generation}",null) }
    }
    fun poll(link:PlugLink,zone:ZoneId) {
        try {
            val sample=api(link).status()
            synchronized(lock) {
                if(link()!=link) return
                val book=book()
                recordEnergy(book,sample,zone)
                book.remove("failed")
                check(prefs.edit().putString("$scope.data",book.toString()).commit())
            }
        } catch(e:Exception) {
            synchronized(lock) {
                if(link()==link) prefs.edit().putString("$scope.data",book().put("failed",true).toString()).apply()
            }
            throw e
        }
    }
    suspend fun refreshAddress(link: PlugLink): PlugLink? {
        if (isBluetoothPlug(link.address)) return null
        val match = withTimeoutOrNull(8_000) {
            nearbyPlugs(ctx).firstOrNull { (name, address) ->
                name.startsWith(link.id, true) && address != link.address && runCatching {
                    ShellyPlug(address).identity() == link.id
                }.getOrDefault(false)
            }
        } ?: return null
        return synchronized(lock) {
            if (link() != link) return@synchronized null
            val updated = link.copy(address = match.second)
            val config = JSONObject().put("id",updated.id).put("address",updated.address).put("generation",updated.generation)
            check(prefs.edit().putString("$scope.link",config.toString()).commit())
            updated
        }
    }
    fun remote():JSONObject = JSONObject(prefs.getString("$scope.remote","{}") ?: "{}")
    fun historyBooks(remote: Boolean) = kotlinx.coroutines.flow.callbackFlow {
        val key = if (remote) "$scope.remote" else "$scope.data"
        fun emitBook() { trySend(prefs.getString(key, null)) }
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed == key) emitBook()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        emitBook()
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun importRemote(value:JSONObject?) {
        val validated = value?.takeIf { payload ->
            val last = payload.optJSONObject("last") ?: return@takeIf false
            val days = payload.optJSONObject("days") ?: return@takeIf false
            payload.optString("id").matches(Regex("(?i)shellyplugusg4-[0-9a-f]{12}")) &&
                last.optLong("time") > 0 && last.optDouble("wh").isFinite() &&
                days.length() <= 402 && days.keys().asSequence().all { date ->
                    runCatching { LocalDate.parse(date) }.isSuccess &&
                        days.optJSONObject(date)?.optDouble("wh")?.isFinite() == true
                }
        }
        prefs.edit().putString("$scope.remote",validated?.toString()).apply()
    }
    companion object {private val lock=Any()}
}

class PlugMeterWorker(context:Context, params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result = withContext(Dispatchers.IO) {
        val ctx=applicationContext
        val owner=SecureSettingsStore(ctx).cloudEnrollment()
        val h=inputData.getString("house") ?: return@withContext Result.success()
        val scope=powerScope(ctx,owner,h)
        if(!owner.canCollectPower() || scope!=inputData.getString("scope")) return@withContext Result.success()
        val house=AppPreferencesStore(ctx,if(owner.isStandaloneClient()) "_standalone" else "").loadForMonitoring(owner).greenhouses.find { it.id==h }
        if(house?.isMonitoring()!=true) return@withContext Result.success()
        val meter=PlugMeter(ctx,scope)
        val link=meter.link() ?: return@withContext Result.success()
        try {
            meter.poll(link,ZoneId.of(inputData.getString("zone")))
            Result.success()
        } catch(e:kotlinx.coroutines.CancellationException) {throw e}
          catch(_:PlugLoginRequired) {Result.success()}
          catch(_:Exception) {
              val moved = meter.refreshAddress(link) ?: return@withContext Result.retry()
              try { meter.poll(moved, ZoneId.of(inputData.getString("zone"))); Result.success() }
              catch(_:Exception) { Result.retry() }
          }
    }
    companion object {
        fun schedule(ctx:Context,scope:String,house:String,zone:ZoneId) {
            val work=PeriodicWorkRequestBuilder<PlugMeterWorker>(15,TimeUnit.MINUTES)
                .setInputData(workDataOf("scope" to scope,"house" to house,"zone" to zone.id))
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("plug.$scope",ExistingPeriodicWorkPolicy.UPDATE,work)
        }
    }
}
