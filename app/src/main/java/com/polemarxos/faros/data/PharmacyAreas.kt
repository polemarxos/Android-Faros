package com.polemarxos.faros.data

import android.content.Context
import org.json.JSONArray

/**
 * Every vrisko.gr pharmacy area with a map point (data/pharmacy_areas.json, made by tools/pharmacy_areas.py;
 * the point is where the area's own pharmacies are). A copy is bundled in assets for the first start.
 * Used to add the nearest areas to the user's own until enough pharmacies are open.
 */
object PharmacyAreas {
    data class Point(val area: Area, val lat: Double, val lon: Double)

    /** Stop adding areas once this many pharmacies are open now… */
    const val WANT_OPEN = 5
    /** …or this many areas were read, or the next area is farther than this. */
    const val MAX_AREAS = 10
    const val MAX_KM = 60.0

    /** Rebuilt weekly by the "Pharmacy areas" workflow from the positions of each area's own pharmacies. */
    const val LIST_URL = "https://raw.githubusercontent.com/polemarxos/Android-Faros/main/data/pharmacy_areas.json"
    private const val WEEK_MS = 7 * 24 * 3600_000L

    @Volatile private var all: List<Point>? = null

    private fun file(context: Context) = java.io.File(context.filesDir, "pharmacy_areas.json")

    /** The downloaded list if there is a good one, else the one inside the app. */
    fun load(context: Context): List<Point> = all ?: run {
        val downloaded = runCatching { parse(file(context).readText()) }.getOrNull()?.takeIf { valid(it) }
        downloaded ?: runCatching { parse(context.assets.open("pharmacy_areas.json").bufferedReader().use { it.readText() }) }
            .getOrDefault(emptyList())
    }.also { all = it }

    fun valid(list: List<Point>) = list.size >= 300 && list.map { it.area.slug }.toSet().size == list.size &&
        list.all { it.lat in 34.5..42.0 && it.lon in 19.0..30.0 }

    /** Once a week: download the newest list (no new app version needed when areas change). */
    suspend fun sync(context: Context) {
        val prefs = context.getSharedPreferences("pharmacy_areas", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("lastCheck", 0) < WEEK_MS) return
        try {
            val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.polemarxos.faros.net.Http.get(LIST_URL) }
            val list = parse(json)
            prefs.edit().putLong("lastCheck", now).apply()
            if (!valid(list) || list.size < load(context).size * 9 / 10) {
                DebugLog.add("pharmacy areas: downloaded list rejected (${list.size} areas)")
                return
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { file(context).writeText(json) }
            all = list
            DebugLog.add("pharmacy areas: ${list.size} areas downloaded")
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.add("pharmacy areas check failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun parse(json: String): List<Point> {
        val a = JSONArray(json)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Point(Area(o.getString("name"), o.getString("slug"), o.getString("pe")), o.getDouble("lat"), o.getDouble("lon"))
        }
    }

    /** Areas from the nearest outwards, within [MAX_KM]. */
    fun nearest(points: List<Point>, loc: LatLon): List<Point> =
        points.map { it to Geo.km(loc, it.lat, it.lon) }.filter { it.second <= MAX_KM }.sortedBy { it.second }.map { it.first }
}
