package com.polemarxos.faros.beach

import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.LatLon

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One Blue Flag beach (bundled list, Greek and English names). */
data class Beach(
    val id: String,
    val el: String,
    val en: String,
    /** Municipality in the genitive, e.g. "Κασσάνδρας" → "Δήμος Κασσάνδρας". */
    val dm: String,
    val dmEn: String,
    /** Regional unit, e.g. "Χαλκιδική". */
    val pe: String,
    val peEn: String,
    val lat: Double,
    val lon: Double,
    /** Direction from the beach out to sea (degrees), from Natural Earth; null when unknown. */
    val face: Int? = null,
) {
    fun name(greek: Boolean) = if (greek) el else en
    fun area(greek: Boolean) = if (greek) pe else peEn
    fun municipality(greek: Boolean) = if (greek) "Δήμος $dm" else "Municipality of $dmEn"
    val pageUrl get() = "https://www.blueflag.global/show-site?siteId=" + id.removePrefix("BF")
}

/** Weather for one hour at a beach. Wind in km/h, temperatures in °C, waves in m. */
data class BeachHour(
    val time: Long,
    val wind: Double,
    val gust: Double,
    val dir: Int,
    val temp: Double,
    val code: Int,
    val wave: Double? = null,
    val sea: Double? = null,
) {
    val bf get() = Beaufort.of(wind)
    val gustBf get() = Beaufort.of(gust)
}

/** Hourly forecast for one weather point (several nearby beaches share one). */
data class Forecast(val hours: List<BeachHour>) {
    /** The hour that contains [t] (or the nearest one). */
    fun at(t: Long): BeachHour? {
        if (hours.isEmpty()) return null
        val i = hours.indexOfLast { it.time <= t }
        return if (i < 0) hours.first() else hours[i]
    }
}

object Beaufort {
    /** Upper limits in km/h (exclusive) of Beaufort 0..11; 118 km/h and above is 12. */
    private val limits = doubleArrayOf(1.0, 6.0, 12.0, 20.0, 29.0, 39.0, 50.0, 62.0, 75.0, 89.0, 103.0, 118.0)

    fun of(kmh: Double): Int {
        for (i in limits.indices) if (kmh < limits[i]) return i
        return 12
    }

    private val el = listOf("Άπνοια", "Υποπνέων", "Ασθενής", "Λεπτός", "Μέτριος", "Λαμπρός", "Ισχυρός",
        "Σφοδρός", "Ορμητικός", "Θυελλώδης", "Ισχυρά θυελλώδης", "Βίαιος", "Τυφώνας")
    private val en = listOf("Calm", "Light air", "Light breeze", "Gentle breeze", "Moderate breeze", "Fresh breeze",
        "Strong breeze", "Near gale", "Gale", "Strong gale", "Storm", "Violent storm", "Hurricane")

    fun name(bf: Int, greek: Boolean) = (if (greek) el else en)[bf.coerceIn(0, 12)]

    /** What the sea is like for swimming. */
    fun sea(bf: Int, greek: Boolean): String = when {
        bf <= 1 -> if (greek) "Λάδι" else "Glassy"
        bf == 2 -> if (greek) "Ήρεμη" else "Calm"
        bf == 3 -> if (greek) "Λίγος κυματισμός" else "Small ripples"
        bf == 4 -> if (greek) "Κυματισμός" else "Choppy"
        bf == 5 -> if (greek) "Κύμα" else "Wavy"
        else -> if (greek) "Φουρτούνα" else "Rough"
    }
}

object Compass {
    private val el = listOf("Β", "ΒΑ", "Α", "ΝΑ", "Ν", "ΝΔ", "Δ", "ΒΔ")
    private val en = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    private val names = listOf("Τραμουντάνα", "Γρέγος", "Λεβάντες", "Σορόκος", "Όστρια", "Γαρμπής", "Πουνέντες", "Μαΐστρος")

    fun index(deg: Int) = (((deg % 360) + 360) % 360 + 22) / 45 % 8
    fun short(deg: Int, greek: Boolean) = (if (greek) el else en)[index(deg)]
    /** Greek sailors' name of the wind, e.g. "Μαΐστρος". */
    fun windName(deg: Int) = names[index(deg)]
}

/** WMO weather codes as a small set of kinds. */
enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, RAIN, SNOW, STORM;
    companion object {
        fun of(code: Int) = when (code) {
            0, 1 -> CLEAR
            2 -> PARTLY
            3 -> CLOUDY
            45, 48 -> FOG
            in 51..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> STORM
            else -> CLOUDY
        }
    }
}

object BeachGeo {
    fun km(a: LatLon, lat: Double, lon: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat - a.lat)
        val dLon = Math.toRadians(lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(lat)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }

    fun distText(km: Double): String = when {
        km < 1 -> "${(km * 1000).roundToInt()} m"
        km < 10 -> String.format(java.util.Locale.ROOT, "%.1f km", km)
        else -> "${km.roundToInt()} km"
    }
}
