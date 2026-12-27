package com.polemarxos.faros.net

import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Names
import com.polemarxos.faros.data.Outage
import com.polemarxos.faros.data.PowerAreas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Power cuts: HEDNO's public list of planned outages (siteapps.deddie.gr/Outages2Public), one prefecture per request.
 * Water cuts: EYDAP's list of water cuts in Attica (eydap.gr/DealWithIssue/LeaksUpdate) and EYATH's in Thessaloniki
 * (the JSON its customer portal portal.eyath.gr/#/guest/damages reads).
 */
object OutageSources {
    const val DEDDIE = "https://siteapps.deddie.gr/Outages2Public/?Length=4"
    const val EYDAP = "https://www.eydap.gr/DealWithIssue/LeaksUpdate/"
    const val EYATH = "https://gateway.portal.eyath.gr/api/damage/public"
    /** HEDNO's ids of Attica and Thessaloniki: EYDAP / EYATH are asked only when one of them is a user's prefecture. */
    const val ATTICA = 10
    const val THESSALONIKI = 23

    /** A place with a known point, to put water cuts on the map ("Ίλιον", "Πατήσια"). */
    data class Place(val name: String, val lat: Double, val lon: Double)

    private fun text(html: String) = android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
    private fun clean(s: String) = s.replace('\u00a0', ' ').replace(Regex("[ \\t]+"), " ").trim()

    // ---------------- HEDNO ----------------

    private val DATE = DateTimeFormatter.ofPattern("d/M/yyyy H:mm:ss")

    /** "28/12/2026 8:00:00 πμ" → epoch ms (Athens). πμ = am, μμ = pm. */
    fun deddieTime(s: String): Long? {
        val m = Regex("""(\d{1,2}/\d{1,2}/\d{4}\s+\d{1,2}:\d{2}:\d{2})\s*(πμ|μμ|ΠΜ|ΜΜ|AM|PM|am|pm)?""").find(s.trim()) ?: return null
        var t = runCatching { LocalDateTime.parse(m.groupValues[1].replace(Regex("\\s+"), " "), DATE) }.getOrNull() ?: return null
        val pm = m.groupValues[2].lowercase().let { it == "μμ" || it == "pm" }
        val am = m.groupValues[2].lowercase().let { it == "πμ" || it == "am" }
        if (pm && t.hour < 12) t = t.plusHours(12)
        if (am && t.hour == 12) t = t.minusHours(12)
        return t.atZone(ATHENS).toInstant().toEpochMilli()
    }

    /** "Μονά/Ζυγά οδός:ΚΙΑΦΑΣ απο κάθετο: ΖΩΟΔ. ΠΗΓΗΣ έως κάθετο: ΑΚΑΔΗΜΙΑΣ από: 08:00 πμ έως: 10:30 πμ" → "ΚΙΑΦΑΣ από ΖΩΟΔ. ΠΗΓΗΣ έως ΑΚΑΔΗΜΙΑΣ". */
    fun deddieWhere(s: String): String = s.split('\n').map { line ->
        clean(line)
            .replace(Regex("""\s*από:\s*\d{1,2}:\d{2}.*$"""), "")
            .replace(Regex("""^(Μονά/Ζυγά|Μονά|Ζυγά)\s*"""), "")
            .replace(Regex("""^οδός:\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*απ[οό] κάθετο:\s*""", RegexOption.IGNORE_CASE), " από ")
            .replace(Regex("""\s*έως κάθετο:\s*""", RegexOption.IGNORE_CASE), " έως ")
            .trim()
    }.filter { it.isNotEmpty() }.distinct().joinToString("\n")

    /** The rows of one prefecture's table. Municipality points come from [pref] when it is known. */
    fun deddie(html: String, pref: PowerAreas.Pref?): List<Outage> {
        val table = html.substringAfter("tblOutages", "")
        return Regex("""<tr[^>]*>(.*?)</tr>""", RegexOption.DOT_MATCHES_ALL).findAll(table).mapNotNull { r ->
            val c = Regex("""<td[^>]*>(.*?)</td>""", RegexOption.DOT_MATCHES_ALL).findAll(r.groupValues[1])
                .map { clean(text(it.groupValues[1].replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")).replace(Regex(" *\n *"), "\n")) }.toList()
            if (c.size < 6) return@mapNotNull null
            val from = deddieTime(c[0]) ?: return@mapNotNull null
            val to = deddieTime(c[1])
            val muni = pref?.let { PowerAreas.find(it, c[2]) }
            val where = deddieWhere(c[3])
            Outage(
                id = "p" + "${c[0]}|${c[1]}|${c[2]}|$where".hashCode().toUInt().toString(36),
                water = false, from = from, to = to,
                place = muni?.shown ?: Names.title(c[2]),
                where = where, reason = c[5], emergency = false,
                lat = muni?.lat, lon = muni?.lon, prefecture = pref?.id ?: 0,
            )
        }.distinctBy { it.id }.toList()
    }

    // ---------------- EYDAP ----------------

    private val TIME = Regex("""(\d{1,2})[:.](\d{2})\s*(πμ|μμ|π\.μ\.|μ\.μ\.)?""")

    private fun clock(m: MatchResult): Pair<Int, Int> {
        var h = m.groupValues[1].toInt()
        val p = m.groupValues[3].replace(".", "")
        if (p == "μμ" && h < 12) h += 12
        if (p == "πμ" && h == 12) h = 0
        return h to m.groupValues[2].toInt()
    }

    /** One place from EYDAP's "(ΑΘΗΝΑ, ΠΑΤΗΣΙΑ)" or the block title "ΑΘΗΝΑ": the most precise one with a known point. */
    fun waterPlace(title: String, parts: List<String>, places: List<Place>): Place? {
        for (n in parts.reversed() + title) {
            val p = places.firstOrNull { Names.plain(it.name) == Names.plain(n) } ?: places.firstOrNull { Names.sameStem(it.name, n) }
            if (p != null) return p
        }
        return null
    }

    private fun accented(name: String, places: List<Place>): String =
        (places.firstOrNull { Names.plain(it.name) == Names.plain(name) } ?: places.firstOrNull { Names.sameStem(it.name, name) })?.name ?: Names.title(name)

    fun eydap(html: String, places: List<Place>): List<Outage> {
        val blocks = html.split("class=\"damageTitle\">").drop(1)
        return blocks.mapNotNull { b ->
            val title = clean(text(b.substringBefore("</div>")))
            val date = Regex("""class="date">\s*(\d{1,2})/(\d{1,2})/(\d{4})""").find(b)?.destructured?.let { (d, m, y) -> LocalDate.of(y.toInt(), m.toInt(), d.toInt()) } ?: return@mapNotNull null
            val head = Regex("""class="tlt">\s*<a[^>]*title="([^"]*)"""").find(b)?.groupValues?.get(1)?.let { clean(text(it)) }.orEmpty()
            val txt = clean(text(Regex("""class="txt">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1).orEmpty()))
            val note = clean(text(Regex("""<div id="div_\d+"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1).orEmpty()))
            val inBrackets = Regex("""^\(([^)]*)\)\s*""").find(txt)
            val parts = inBrackets?.groupValues?.get(1)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            val streets = (if (inBrackets != null) txt.substring(inBrackets.range.last + 1) else txt).trim()
            val times = TIME.findAll(note).map { clock(it) }.toList()
            fun at(hm: Pair<Int, Int>) = date.atTime(hm.first % 24, hm.second).atZone(ATHENS).toInstant().toEpochMilli()
            val from = if (times.size >= 2) at(times[0]) else null
            val to = when {
                times.size >= 2 -> at(times[1]).let { t -> if (from != null && t <= from) t + 24 * 3600_000L else t }
                times.size == 1 -> at(times[0])
                else -> null
            }
            val place = waterPlace(title, parts, places)
            val sub = parts.lastOrNull()?.takeIf { parts.size > 1 && !Names.sameStem(it, title) }
            Outage(
                id = "w" + "$date|$title|$txt".hashCode().toUInt().toString(36),
                water = true, from = from, to = to,
                // Accented names from the known places ("ΑΘΗΝΑ, ΑΜΠΕΛΟΚΗΠΟΙ" → "Αθήνα · Αμπελόκηποι"), else plain title case.
                place = accented(title, places) + (sub?.let { " · " + accented(it, places) } ?: ""),
                where = streets, reason = "",
                emergency = Names.plain(head).contains("ΕΚΤΑΚΤ"),
                lat = place?.lat, lon = place?.lon,
            )
        }.distinctBy { it.id }
    }

    // ---------------- EYATH ----------------

    /** EYATH writes Athens local time with a "Z" ("2026-12-27T12:00:00.000Z" for "έως τις 12:00"), so the Z is ignored. */
    fun eyathTime(s: String?): Long? {
        if (s.isNullOrBlank() || s == "null") return null
        return runCatching { LocalDateTime.parse(s.substringBefore('.').removeSuffix("Z").take(19)).atZone(ATHENS).toInstant().toEpochMilli() }.getOrNull()
    }

    /** " ΔΙΑΚΟΠΗ ΥΔΡΟΔΟΤΗΣΗΣ // ΟΔΟΣ ΧΟΥΡΜΟΥΖΗ ΜΙΧΑΗΛ // ΠΑΡΑΚΕΙΜΕΝΕΣ ΟΔΟΙ // ΑΠΟΚΑΤΑΣΤΑΣΗ ΕΩΣ ΤΙΣ 12:00" → "ΧΟΥΡΜΟΥΖΗ ΜΙΧΑΗΛ και παρακείμενες οδοί". */
    fun eyathWhere(s: String): String {
        val parts = s.split("//").map { clean(it) }.filter { it.isNotEmpty() }
            .filterNot { p -> Names.plain(p).let { it.startsWith("ΔΙΑΚΟΠΗ ΥΔΡΟΔΟΤΗΣΗΣ") || it.startsWith("ΑΠΟΚΑΤΑΣΤΑΣΗ") || it.startsWith("ΕΚΤΙΜΩΜΕΝ") } }
            .map { it.replace(Regex("""^(ΟΔΟΣ|ΟΔΟΙ|ΟΔ\.)\s+"""), "") }
        val near = parts.filter { Names.plain(it).startsWith("ΠΑΡΑΚΕΙΜΕΝ") }
        val streets = parts - near.toSet()
        return streets.joinToString(", ") + if (near.isNotEmpty()) " και παρακείμενες οδοί" else ""
    }

    fun eyath(json: String, places: List<Place>): List<Outage> {
        val a = org.json.JSONArray(json)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            if (Names.plain(o.optString("statusName")).contains("ΟΛΟΚΛΗΡ")) return@mapNotNull null   // finished
            val muni = clean(o.optString("municipalName"))
            val desc = o.optString("externalDescription")
            val from = eyathTime(o.optString("estimateDateFrom"))
            val to = eyathTime(o.optString("estimateDateTo"))
            val place = waterPlace(muni, emptyList(), places)
            Outage(
                id = "y" + "${o.optString("publicationDate")}|$muni|$desc".hashCode().toUInt().toString(36),
                water = true, from = from, to = to,
                place = accented(muni, places),
                where = eyathWhere(desc), reason = "",
                emergency = o.optInt("scheduledValue", 0) == 0 || Names.plain(o.optString("scheduledName")).contains("ΕΚΤΑΚΤ"),
                lat = place?.lat, lon = place?.lon,
            )
        }.distinctBy { it.id }
    }

    // ---------------- fetching ----------------

    /** HEDNO shows 8 cuts a page; the other pages come from OutagesPartial?page=N (Attica often has 9 or more). */
    const val PAGE = "https://siteapps.deddie.gr/Outages2Public/Home/OutagesPartial?page=%d&municipalityID=&prefectureID=%d"
    const val MAX_PAGES = 20

    /** The last page number in the table's pager (1 when there is no pager). */
    fun deddiePages(html: String): Int =
        Regex("""OutagesPartial\?page=(\d+)""").findAll(html).maxOfOrNull { it.groupValues[1].toInt() }?.coerceAtLeast(1) ?: 1

    suspend fun power(pref: PowerAreas.Pref): List<Outage> = withContext(Dispatchers.IO) {
        val first = Http.get(DEDDIE, form = "PrefectureID=${pref.id}&MunicipalityID=")
        val pages = deddiePages(first).coerceAtMost(MAX_PAGES)
        val rest = (2..pages).flatMap { n ->
            runCatching { deddie(Http.get(PAGE.format(n, pref.id), form = "X-Requested-With=XMLHttpRequest"), pref) }
                .onFailure { com.polemarxos.faros.data.DebugLog.error("power ${pref.name} page $n", it) }.getOrDefault(emptyList())
        }
        (deddie(first, pref) + rest).distinctBy { it.id }
    }

    suspend fun water(places: List<Place>): List<Outage> = withContext(Dispatchers.IO) { eydap(Http.get(EYDAP), places) }

    suspend fun waterThessaloniki(places: List<Place>): List<Outage> = withContext(Dispatchers.IO) { eyath(Http.get(EYATH), places) }

    /** EYDAP is asked when one of the user's places is in Attica, EYATH when one is in Thessaloniki. */
    fun inAttica(prefs: List<PowerAreas.Pref>) = prefs.any { it.id == ATTICA }
    fun inThessaloniki(prefs: List<PowerAreas.Pref>) = prefs.any { it.id == THESSALONIKI }

    @Suppress("unused")
    fun nearestKm(o: Outage, places: List<LatLon>): Double? =
        if (o.lat == null || o.lon == null || places.isEmpty()) null else places.minOf { com.polemarxos.faros.data.Geo.km(it, o.lat, o.lon) }
}
