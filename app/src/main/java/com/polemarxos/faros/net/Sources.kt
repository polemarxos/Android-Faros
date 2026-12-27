package com.polemarxos.faros.net

import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hospital
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Pharmacy
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Strike
import com.polemarxos.faros.data.Warning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object Http {
    // No "Android" in it: vrisko.gr would send its mobile pages, which the parsers do not read.
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Faros/1.1"

    private fun short(u: URL) = u.host.removePrefix("www.") + u.path.take(70)

    /** GET [url], or POST when [post] (empty body) or [form] (url-encoded body) is given. */
    fun get(url: String, post: Boolean = false, timeout: Int = 20_000, form: String? = null): String {
        @Suppress("NAME_SHADOWING") val post = post || form != null
        var u = URL(url)
        var hops = 0
        var busy = 0
        val t0 = System.currentTimeMillis()
        while (true) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Language", "el-GR,el;q=0.9,en;q=0.5")
            // vrisko.gr sits behind a CDN with bot rules: look like the browser page that makes these calls.
            if (u.host.endsWith("vrisko.gr")) {
                c.setRequestProperty("Accept", if (post) "application/json, text/javascript, */*; q=0.01" else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                c.setRequestProperty("Referer", "https://www.vrisko.gr/efimeries-farmakeion/")
                if (post) {
                    c.setRequestProperty("Origin", "https://www.vrisko.gr")
                    c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                }
            }
            if (post) {
                c.requestMethod = "POST"
                c.doOutput = true
                val bytes = form.orEmpty().toByteArray(Charsets.UTF_8)
                if (form != null) {
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                }
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            try {
                val code = c.responseCode
                if (code in 300..399 && hops++ < 5) {
                    val to = URL(u, c.getHeaderField("Location"))
                    com.polemarxos.faros.data.DebugLog.add("↪ ${short(u)} → $code ${short(to)}")
                    u = to
                    continue
                }
                // Open-Meteo: 429 = too many requests in this minute → wait and try again (twice).
                if (code == 429 && u.host.endsWith("open-meteo.com") && busy < 2) {
                    val wait = c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(5, 60) ?: (20L * (busy + 1))
                    com.polemarxos.faros.data.DebugLog.add("… ${short(u)} → 429, trying again in $wait s")
                    busy++
                    c.disconnect()
                    Thread.sleep(wait * 1000)
                    continue
                }
                if (code == 204) return ""  // EMSC: no earthquakes in that window
                if (code != 200) {
                    com.polemarxos.faros.data.DebugLog.add("✗ ${if (post) "POST" else "GET"} ${short(u)} → HTTP $code (${System.currentTimeMillis() - t0} ms)")
                    throw IOException("HTTP $code")
                }
                val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                com.polemarxos.faros.data.DebugLog.add("${if (post) "POST" else "GET"} ${short(u)} → 200, ${body.length / 1024} KB, ${System.currentTimeMillis() - t0} ms")
                return body
            } catch (e: IOException) {
                if (e.message?.startsWith("HTTP ") != true) com.polemarxos.faros.data.DebugLog.error("${if (post) "POST" else "GET"} ${short(u)}", e)
                throw e
            } finally {
                c.disconnect()
            }
        }
    }
}

/** Where every piece of data comes from. All calls are blocking-free (IO dispatcher) and throw on network errors. */
object Sources {
    private const val VRISKO = "https://www.vrisko.gr"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun log(s: String) = com.polemarxos.faros.data.DebugLog.add(s)

    /** vrisko.gr through the WebView (the CDN blocks the plain HTTP client), or directly in tests. */
    private suspend fun vrisko(url: String, post: Boolean = false): String {
        if (!Browser.enabled) return Http.get(url, post)
        return try {
            Browser.request(url, post)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            com.polemarxos.faros.data.DebugLog.error("webview", e)
            Http.get(url, post)
        }
    }

    /** A page that parsed to nothing: note what it was, to see in the log. */
    private fun noteEmpty(what: String, html: String) {
        val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)?.trim()?.take(80)
        log("⚠ $what: nothing found in ${html.length / 1024} KB, title \"$title\", starts: ${html.take(120).replace(Regex("\\s+"), " ")}")
    }

    suspend fun searchAreas(query: String): List<Area> = withContext(Dispatchers.IO) {
        Parsers.areas(vrisko("$VRISKO/Pharmacy/GetAutocompleteRegions?query=${enc(query)}&locale=el", post = true))
            .also { log("areas \"$query\": ${it.take(4).joinToString { a -> a.name + " (" + a.slug + ")" }}${if (it.size > 4) " +" + (it.size - 4) else ""}") }
    }

    suspend fun pharmacies(area: Area): List<Pharmacy> = withContext(Dispatchers.IO) {
        val html = vrisko("$VRISKO/efimeries-farmakeion/${area.slug}/")
        Parsers.pharmacies(html, area.name, LocalDate.now(com.polemarxos.faros.data.ATHENS)).also {
            log("pharmacies ${area.slug}: ${it.size} (on duty ${it.count { p -> p.duty }})")
            if (it.isEmpty()) noteEmpty("pharmacies ${area.slug}", html)
        }
    }

    suspend fun pharmacyCoordinates(id: String): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        Parsers.coordinates(vrisko("$VRISKO/details/map/$id"))
    }

    /** Cities for which the Ministry of Health publishes hospital duties (through vrisko.gr). */
    enum class DutyCity(val slug: String, val page: String, val lat: Double, val lon: Double) {
        ATHINA("athina", "oles-oi-efimeries-nosokomeion", 37.98, 23.73),
        THESSALONIKI("thessalonikh", "oles-oi-efimeries-nosokomeion", 40.64, 22.94),
        PATRA("patra", "oles-oi-efimeries-nosokomeion", 38.25, 21.73),
        ARGOLIDA("argolida", "genikh-efhmeria", 37.57, 22.80),
        IRAKLEIO("hrakleio", "genikh-efhmeria", 35.34, 25.13),
        IOANNINA("iwannina", "genikh-efhmeria", 39.66, 20.85),
        LARISA("larisa", "genikh-efhmeria", 39.64, 22.42);

        /** Is a hospital at this point inside the area this city's list covers? */
        fun covers(lat: Double, lon: Double) = Geo.km(this.lat, this.lon, lat, lon) < if (this == ATHINA) 60 else 40
    }

    /** Duty lists of the cities within [km] of [near] (all cities when [near] is unknown). */
    suspend fun hospitalDuties(near: LatLon?, km: Double = 120.0): Pair<List<Hospital>, List<DutyCity>> = coroutineScope {
        val cities = DutyCity.entries.filter { near == null || Geo.km(near, it.lat, it.lon) <= km }
        val today = LocalDate.now(com.polemarxos.faros.data.ATHENS)
        val lists = cities.map { c ->
            async(Dispatchers.IO) {
                runCatching {
                    val html = vrisko("$VRISKO/efimeries-nosokomeion/${c.slug}/${c.page}/")
                    Parsers.hospitals(html, today).also {
                        log("hospital duties ${c.slug}: ${it.size}")
                        if (it.isEmpty()) noteEmpty("hospitals ${c.slug}", html)
                    }
                }.onFailure { e -> com.polemarxos.faros.data.DebugLog.error("hospital duties ${c.slug}", e) }.getOrNull()
            }
        }.awaitAll()
        if (cities.isNotEmpty() && lists.all { it == null }) throw IOException("hospital duties unavailable")
        lists.filterNotNull().flatten() to cities.filterIndexed { i, _ -> lists[i] != null }
    }

    const val UOA_RECENT = "http://www.geophysics.geol.uoa.gr/stations/maps/recent.html"
    const val UOA_CATALOG = "http://www.geophysics.geol.uoa.gr/stations/gmaps3/event_output2j.php?type=cat"
    @Volatile private var uoaCatalog: Pair<Long, List<Quake>>? = null

    /** Earthquakes from the source chosen in Settings (University of Athens by default, or EMSC). */
    suspend fun quakes(days: Int = 7, minMag: Double = 1.5, source: String = com.polemarxos.faros.data.Prefs.settings.value.quakeSource): List<Quake> =
        if (source == "emsc") emscQuakes(days, minMag) else uoaQuakes(days, minMag)

    /**
     * University of Athens: the last ~2 days from its map page (small, every refresh); older days of the week from
     * its catalogue (≈150 KB compressed), read at most every 6 hours.
     */
    suspend fun uoaQuakes(days: Int, minMag: Double): List<Quake> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val since = now - days * 86_400_000L
        val recent = Parsers.uoaRecent(Http.get(UOA_RECENT))
        val oldest = recent.minOfOrNull { it.time } ?: now
        val older = if (oldest <= since) emptyList() else runCatching {
            val c = uoaCatalog
            (if (c != null && now - c.first < 6 * 3600_000L) c.second
             else Parsers.uoaCatalog(Http.get(UOA_CATALOG, timeout = 40_000), now - 8 * 86_400_000L).also { uoaCatalog = now to it })
        }.onFailure { com.polemarxos.faros.data.DebugLog.error("quakes UoA catalogue", it) }.getOrDefault(emptyList())
        (recent + older.filter { it.time < oldest }).distinctBy { it.id }
            .filter { it.time >= since && it.mag >= minMag }.sortedByDescending { it.time }
            .also { log("quakes UoA: ${recent.size} recent + ${it.size - recent.count { q -> q.time >= since && q.mag >= minMag }} older") }
    }

    suspend fun emscQuakes(days: Int = 7, minMag: Double = 1.5): List<Quake> = withContext(Dispatchers.IO) {
        val start = ZonedDateTime.now(java.time.ZoneOffset.UTC).minusDays(days.toLong())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"))
        Parsers.quakes(
            Http.get(
                "https://www.seismicportal.eu/fdsnws/event/1/query?format=json&minlat=33.5&maxlat=42.2&minlon=19&maxlon=30" +
                    "&minmag=$minMag&starttime=$start&orderby=time&limit=500"
            )
        ).also { log("quakes: ${it.size} Greek") }
    }

    private val FIRMS = listOf(
        "https://firms.modaps.eosdis.nasa.gov/data/active_fire/noaa-20-viirs-c2/csv/J1_VIIRS_C2_Europe_24h.csv",
        "https://firms.modaps.eosdis.nasa.gov/data/active_fire/suomi-npp-viirs-c2/csv/SUOMI_VIIRS_C2_Europe_24h.csv",
        "https://firms.modaps.eosdis.nasa.gov/data/active_fire/noaa-21-viirs-c2/csv/J2_VIIRS_C2_Europe_24h.csv",
    )

    suspend fun fires(): List<Fire> = coroutineScope {
        val parts = FIRMS.map { url ->
            async(Dispatchers.IO) {
                runCatching { Parsers.fires(Http.get(url, timeout = 40_000)) }
                    .onFailure { e -> com.polemarxos.faros.data.DebugLog.error("fires", e) }.getOrNull()
            }
        }.awaitAll()
        log("fires: ${parts.map { it?.size ?: "✗" }} on Greek land")
        if (parts.all { it == null }) throw IOException("fire data unavailable")
        // The "24h" files can still carry older spots: keep only what the satellites saw in the last 24 hours.
        val since = System.currentTimeMillis() - 24 * 3600_000L
        val all = parts.filterNotNull().flatten()
        all.filter { it.time >= since }.sortedByDescending { it.time }
            .also { if (it.size != all.size) log("fires: ${all.size - it.size} older than 24 h left out") }
    }

    /** Strikes from a week ago (still running) to two months ahead. */
    suspend fun strikes(): List<Strike> = withContext(Dispatchers.IO) {
        val today = LocalDate.now(com.polemarxos.faros.data.ATHENS)
        Parsers.strikes(
            Http.get("https://api.apergia.gr/api/v1/events/eventSearch?dateFrom=${today.minusDays(7)}&dateTo=${today.plusDays(60)}")
        ).filter { it.to > System.currentTimeMillis() }.also { log("strikes: ${it.size} (${it.count { s -> s.transport }} transport)") }
    }

    suspend fun warnings(greek: Boolean): List<Warning> = withContext(Dispatchers.IO) {
        Parsers.warnings(Http.get("https://feeds.meteoalarm.org/api/v1/warnings/feeds-greece"), System.currentTimeMillis(), greek)
            .also { log("warnings: ${it.size} (${it.count { w -> w.level >= 3 }} orange/red)") }
    }

    /** Daily fire-risk map of the Civil Protection: /sites/default/files/YYYY-MM/YYMMDD.jpg (fire season, May–October). */
    fun fireRiskUrl(day: LocalDate): String =
        "https://civilprotection.gov.gr/sites/default/files/%04d-%02d/%02d%02d%02d.jpg"
            .format(day.year, day.monthValue, day.year % 100, day.monthValue, day.dayOfMonth)

    const val FIRE_RISK_PAGE = "https://civilprotection.gov.gr/xartis"
}
