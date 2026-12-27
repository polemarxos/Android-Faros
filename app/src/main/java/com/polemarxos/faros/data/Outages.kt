package com.polemarxos.faros.data

import android.content.Context
import org.json.JSONArray
import java.text.Normalizer

/**
 * A planned power cut (HEDNO / ΔΕΔΔΗΕ) or a water cut (EYDAP / ΕΥΔΑΠ) — "Ηλεκτροδότηση / Υδροδότηση" in the app.
 * [from] is null when the cut is already running (EYDAP lists only cuts in progress); [to] is the
 * expected end, null when not given.
 */
data class Outage(
    val id: String,
    val water: Boolean,
    val from: Long?,
    val to: Long?,
    /** Municipality or area, as it is shown ("Αθήνα", "Παλαιό Φάληρο"). */
    val place: String,
    /** Streets ("Κιάφας από Ζωοδόχου Πηγής έως Ακαδημίας"). */
    val where: String,
    /** HEDNO's purpose ("Συντήρηση", "Κατασκευές"…), empty for water. */
    val reason: String,
    val emergency: Boolean,
    val lat: Double? = null,
    val lon: Double? = null,
    /** HEDNO's prefecture id (water: 0). */
    val prefecture: Int = 0,
    /** The point is on the street (the phone's geocoder found it), not only the municipality's centre. */
    val exact: Boolean = false,
) {
    /** Who announced it: HEDNO for power, EYDAP (Attica) or EYATH (Thessaloniki) for water. */
    val source: String get() = when (id.firstOrNull()) { 'y' -> "ΕΥΑΘ"; 'w' -> "ΕΥΔΑΠ"; else -> "ΔΕΔΔΗΕ" }

    fun running(now: Long) = (from == null || from <= now) && (to == null || to > now)
    fun over(now: Long) = to != null && to <= now
}

/** Greek names written in different ways (upper case, accents, genitive, Latin look-alike letters) compared by stem. */
object Names {
    fun plain(s: String): String {
        val n = Normalizer.normalize(s.uppercase(java.util.Locale.ROOT), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        val latin = "ABEZHIKMNOPTYXC"
        val greek = "ΑΒΕΖΗΙΚΜΝΟΡΤΥΧΣ"
        return n.map { c -> latin.indexOf(c).let { if (it >= 0) greek[it] else c } }.joinToString("").replace('Ϊ', 'Ι').replace('Ϋ', 'Υ')
    }

    /** Same words, each sharing its start (≥ 4 letters, all but the last 3 of the longer one): ΑΘΗΝΑΙΩΝ ~ ΑΘΗΝΑ, ΙΛΙΟΥ ~ ΙΛΙΟΝ, not ΒΟΥΛΙΑΓΜΕΝΗΣ ~ ΒΟΥΛΑ or ΑΛΙΜΟΥ ~ ΑΛΙΒΕΡΙ. */
    fun sameStem(a: String, b: String): Boolean {
        val ta = plain(a).split(Regex("[\\s.,-]+")).filter { it.isNotEmpty() }
        val tb = plain(b).split(Regex("[\\s.,-]+")).filter { it.isNotEmpty() }
        if (ta.isEmpty() || ta.size != tb.size) return false
        return ta.zip(tb).all { (x, y) ->
            val k = x.zip(y).takeWhile { it.first == it.second }.size
            k >= maxOf(4, maxOf(x.length, y.length) - 3)
        }
    }

    /** "ΠΑΛΑΙΟ ΦΑΛΗΡΟ" → "Παλαιο Φαληρο" (for names with no accented form known). */
    fun title(s: String): String = s.lowercase(java.util.Locale.forLanguageTag("el")).split(' ').joinToString(" ") { w ->
        w.replaceFirstChar { it.uppercase() }.let { if (it.endsWith('σ')) it.dropLast(1) + 'ς' else it }
    }
}

/** HEDNO's prefectures and municipalities with a map point (assets/power_areas.json, built by tools/power_areas.py). */
object PowerAreas {
    data class Muni(val id: Int, val name: String, val shown: String?, val lat: Double?, val lon: Double?)
    data class Pref(val id: Int, val name: String, val munis: List<Muni>)

    @Volatile private var all: List<Pref>? = null

    fun load(context: Context): List<Pref> = all ?: parse(context.assets.open("power_areas.json").bufferedReader().use { it.readText() }).also { all = it }

    fun setForTest(list: List<Pref>) { all = list }

    fun parse(json: String): List<Pref> {
        val a = JSONArray(json)
        return (0 until a.length()).map { i ->
            val p = a.getJSONObject(i)
            val m = p.getJSONArray("m")
            Pref(p.getInt("id"), p.getString("n"), (0 until m.length()).map { j ->
                val o = m.getJSONObject(j)
                Muni(o.getInt("id"), o.getString("n"), o.optString("d").ifBlank { null },
                    if (o.has("a")) o.getDouble("a") else null, if (o.has("o")) o.getDouble("o") else null)
            })
        }
    }

    /** Prefectures with a municipality within [km] of any of [places] (the nearest first), at most [max]. */
    fun near(prefs: List<Pref>, places: List<LatLon>, km: Double = 15.0, max: Int = 3): List<Pref> {
        if (places.isEmpty()) return emptyList()
        return prefs.mapNotNull { p ->
            val d = p.munis.filter { it.lat != null }.minOfOrNull { m -> places.minOf { Geo.km(it, m.lat!!, m.lon!!) } } ?: return@mapNotNull null
            if (d <= km) p to d else null
        }.sortedBy { it.second }.take(max).map { it.first }
    }

    /** The municipality named in an outage row ("ΑΘΗΝΑΙΩΝ", "ΠΑΛ.ΦΑΛΗΡΟΥ"). */
    fun find(p: Pref, name: String): Muni? {
        val n = Names.plain(name).trim()
        return p.munis.firstOrNull { Names.plain(it.name) == n }
            ?: p.munis.firstOrNull { it.name.substringAfterLast('/').let { s -> Names.plain(s) == n } }
            ?: p.munis.firstOrNull { Names.sameStem(it.name, n) }
    }
}
