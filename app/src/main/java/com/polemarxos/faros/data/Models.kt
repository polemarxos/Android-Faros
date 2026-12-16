package com.polemarxos.faros.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

val ATHENS: ZoneId = ZoneId.of("Europe/Athens")

/** A time range of one day, in minutes after midnight. [nextDay] = it ends on the following day. */
data class TimeRange(val start: Int, val end: Int, val nextDay: Boolean = false) {
    fun startAt(day: LocalDate): ZonedDateTime =
        LocalDateTime.of(day, java.time.LocalTime.of(start / 60 % 24, start % 60)).atZone(ATHENS)

    fun endAt(day: LocalDate): ZonedDateTime {
        val endDay = if (nextDay || end <= start) day.plusDays(1) else day
        return LocalDateTime.of(endDay, java.time.LocalTime.of(end / 60 % 24, end % 60)).atZone(ATHENS)
    }

    fun contains(day: LocalDate, now: ZonedDateTime) = !now.isBefore(startAt(day)) && now.isBefore(endAt(day))

    val label: String get() = "%02d:%02d–%02d:%02d".format(start / 60, start % 60, end / 60, end % 60)

    companion object {
        private val RX = Regex("""(\d{1,2})[:.](\d{2})\s*[-–]\s*(\d{1,2})[:.](\d{2})""")

        /** "08:00-21:00", "21:00 - 08:00 (Επομένης)" … */
        fun parse(text: String): TimeRange? {
            val m = RX.find(text) ?: return null
            val (h1, m1, h2, m2) = m.destructured
            val next = text.contains("Επ") || text.contains("next", ignoreCase = true)
            return TimeRange(h1.toInt() * 60 + m1.toInt(), h2.toInt() * 60 + m2.toInt(), next)
        }
    }
}

enum class OpenState { DUTY_NOW, OPEN_NOW, OPENS_LATER, CLOSED }

data class Pharmacy(
    val id: String,
    val name: String,
    val address: String,
    val phone: String,
    val area: String,
    /** "Εφημερία" (on duty) rather than ordinary or extended opening hours. */
    val duty: Boolean,
    val tags: List<String>,
    val date: LocalDate,
    val ranges: List<TimeRange>,
    val lat: Double? = null,
    val lon: Double? = null,
) {
    fun state(now: ZonedDateTime): OpenState {
        if (ranges.any { it.contains(date, now) }) return if (duty) OpenState.DUTY_NOW else OpenState.OPEN_NOW
        if (ranges.any { it.startAt(date).isAfter(now) }) return OpenState.OPENS_LATER
        return OpenState.CLOSED
    }

    /** Range that is running now or starts next, for the "until / from" text. */
    fun current(now: ZonedDateTime): TimeRange? =
        ranges.firstOrNull { it.contains(date, now) } ?: ranges.filter { it.startAt(date).isAfter(now) }.minByOrNull { it.start }

    val hours: String get() = ranges.joinToString(", ") { it.label }
}

data class Area(val name: String, val slug: String, val prefecture: String, val region: String = name)

data class ClinicDuty(val date: LocalDate, val range: TimeRange, val clinics: List<String>) {
    fun active(now: ZonedDateTime) = range.contains(date, now)
}

data class Hospital(
    val name: String,
    val address: String,
    val phone: String,
    val lat: Double,
    val lon: Double,
    val private: Boolean = false,
    /** Duty list from the Ministry of Health (via vrisko.gr); empty = no duty data for this hospital. */
    val duties: List<ClinicDuty> = emptyList(),
    /** True when the hospital is in a city that publishes duties (so "no duty" is real information). */
    val dutyKnown: Boolean = false,
) {
    fun onDutyNow(now: ZonedDateTime) = duties.any { it.active(now) }
    fun clinicsNow(now: ZonedDateTime) = duties.filter { it.active(now) }.flatMap { it.clinics }.distinct()
    fun allClinics() = duties.flatMap { it.clinics }.distinct()
}

data class Quake(
    val id: String,
    val time: Long,
    val lat: Double,
    val lon: Double,
    val depth: Double,
    val mag: Double,
    val region: String,
)

data class Fire(
    val lat: Double,
    val lon: Double,
    val time: Long,
    val satellite: String,
    val confidence: String,
    val frp: Double,
)

enum class Hazard { RAIN, FLOOD, THUNDER, SNOW, WIND, HEAT, COLD, FOG, FIRE, COAST, OTHER }

data class Warning(
    val id: String,
    val hazard: Hazard,
    /** 2 = yellow, 3 = orange, 4 = red */
    val level: Int,
    val regionCode: String,
    val regionName: String,
    val title: String,
    val description: String,
    val onset: Long,
    val expires: Long,
)

/** A strike from apergia.gr. [sub] e.g. "mmm.metro", "adedy", "school"; times in ms (to = end, exclusive). */
data class Strike(
    val id: String,
    val title: String,
    val description: String,
    val category: String,
    val sub: String,
    val url: String,
    val from: Long,
    val to: Long,
) {
    /** Public transport: metro, ISAP, tram, buses, trains, ships, taxis, planes. */
    val transport: Boolean get() = sub.startsWith("mmm.") || category == "strikeTransportation"
    fun active(now: Long) = now in from until to
}
