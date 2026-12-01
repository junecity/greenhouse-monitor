package studio.junecity.greenhouse.model

import java.time.Instant
import java.time.ZoneId
import org.json.JSONObject

enum class Crop(val label: String, val examples: String, val ranges: List<Int>) {
    Greens("Cool-season greens", "Lettuce, spinach, kale", listOf(60,70,50,60,50,70)),
    Warm("Warm-season vegetables", "Tomatoes, peppers", listOf(72,82,60,68,60,75)),
    Tropical("Tropical foliage", "Pothos, philodendrons", listOf(70,75,60,70,40,60)),
    Custom("Custom", "Choose your own growing ranges", listOf(65,75,55,65,45,60))
}

data class PlantTarget(val crop: Crop, val values: List<Int> = crop.ranges) {
    fun valid() = values.size == 6 && values.take(4).all { it in -100..200 } &&
        values.drop(4).all { it in 0..100 } && values.chunked(2).all { it[0] < it[1] }
    fun isDay(at: Long, clock: ZoneId) = Instant.ofEpochMilli(at).atZone(clock).hour in 7..18
    fun band(at: Long, clock: ZoneId, humidity: Boolean): IntRange {
        val i = if (humidity) 4 else if (isDay(at, clock)) 0 else 2
        return values[i]..values[i+1]
    }
}

data class PlantProfiles(val targets: Map<String, PlantTarget> = emptyMap(), val clock: String = ZoneId.systemDefault().id) {
    fun forZone(zone: String) = targets[zone] ?: targets[""]
    fun updated(scope: String, target: PlantTarget?) = copy(targets =
        if (target == null) targets - scope else targets + (scope to target))
    internal fun json() = JSONObject().put("clock", clock).put("targets", JSONObject().apply {
        targets.forEach { (key,t) -> put(key, JSONObject().put("crop", t.crop.name).put("values", org.json.JSONArray(t.values))) }
    })
    companion object {
        internal fun decode(json: JSONObject?): PlantProfiles {
            val rows = json?.optJSONObject("targets") ?: return PlantProfiles()
            val clock = runCatching { ZoneId.of(json.optString("clock")).id }.getOrDefault(ZoneId.systemDefault().id)
            return PlantProfiles(buildMap {
                for (key in rows.keys()) {
                    val row = rows.optJSONObject(key) ?: continue
                    val crop = Crop.entries.find { it.name == row.optString("crop") } ?: continue
                    val values = row.optJSONArray("values") ?: continue
                    if (values.length() != 6) continue
                    val target = PlantTarget(crop, List(6) { values.optInt(it, Int.MIN_VALUE) })
                    if (target.valid()) put(key, target)
                }
            }, clock)
        }
    }
}

/** A duplicate observation cannot advance an episode. Gaps, direction and target changes restart the clock. */
internal data class PlantEpisode(val signature: String, val start: Long, val last: Long) {
    val qualifies get() = last - start >= 20 * 60_000L
}
internal fun nextPlantEpisode(previous: PlantEpisode?, signature: String, at: Long): PlantEpisode =
    if (previous != null && previous.signature == signature && at in previous.last..(previous.last + CURRENT_READING_MAX_AGE_MS))
        previous.copy(last = at)
    else PlantEpisode(signature, at, at)
