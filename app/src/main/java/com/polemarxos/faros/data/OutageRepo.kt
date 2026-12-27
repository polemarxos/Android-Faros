package com.polemarxos.faros.data

import android.content.Context
import android.location.Geocoder
import com.polemarxos.faros.net.OutageSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Which cuts concern the user, which deserve a notification (pure, unit tested), and loading them. */
object OutageLogic {
    /** Cuts are listed within this distance of you or one of your areas. */
    const val LIST_KM = 30.0
    /** A notification when the cut's point (street) is this close to you or one of your areas… */
    const val ALERT_KM = 1.5
    /** …or this close when only its municipality is known. */
    const val ALERT_KM_TOWN = 3.0
    /** Power: first notification up to 20 hours before (the evening before a morning cut), a reminder 2 hours before. */
    const val FIRST_MS = 20 * 3600_000L
    const val REMIND_MS = 2 * 3600_000L

    /** HEDNO prefectures of your places: the one of the nearest pharmacy area to each place, and any with a municipality within 10 km. */
    fun prefectures(prefs: List<PowerAreas.Pref>, areaPoints: List<PharmacyAreas.Point>, places: List<LatLon>): List<PowerAreas.Pref> {
        val byArea = places.mapNotNull { p -> areaPoints.minByOrNull { Geo.km(p, it.lat, it.lon) }?.area?.prefecture }
            .mapNotNull { pe -> prefs.firstOrNull { Names.sameStem(it.name, pe) } }
        return (byArea + PowerAreas.near(prefs, places, 10.0)).distinctBy { it.id }.take(3)
    }

    fun km(o: Outage, places: List<LatLon>): Double? =
        if (o.lat == null || o.lon == null || places.isEmpty()) null else places.minOf { Geo.km(it, o.lat, o.lon) }

    /** What the list shows: not over, near your places (or without a point yet), running ones first, then by start. */
    fun shown(list: List<Outage>, places: List<LatLon>, now: Long): List<Outage> =
        list.filter { !it.over(now) && (km(it, places)?.let { d -> d <= LIST_KM } ?: true) }
            .sortedWith(compareBy<Outage>({ !it.running(now) }, { it.from ?: 0L }, { km(it, places) ?: 999.0 }))

    fun concerns(o: Outage, places: List<LatLon>, exact: Boolean): Boolean =
        km(o, places)?.let { it <= if (exact) ALERT_KM else ALERT_KM_TOWN } ?: false

    data class Alert(val outage: Outage, val reminder: Boolean)

    /**
     * Power: once up to [FIRST_MS] before the start, and a reminder [REMIND_MS] before (not both in one go; a cut
     * already running when first seen gets nothing). Water: once, when it shows up and is not over.
     * [seen] is updated with what was decided.
     */
    fun pick(list: List<Outage>, s: Settings, places: List<LatLon>, now: Long, seen: MutableSet<String>): List<Alert> {
        val out = ArrayList<Alert>()
        for (o in list) {
            if (o.over(now) || !concerns(o, places, o.exact)) continue
            if (o.water) {
                if (!s.waterAlerts || "n" + o.id in seen) continue
                seen += "n" + o.id
                out += Alert(o, false)
            } else {
                if (!s.powerAlerts) continue
                val from = o.from ?: continue
                val left = from - now
                if (left <= 0) { seen += "n" + o.id; seen += "r" + o.id; continue }
                val first = "n" + o.id !in seen && left <= FIRST_MS
                if (first) { seen += "n" + o.id; out += Alert(o, false) }
                if (left <= REMIND_MS && "r" + o.id !in seen) {
                    seen += "r" + o.id
                    if (!first) out += Alert(o, true)
                }
            }
        }
        return out
    }
}

/** Loads the cuts for your places, with map points from the bundled list and the phone's geocoder. */
object OutageRepo {
    /** You and your hand-picked areas (and the area found for you). */
    fun places(context: Context, s: Settings, me: LatLon?): List<LatLon> {
        val points = PharmacyAreas.load(context)
        val mine = s.areas.mapNotNull { a -> points.firstOrNull { it.area.slug == a.slug }?.let { LatLon(it.lat, it.lon) } }
        return listOfNotNull(me) + mine
    }

    /** Places to put water cuts on ("Ίλιον", "Πατήσια", "Καλαμαριά"): the pharmacy areas of the prefecture ("Αθήνα - Άνω Πατήσια" → both names). */
    fun waterPlaces(context: Context, prefecture: String = "ΑΤΤΙΚΗΣ"): List<OutageSources.Place> =
        PharmacyAreas.load(context).filter { Names.sameStem(it.area.prefecture, prefecture) }.flatMap { p ->
            p.area.name.split(" - ").map { OutageSources.Place(it.trim(), p.lat, p.lon) }.let { names ->
                if (names.size > 1) names.drop(1) + OutageSources.Place(names.last().name.removePrefix("Άνω ").removePrefix("Κάτω "), p.lat, p.lon) else names
            }
        }.distinctBy { it.name }

    suspend fun load(context: Context, s: Settings, places: List<LatLon>): List<Outage> = withContext(Dispatchers.IO) {
        val prefs = OutageLogic.prefectures(PowerAreas.load(context), PharmacyAreas.load(context), places)
        DebugLog.add("outages: prefectures ${prefs.joinToString { it.name }}")
        var failed = 0
        val power = prefs.flatMap { p -> runCatching { com.polemarxos.faros.net.OutageSources.power(p) }.onFailure { failed++; DebugLog.error("power ${p.name}", it) }.getOrDefault(emptyList()) }
        val water = (if (OutageSources.inAttica(prefs)) runCatching { OutageSources.water(waterPlaces(context)) }.onFailure { failed++; DebugLog.error("water EYDAP", it) }.getOrDefault(emptyList()) else emptyList()) +
            (if (OutageSources.inThessaloniki(prefs)) runCatching { OutageSources.waterThessaloniki(waterPlaces(context, "ΘΕΣΣΑΛΟΝΙΚΗΣ")) }.onFailure { failed++; DebugLog.error("water EYATH", it) }.getOrDefault(emptyList()) else emptyList())
        if (failed > 0 && power.isEmpty() && water.isEmpty()) throw java.io.IOException("outages: no answer")
        val placed = locate(context, power + water, prefs, places)
        DebugLog.add("outages: ${power.size} power, ${water.size} water, ${placed.count { it.lat != null }} on the map, ${placed.count { it.exact }} on their street")
        placed
    }

    // ---------------- map points ----------------

    private fun prefName(prefs: List<PowerAreas.Pref>, id: Int) = prefs.firstOrNull { it.id == id }?.name?.let { Names.title(it) }.orEmpty()

    /** Municipality point when missing, then the street (for cuts near your places), each asked once and kept. */
    private fun locate(context: Context, list: List<Outage>, prefs: List<PowerAreas.Pref>, places: List<LatLon>): List<Outage> {
        var asked = 0
        return list.map { o0 ->
            var o = o0
            if (o.lat == null && asked < 20) {
                val q = (if (o.water) o.place.substringBefore(" · ") else "Δήμος " + o.place) + ", " + (if (o.water) (if (o.source == "ΕΥΑΘ") "Θεσσαλονίκη" else "Αττική") else prefName(prefs, o.prefecture)) + ", Ελλάδα"
                if (Cache.geo(q) == null) asked++
                geocode(context, q, null)?.let { o = o.copy(lat = it.lat, lon = it.lon) }
            }
            val near = OutageLogic.km(o, places)?.let { it <= OutageLogic.LIST_KM } ?: false
            if (near && asked < 30) {
                streetQuery(o)?.let { q ->
                    if (Cache.geo(q) == null) asked++
                    val town = if (o.lat != null) LatLon(o.lat!!, o.lon!!) else null
                    geocode(context, q, town)?.let { p -> o = o.copy(lat = p.lat, lon = p.lon, exact = true) }
                }
            }
            o
        }
    }

    /** "ΚΙΑΦΑΣ από … έως …" → "ΚΙΑΦΑΣ, Αθήνα"; "Τροίας και Κώ" → "Τροίας & Κώ, Αθήνα". */
    fun streetQuery(o: Outage): String? {
        val town = o.place.substringBefore(" · ")
        val first = o.where.lineSequence().firstOrNull()?.trim().orEmpty()
        // HEDNO sometimes writes free text ("ΕΠΗΡΕΑΖΟΝΤΑΙ ΟΙ ΠΑΡΟΧΕΣ ΣΤΗΝ ΟΔΟ …"): no street to look for, the municipality stays.
        if (first.isEmpty() || Names.plain(first).startsWith("ΕΠΗΡΕΑΖ")) return null
        val street = if (o.source == "ΕΥΑΘ") first.substringBefore(",").substringBefore(" και παρακείμενες").trim()
            else if (o.water) first.split(Regex("\\s+και\\s+")).take(2).joinToString(" & ")
            else first.substringBefore(" από ").substringBefore(",").trim()
        if (street.length < 3) return null
        return "$street, $town"
    }

    /** The phone's geocoder, answers kept in [Cache] (also "not found"). Near [town] when given (within 8 km). */
    @Suppress("DEPRECATION")
    private fun geocode(context: Context, query: String, town: LatLon?): LatLon? {
        Cache.geo(query)?.let { v -> return v.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 }?.let { LatLon(it[0], it[1]) } }
        if (!Geocoder.isPresent()) return null
        val g = Geocoder(context, Locale.forLanguageTag("el-GR"))
        val found = runCatching {
            if (town != null) g.getFromLocationName(query, 1, town.lat - 0.08, town.lon - 0.1, town.lat + 0.08, town.lon + 0.1)
            else g.getFromLocationName(query, 1)
        }.onFailure { DebugLog.error("geocoder", it) }
        // A failed lookup (no network) is not kept, so it is asked again next time; "nothing found" is.
        if (found.isFailure) return null
        val p = found.getOrNull()?.firstOrNull()?.let { LatLon(it.latitude, it.longitude) }
            ?.takeIf { Geo.inBox(it.lat, it.lon) && (town == null || Geo.km(town, it.lat, it.lon) <= 8.0) }
        Cache.setGeo(query, p?.let { "%.5f,%.5f".format(Locale.US, it.lat, it.lon) } ?: "")
        return p
    }
}
