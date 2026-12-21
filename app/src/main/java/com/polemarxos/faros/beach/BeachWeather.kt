package com.polemarxos.faros.beach

import com.polemarxos.faros.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Wind, weather and sea from Open-Meteo (free, no key). Nearby beaches share one weather point
 * (a ~7 km grid), which keeps a full refresh of all of Greece to ~300 points in a few requests.
 */
object BeachWeather {
    const val CELL = 0.07
    private const val BATCH = 60
    private const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    private const val MARINE = "https://marine-api.open-meteo.com/v1/marine"

    data class Point(val key: String, val lat: Double, val lon: Double)

    fun cellKey(lat: Double, lon: Double) = "${(lat / CELL).roundToInt()}_${(lon / CELL).roundToInt()}"

    /** One weather point per grid cell, placed at the mean of its beaches. */
    fun points(beaches: List<Beach>): List<Point> =
        beaches.groupBy { cellKey(it.lat, it.lon) }.map { (k, list) ->
            Point(k, list.sumOf { it.lat } / list.size, list.sumOf { it.lon } / list.size)
        }.sortedBy { it.key }

    /** Downloads everything. Wind data is required; waves are added where the sea model has them. */
    suspend fun fetch(points: List<Point>, log: (String) -> Unit = {}): Map<String, Forecast> = coroutineScope {
        val gate = Semaphore(3)
        val batches = points.chunked(BATCH)
        val wind = batches.map { b -> async { gate.withPermit { b.zip(get(url(FORECAST, b, true), log).let(::parseForecast)) } } }
        val sea = batches.map { b ->
            async { gate.withPermit { runCatching { b.zip(get(url(MARINE, b, false), log).let(::parseMarine)) }.getOrElse { log("marine: $it"); emptyList() } } }
        }
        val w = wind.awaitAll().flatten()
        val s = sea.awaitAll().flatten().associate { (p, m) -> p.key to m }
        w.associate { (p, hours) -> p.key to Forecast(merge(hours, s[p.key].orEmpty())) }
    }

    private fun url(base: String, b: List<Point>, wind: Boolean): String {
        fun f(d: Double) = String.format(Locale.ROOT, "%.3f", d)
        val vars = if (wind) "wind_speed_10m,wind_direction_10m,wind_gusts_10m,temperature_2m,weather_code" else "wave_height,sea_surface_temperature"
        return "$base?latitude=${b.joinToString(",") { f(it.lat) }}&longitude=${b.joinToString(",") { f(it.lon) }}" +
            "&hourly=$vars&forecast_days=7&past_hours=1&timeformat=unixtime&cell_selection=" + (if (wind) "nearest" else "sea")
    }

    private suspend fun get(url: String, log: (String) -> Unit): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        repeat(3) { attempt ->
            val t0 = System.currentTimeMillis()
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Faros/${BuildConfig.VERSION_NAME} (Android)")
            try {
                val code = c.responseCode
                val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                log("${url.substringBefore('?').substringAfterLast('/')} → $code, ${body.length} B, ${System.currentTimeMillis() - t0} ms")
                if (code in 200..299) return@withContext body
                val reason = runCatching { JSONObject(body).optString("reason") }.getOrNull().orEmpty()
                last = IOException("HTTP $code ${reason.take(120)}".trim())
                // 429 = too many requests in this minute: wait and try again; other 4xx will not get better.
                if (code == 429 && attempt < 2) { kotlinx.coroutines.delay(20_000L * (attempt + 1)); return@repeat }
                if (code in 400..499) throw last!!
            } catch (e: IOException) {
                last = e
                if (e.message?.startsWith("HTTP 4") == true) throw e
            } finally {
                c.disconnect()
            }
            if (attempt < 2) kotlinx.coroutines.delay(1500)
        }
        throw last ?: IOException("no answer")
    }

    /** Open-Meteo answers an object for one point and an array for several. */
    private fun items(json: String): List<JSONObject> {
        val t = json.trim()
        return if (t.startsWith("[")) JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it) } } else listOf(JSONObject(t))
    }

    private fun JSONArray.d(i: Int): Double? = if (isNull(i)) null else optDouble(i).takeIf { !it.isNaN() }

    fun parseForecast(json: String): List<List<BeachHour>> = items(json).map { o ->
        val h = o.getJSONObject("hourly")
        val t = h.getJSONArray("time")
        val ws = h.getJSONArray("wind_speed_10m")
        val wd = h.getJSONArray("wind_direction_10m")
        val wg = h.getJSONArray("wind_gusts_10m")
        val tp = h.getJSONArray("temperature_2m")
        val wc = h.getJSONArray("weather_code")
        (0 until t.length()).mapNotNull { i ->
            val wind = ws.d(i) ?: return@mapNotNull null
            BeachHour(t.getLong(i) * 1000, wind, wg.d(i) ?: wind, wd.d(i)?.roundToInt() ?: 0, tp.d(i) ?: 0.0, wc.d(i)?.toInt() ?: 0)
        }
    }

    /** time → (wave height, sea temperature) per point. */
    fun parseMarine(json: String): List<Map<Long, Pair<Double?, Double?>>> = items(json).map { o ->
        val h = o.optJSONObject("hourly") ?: return@map emptyMap()
        val t = h.getJSONArray("time")
        val wv = h.optJSONArray("wave_height")
        val st = h.optJSONArray("sea_surface_temperature")
        (0 until t.length()).associate { i -> t.getLong(i) * 1000 to (wv?.d(i) to st?.d(i)) }
    }

    fun merge(hours: List<BeachHour>, sea: Map<Long, Pair<Double?, Double?>>): List<BeachHour> =
        hours.map { h -> sea[h.time]?.let { (w, s) -> h.copy(wave = w, sea = s) } ?: h }

    // Cache as compact JSON: {"time":…, "points":{"key":[[t,wind,gust,dir,temp,code,wave,sea],…]}}
    fun toJson(time: Long, data: Map<String, Forecast>): String {
        val pts = JSONObject()
        data.forEach { (k, f) ->
            val a = JSONArray()
            f.hours.forEach { h ->
                a.put(JSONArray().put(h.time / 1000).put(h.wind).put(h.gust).put(h.dir).put(h.temp).put(h.code)
                    .put(h.wave ?: JSONObject.NULL).put(h.sea ?: JSONObject.NULL))
            }
            pts.put(k, a)
        }
        return JSONObject().put("time", time).put("points", pts).toString()
    }

    fun fromJson(json: String): Pair<Long, Map<String, Forecast>> {
        val o = JSONObject(json)
        val pts = o.getJSONObject("points")
        val map = pts.keys().asSequence().associateWith { k ->
            val a = pts.getJSONArray(k)
            Forecast((0 until a.length()).map { i ->
                val r = a.getJSONArray(i)
                BeachHour(r.getLong(0) * 1000, r.getDouble(1), r.getDouble(2), r.getInt(3), r.getDouble(4), r.getInt(5), r.d(6), r.d(7))
            })
        }
        return o.getLong("time") to map
    }
}
