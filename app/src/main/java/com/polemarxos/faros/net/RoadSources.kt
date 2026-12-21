package com.polemarxos.faros.net

import com.polemarxos.faros.data.DebugLog
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.SnowCell
import com.polemarxos.faros.data.Webcam
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Snow (Open-Meteo) and webcams (Windy). All calls block: run them on Dispatchers.IO. */
object RoadSources {

    // ---------- Raw bytes (PDF) and requests with extra headers ----------

    fun bytes(url: String, headers: Map<String, String> = emptyMap(), timeout: Int = 25_000): ByteArray {
        val t0 = System.currentTimeMillis()
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        c.setRequestProperty("User-Agent", Http.UA)
        c.setRequestProperty("Accept-Language", "el-GR,el;q=0.9,en;q=0.5")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            val code = c.responseCode
            if (code != 200) {
                DebugLog.add("✗ GET ${short(url)} → HTTP $code (${System.currentTimeMillis() - t0} ms)")
                throw IOException("HTTP $code")
            }
            val b = c.inputStream.use { it.readBytes() }
            DebugLog.add("GET ${short(url)} → 200, ${b.size / 1024} KB, ${System.currentTimeMillis() - t0} ms")
            return b
        } finally { c.disconnect() }
    }

    private fun text(url: String, headers: Map<String, String> = emptyMap()) = String(bytes(url, headers), Charsets.UTF_8)
    private fun short(u: String) = u.removePrefix("https://").removePrefix("www.").substringBefore('?').take(110)

    // ---------- Snow (Open-Meteo) ----------

    /** Grid points on Greek land, about every 0.3° (~30 km). */
    fun snowGrid(step: Double = 0.3): List<Pair<Double, Double>> {
        val pts = ArrayList<Pair<Double, Double>>()
        var lat = 34.9
        while (lat <= 41.75) {
            var lon = 19.4
            while (lon <= 28.3) {
                if (Geo.onLand(lat, lon)) pts += lat to lon
                lon += step
            }
            lat += step
        }
        return pts
    }

    fun parseSnow(json: String, pts: List<Pair<Double, Double>>): List<SnowCell> {
        val arr = if (json.trimStart().startsWith("[")) JSONArray(json) else JSONArray().put(JSONObject(json))
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val (lat, lon) = pts.getOrNull(i) ?: return@mapNotNull null
            val depth = o.optJSONObject("current")?.optDouble("snow_depth", 0.0)?.takeIf { !it.isNaN() } ?: 0.0
            val hourly = o.optJSONObject("hourly")?.optJSONArray("snowfall")
            var next = 0.0
            if (hourly != null) for (j in 0 until hourly.length()) next += hourly.optDouble(j, 0.0).takeIf { !it.isNaN() } ?: 0.0
            SnowCell(lat, lon, depth * 100.0, next)
        }
    }

    fun snow(): List<SnowCell> {
        val pts = snowGrid()
        val out = ArrayList<SnowCell>()
        for (chunk in pts.chunked(90)) {
            val lats = chunk.joinToString(",") { "%.2f".format(Locale.US, it.first) }
            val lons = chunk.joinToString(",") { "%.2f".format(Locale.US, it.second) }
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons&current=snow_depth&hourly=snowfall&forecast_hours=24&timezone=UTC"
            out += parseSnow(Http.get(url), chunk)
        }
        DebugLog.add("snow: ${pts.size} points, ${out.count { it.depthCm >= 1 }} with snow, ${out.count { it.next24Cm >= 1 }} with new snow in 24 h")
        return out
    }

    // ---------- Live streams (list refreshed hourly by GitHub Actions from snowreport.gr) ----------

    const val LIVE_LIST = "https://raw.githubusercontent.com/polemarxos/Android-Faros/main/cams/live.json"

    fun parseLiveCams(json: String): List<com.polemarxos.faros.data.LiveCam> {
        val a = JSONObject(json).optJSONArray("cams") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val url = o.optString("url").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            com.polemarxos.faros.data.LiveCam(o.optString("name"), o.optString("nameEl").ifBlank { o.optString("name") },
                o.optDouble("lat"), o.optDouble("lon"), url, o.optBoolean("live"))
        }.filter { !it.lat.isNaN() && !it.lon.isNaN() }
    }

    const val YT_LIST = "https://raw.githubusercontent.com/polemarxos/Android-Faros/main/cams/youtube.json"

    /** Greek webcams live on YouTube now (list refreshed every 2 hours by GitHub Actions; all embeddable). */
    fun parseYoutubeCams(json: String): List<com.polemarxos.faros.data.LiveCam> {
        val a = JSONObject(json).optJSONArray("cams") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val id = o.optString("id").takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) } ?: return@mapNotNull null
            val t = o.optString("title").ifBlank { o.optString("place") }
            com.polemarxos.faros.data.LiveCam(t, t, o.optDouble("lat"), o.optDouble("lon"), "https://www.youtube.com/watch?v=$id", true, id, o.optString("channel"), o.optString("place"))
        }.filter { !it.lat.isNaN() && !it.lon.isNaN() }
    }

    /** Both lists; one failing does not lose the other. */
    fun liveCams(): List<com.polemarxos.faros.data.LiveCam> {
        val a = runCatching { parseLiveCams(Http.get(LIVE_LIST)) }.onFailure { DebugLog.error("live cams", it) }.getOrNull()
        val b = runCatching { parseYoutubeCams(Http.get(YT_LIST)) }.onFailure { DebugLog.error("youtube cams", it) }.getOrNull()
        if (a == null && b == null) throw java.io.IOException("live camera lists not reachable")
        val all = b.orEmpty() + a.orEmpty()
        DebugLog.add("live cams: ${a?.size ?: "✗"} mountain (${a?.count { it.live } ?: 0} on air), ${b?.size ?: "✗"} YouTube")
        return all
    }

    // ---------- Webcams (Windy) ----------

    fun parseWebcams(json: String): List<Webcam> {
        val a = JSONObject(json).optJSONArray("webcams") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val loc = o.optJSONObject("location") ?: return@mapNotNull null
            val upd = runCatching { ZonedDateTime.parse(o.optString("lastUpdatedOn"), DateTimeFormatter.ISO_DATE_TIME).toInstant().toEpochMilli() }.getOrDefault(0L)
            if (o.optString("status", "active") != "active") return@mapNotNull null
            Webcam(o.optString("webcamId", o.optString("id")), o.optString("title"), loc.optString("city"), loc.optDouble("latitude"), loc.optDouble("longitude"), upd)
        }
    }

    fun webcams(key: String): List<Webcam> {
        val out = ArrayList<Webcam>()
        var offset = 0
        while (offset < 1000) {
            val page = parseWebcams(text("https://api.windy.com/webcams/api/v3/webcams?countries=GR&limit=50&offset=$offset&include=location&lang=el", mapOf("x-windy-api-key" to key)))
            out += page
            if (page.size < 50) break
            offset += 50
        }
        DebugLog.add("webcams: ${out.size}")
        return out.filter { Geo.inZone(it.lat, it.lon) }
    }

    /** One look at a webcam: the latest still picture (link valid ~10 minutes), when it was taken, and its pages. */
    data class Shot(val image: String?, val taken: Long, val live: String?, val timelapse: String?)

    fun parseShot(json: String): Shot {
        val o = JSONObject(json)
        val img = o.optJSONObject("images")?.optJSONObject("current")?.let { it.optString("preview").ifEmpty { it.optString("thumbnail") } }?.ifEmpty { null }
        val taken = runCatching { ZonedDateTime.parse(o.optString("lastUpdatedOn"), DateTimeFormatter.ISO_DATE_TIME).toInstant().toEpochMilli() }.getOrDefault(0L)
        val player = o.optJSONObject("player")
        // Only some cameras have a real live stream; the rest are still pictures every few minutes and a time-lapse.
        val live = player?.optString("live")?.ifEmpty { null }
        // Windy's embeddable players (they play inside Faros); the time-lapse of the day, else a longer one.
        val lapse = listOf("day", "month", "year", "lifetime").firstNotNullOfOrNull { k -> player?.optString(k)?.ifEmpty { null } }
        return Shot(img, taken, live, lapse)
    }

    fun webcamShot(key: String, id: String): Shot =
        parseShot(text("https://api.windy.com/webcams/api/v3/webcams/$id?include=images,urls,player&lang=el", mapOf("x-windy-api-key" to key)))
}
