package com.polemarxos.faros.data

import java.text.Normalizer

/** What a line of the police weather bulletin is about. */
enum class RoadKind { CLOSED, BAN, CHAINS, FERRY, OTHER }

/** One item of the Hellenic Police "Δελτίο επικρατούσας κατάστασης λόγω έντονων καιρικών φαινομένων". */
data class RoadNote(
    val region: String,
    val directorate: String,
    val kind: RoadKind,
    val text: String,
    val restored: Boolean,
    val lat: Double?,
    val lon: Double?,
)

/** The bulletin as a whole: where it came from and when it was issued. */
data class RoadBulletin(val url: String, val issued: Long, val notes: List<RoadNote>)

/** Snow at one grid point (Open-Meteo): snow on the ground now and new snow expected in the next 24 h. */
data class SnowCell(val lat: Double, val lon: Double, val depthCm: Double, val next24Cm: Double)

/** A public webcam (Windy Webcams). The image link expires after ~10 minutes, so it is fetched fresh when shown. */
data class Webcam(val id: String, val title: String, val city: String, val lat: Double, val lon: Double, val updated: Long)

/**
 * Where each police directorate (Δ.Α. …) is, so its notes can go on the map and be sorted by distance:
 * the main town of the prefecture it covers. Keys are upper-case without accents.
 */
object Directorates {
    private val places = linkedMapOf(
        "ΑΝΑΤΟΛΙΚΗΣ ΑΤΤΙΚΗΣ" to (38.00 to 23.95), "ΔΥΤΙΚΗΣ ΑΤΤΙΚΗΣ" to (38.04 to 23.54), "ΠΕΙΡΑΙΑ" to (37.94 to 23.65),
        "ΑΤΤΙΚΗΣ" to (37.98 to 23.73), "ΘΕΣΣΑΛΟΝΙΚΗΣ" to (40.64 to 22.94), "Γ.Α.Δ.Θ" to (40.64 to 22.94), "ΓΑΔΘ" to (40.64 to 22.94),
        "ΑΛΕΞ" to (40.85 to 25.87), "ΟΡΕΣΤΙΑΔΑΣ" to (41.50 to 26.53), "ΡΟΔΟΠΗΣ" to (41.12 to 25.40), "ΞΑΝΘΗΣ" to (41.14 to 24.89),
        "ΚΑΒΑΛΑΣ" to (40.94 to 24.41), "ΔΡΑΜΑΣ" to (41.15 to 24.15), "ΣΕΡΡΩΝ" to (41.09 to 23.55), "ΚΙΛΚΙΣ" to (40.99 to 22.87),
        "ΠΕΛΛΑΣ" to (40.80 to 22.05), "ΗΜΑΘΙΑΣ" to (40.52 to 22.20), "ΠΙΕΡΙΑΣ" to (40.27 to 22.50), "ΧΑΛΚΙΔΙΚΗΣ" to (40.38 to 23.44),
        "ΚΟΖΑΝΗΣ" to (40.30 to 21.79), "ΦΛΩΡΙΝΑΣ" to (40.78 to 21.41), "ΚΑΣΤΟΡΙΑΣ" to (40.52 to 21.27), "ΓΡΕΒΕΝΩΝ" to (40.08 to 21.43),
        "ΙΩΑΝΝΙΝΩΝ" to (39.66 to 20.85), "ΑΡΤΑΣ" to (39.16 to 20.99), "ΠΡΕΒΕΖΑΣ" to (38.96 to 20.75), "ΘΕΣΠΡΩΤΙΑΣ" to (39.50 to 20.27),
        "ΛΑΡΙΣΑΣ" to (39.64 to 22.42), "ΜΑΓΝΗΣΙΑΣ" to (39.36 to 22.94), "ΤΡΙΚΑΛΩΝ" to (39.56 to 21.77), "ΚΑΡΔΙΤΣΑΣ" to (39.36 to 21.92),
        "ΦΘΙΩΤΙΔΑΣ" to (38.90 to 22.43), "ΦΩΚΙΔΑΣ" to (38.53 to 22.38), "ΒΟΙΩΤΙΑΣ" to (38.43 to 22.88), "ΕΥΒΟΙΑΣ" to (38.46 to 23.60),
        "ΕΥΡΥΤΑΝΙΑΣ" to (38.92 to 21.79), "ΑΙΤΩΛΟΑΚΑΡΝΑΝΙΑΣ" to (38.62 to 21.41), "ΑΧΑΙΑΣ" to (38.25 to 21.73), "ΗΛΕΙΑΣ" to (37.67 to 21.44),
        "ΚΟΡΙΝΘΙΑΣ" to (37.94 to 22.93), "ΑΡΓΟΛΙΔΑΣ" to (37.57 to 22.80), "ΑΡΚΑΔΙΑΣ" to (37.51 to 22.37), "ΛΑΚΩΝΙΑΣ" to (37.07 to 22.43),
        "ΜΕΣΣΗΝΙΑΣ" to (37.04 to 22.11), "ΚΕΡΚΥΡΑΣ" to (39.62 to 19.92), "ΛΕΥΚΑΔΑΣ" to (38.83 to 20.71), "ΚΕΦΑΛΛΗΝΙΑΣ" to (38.18 to 20.49),
        "ΚΕΦΑΛΟΝΙΑΣ" to (38.18 to 20.49), "ΖΑΚΥΝΘΟΥ" to (37.79 to 20.90), "ΗΡΑΚΛΕΙΟΥ" to (35.34 to 25.14), "ΧΑΝΙΩΝ" to (35.51 to 24.02),
        "ΡΕΘΥΜΝΟΥ" to (35.37 to 24.47), "ΛΑΣΙΘΙΟΥ" to (35.19 to 25.72), "ΛΕΣΒΟΥ" to (39.11 to 26.55), "ΧΙΟΥ" to (38.37 to 26.14),
        "ΣΑΜΟΥ" to (37.76 to 26.98), "ΔΩΔΕΚΑΝΗΣΟΥ" to (36.43 to 28.22), "ΚΥΚΛΑΔΩΝ" to (37.44 to 24.94), "ΛΗΜΝΟΥ" to (39.87 to 25.06),
        "ΚΩ" to (36.89 to 27.29),
    )

    fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").uppercase().replace(Regex("\\s+"), " ").trim()

    /** Coordinates for a directorate or region name, e.g. "ΗΜΑΘΙΑΣ", "ΑΛΕΞ/ΠΟΛΗΣ", "ΓΕΝΙΚΗ ΑΣΤΥΝΟΜΙΚΗ ΔΙΕΥΘΥΝΣΗ ΑΤΤΙΚΗΣ". */
    fun find(name: String): Pair<Double, Double>? {
        val p = plain(name)
        if (p.isEmpty()) return null
        // Longest key first, so "ΑΝΑΤΟΛΙΚΗΣ ΑΤΤΙΚΗΣ" wins over "ΑΤΤΙΚΗΣ".
        return places.entries.sortedByDescending { it.key.length }.firstOrNull { (k, _) ->
            val words = p.split(' ', '/', '-')
            if (k.length <= 2) words.any { it == k } else p.contains(k)
        }?.value
    }
}
