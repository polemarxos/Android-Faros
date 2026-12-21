package com.polemarxos.faros.net

import com.polemarxos.faros.data.DebugLog
import com.polemarxos.faros.data.Directorates
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.RoadBulletin
import com.polemarxos.faros.data.RoadKind
import com.polemarxos.faros.data.RoadNote
import com.polemarxos.faros.data.SnowCell
import com.polemarxos.faros.data.Webcam
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Closed roads (police bulletin), snow (Open-Meteo) and webcams (Windy). All calls block: run them on Dispatchers.IO. */
object RoadSources {

    private const val POLICE = "https://www.astynomia.gr"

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

    // ---------- Police bulletin: find the newest one ----------

    /** Issue time from names like 21012026-kairika-12.30.pdf, ΠΙΝΑΚΑΣ-ΚΑΙΡΙΚΩΝ-ΦΑΙΝΟΜΕΝΩΝ-31-03-2026-08.30.pdf, kairika-06-11-2024.-18.30-1.pdf */
    fun issuedFromName(url: String): Long? {
        val name = java.net.URLDecoder.decode(url.substringAfterLast('/'), "UTF-8")
        val zone = com.polemarxos.faros.data.ATHENS
        Regex("(\\d{2})-(\\d{2})-(\\d{4})\\.?-(\\d{2})[.:](\\d{2})").find(name)?.destructured?.let { (d, m, y, h, mi) ->
            return runCatching { LocalDateTime.of(y.toInt(), m.toInt(), d.toInt(), h.toInt(), mi.toInt()).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        }
        Regex("(\\d{2})(\\d{2})(\\d{4})\\D+(\\d{2})[.:](\\d{2})").find(name)?.destructured?.let { (d, m, y, h, mi) ->
            return runCatching { LocalDateTime.of(y.toInt(), m.toInt(), d.toInt(), h.toInt(), mi.toInt()).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        }
        return null
    }

    /** PDF files of the police site's media library that look like weather bulletins, newest first. */
    fun parseMediaList(json: String): List<Pair<String, Long>> {
        val a = JSONArray(json)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val url = o.optString("source_url")
            if (!url.endsWith(".pdf", ignoreCase = true)) return@mapNotNull null
            val name = java.net.URLDecoder.decode(url.substringAfterLast('/'), "UTF-8").lowercase()
            if (!(name.contains("kairik") || name.contains("καιρικ") || name.contains("karika"))) return@mapNotNull null
            val time = issuedFromName(url) ?: runCatching {
                LocalDateTime.parse(o.optString("date")).atZone(com.polemarxos.faros.data.ATHENS).toInstant().toEpochMilli()
            }.getOrDefault(0L)
            url to time
        }.sortedByDescending { it.second }
    }

    /** Guessed names for today and yesterday, in the forms the police site has used. */
    fun guesses(today: LocalDate): List<String> {
        val out = ArrayList<String>()
        for (day in listOf(today, today.minusDays(1))) {
            val ym = "%04d/%02d".format(day.year, day.monthValue)
            val dmy = "%02d%02d%04d".format(day.dayOfMonth, day.monthValue, day.year)
            val d_m_y = "%02d-%02d-%04d".format(day.dayOfMonth, day.monthValue, day.year)
            for (t in listOf("18.30", "12.30", "08.30")) {
                out += "$POLICE/file/$ym/$dmy-kairika-$t.pdf"
                out += "$POLICE/file/$ym/" + URLEncoder.encode("ΠΙΝΑΚΑΣ-ΚΑΙΡΙΚΩΝ-ΦΑΙΝΟΜΕΝΩΝ-$d_m_y-$t.pdf", "UTF-8").replace("+", "%20")
            }
        }
        return out
    }

    /** The newest bulletin (URL, issue time), or null when none was found for the last two days. */
    fun findBulletin(): Pair<String, Long>? {
        for (q in listOf("kairika", "ΚΑΙΡΙΚΩΝ")) {
            val r = runCatching {
                parseMediaList(text("$POLICE/wp-json/wp/v2/media?search=${URLEncoder.encode(q, "UTF-8")}&per_page=10&orderby=date&order=desc&_fields=source_url,date"))
            }
            r.onFailure { DebugLog.add("roads: police media list \"$q\" → ${it.message}") }
            r.getOrNull()?.firstOrNull()?.let { DebugLog.add("roads: newest bulletin ${it.first.substringAfterLast('/')}"); return it }
        }
        val today = LocalDate.now(com.polemarxos.faros.data.ATHENS)
        for (u in guesses(today)) {
            val ok = runCatching {
                val c = URL(u).openConnection() as HttpURLConnection
                c.requestMethod = "HEAD"; c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("User-Agent", Http.UA)
                try { c.responseCode == 200 } finally { c.disconnect() }
            }.getOrDefault(false)
            if (ok) { DebugLog.add("roads: bulletin found by name ${u.substringAfterLast('/')}"); return u to (issuedFromName(u) ?: 0L) }
        }
        DebugLog.add("roads: no bulletin for today or yesterday")
        return null
    }

    /** Text of a PDF (pdfbox). */
    fun pdfText(pdf: ByteArray): String =
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf).use { doc -> com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc) }

    fun bulletin(): RoadBulletin? {
        val (url, issued) = findBulletin() ?: return null
        val notes = parseBulletin(pdfText(bytes(url)))
        DebugLog.add("roads: ${notes.size} notes (${notes.count { it.kind == RoadKind.CLOSED && !it.restored }} closed, ${notes.count { it.kind == RoadKind.CHAINS }} chains)")
        return RoadBulletin(url, issued, notes)
    }

    // ---------- Police bulletin: read it ----------

    private const val UP = "Α-ΩΆΈΉΊΌΎΏΪΫ"
    private val markers = listOf(
        "region" to Regex("(?:ΓΕ\\.\\s?Π\\.\\s?Α\\.\\s?Δ\\.|Γ\\.\\s?Α\\.\\s?Δ\\.\\s?Θ\\.?|Γ\\.\\s?Α\\.\\s?Δ\\.|ΓΕΝΙΚΗ\\s+(?:ΠΕΡΙΦ(?:ΕΡΕΙΑΚΗ|\\.)\\s?)?ΑΣΤΥΝ(?:ΟΜΙΚΗ|\\.)\\s?ΔΙΕΥΘΥΝΣΗ)((?:\\s+(?!Δ\\.\\s?Α\\.)[$UP&/.\\-]+(?=\\s|$))*)"),
        "dir" to Regex("Δ\\.\\s?Α\\.((?:\\s+(?!Δ\\.\\s?Α\\.)[$UP/.\\-]{2,}(?=\\s|$))+)"),
        "CLOSED" to Regex("Διακοπή\\s+κυκλοφορίας(?!\\s*[,.])|ΔΙΑΚΟΠΕΣ\\s+ΚΥΚΛΟΦΟΡΙΑΣ[$UP\\s΄'\\-&.,]*"),
        "FERRY" to Regex("Προσωρινή\\s+απαγόρευση\\s+απόπλου"),
        "BAN" to Regex("Προσωρινή\\s+απαγόρευση\\s+κυκλοφορίας"),
        "CHAINS" to Regex("Δυσχέρεια\\s+κυκλοφορίας(?:\\s*\\(απαιτούνται\\s+αντιολισθητικές\\s+αλυσίδες\\))?|[Α-Ω]΄?\\s*ΑΠΑΙΤΟΥΝΤΑΙ\\s+ΑΝΤΙΟΛΙΣΘΗΤΙΚΕΣ\\s+ΑΛΥΣΙΔΕΣ[$UP\\s΄'\\-&.,]*"),
        "OTHER" to Regex("Άλλες\\s+πληροφορίες(?:\\s*/\\s*Συμβάντα)?"),
    )

    fun parseBulletin(raw: String): List<RoadNote> {
        val text = raw.replace(Regex("Σελίδα\\s+\\d+\\s+από\\s+\\d+"), " ").replace(Regex("\\s+"), " ").trim()
        data class M(val type: String, val start: Int, val end: Int, val name: String)
        val found = markers.flatMap { (type, re) ->
            re.findAll(text).map { m -> M(type, m.range.first, m.range.last + 1, m.groupValues.getOrNull(1)?.trim().orEmpty()) }
        }.sortedWith(compareBy({ it.start }, { -it.end }))
        val ms = ArrayList<M>()
        for (m in found) if (ms.isEmpty() || m.start >= ms.last().end) ms += m

        val out = ArrayList<RoadNote>()
        var region = ""; var dir = ""; var kind: RoadKind? = null
        fun body(s: String) {
            val t = s.trim().trim('-', '–', ':', ' ')
            if (t.length < 4) return
            // Numbered items become separate notes.
            val items = t.split(Regex("(?:^|\\s)\\d{1,2}\\.\\s(?=\\S)")).map { it.trim() }.filter { it.length >= 4 }
            for (it in items) {
                val k = kind ?: if (it.contains("αλυσίδ", true)) RoadKind.CHAINS else RoadKind.OTHER
                val where = Directorates.find(dir) ?: Directorates.find(region)
                out += RoadNote(
                    region = region, directorate = dir, kind = if (k == RoadKind.OTHER && it.contains("αλυσίδ", true)) RoadKind.CHAINS else k,
                    text = it, restored = it.contains("ΑΠΟΚΑΤΑΣΤΑΣΗ") || it.contains("αποκαταστάθηκε", true) || it.contains("άρση", true) && it.contains("διακοπ", true),
                    lat = where?.first, lon = where?.second,
                )
            }
        }
        for ((i, m) in ms.withIndex()) {
            when (m.type) {
                "region" -> {
                    region = (m.name.ifEmpty { text.substring(m.start, m.end) }).trim()
                    // Thessaloniki / Attica regions are also the directorate.
                    dir = if (text.substring(m.start, m.end).replace(" ", "").startsWith("Γ.Α.Δ") || region.contains("ΑΤΤΙΚΗΣ") || region.contains("ΘΕΣΣΑΛΟΝΙΚΗΣ")) (if (region.replace(" ", "").startsWith("Γ.Α.Δ") || region.isEmpty()) "ΘΕΣΣΑΛΟΝΙΚΗΣ" else region) else ""
                    if (region.isEmpty()) region = text.substring(m.start, m.end).trim()
                    kind = null
                }
                "dir" -> { dir = m.name; kind = null }
                else -> kind = RoadKind.valueOf(m.type)
            }
            val next = ms.getOrNull(i + 1)?.start ?: text.length
            body(text.substring(m.end, next))
        }
        return out
    }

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

    /** Fresh image link (valid ~10 minutes) and player page for one webcam. */
    fun webcamImage(key: String, id: String): Pair<String?, String?> {
        val o = JSONObject(text("https://api.windy.com/webcams/api/v3/webcams/$id?include=images,urls&lang=el", mapOf("x-windy-api-key" to key)))
        val img = o.optJSONObject("images")?.optJSONObject("current")?.let { it.optString("preview").ifEmpty { it.optString("thumbnail") } }
        val urls = o.optJSONObject("urls")
        val page = urls?.optString("detail")?.ifEmpty { null } ?: urls?.optJSONObject("player")?.optString("day")?.ifEmpty { null }
        return img?.ifEmpty { null } to page
    }
}
