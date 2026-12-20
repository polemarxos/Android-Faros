package com.polemarxos.faros.net

import com.polemarxos.faros.data.DebugLog
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** What kind of land is at a fire spot (from OpenStreetMap). */
enum class Land { FOREST, SCRUB, GRASS, FARMLAND, OLIVES, VINEYARD, ORCHARD, HOMES, INDUSTRY, LANDFILL, WETLAND, BEACH }

object FireInfo {

    // ---------- What is burning: OpenStreetMap land use at and around the spot ----------

    /**
     * Areas that contain the spot (is_in) tell what kind of land it is; buildings within 250 m
     * tell whether homes are close. Satellite spots are ~375 m wide, so this is "what is there", not certainty.
     */
    fun landQuery(lat: Double, lon: Double): String {
        val p = "%.5f,%.5f".format(java.util.Locale.US, lat, lon)
        return "[out:json][timeout:12];is_in($p)->.a;(area.a[landuse];area.a[natural];area.a[leisure=nature_reserve];)->.l;.l out tags;" +
            "(way(around:250,$p)[landuse];way(around:250,$p)[natural];)->.n;.n out tags 40;" +
            "way(around:250,$p)[building];out count;"
    }

    /** The kinds of land found, most important first (homes first, then what covers most). */
    fun parseLand(json: String): List<Land> {
        val o = JSONObject(json)
        val els = o.optJSONArray("elements") ?: return emptyList()
        val score = LinkedHashMap<Land, Int>()
        var buildings = 0
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val tags = e.optJSONObject("tags") ?: continue
            if (e.optString("type") == "count") { buildings = tags.optString("ways").toIntOrNull() ?: tags.optString("total").toIntOrNull() ?: 0; continue }
            // Areas the spot is inside count more than areas nearby.
            val w = if (e.optString("type") == "area") 3 else 1
            landOf(tags)?.let { score[it] = (score[it] ?: 0) + w }
        }
        if (buildings >= 15) score[Land.HOMES] = (score[Land.HOMES] ?: 0) + 10
        else if (buildings >= 3) score[Land.HOMES] = (score[Land.HOMES] ?: 0) + 2
        return score.entries.sortedByDescending { it.value }.map { it.key }.take(3)
    }

    private fun landOf(t: JSONObject): Land? {
        val landuse = t.optString("landuse"); val natural = t.optString("natural")
        val trees = t.optString("trees") + " " + t.optString("crop") + " " + t.optString("produce")
        return when {
            landuse == "forest" || natural == "wood" || t.optString("leisure") == "nature_reserve" -> Land.FOREST
            natural == "scrub" || natural == "heath" || landuse == "maquis" -> Land.SCRUB
            natural == "grassland" || landuse == "meadow" || landuse == "grass" -> Land.GRASS
            landuse == "orchard" && "olive" in trees -> Land.OLIVES
            landuse == "orchard" -> Land.ORCHARD
            landuse == "vineyard" -> Land.VINEYARD
            landuse == "farmland" || landuse == "farmyard" || landuse == "greenhouse_horticulture" -> Land.FARMLAND
            landuse == "residential" || landuse == "retail" || landuse == "commercial" -> Land.HOMES
            landuse == "industrial" || landuse == "quarry" || landuse == "port" -> Land.INDUSTRY
            landuse == "landfill" -> Land.LANDFILL
            natural == "wetland" -> Land.WETLAND
            natural == "beach" -> Land.BEACH
            else -> null
        }
    }

    private val landCache = ConcurrentHashMap<String, List<Land>>()
    // OpenStreetMap's Overpass servers allow only a couple of requests at a time.
    private val gate = java.util.concurrent.Semaphore(2)

    private fun key(lat: Double, lon: Double) = "%.3f,%.3f".format(java.util.Locale.US, lat, lon)
    fun cachedLand(lat: Double, lon: Double): List<Land>? = landCache[key(lat, lon)]

    /** Blocking network call (call off the main thread). Null if OpenStreetMap could not be asked. */
    fun land(lat: Double, lon: Double, timeout: Int = 15_000): List<Land>? {
        val key = key(lat, lon)
        landCache[key]?.let { return it }
        val q = URLEncoder.encode(landQuery(lat, lon), "UTF-8")
        gate.acquire()
        try {
            landCache[key]?.let { return it }
            for (server in listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")) {
                val r = runCatching { parseLand(Http.get("$server?data=$q", timeout = timeout)) }
                r.getOrNull()?.let { landCache[key] = it; DebugLog.add("fire land $key: ${it.joinToString().ifEmpty { "nothing mapped" }}"); return it }
            }
            return null
        } finally { gate.release() }
    }
}
