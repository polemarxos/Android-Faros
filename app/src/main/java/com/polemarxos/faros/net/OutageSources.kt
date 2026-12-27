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
 * Water cuts: EYDAP's list of water cuts in Attica (eydap.gr/DealWithIssue/LeaksUpdate).
 */
object OutageSources {
    const val DEDDIE = "https://siteapps.deddie.gr/Outages2Public/?Length=4"
    const val EYDAP = "https://www.eydap.gr/DealWithIssue/LeaksUpdate/"
    /** HEDNO's id of Attica: EYDAP is asked only when it is one of the user's prefectures. */
    const val ATTICA = 10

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
                place = (place?.name?.takeIf { Names.sameStem(it, title) } ?: Names.title(title)) + (sub?.let { " · " + Names.title(it) } ?: ""),
                where = streets, reason = "",
                emergency = Names.plain(head).contains("ΕΚΤΑΚΤ"),
                lat = place?.lat, lon = place?.lon,
            )
        }.distinctBy { it.id }
    }

    // ---------------- fetching ----------------

    suspend fun power(pref: PowerAreas.Pref): List<Outage> = withContext(Dispatchers.IO) {
        deddie(Http.get(DEDDIE, form = "PrefectureID=${pref.id}&MunicipalityID="), pref)
    }

    suspend fun water(places: List<Place>): List<Outage> = withContext(Dispatchers.IO) { eydap(Http.get(EYDAP), places) }

    /** Water cuts are only in Attica: EYDAP is asked when one of the user's places is there. */
    fun inAttica(prefs: List<PowerAreas.Pref>) = prefs.any { it.id == ATTICA }

    @Suppress("unused")
    fun nearestKm(o: Outage, places: List<LatLon>): Double? =
        if (o.lat == null || o.lon == null || places.isEmpty()) null else places.minOf { com.polemarxos.faros.data.Geo.km(it, o.lat, o.lon) }
}
