package com.polemarxos.faros

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.ClinicDuty
import com.polemarxos.faros.data.Contact
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Feed
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Hazard
import com.polemarxos.faros.data.Hospital
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.LocState
import com.polemarxos.faros.data.Pharmacy
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.ThemeMode
import com.polemarxos.faros.data.TimeRange
import com.polemarxos.faros.data.Warning
import com.polemarxos.faros.ui.FarosTheme
import com.polemarxos.faros.ui.Status
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/** Shared demo data (Athens, a December evening) and a helper that renders any screen to a PNG. */
object Demo {
    val now: Long = LocalDateTime.of(2026, 12, 16, 22, 40).atZone(ATHENS).toInstant().toEpochMilli()
    private val day = LocalDate.of(2026, 12, 16)
    private const val H = 3600_000L

    // ---- beaches (made-up winds: calm Ionian, windy Cyclades)
    private fun beachForecast(key: String, lat: Double, lon: Double): com.polemarxos.faros.beach.Forecast {
        val start = now - (now % H) - 2 * H
        val jitter = (kotlin.math.abs(key.hashCode()) % 9 - 4).toDouble()
        val base = (when {
            lon < 21.6 -> 7.0
            lat > 40.0 -> 11.0
            lon in 24.2..26.8 && lat in 36.2..38.2 -> 34.0
            lat < 35.6 -> 14.0
            lon > 26.8 -> 24.0
            lat in 37.6..38.2 && lon in 23.4..24.1 -> 9.0
            else -> 16.0
        } + jitter).coerceAtLeast(2.0)
        return com.polemarxos.faros.beach.Forecast((0 until 50).map { i ->
            val t = start + i * H
            val wind = (base * (0.8 + 0.3 * kotlin.math.sin(i / 24.0 * 2 * Math.PI))).coerceAtLeast(1.0)
            com.polemarxos.faros.beach.BeachHour(t, wind, wind * 1.45, if (lon > 24) 15 else 320, 15.0, if (i % 17 == 9) 61 else 1, (wind / 60.0).coerceAtMost(1.6), 17.0)
        })
    }
    val beachList = com.polemarxos.faros.beach.BeachRepo.parseBeaches(java.io.File("src/main/assets/beaches.json").readText())
        .let { com.polemarxos.faros.beach.BeachRepo.withFacing(it, com.polemarxos.faros.beach.BeachRepo.parseFacing(java.io.File("src/main/assets/beach_facing.json").readText())) }
    val beaches = com.polemarxos.faros.beach.BeachData(
        beachList,
        com.polemarxos.faros.beach.BeachWeather.points(beachList).associate { it.key to beachForecast(it.key, it.lat, it.lon) },
        now - 10 * 60_000L, listUpdated = "2026-12-20",
    )
    private fun r(a: String) = TimeRange.parse(a)!!

    val me = LatLon(37.9755, 23.7348)

    val pharmacies = listOf(
        Pharmacy("1", "Φαρμακείο Παπαδοπούλου Μαρία", "Ερμού 42, Αθήνα - Σύνταγμα", "2103231111", "Σύνταγμα", true, listOf("Εφημερία"), day,
            listOf(r("21:00-08:00 (Επόμενης)")), 37.9762, 23.7311),
        Pharmacy("2", "Φαρμακείο Κωνσταντίνου Γ.", "Σταδίου 5, Αθήνα - Σύνταγμα", "2103222222", "Σύνταγμα", false, listOf("Διευρυμένο"), day,
            listOf(r("08:00-23:00")), 37.9774, 23.7325),
        Pharmacy("3", "Φαρμακείο Νικολάου Ελένη", "Βουλής 23, Αθήνα - Σύνταγμα", "2103233333", "Σύνταγμα", false, listOf("Διευρυμένο"), day,
            listOf(r("08:00-21:00")), 37.9748, 23.7330),
        Pharmacy("4", "Φαρμακείο Αθανασίου", "Μητροπόλεως 16, Αθήνα - Σύνταγμα", "2103244444", "Σύνταγμα", true, listOf("Εφημερία"), day,
            listOf(r("14:00-23:30")), 37.9752, 23.7290),
        Pharmacy("5", "Φαρμακείο Γεωργίου Δ.", "Κολοκοτρώνη 12, Αθήνα", "2103255555", "Σύνταγμα", false, emptyList(), day,
            listOf(r("08:00-14:00"), r("17:30-21:00")), 37.9779, 23.7316),
    )

    val hospitals = listOf(
        Hospital("Ευαγγελισμός - Γενικό Νοσοκομείο Αθηνών", "Υψηλάντου 45-47 Κολωνάκι, ΑΘΗΝΑ", "2132041000", 37.9762, 23.7477, duties = listOf(
            ClinicDuty(day, r("08:00 - 08:00 (Επομένης)"), listOf("Καρδιολογική", "Χειρουργική", "Ορθοπαιδική", "Παθολογική", "Νευρολογική", "ΩΡΛ", "Οφθαλμολογική")),
        ), dutyKnown = true),
        Hospital("Αγία Σοφία - Περιφερειακό Γενικό Νοσοκομείο Παίδων", "Θηβών & Παπαδιαμαντοπούλου, ΑΘΗΝΑ", "2132013000", 37.9830, 23.7690, duties = listOf(
            ClinicDuty(day, r("08:00 - 08:00 (Επομένης)"), listOf("Παιδιατρική", "Παιδοχειρουργική")),
        ), dutyKnown = true),
        Hospital("Γενικό Νοσοκομείο Αθηνών «Γ. Γεννηματάς»", "Λεωφ. Μεσογείων 154, ΑΘΗΝΑ", "2132144000", 37.9915, 23.7785, duties = listOf(
            ClinicDuty(day, r("08:00 - 14:30"), listOf("Παθολογική", "Χειρουργική")),
        ), dutyKnown = true),
        Hospital("Λαϊκό Γενικό Νοσοκομείο", "Αγίου Θωμά 17, ΑΘΗΝΑ", "2132061000", 37.9850, 23.7647, dutyKnown = true),
        Hospital("Κέντρο Υγείας Βύρωνα", "", "2107662000", 37.9600, 23.7530),
    )

    val quakes = listOf(
        Quake("q1", now - 40 * 60_000L, 37.72, 20.62, 12.0, 4.6, "IONIAN SEA"),
        Quake("q2", now - 3 * H, 38.18, 23.55, 8.0, 3.2, "GREECE"),
        Quake("q3", now - 9 * H, 35.12, 26.21, 15.0, 3.8, "CRETE, GREECE"),
        Quake("q4", now - 26 * H, 36.61, 27.12, 6.0, 2.8, "DODECANESE ISLANDS, GREECE"),
        Quake("q5", now - 50 * H, 39.43, 22.05, 9.0, 2.6, "GREECE"),
    )

    val fires = listOf(
        Fire(38.10, 23.85, now - 2 * H, "N20", "nominal", 22.0),
        Fire(38.105, 23.852, now - 2 * H, "N20", "nominal", 14.0),
        Fire(37.52, 22.38, now - 6 * H, "N", "high", 40.0),
        Fire(39.12, 22.44, now - 15 * H, "N21", "nominal", 2.7),
    )

    val warnings = listOf(
        Warning("w1", Hazard.WIND, 3, EmyRegion.ATTIKI.name, "Αττική", "Πορτοκαλί προειδοποίηση", "Θυελλώδεις βοριάδες 8-9 μποφόρ στα πελάγη, ριπές έως 90 km/h στα ανατολικά.", now - 2 * H, now + 12 * H),
        Warning("w2", Hazard.SNOW, 2, EmyRegion.WEST_MAKEDONIA.name, "Δυτική Μακεδονία", "Κίτρινη προειδοποίηση", "Χιονοπτώσεις στα ορεινά και ημιορεινά, τοπικά και στα πεδινά.", now - H, now + 20 * H),
        Warning("w3", Hazard.RAIN, 2, EmyRegion.IONIAN.name, "Νησιά Ιονίου", "Κίτρινη προειδοποίηση", "Τοπικά έντονες βροχοπτώσεις, κυρίως στα βόρεια.", now + 4 * H, now + 16 * H),
    )

    val strikes = listOf(
        com.polemarxos.faros.data.Strike("s1", "Μετρό, ΗΣΑΠ, Τραμ στάση εργασίας 11:00 – 16:00", "Στάση εργασίας από τα σωματεία εργαζομένων της ΣΤΑΣΥ.\nΟι συρμοί κινούνται κανονικά τις υπόλοιπες ώρες.",
            "strikeTransportation", "mmm.metro", "https://example.org", LocalDate.of(2026, 12, 16).atStartOfDay(ATHENS).toInstant().toEpochMilli(),
            LocalDate.of(2026, 12, 17).atStartOfDay(ATHENS).toInstant().toEpochMilli()),
        com.polemarxos.faros.data.Strike("s2", "Ταξί 24ωρη απεργία", "Απεργία των οδηγών ταξί σε Αττική και Θεσσαλονίκη.", "strikeVarious", "mmm.taxi", "",
            LocalDate.of(2026, 12, 17).atStartOfDay(ATHENS).toInstant().toEpochMilli(), LocalDate.of(2026, 12, 18).atStartOfDay(ATHENS).toInstant().toEpochMilli()),
        com.polemarxos.faros.data.Strike("s3", "Πλοία (ΠΝΟ) 48ωρη απεργία", "Πανελλαδική απεργία σε όλες τις κατηγορίες πλοίων.", "strikeTransportation", "mmm.pno", "https://example.org",
            LocalDate.of(2026, 12, 21).atStartOfDay(ATHENS).toInstant().toEpochMilli(), LocalDate.of(2026, 12, 23).atStartOfDay(ATHENS).toInstant().toEpochMilli()),
        com.polemarxos.faros.data.Strike("s4", "ΑΔΕΔΥ στάση εργασίας 12:00 έως 15:00", "", "strikeVarious", "adedy", "",
            LocalDate.of(2026, 12, 22).atStartOfDay(ATHENS).toInstant().toEpochMilli(), LocalDate.of(2026, 12, 23).atStartOfDay(ATHENS).toInstant().toEpochMilli()),
    )

    // Power and water cuts near Syntagma (the demo place)
    private fun t(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m).atZone(ATHENS).toInstant().toEpochMilli()
    val outages = listOf(
        com.polemarxos.faros.data.Outage("w1", true, null, t(16, 23, 30), "Αθήνα · Κυψέλη", "Σπετσών και Ευβοίας", "", true, 37.9990, 23.7400, exact = true),
        com.polemarxos.faros.data.Outage("p1", false, t(17, 8), t(17, 10, 30), "Αθήνα", "ΚΙΑΦΑΣ από ΖΩΟΔ. ΠΗΓΗΣ έως ΑΚΑΔΗΜΙΑΣ", "Λειτουργία", false, 37.9822, 23.7330, 10, exact = true),
        com.polemarxos.faros.data.Outage("p2", false, t(17, 8, 30), t(17, 13), "Παλαιό Φάληρο", "ΤΕΡΨΙΧΟΡΗΣ από ΤΡΙΤΩΝΟΣ έως ΜΟΥΣΩΝ\nΜΟΥΣΩΝ από ΤΕΡΨΙΧΟΡΗΣ έως ΑΜΦΙΤΡΙΤΗΣ", "Κατασκευές", false, 37.9290, 23.7000, 10),
        com.polemarxos.faros.data.Outage("p3", false, t(18, 9), t(18, 14), "Βύρωνας", "ΚΑΡΑΟΛΗ ΔΗΜΗΤΡΙΟΥ από ΚΥΠΡΟΥ έως ΦΙΛΟΛΑΟΥ", "Συντήρηση", false, 37.9600, 23.7530, 10, exact = true),
    )

    val data = AppData(
        loc = me, locState = LocState.OK, autoArea = Area("Αθήνα - Σύνταγμα", "syntagma-athina", "ΑΤΤΙΚΗΣ", "Σύνταγμα"),
        pharmacies = Feed(pharmacies, time = now), hospitals = Feed(hospitals, time = now), dutyCities = listOf("ATHINA"),
        quakes = Feed(quakes, time = now), fires = Feed(fires, time = now), warnings = Feed(warnings, time = now),
        strikes = Feed(strikes, time = now),
        outages = Feed(outages, time = now), outagePlaces = listOf(me),
        snow = Feed(listOf(
            com.polemarxos.faros.data.SnowCell(38.1, 23.7, 4.0, 6.0), com.polemarxos.faros.data.SnowCell(40.3, 21.8, 35.0, 12.0),
            com.polemarxos.faros.data.SnowCell(39.6, 21.2, 60.0, 0.0), com.polemarxos.faros.data.SnowCell(38.5, 22.5, 0.0, 3.0),
        ), time = now),
        liveCams = Feed(listOf(
            com.polemarxos.faros.data.LiveCam("Tinos live: Το λιμάνι της Τήνου - port of Tinos", "Tinos live: Το λιμάνι της Τήνου - port of Tinos", 37.537, 25.161, "https://www.youtube.com/watch?v=aaaaaaaaaaa", true, "aaaaaaaaaaa", "Tinos Web Tv", "Τήνος"),
            com.polemarxos.faros.data.LiveCam("Poros island Greece LIVE Cam - poroslive.gr", "Poros island Greece LIVE Cam - poroslive.gr", 37.50, 23.45, "https://www.youtube.com/watch?v=bbbbbbbbbbb", true, "bbbbbbbbbbb", "POROSLIVE GR", "Πόρος"),
            com.polemarxos.faros.data.LiveCam("Kalavrita", "Καλάβρυτα", 38.0, 22.1, "https://www.snowreport.gr/x", true),
        ), time = now),
        webcams = Feed(listOf(
            com.polemarxos.faros.data.Webcam("1", "Πάρνηθα – Τελεφερίκ", "Αχαρνές", 38.17, 23.71, now),
            com.polemarxos.faros.data.Webcam("2", "Καλάβρυτα – Χιονοδρομικό", "Καλάβρυτα", 38.00, 22.20, now),
        ), time = now),
    )

    val empty = AppData(locState = LocState.NO_PERMISSION)

    val settings = Settings(dynamicColor = false, hideSmallFires = false, contacts = listOf(Contact("Μαμά", "6900000000"), Contact("Νίκος", "6911111111")),
        areas = listOf(Area("Αθήνα - Κολωνάκι", "kolonaki-athina", "ΑΤΤΙΚΗΣ")))

    val status = Status(notifications = true, language = "", version = "1.0.0", xiaomi = true)
}

class Shooter(private val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>) {
    private val content = mutableStateOf<(@Composable () -> Unit)?>(null)
    private var started = false
    var outDir: File = File(System.getProperty("outDir") ?: ".", "app/build/layout").apply { mkdirs() }
    var enabled = System.getProperty("screenshots") == "true"

    fun show(lang: String, dark: Boolean, fontScale: Float, body: @Composable () -> Unit) {
        content.value = {
            val base = LocalContext.current
            val cfg = Configuration(LocalConfiguration.current).apply {
                setLocale(Locale.forLanguageTag(lang))
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
            val ctx: Context = base.createConfigurationContext(cfg)
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides ctx,
                LocalConfiguration provides cfg,
                LocalDensity provides Density(d.density, fontScale),
            ) {
                FarosTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamic = false) { body() }
            }
        }
        if (!started) {
            started = true
            rule.setContent { content.value?.invoke() }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    fun save(name: String) {
        if (!enabled) return
        draw(name, rule.activity.window.decorView)
    }

    fun saveDialog(name: String) {
        val dialog = ShadowDialog.getLatestDialog() ?: error("no dialog for $name")
        if (enabled) draw(name, dialog.window!!.decorView)
        dialog.dismiss()
        rule.waitForIdle()
    }

    private fun draw(name: String, view: View) {
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.GRAY)
        view.draw(Canvas(bmp))
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
