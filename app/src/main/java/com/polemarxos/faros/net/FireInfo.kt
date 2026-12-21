package com.polemarxos.faros.net

import com.polemarxos.faros.data.DebugLog
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** What kind of land is at a fire spot (EU CORINE Land Cover 2018). */
enum class Land { FOREST, SCRUB, GRASS, FARMLAND, OLIVES, VINEYARD, ORCHARD, HOMES, INDUSTRY, LANDFILL, WETLAND, BEACH }

object FireInfo {

    // ---------- What is burning: EU CORINE Land Cover at and around the spot ----------

    private const val CLC = "https://image.discomap.eea.europa.eu/arcgis/rest/services/Corine/CLC2018_WM/MapServer/0/query"

    /** Ask for the land-cover areas at a point, or touching a small box around it (dLat/dLon in degrees). */
    fun landUrl(lat: Double, lon: Double, box: Double = 0.0): String {
        val geom = if (box <= 0) "%.5f,%.5f".format(java.util.Locale.US, lon, lat) + "&geometryType=esriGeometryPoint"
        else "%.5f,%.5f,%.5f,%.5f".format(java.util.Locale.US, lon - box, lat - box, lon + box, lat + box) + "&geometryType=esriGeometryEnvelope"
        return "$CLC?geometry=$geom&inSR=4326&spatialRel=esriSpatialRelIntersects&outFields=Code_18&returnGeometry=false&f=json"
    }

    /** CORINE 2018 class codes → our kinds (null = water and other things that do not burn). */
    fun landOf(code: String): Land? = when {
        code == "111" || code == "112" || code == "142" -> Land.HOMES
        code == "121" || code == "123" || code == "124" || code == "131" || code == "133" -> Land.INDUSTRY
        code == "132" -> Land.LANDFILL
        code == "221" -> Land.VINEYARD
        code == "222" -> Land.ORCHARD
        code == "223" -> Land.OLIVES
        code == "231" || code == "321" || code == "141" -> Land.GRASS
        code.startsWith("21") || code.startsWith("24") -> Land.FARMLAND
        code.startsWith("31") -> Land.FOREST
        code.startsWith("32") || code == "332" || code == "333" || code == "334" -> Land.SCRUB
        code == "331" -> Land.BEACH
        code.startsWith("4") -> Land.WETLAND
        else -> null
    }

    fun parseCodes(json: String): List<String> {
        val f = JSONObject(json).optJSONArray("features") ?: return emptyList()
        return (0 until f.length()).mapNotNull { f.getJSONObject(it).optJSONObject("attributes")?.optString("Code_18")?.ifBlank { null } }
    }

    /** What is at the spot first, then anything else close by (houses and industry matter most). */
    fun landFrom(at: List<String>, near: List<String>): List<Land> {
        val out = LinkedHashSet<Land>()
        at.mapNotNull(::landOf).forEach { out += it }
        val around = near.mapNotNull(::landOf).toSet()
        if (Land.HOMES in around) out += Land.HOMES
        if (Land.INDUSTRY in around) out += Land.INDUSTRY
        around.forEach { out += it }
        return out.take(3)
    }

    private val landCache = ConcurrentHashMap<String, List<Land>>()
    // A couple of requests at a time is plenty and polite.
    private val gate = java.util.concurrent.Semaphore(2)

    private fun key(lat: Double, lon: Double) = "%.3f,%.3f".format(java.util.Locale.US, lat, lon)
    fun cachedLand(lat: Double, lon: Double): List<Land>? = landCache[key(lat, lon)]

    /** Blocking network call (call off the main thread). Null if the land-cover service could not be asked. */
    fun land(lat: Double, lon: Double, timeout: Int = 10_000): List<Land>? {
        val key = key(lat, lon)
        landCache[key]?.let { return it }
        gate.acquire()
        try {
            landCache[key]?.let { return it }
            val r = runCatching {
                val at = parseCodes(Http.get(landUrl(lat, lon), timeout = timeout))
                val near = parseCodes(Http.get(landUrl(lat, lon, 0.003), timeout = timeout))
                landFrom(at, near)
            }
            r.onFailure { DebugLog.add("fire land $key: ${it.message}") }
            return r.getOrNull()?.also { landCache[key] = it; DebugLog.add("fire land $key: ${it.joinToString().ifEmpty { "nothing" }}") }
        } finally { gate.release() }
    }
}
