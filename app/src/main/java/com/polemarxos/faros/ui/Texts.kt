package com.polemarxos.faros.ui

import android.content.Context
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hazard
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Quake
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.pow

/** Text helpers shared by the screens, the notifications and the widget. */
object Texts {
    fun mag(m: Double) = "%.1f".format(Locale.US, m)

    /** Rough distance at which a quake of this size is usually felt. */
    fun feltKm(m: Double): Double = 10.0.pow(0.43 * m - 0.1).coerceIn(15.0, 400.0)

    private val DIRS = intArrayOf(R.string.dir_n, R.string.dir_ne, R.string.dir_e, R.string.dir_se, R.string.dir_s, R.string.dir_sw, R.string.dir_w, R.string.dir_nw)

    fun direction(context: Context, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): String =
        context.getString(DIRS[Geo.octant(Geo.bearing(fromLat, fromLon, toLat, toLon))])

    /** "12 km ΝΔ of Zakynthos" */
    /** Earthquakes are described from the nearest well-known city: "87 km ΝΔ από Κω" (user's choice). */
    fun quakePlace(context: Context, q: Quake): String {
        val t = Geo.nearestCity(q.lat, q.lon) ?: return q.region
        val (town, km) = t
        if (km < 3) return town.name
        val name = if (context.resources.configuration.locales[0].language == "el") ACCUSATIVE[town.name] ?: town.name else town.name
        return context.getString(R.string.place_from, Geo.formatKm(km), direction(context, town.lat, town.lon, q.lat, q.lon), name)
    }

    /** "από …" takes the accusative in Greek; only the city names that change are listed. */
    private val ACCUSATIVE = mapOf(
        "Κως" to "Κω", "Ρόδος" to "Ρόδο", "Βόλος" to "Βόλο", "Πειραιάς" to "Πειραιά", "Κόρινθος" to "Κόρινθο",
        "Πύργος" to "Πύργο", "Άγιος Νικόλαος" to "Άγιο Νικόλαο",
    )

    fun land(context: Context, l: com.polemarxos.faros.net.Land): String = context.getString(
        when (l) {
            com.polemarxos.faros.net.Land.FOREST -> R.string.land_forest
            com.polemarxos.faros.net.Land.SCRUB -> R.string.land_scrub
            com.polemarxos.faros.net.Land.GRASS -> R.string.land_grass
            com.polemarxos.faros.net.Land.FARMLAND -> R.string.land_farmland
            com.polemarxos.faros.net.Land.OLIVES -> R.string.land_olives
            com.polemarxos.faros.net.Land.VINEYARD -> R.string.land_vineyard
            com.polemarxos.faros.net.Land.ORCHARD -> R.string.land_orchard
            com.polemarxos.faros.net.Land.HOMES -> R.string.land_homes
            com.polemarxos.faros.net.Land.INDUSTRY -> R.string.land_industry
            com.polemarxos.faros.net.Land.LANDFILL -> R.string.land_landfill
            com.polemarxos.faros.net.Land.WETLAND -> R.string.land_wetland
            com.polemarxos.faros.net.Land.BEACH -> R.string.land_beach
        }
    )

    /** "What is burning (likely): forest, scrub" — or the "not mapped" text when OpenStreetMap has nothing there. */
    fun landLine(context: Context, list: List<com.polemarxos.faros.net.Land>): String =
        if (list.isEmpty()) context.getString(R.string.fire_land_unknown)
        else context.getString(R.string.fire_land, list.joinToString(", ") { land(context, it) })

    fun townNear(context: Context, lat: Double, lon: Double): String {
        val t = Geo.nearestTown(lat, lon, 10.0) ?: return ""
        return if (t.second < 3) t.first.name else context.getString(R.string.near_town, t.first.name)
    }

    fun quakeDetail(context: Context, q: Quake, me: LatLon?): String {
        val parts = mutableListOf(
            context.getString(R.string.depth_km, q.depth.toInt()),
            clock(q.time),
        )
        if (me != null) parts += context.getString(R.string.from_you, Geo.formatKm(Geo.km(me, q.lat, q.lon)))
        return parts.joinToString(" · ")
    }

    /** One colour scale for earthquakes, in the list and on the map: <3 grey, 3–4 amber, 4–5 orange, 5+ red. */
    fun quakeColor(mag: Double): Int = when {
        mag >= 5 -> 0xFFD32F2F.toInt()
        mag >= 4 -> 0xFFE65100.toInt()
        mag >= 3 -> 0xFFC98A1A.toInt()
        else -> 0xFF78849A.toInt()
    }

    /** "πριν από 3 ώρες (01:48)"; the day is added when it was not today: "(21/12 11:42)". Greek time. */
    fun agoAt(context: Context, t: Long, now: Long): String {
        val z = Instant.ofEpochMilli(t).atZone(ATHENS)
        val today = Instant.ofEpochMilli(now).atZone(ATHENS).toLocalDate()
        val at = if (z.toLocalDate() == today) clock(t) else DateTimeFormatter.ofPattern("d/M HH:mm").format(z)
        return ago(context, t, now) + " (" + at + ")"
    }

    fun clock(t: Long): String = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(t).atZone(ATHENS))

    fun dayClock(t: Long): String = DateTimeFormatter.ofPattern("d/M HH:mm").format(Instant.ofEpochMilli(t).atZone(ATHENS))

    fun ago(context: Context, t: Long, now: Long): String {
        val min = ((now - t) / 60_000L).coerceAtLeast(0).toInt()
        val r = context.resources
        return when {
            min < 1 -> context.getString(R.string.just_now)
            min < 60 -> r.getQuantityString(R.plurals.ago_min, min, min)
            min < 48 * 60 -> r.getQuantityString(R.plurals.ago_hour, min / 60, min / 60)
            else -> r.getQuantityString(R.plurals.ago_day, min / 1440, min / 1440)
        }
    }

    fun period(context: Context, from: Long, to: Long): String =
        context.getString(R.string.period, dayClock(from), dayClock(to))

    fun level(context: Context, level: Int) = context.getString(
        when (level) { 4 -> R.string.level_red; 3 -> R.string.level_orange; else -> R.string.level_yellow }
    )

    /** Map colour for a snow cell: deeper snow is a stronger blue; only new snow expected is violet. */
    fun snowColor(c: com.polemarxos.faros.data.SnowCell): Int = when {
        c.depthCm >= 50 -> 0xE60D47A1.toInt()
        c.depthCm >= 20 -> 0xD91565C0.toInt()
        c.depthCm >= 5 -> 0xCC1E88E5.toInt()
        c.depthCm >= 1 -> 0xBF42A5F5.toInt()
        else -> 0xB37E57C2.toInt()
    }

    /** Fire power as text: "2,5 MW", "140 MW". */
    fun mw(v: Double): String = if (v < 10) "%.1f MW".format(java.util.Locale.getDefault(), v) else "%.0f MW".format(java.util.Locale.getDefault(), v)

    /** Small spots (chosen by the user, "E5a"): very light yellow at 2 MW → light amber at 9 MW. */
    private val SMALL_MW = doubleArrayOf(2.0, 5.0, 9.0)
    private val SMALL_COL = intArrayOf(0xFFFBE58A.toInt(), 0xFFF9D66B.toInt(), 0xFFF7C548.toInt())

    fun smallFireColor(mw: Double): Int = blend(mw, SMALL_MW, SMALL_COL)

    private fun blend(mw: Double, at: DoubleArray, col: IntArray): Int {
        if (mw <= at[0]) return col[0]
        for (i in 0 until at.size - 1) if (mw <= at[i + 1]) {
            val f = (kotlin.math.ln(mw / at[i]) / kotlin.math.ln(at[i + 1] / at[i])).toFloat()
            return androidx.core.graphics.ColorUtils.blendARGB(col[i], col[i + 1], f)
        }
        return col.last()
    }
    private val FIRE_MW = doubleArrayOf(10.0, 25.0, 50.0, 100.0, 300.0)
    private val FIRE_COL = intArrayOf(0xFFFB8C00.toInt(), 0xFFF4511E.toInt(), 0xFFE53935.toInt(), 0xFFC62828.toInt(), 0xFF8E0000.toInt())

    /** Colour of a strong fire by power: 10 MW orange → 25 → 50 → 100 → 300+ MW deep red, blended on a log scale. */
    fun fireColor(mw: Double): Int = blend(mw, FIRE_MW, FIRE_COL)

    /** Icon colour for a fire group: light yellow scale when small, orange → deep red when strong. */
    fun fireColor(mw: Double, strong: Boolean): Int = if (strong) fireColor(mw) else smallFireColor(mw)

    /** Map dot size (with a white flame inside): small spots 22, strong ones 24 (10 MW) up to 36 (300 MW+). */
    fun fireDot(mw: Double, strong: Boolean): Float = if (!strong) 22f
        else (24 + 12 * (kotlin.math.log10(mw.coerceAtLeast(10.0) / 10.0) / kotlin.math.log10(30.0))).toFloat().coerceIn(24f, 36f)

    fun levelColor(level: Int): Int = when (level) { 4 -> 0xFFD32F2F.toInt(); 3 -> 0xFFF57C00.toInt(); else -> 0xFFFBC02D.toInt() }

    fun hazard(context: Context, h: Hazard) = context.getString(
        when (h) {
            Hazard.RAIN -> R.string.hz_rain
            Hazard.FLOOD -> R.string.hz_flood
            Hazard.THUNDER -> R.string.hz_thunder
            Hazard.SNOW -> R.string.hz_snow
            Hazard.WIND -> R.string.hz_wind
            Hazard.HEAT -> R.string.hz_heat
            Hazard.COLD -> R.string.hz_cold
            Hazard.FOG -> R.string.hz_fog
            Hazard.FIRE -> R.string.hz_fire
            Hazard.COAST -> R.string.hz_coast
            Hazard.OTHER -> R.string.hz_other
        }
    )

    /** "Δευτέρα 21/12" or "21/12 – 22/12" (the end is exclusive). */
    fun strikeDays(context: Context, s: com.polemarxos.faros.data.Strike): String {
        val loc = context.resources.configuration.locales[0]
        val a = Instant.ofEpochMilli(s.from).atZone(ATHENS)
        val b = Instant.ofEpochMilli(s.to - 1).atZone(ATHENS)
        val day = DateTimeFormatter.ofPattern("EEEE d/M", loc)
        return if (a.toLocalDate() == b.toLocalDate()) day.format(a).replaceFirstChar { it.uppercase(loc) }
        else day.format(a).replaceFirstChar { it.uppercase(loc) } + " – " + day.format(b)
    }

    /** Power: "Αύριο 08:00–10:30", "Σήμερα 08:00–12:00", "Τετάρτη 30/12 08:00–14:00". Water: "έως 15:00 (εκτίμηση)". */
    fun outageTime(context: Context, o: com.polemarxos.faros.data.Outage, now: Long): String {
        val loc = context.resources.configuration.locales[0]
        val today = Instant.ofEpochMilli(now).atZone(ATHENS).toLocalDate()
        fun day(t: Long): String {
            val d = Instant.ofEpochMilli(t).atZone(ATHENS).toLocalDate()
            return when (d) {
                today -> context.getString(R.string.today)
                today.plusDays(1) -> context.getString(R.string.tomorrow)
                else -> DateTimeFormatter.ofPattern("EEEE d/M", loc).format(d).replaceFirstChar { it.uppercase(loc) }
            }
        }
        val from = o.from
        val to = o.to
        return when {
            from != null && to != null -> day(from) + " " + clock(from) + "–" + clock(to) +
                if (Instant.ofEpochMilli(to).atZone(ATHENS).toLocalDate() != Instant.ofEpochMilli(from).atZone(ATHENS).toLocalDate()) " (" + day(to) + ")" else ""
            from != null -> day(from) + " " + clock(from)
            to != null -> context.getString(R.string.outage_until_est, clock(to)).let { if (Instant.ofEpochMilli(to).atZone(ATHENS).toLocalDate() == today) it else day(to) + " " + it }
            else -> context.getString(R.string.outage_no_end)
        }
    }

    /** Notification title: "Αύριο 08:00–10:30 χωρίς ρεύμα", "Χωρίς νερό · Ίλιον". */
    fun outageTitle(context: Context, o: com.polemarxos.faros.data.Outage, now: Long): String =
        if (o.water) context.getString(R.string.n_outage_water, o.place)
        else context.getString(R.string.n_outage_power, outageTime(context, o, now))

    fun isGreek(context: Context): Boolean = context.resources.configuration.locales[0].language == "el"

    fun mapsLink(lat: Double, lon: Double) = "https://maps.google.com/?q=%.5f,%.5f".format(Locale.US, lat, lon)
}
