package com.polemarxos.faros.net

import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hospital
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Pharmacy
import com.polemarxos.faros.data.Quake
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
    const val UA = "Mozilla/5.0 (X11; Linux x86_64) Faros/1.0"  // no "Android" in it: vrisko.gr would send its mobile pages

    fun get(url: String, post: Boolean = false, timeout: Int = 20_000): String {
        var u = URL(url)
        var hops = 0
        while (true) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Language", "el-GR,el;q=0.9,en;q=0.5")
            if (post) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setFixedLengthStreamingMode(0)
                c.outputStream.close()
            }
            try {
                val code = c.responseCode
                if (code in 300..399 && hops++ < 5) {
                    u = URL(u, c.getHeaderField("Location"))
                    continue
                }
                if (code != 200) throw IOException("HTTP $code")
                return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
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

    suspend fun searchAreas(query: String): List<Area> = withContext(Dispatchers.IO) {
        Parsers.areas(Http.get("$VRISKO/Pharmacy/GetAutocompleteRegions?query=${enc(query)}&locale=el", post = true))
    }

    suspend fun pharmacies(area: Area): List<Pharmacy> = withContext(Dispatchers.IO) {
        Parsers.pharmacies(Http.get("$VRISKO/efimeries-farmakeion/${area.slug}/"), area.name, LocalDate.now(com.polemarxos.faros.data.ATHENS))
    }

    suspend fun pharmacyCoordinates(id: String): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        Parsers.coordinates(Http.get("$VRISKO/details/map/$id"))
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
                runCatching { Parsers.hospitals(Http.get("$VRISKO/efimeries-nosokomeion/${c.slug}/${c.page}/"), today) }.getOrNull()
            }
        }.awaitAll()
        if (cities.isNotEmpty() && lists.all { it == null }) throw IOException("hospital duties unavailable")
        lists.filterNotNull().flatten() to cities.filterIndexed { i, _ -> lists[i] != null }
    }

    suspend fun quakes(days: Int = 7, minMag: Double = 1.5): List<Quake> = withContext(Dispatchers.IO) {
        val start = ZonedDateTime.now(java.time.ZoneOffset.UTC).minusDays(days.toLong())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"))
        Parsers.quakes(
            Http.get(
                "https://www.seismicportal.eu/fdsnws/event/1/query?format=json&minlat=33.5&maxlat=42.2&minlon=19&maxlon=30" +
                    "&minmag=$minMag&starttime=$start&orderby=time&limit=500"
            )
        )
    }

    private val FIRMS = listOf(
        "https://firms.modaps.eosdis.nasa.gov/data/active_fire/noaa-20-viirs-c2/csv/J1_VIIRS_C2_Europe_24h.csv",
        "https://firms.modaps.eosdis.nasa.gov/data/active_fire/suomi-npp-viirs-c2/csv/SUOMI_VIIRS_C2_Europe_24h.csv",
        "https://firms.modaps.eosdis.nasa.gov/data/active_fire/noaa-21-viirs-c2/csv/J2_VIIRS_C2_Europe_24h.csv",
    )

    suspend fun fires(): List<Fire> = coroutineScope {
        val parts = FIRMS.map { url -> async(Dispatchers.IO) { runCatching { Parsers.fires(Http.get(url, timeout = 40_000)) }.getOrNull() } }.awaitAll()
        if (parts.all { it == null }) throw IOException("fire data unavailable")
        parts.filterNotNull().flatten().sortedByDescending { it.time }
    }

    suspend fun warnings(greek: Boolean): List<Warning> = withContext(Dispatchers.IO) {
        Parsers.warnings(Http.get("https://feeds.meteoalarm.org/api/v1/warnings/feeds-greece"), System.currentTimeMillis(), greek)
    }

    /** Daily fire-risk map of the Civil Protection: /sites/default/files/YYYY-MM/YYMMDD.jpg (fire season, May–October). */
    fun fireRiskUrl(day: LocalDate): String =
        "https://civilprotection.gov.gr/sites/default/files/%04d-%02d/%02d%02d%02d.jpg"
            .format(day.year, day.monthValue, day.year % 100, day.monthValue, day.dayOfMonth)

    const val FIRE_RISK_PAGE = "https://civilprotection.gov.gr/xartis"
}
