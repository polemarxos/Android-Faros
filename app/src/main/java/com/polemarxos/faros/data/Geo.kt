package com.polemarxos.faros.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

data class Town(val name: String, val lat: Double, val lon: Double, val city: Boolean)

/** Distances, directions and the Greece-only checks. */
object Geo {
    /** Kilometres between two points (haversine). */
    fun km(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun km(a: LatLon, lat: Double, lon: Double) = km(a.lat, a.lon, lat, lon)

    /** Compass bearing in degrees from point 1 to point 2. */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** 0 = N, 1 = NE, … 7 = NW */
    fun octant(deg: Double) = ((deg / 45.0).roundToInt()) % 8

    fun formatKm(km: Double): String = when {
        km < 1 -> "${(km * 1000).roundToInt() / 10 * 10} m"
        km < 10 -> "%.1f km".format(java.util.Locale.US, km)
        else -> "${km.roundToInt()} km"
    }

    // ---- Greece polygons (assets/greece.json) ----

    private var land: List<DoubleArray> = emptyList()
    private var zone: List<DoubleArray> = emptyList()
    private var towns: List<Town> = emptyList()

    @Synchronized
    fun init(context: Context) {
        if (land.isNotEmpty()) return
        val g = JSONObject(context.assets.open("greece.json").bufferedReader().use { it.readText() })
        land = rings(g.getJSONArray("land"))
        zone = rings(g.getJSONArray("zone"))
        val t = JSONArray(context.assets.open("towns.json").bufferedReader().use { it.readText() })
        towns = (0 until t.length()).map {
            val o = t.getJSONObject(it)
            Town(o.getString("n"), o.getDouble("a"), o.getDouble("o"), o.optBoolean("c"))
        }
    }

    fun loaded() = land.isNotEmpty()

    /** Flat [lon0, lat0, lon1, lat1, …] arrays. */
    private fun rings(a: JSONArray): List<DoubleArray> = (0 until a.length()).map { i ->
        val ring = a.getJSONArray(i)
        DoubleArray(ring.length() * 2).also { out ->
            for (j in 0 until ring.length()) {
                val p = ring.getJSONArray(j)
                out[j * 2] = p.getDouble(0)
                out[j * 2 + 1] = p.getDouble(1)
            }
        }
    }

    private fun inside(ring: DoubleArray, lat: Double, lon: Double): Boolean {
        var c = false
        val n = ring.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = ring[i * 2]; val yi = ring[i * 2 + 1]
            val xj = ring[j * 2]; val yj = ring[j * 2 + 1]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) c = !c
            j = i
        }
        return c
    }

    /** Rough box around Greece and its seas. */
    fun inBox(lat: Double, lon: Double) = lat in 34.0..42.0 && lon in 19.0..30.0

    /** On Greek land (a fire there is a Greek fire). Without the polygons: the box. */
    fun onLand(lat: Double, lon: Double): Boolean =
        if (land.isEmpty()) inBox(lat, lon) else inBox(lat, lon) && land.any { inside(it, lat, lon) }

    /** Greek land and the sea around it (≈ 25 km), for earthquakes. */
    fun inZone(lat: Double, lon: Double): Boolean =
        if (zone.isEmpty()) inBox(lat, lon) else inBox(lat, lon) && (zone.any { inside(it, lat, lon) } || onLand(lat, lon))

    /** The nearest of the well-known cities only (used for earthquakes: "87 km ΝΔ από Κω"). */
    fun nearestCity(lat: Double, lon: Double): Pair<Town, Double>? =
        towns.filter { it.city }.map { it to km(lat, lon, it.lat, it.lon) }.minByOrNull { it.second }

    fun nearestTown(lat: Double, lon: Double, citiesFirstKm: Double = 25.0): Pair<Town, Double>? {
        if (towns.isEmpty()) return null
        val all = towns.map { it to km(lat, lon, it.lat, it.lon) }
        val best = all.minBy { it.second }
        // Prefer a well-known city when one is nearly as close.
        val city = all.filter { it.first.city }.minByOrNull { it.second }
        return if (city != null && city.second <= best.second + citiesFirstKm) city else best
    }

    fun setTownsForTest(list: List<Town>) { towns = list }
}

/** The 16 weather-warning areas of the Hellenic National Meteorological Service (EMY), as MeteoAlarm names them. */
enum class EmyRegion(val el: String, val en: String, val lat: Double, val lon: Double, val keys: List<String>, val anchors: List<Pair<Double, Double>>) {
    THRAKI("Θράκη", "Thraki", 41.10, 25.60, listOf("thrak", "thrac"),
        listOf(41.14 to 24.89, 41.12 to 25.40, 40.85 to 25.87, 41.50 to 26.53)),
    EAST_MAKEDONIA("Ανατολική Μακεδονία", "East Makedonia", 41.05, 24.25, listOf("east maked", "east maced"),
        listOf(40.94 to 24.41, 41.15 to 24.15, 40.78 to 24.71)),
    CENTRAL_MAKEDONIA("Κεντρική Μακεδονία", "Central Makedonia", 40.70, 22.90, listOf("central maked", "central maced"),
        listOf(40.64 to 22.94, 41.09 to 23.55, 40.99 to 22.88, 40.80 to 22.05, 40.52 to 22.20, 40.27 to 22.50, 40.37 to 23.44, 40.80 to 22.40)),
    WEST_MAKEDONIA("Δυτική Μακεδονία", "West Makedonia", 40.40, 21.55, listOf("west maked", "west maced"),
        listOf(40.30 to 21.79, 40.78 to 21.41, 40.52 to 21.27, 40.08 to 21.43)),
    EPIRUS("Ήπειρος", "Epirus", 39.60, 20.75, listOf("epir", "ipir"),
        listOf(39.66 to 20.85, 39.16 to 20.99, 38.96 to 20.75, 39.50 to 20.27, 39.82 to 21.18)),
    THESSALIA("Θεσσαλία", "Thessalia", 39.45, 22.30, listOf("thessal"),
        listOf(39.64 to 22.42, 39.36 to 22.94, 39.36 to 21.92, 39.55 to 21.77, 39.16 to 23.49, 39.90 to 22.60)),
    IONIAN("Νησιά Ιονίου", "Ionion Islands", 38.90, 20.40, listOf("ionio", "ionia"),
        listOf(39.62 to 19.92, 38.83 to 20.71, 38.18 to 20.49, 37.79 to 20.90, 38.30 to 20.75)),
    WEST_STEREA("Δυτική Στερεά", "West Sterea", 38.65, 21.40, listOf("west ster", "western ster"),
        listOf(38.37 to 21.43, 38.62 to 21.41, 38.39 to 21.83, 38.92 to 21.79, 38.80 to 21.00)),
    EAST_STEREA("Ανατολική Στερεά & Εύβοια", "East Sterea & Evvoia", 38.60, 23.00, listOf("east ster", "evvoia", "evia"),
        listOf(38.90 to 22.43, 38.53 to 22.38, 38.44 to 22.87, 38.32 to 23.32, 38.46 to 23.60, 38.01 to 24.42, 38.94 to 23.10, 38.75 to 23.00)),
    ATTIKI("Αττική", "Attiki", 38.00, 23.75, listOf("attik", "attic"),
        listOf(37.98 to 23.73, 37.94 to 23.65, 38.04 to 23.54, 38.15 to 23.97, 37.75 to 23.43, 38.08 to 23.80, 37.71 to 24.05)),
    WEST_PELOPONNISOS("Δυτική Πελοπόννησος", "West Peloponnisos", 37.70, 21.65, listOf("west pelop", "western pelop"),
        listOf(38.25 to 21.73, 37.67 to 21.44, 37.04 to 22.11, 38.25 to 22.08, 36.81 to 21.70, 38.03 to 21.45)),
    EAST_PELOPONNISOS("Ανατολική Πελοπόννησος", "East Peloponnisos", 37.40, 22.50, listOf("east pelop", "eastern pelop"),
        listOf(37.94 to 22.93, 37.57 to 22.80, 37.51 to 22.37, 37.07 to 22.43, 36.69 to 22.84, 37.87 to 22.47)),
    KYKLADES("Κυκλάδες", "Kyklades", 37.05, 25.15, listOf("kyklad", "cyclad"),
        listOf(37.44 to 24.94, 37.10 to 25.38, 36.42 to 25.43, 37.08 to 25.15, 36.73 to 24.43, 37.45 to 25.33, 37.84 to 24.94, 37.54 to 25.16)),
    DODEKANISA("Δωδεκάνησα", "Dodekanisa Islands", 36.60, 27.40, listOf("dodek", "dodec"),
        listOf(36.43 to 28.22, 36.89 to 27.29, 36.95 to 26.98, 35.51 to 27.21, 37.15 to 26.85, 36.57 to 27.85)),
    NE_AEGEAN("Νησιά Βορειοανατολικού Αιγαίου", "North East Aegean Islands", 38.80, 26.10, listOf("north east aeg", "ne aeg", "northeast aeg", "north aeg"),
        listOf(39.11 to 26.55, 38.37 to 26.14, 37.75 to 26.97, 39.87 to 25.06, 37.62 to 26.17, 40.47 to 25.53)),
    KRITI("Κρήτη", "Kriti", 35.25, 24.85, listOf("krit", "cret"),
        listOf(35.34 to 25.13, 35.51 to 24.02, 35.37 to 24.47, 35.19 to 25.72, 35.01 to 25.74, 35.21 to 26.10));

    companion object {
        fun fromName(name: String): EmyRegion? {
            val n = name.lowercase()
            // "east"/"west" must be checked before the generic names.
            return entries.sortedByDescending { r -> r.keys.maxOf { it.length } }
                .firstOrNull { r -> r.keys.any { n.contains(it) } }
                ?: entries.firstOrNull { it.el.equals(name, ignoreCase = true) }
        }

        /** The area a point belongs to: the one with the nearest anchor town. */
        fun at(lat: Double, lon: Double): EmyRegion =
            entries.minBy { r -> r.anchors.minOf { Geo.km(lat, lon, it.first, it.second) } }
    }
}
