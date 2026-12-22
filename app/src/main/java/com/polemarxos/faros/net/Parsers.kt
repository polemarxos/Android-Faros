package com.polemarxos.faros.net

import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.ClinicDuty
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hazard
import com.polemarxos.faros.data.Hospital
import com.polemarxos.faros.data.Pharmacy
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Strike
import com.polemarxos.faros.data.TimeRange
import com.polemarxos.faros.data.Warning
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Pure parsing of the public pages and feeds (tested with saved copies in src/test/resources). */
object Parsers {

    private fun unescape(s: String): String = s
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }

    private fun text(html: String): String =
        unescape(html.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    /** HTML → plain text that keeps the paragraph breaks. */
    fun paragraphs(html: String): String =
        html.replace(Regex("(?i)<br\\s*/?>|</?p[^>]*>|</?div[^>]*>|</li>|<li[^>]*>"), "\u0001")
            .split('\u0001').map { text(it) }.filter { it.isNotEmpty() }.joinToString("\n")

    private val DATE = Regex("""(\d{1,2})/(\d{1,2})/(\d{4})""")

    private fun date(s: String): LocalDate? = DATE.find(s)?.destructured?.let { (d, m, y) ->
        runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
    }

    // ---------- vrisko.gr: pharmacies ----------

    /** Region search: /Pharmacy/GetAutocompleteRegions */
    fun areas(json: String): List<Area> {
        val a = JSONArray(json)
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            val region = it.optString("region")
            Area(it.optString("displayRegion", region).ifBlank { region }, it.getString("urlRegion"), it.optString("Prefecture"), region.ifBlank { it.optString("displayRegion") })
        }.distinctBy { it.slug }
    }

    private val SECTION = Regex("""<section class="DutiesResult">(.*?)</section>""", RegexOption.DOT_MATCHES_ALL)
    private val NAME = Regex("""<h2>(.*?)</h2>""", RegexOption.DOT_MATCHES_ALL)
    private val TAG = Regex("""class="operation\w*Tag">([^<]*)<""")
    private val ADDRESS = Regex("""pharmacies-card-address">\s*<span>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
    private val PHONE = Regex("""pharmacies-phone-icon"></div>\s*([^<]*?)\s*</div>""", RegexOption.DOT_MATCHES_ALL)
    private val DETAIL = Regex("""/details/map/([A-Za-z0-9_-]+)""")
    private val LABEL = Regex("""lblDutyHours">([^<]*)<""")
    private val DAY = Regex("""duty-day-icon"></div>\s*<div>([^<]*)<""")
    private val TIMES = Regex("""DutyTimes">(.*)""", RegexOption.DOT_MATCHES_ALL)
    private val ONE_TIME = Regex("""duty-time-icon"></div>(.*?)(?=duty-time-icon|$)""", RegexOption.DOT_MATCHES_ALL)

    /** An area page such as /efimeries-farmakeion/syntagma-athina/ */
    fun pharmacies(html: String, area: String, today: LocalDate): List<Pharmacy> =
        SECTION.findAll(html).mapNotNull { m ->
            val s = m.groupValues[1]
            val name = NAME.find(s)?.let { text(it.groupValues[1]) } ?: return@mapNotNull null
            val id = DETAIL.find(s)?.groupValues?.get(1) ?: "name:$name"
            val tags = TAG.findAll(s).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
            val label = LABEL.find(s)?.groupValues?.get(1).orEmpty()
            val day = DAY.find(s)?.groupValues?.get(1)?.let(::date) ?: today
            val timesHtml = TIMES.find(s)?.groupValues?.get(1).orEmpty()
            val ranges = ONE_TIME.findAll(timesHtml).mapNotNull { TimeRange.parse(text(it.groupValues[1])) }.toList()
                .ifEmpty { listOfNotNull(TimeRange.parse(text(timesHtml))) }
            Pharmacy(
                id = id,
                name = name,
                address = ADDRESS.find(s)?.let { text(it.groupValues[1]) }.orEmpty(),
                phone = PHONE.find(s)?.let { text(it.groupValues[1]) }.orEmpty().replace(" ", ""),
                area = area,
                duty = label.contains("Εφημερ") || tags.any { it.startsWith("Εφημερ") || it.startsWith("Διανυκτ") },
                tags = tags,
                date = day,
                ranges = ranges,
            )
        }.toList()

    private val DEC_LAT = Regex(""""DecLatitude"\s*:\s*(-?[0-9.]+)""")
    private val DEC_LON = Regex(""""DecLongitude"\s*:\s*(-?[0-9.]+)""")
    private val LD_LAT = Regex(""""latitude"\s*:\s*"?(-?[0-9.]+)""")
    private val LD_LON = Regex(""""longitude"\s*:\s*"?(-?[0-9.]+)""")

    /** /details/map/{id} → coordinates of the pharmacy. */
    fun coordinates(html: String): Pair<Double, Double>? {
        val lat = (DEC_LAT.find(html) ?: LD_LAT.find(html))?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val lon = (DEC_LON.find(html) ?: LD_LON.find(html))?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        return if (Geo.inBox(lat, lon)) lat to lon else null
    }

    // ---------- vrisko.gr: hospitals (Ministry of Health duties) ----------

    private val H_NAME = Regex("""hospital-card-name">\s*<h2>(.*?)</h2>""", RegexOption.DOT_MATCHES_ALL)
    private val H_ADDR = Regex("""hospitald?-card-address">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val H_DAY = Regex("""ClinicDay">(.*?)</div>\s*</div>""", RegexOption.DOT_MATCHES_ALL)
    private val H_RANGE = Regex("""hospital-hours-icon"></div>\s*<span>(.*?)</span>.*?hospital-clinics-part">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val H_PHONE = Regex("""hosp-phone-icon"></div>\s*([^<]*?)\s*</div>""", RegexOption.DOT_MATCHES_ALL)
    private val H_GEO = Regex("""daddr=(-?[0-9.]+),(-?[0-9.]+)""")

    fun hospitals(html: String, today: LocalDate): List<Hospital> =
        html.split("class=\"hospital-card-container\"").drop(1).mapNotNull { c ->
            val name = H_NAME.find(c)?.let { text(it.groupValues[1]) } ?: return@mapNotNull null
            val geo = H_GEO.find(c) ?: return@mapNotNull null
            val lat = geo.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val lon = geo.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
            val day = H_DAY.find(c)?.groupValues?.get(1)?.let(::date) ?: today
            val duties = H_RANGE.findAll(c).mapNotNull { r ->
                val range = TimeRange.parse(text(r.groupValues[1])) ?: return@mapNotNull null
                val clinics = text(r.groupValues[2]).split(',').map { it.trim() }.filter { it.isNotEmpty() }
                ClinicDuty(day, range, clinics)
            }.toList()
            Hospital(
                name = name,
                address = H_ADDR.find(c)?.let { text(it.groupValues[1]) }.orEmpty(),
                phone = H_PHONE.find(c)?.let { text(it.groupValues[1]) }.orEmpty().replace(" ", ""),
                lat = lat, lon = lon,
                duties = duties,
                dutyKnown = true,
            )
        }

    /** Bundled list of hospitals and health centres (OpenStreetMap). */
    fun hospitalList(json: String): List<Hospital> {
        val a = JSONArray(json)
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Hospital(it.getString("n"), "", it.optString("p"), it.getDouble("a"), it.getDouble("o"), private = it.optBoolean("pr"))
        }
    }

    // ---------- apergia.gr strikes ----------

    fun strikes(json: String): List<Strike> {
        val a = JSONObject(json).optJSONArray("listEvents") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { o ->
            val from = o.optLong("dateFromMs")
            if (from <= 0) return@mapNotNull null
            val to = o.optLong("dateToMs").takeIf { it > from } ?: (from + 86_400_000L)
            Strike(
                id = o.optString("id").ifBlank { o.optString("idSource") },
                title = o.optString("title").trim(),
                description = paragraphs(o.optString("description")),
                category = o.optString("category"),
                sub = o.optString("categorySub"),
                url = o.optString("url"),
                from = from,
                to = to,
            )
        }.sortedBy { it.from }
    }

    // ---------- EMSC earthquakes ----------

    private val FOREIGN = listOf("TURKEY", "ALBANIA", "BULGARIA", "MACEDONIA", "ITALY", "LIBYA", "CYPRUS", "SERBIA", "MONTENEGRO")
    private val GREEK = listOf("GREECE", "AEGEAN", "CRETE", "DODECANESE", "IONIAN", "PELOPONNESE", "GREEK", "CYCLADES")

    /** True for an earthquake that counts as Greek (in or right next to Greece, not just a neighbour's). */
    fun greekQuake(lat: Double, lon: Double, region: String): Boolean {
        if (!Geo.inZone(lat, lon)) return false
        val r = region.uppercase()
        if (GREEK.any { r.contains(it) }) return true
        if (FOREIGN.any { r.contains(it) }) return Geo.onLand(lat, lon)
        return true
    }

    // ---------- Seismological Laboratory, University of Athens (NKUA) ----------

    /** recent.html: the map page holds the last ~2 days as JSON ("events: [...]"); times are UTC. */
    fun uoaRecent(page: String): List<Quake> {
        val i = page.indexOf("events:").takeIf { it >= 0 } ?: return emptyList()
        val start = page.indexOf('[', i).takeIf { it >= 0 } ?: return emptyList()
        var depth = 0; var inStr = false; var esc = false; var end = -1
        for (k in start until page.length) {
            val c = page[k]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
            when (c) { '"' -> inStr = true; '[' -> depth++; ']' -> { depth--; if (depth == 0) { end = k; break } } }
        }
        if (end < 0) return emptyList()
        val a = org.json.JSONArray(page.substring(start, end + 1))
        return (0 until a.length()).mapNotNull { n ->
            val o = a.getJSONObject(n)
            val lat = o.optDouble("lat"); val lon = o.optDouble("lon")
            val evid = o.optString("evid")   // "2026-12-22-01-57-30"
            val p = evid.split('-').mapNotNull { it.toIntOrNull() }
            if (lat.isNaN() || lon.isNaN() || p.size != 6 || !greekQuake(lat, lon, "")) return@mapNotNull null
            val t = java.time.ZonedDateTime.of(p[0], p[1], p[2], p[3], p[4], p[5], 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            Quake("uoa:$evid", t, lat, lon, o.optDouble("dep", 0.0), o.optDouble("mag", 0.0), "")
        }.sortedByDescending { it.time }
    }

    /** event_output2j.php?type=cat: the whole recent catalogue as text columns (Year Mo Dy Hr Mn Sec Lat Long Dep Mag …), UTC. */
    fun uoaCatalog(text: String, since: Long): List<Quake> = text.lineSequence().mapNotNull { line ->
        val c = line.trim().split(Regex("\\s+"))
        if (c.size < 10) return@mapNotNull null
        val y = c[0].toIntOrNull() ?: return@mapNotNull null
        val mo = c[1].toIntOrNull() ?: return@mapNotNull null; val d = c[2].toIntOrNull() ?: return@mapNotNull null
        val h = c[3].toIntOrNull() ?: return@mapNotNull null; val mi = c[4].toIntOrNull() ?: return@mapNotNull null
        val sec = c[5].toDoubleOrNull() ?: return@mapNotNull null
        val lat = c[6].toDoubleOrNull() ?: return@mapNotNull null; val lon = c[7].toDoubleOrNull() ?: return@mapNotNull null
        val t = java.time.ZonedDateTime.of(y, mo, d, h, mi, sec.toInt(), 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + Math.round((sec - sec.toInt()) * 1000)
        if (t < since || !greekQuake(lat, lon, "")) return@mapNotNull null
        val id = "uoa:%04d-%02d-%02d-%02d-%02d-%02d".format(java.util.Locale.US, y, mo, d, h, mi, sec.toInt())
        Quake(id, t, lat, lon, c[8].toDoubleOrNull() ?: 0.0, c[9].toDoubleOrNull() ?: 0.0, "")
    }.toList()

    fun quakes(json: String): List<Quake> {
        if (json.isBlank()) return emptyList()
        val f = JSONObject(json).optJSONArray("features") ?: return emptyList()
        return (0 until f.length()).mapNotNull { i ->
            val p = f.getJSONObject(i).getJSONObject("properties")
            val lat = p.optDouble("lat"); val lon = p.optDouble("lon")
            if (lat.isNaN() || lon.isNaN()) return@mapNotNull null
            val region = p.optString("flynn_region")
            if (!greekQuake(lat, lon, region)) return@mapNotNull null
            val time = runCatching { OffsetDateTime.parse(p.getString("time").let { if (it.endsWith("Z") || it.contains('+')) it else it + "Z" }).toInstant().toEpochMilli() }
                .getOrNull() ?: return@mapNotNull null
            Quake(p.optString("unid", p.optString("source_id")), time, lat, lon, p.optDouble("depth", 0.0), p.optDouble("mag", 0.0), region)
        }.sortedByDescending { it.time }
    }

    // ---------- NASA FIRMS active fires (public 24 h CSV) ----------

    fun fires(csv: String): List<Fire> {
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return emptyList()
        val head = lines[0].split(',')
        val iLat = head.indexOf("latitude"); val iLon = head.indexOf("longitude")
        val iDate = head.indexOf("acq_date"); val iTime = head.indexOf("acq_time")
        val iSat = head.indexOf("satellite"); val iConf = head.indexOf("confidence"); val iFrp = head.indexOf("frp")
        if (iLat < 0 || iLon < 0) return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val c = line.split(',')
            val lat = c.getOrNull(iLat)?.toDoubleOrNull() ?: return@mapNotNull null
            val lon = c.getOrNull(iLon)?.toDoubleOrNull() ?: return@mapNotNull null
            if (!Geo.inBox(lat, lon) || !Geo.onLand(lat, lon)) return@mapNotNull null
            val conf = c.getOrNull(iConf).orEmpty()
            // VIIRS: low / nominal / high. MODIS: 0–100.
            if (conf == "low" || conf == "l" || (conf.toIntOrNull() ?: 100) < 40) return@mapNotNull null
            val t = c.getOrNull(iTime).orEmpty().padStart(4, '0')
            val time = runCatching {
                LocalDateTime.of(LocalDate.parse(c[iDate]), java.time.LocalTime.of(t.take(2).toInt(), t.takeLast(2).toInt()))
                    .toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrDefault(0L)
            Fire(lat, lon, time, c.getOrNull(iSat).orEmpty(), conf, c.getOrNull(iFrp)?.toDoubleOrNull() ?: 0.0)
        }
    }

    // ---------- MeteoAlarm (EMY warnings, CAP as JSON) ----------

    fun hazard(type: String): Hazard {
        val t = type.lowercase()
        return when {
            "flood" in t -> Hazard.FLOOD
            "rain" in t -> Hazard.RAIN
            "thunder" in t -> Hazard.THUNDER
            "snow" in t || "ice" in t -> Hazard.SNOW
            "wind" in t -> Hazard.WIND
            "high-temp" in t || "high temp" in t || "heat" in t -> Hazard.HEAT
            "low-temp" in t || "low temp" in t || "cold" in t -> Hazard.COLD
            "fog" in t -> Hazard.FOG
            "forest" in t || "fire" in t -> Hazard.FIRE
            "coast" in t -> Hazard.COAST
            else -> Hazard.OTHER
        }
    }

    private fun time(s: String?): Long =
        s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0L

    /** Active warnings, in Greek when the feed has Greek text ([greek] = false → English). */
    fun warnings(json: String, now: Long, greek: Boolean): List<Warning> {
        val a = JSONObject(json).optJSONArray("warnings") ?: return emptyList()
        val out = ArrayList<Warning>()
        for (i in 0 until a.length()) {
            val alert = a.getJSONObject(i).optJSONObject("alert") ?: continue
            if (alert.optString("msgType") == "Cancel") continue
            val infos = alert.optJSONArray("info") ?: continue
            val list = (0 until infos.length()).map { infos.getJSONObject(it) }
            val en = list.firstOrNull { it.optString("language").startsWith("en") } ?: list.firstOrNull() ?: continue
            val local = (if (greek) list.firstOrNull { it.optString("language").startsWith("el") } else en) ?: en
            val params = (0 until (en.optJSONArray("parameter")?.length() ?: 0)).associate {
                val p = en.getJSONArray("parameter").getJSONObject(it)
                p.optString("valueName") to p.optString("value")
            }
            val level = params["awareness_level"]?.substringBefore(';')?.trim()?.toIntOrNull() ?: 2
            if (level < 2) continue
            val type = params["awareness_type"]?.substringAfter(';')?.trim().orEmpty()
            val expires = time(en.optString("expires"))
            if (expires in 1 until now) continue
            val areasEn = en.optJSONArray("area") ?: continue
            val areasLocal = local.optJSONArray("area")
            for (j in 0 until areasEn.length()) {
                val ar = areasEn.getJSONObject(j)
                val code = ar.optJSONArray("geocode")?.optJSONObject(0)?.optString("value").orEmpty()
                val nameEn = unescape(ar.optString("areaDesc"))
                val nameLocal = areasLocal?.optJSONObject(j)?.optString("areaDesc")?.let(::unescape) ?: nameEn
                val region = EmyRegion.fromName(nameEn)
                out += Warning(
                    id = alert.optString("identifier") + "#" + code,
                    hazard = hazard(type),
                    level = level.coerceAtMost(4),
                    regionCode = region?.name ?: code,
                    regionName = region?.let { if (greek) it.el else it.en } ?: nameLocal.trimEnd('΄', '\''),
                    title = local.optString("headline").ifBlank { local.optString("event") },
                    description = local.optString("description"),
                    onset = time(en.optString("onset")).takeIf { it > 0 } ?: time(en.optString("effective")),
                    expires = expires,
                )
            }
        }
        // Same hazard, area and time from several alert messages: keep the strongest.
        return out.groupBy { Triple(it.regionCode, it.hazard, it.onset) }.values.map { g -> g.maxBy { it.level } }
            .sortedWith(compareByDescending<Warning> { it.level }.thenBy { it.onset })
    }
}
