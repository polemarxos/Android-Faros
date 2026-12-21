package com.polemarxos.faros.beach

import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.LatLon

import java.time.Instant
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/** When the user wants to go. */
enum class When { NOW, IN_3H, TOMORROW_MORNING, TOMORROW_AFTERNOON;
    fun time(now: Long): Long {
        val z = Instant.ofEpochMilli(now).atZone(ATHENS)
        return when (this) {
            NOW -> now
            IN_3H -> now + 3 * 3600_000L
            TOMORROW_MORNING -> z.toLocalDate().plusDays(1).atTime(LocalTime.of(11, 0)).atZone(ATHENS).toInstant().toEpochMilli()
            TOMORROW_AFTERNOON -> z.toLocalDate().plusDays(1).atTime(LocalTime.of(17, 0)).atZone(ATHENS).toInstant().toEpochMilli()
        }
    }
}

/** Why a beach got its place, shown as small chips. */
enum class Reason { OFFSHORE, ONSHORE, CALM, LIGHT_WIND, WINDY, GUSTS, SMALL_WAVES, BIG_WAVES, NEAR, FAR, WARM_SEA, COLD, SUNNY, RAIN, STORM }

data class Pick(
    val beach: Beach,
    val hour: BeachHour,
    val km: Double?,
    val score: Double,
    val reasons: List<Reason>,
)

object Recommend {
    /** Distance choices in km; null = all of Greece. */
    val distances: List<Int> = listOf(20, 50)

    /**
     * Lower is better. Wind matters most (2 Bf or less is ideal for swimming), then waves, gusts,
     * rain and the drive. Every penalty is in "points", roughly 10 points = one Beaufort too many.
     */
    /** Where the wind comes from compared with the way the beach looks out to sea. */
    enum class Side { ONSHORE, ALONG, OFFSHORE }

    /** [face] = direction from the beach to the open sea; wind direction is where the wind comes from. */
    fun side(h: BeachHour, face: Int?): Side? {
        face ?: return null
        val d = abs(((h.dir - face) % 360 + 540) % 360 - 180)   // 0 = wind straight from the sea
        return when { d <= 60 -> Side.ONSHORE; d >= 120 -> Side.OFFSHORE; else -> Side.ALONG }
    }

    fun penalty(h: BeachHour, km: Double?, face: Int? = null): Double {
        val side = side(h, face)
        val bf = h.bf
        var p = max(0, bf - 1).toDouble().pow(1.7) * 6
        val gust = h.gustBf
        if (gust >= 6) p += (gust - 5) * 6.0
        // Wind from the land keeps the water by the beach flat; wind from the sea pushes waves onto it.
        h.wave?.let { p += it * 30 * (if (side == Side.OFFSHORE) 0.4 else 1.0) }
        if (side == Side.ONSHORE && bf >= 3) p += (bf - 2) * 5.0
        p += when (Sky.of(h.code)) {
            Sky.STORM -> 40.0
            Sky.RAIN, Sky.SNOW -> 18.0
            Sky.FOG -> 6.0
            Sky.CLOUDY -> 3.0
            else -> 0.0
        }
        if (km != null) p += km * 0.07
        return p
    }

    fun reasons(h: BeachHour, km: Double?, maxKm: Int?, face: Int? = null): List<Reason> {
        val r = mutableListOf<Reason>()
        if (h.bf >= 2) when (side(h, face)) {
            Side.OFFSHORE -> r += Reason.OFFSHORE
            Side.ONSHORE -> r += Reason.ONSHORE
            else -> {}
        }
        when {
            h.bf <= 2 -> r += Reason.CALM
            h.bf == 3 -> r += Reason.LIGHT_WIND
            else -> r += Reason.WINDY
        }
        if (h.gustBf >= 6) r += Reason.GUSTS
        h.wave?.let { if (it <= 0.3) r += Reason.SMALL_WAVES else if (it >= 0.8) r += Reason.BIG_WAVES }
        if (km != null) {
            if (km <= (maxKm ?: 60) / 3.0) r += Reason.NEAR else if (km >= 120) r += Reason.FAR
        }
        h.sea?.let { if (it >= 22) r += Reason.WARM_SEA }
        when (Sky.of(h.code)) {
            Sky.CLEAR -> r += Reason.SUNNY
            Sky.RAIN, Sky.SNOW -> r += Reason.RAIN
            Sky.STORM -> r += Reason.STORM
            else -> {}
        }
        if (h.temp < 18) r += Reason.COLD
        return r
    }

    /**
     * Best beaches for [time], nearest first among equals. Beaches farther than [maxKm] from [me]
     * are left out (all of Greece without a location or with maxKm = null).
     */
    fun picks(
        beaches: List<Beach>,
        forecastOf: (Beach) -> Forecast?,
        me: LatLon?,
        maxKm: Int?,
        time: Long,
        count: Int = 5,
    ): List<Pick> = beaches.mapNotNull { b ->
        val km = me?.let { BeachGeo.km(it, b.lat, b.lon) }
        if (km != null && maxKm != null && km > maxKm) return@mapNotNull null
        val h = forecastOf(b)?.at(time) ?: return@mapNotNull null
        Pick(b, h, km, penalty(h, km, b.face), reasons(h, km, maxKm, b.face))
    }.sortedWith(compareBy<Pick> { it.score }.thenBy { it.km ?: 0.0 }).take(count)
}
