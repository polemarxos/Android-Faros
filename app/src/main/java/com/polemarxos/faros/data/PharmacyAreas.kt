package com.polemarxos.faros.data

import android.content.Context
import org.json.JSONArray

/**
 * Every vrisko.gr pharmacy area with a map point (assets/pharmacy_areas.json, made by tools/pharmacy_areas.py).
 * Used to add the nearest areas to the user's own until enough pharmacies are open.
 */
object PharmacyAreas {
    data class Point(val area: Area, val lat: Double, val lon: Double)

    /** Stop adding areas once this many pharmacies are open now… */
    const val WANT_OPEN = 5
    /** …or this many areas were read, or the next area is farther than this. */
    const val MAX_AREAS = 10
    const val MAX_KM = 60.0

    @Volatile private var all: List<Point>? = null

    fun load(context: Context): List<Point> = all ?: runCatching {
        parse(context.assets.open("pharmacy_areas.json").bufferedReader().use { it.readText() })
    }.getOrDefault(emptyList()).also { all = it }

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
