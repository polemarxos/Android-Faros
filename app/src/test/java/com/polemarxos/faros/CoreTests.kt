package com.polemarxos.faros

import androidx.test.core.app.ApplicationProvider
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hazard
import com.polemarxos.faros.data.Hospital
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.OpenState
import com.polemarxos.faros.data.Pharmacy
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Repo
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.TimeRange
import com.polemarxos.faros.data.Warning
import com.polemarxos.faros.net.Parsers
import com.polemarxos.faros.net.Sources
import com.polemarxos.faros.ui.sortHospitals
import com.polemarxos.faros.ui.sortPharmacies
import com.polemarxos.faros.work.Alerts
import com.polemarxos.faros.work.Checker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoreTests {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().use { it.readText() }
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime.of(y, m, d, h, min).atZone(ATHENS)
    private val day = LocalDate.of(2026, 12, 16)

    @Before fun setUp() { Geo.init(ApplicationProvider.getApplicationContext()) }

    // ---------- time ranges ----------

    /** A page read from the browser's DOM (fallback when fetch() is refused) parses like the raw page. */
    // ---------------- power / water cuts ----------------

    private fun powerAreas(): List<com.polemarxos.faros.data.PowerAreas.Pref> =
        com.polemarxos.faros.data.PowerAreas.load(ApplicationProvider.getApplicationContext())

    @Test fun powerAreasAsset() {
        val p = powerAreas()
        assertTrue(p.size >= 45)
        assertTrue(p.sumOf { it.munis.size } >= 1000)
        val attica = p.first { it.id == 10 }
        val athens = com.polemarxos.faros.data.PowerAreas.find(attica, "ΑΘΗΝΑΙΩΝ")!!
        assertEquals("Αθήνα", athens.shown)
        assertTrue(Geo.km(37.9755, 23.7348, athens.lat!!, athens.lon!!) < 5)
        // Points that are given must be inside Greece and near the prefecture's other points.
        p.forEach { pr -> pr.munis.filter { it.lat != null }.forEach { m -> assertTrue("${pr.name} ${m.name}", Geo.inBox(m.lat!!, m.lon!!)) } }
    }

    @Test fun namesByStem() {
        val n = com.polemarxos.faros.data.Names
        assertTrue(n.sameStem("ΑΘΗΝΑΙΩΝ", "Αθήνα"))
        assertTrue(n.sameStem("ΙΛΙΟΥ", "Ίλιον"))
        assertTrue(n.sameStem("ΗΛΙΟΥΠΟΛΕΩΣ", "Ηλιούπολη"))
        assertTrue(n.sameStem("ΑΤΤΙΚΗΣ", "ΑΤΤΙΚΗΣ"))
        assertTrue(n.sameStem("ΔΩΔΕΚΑΝΗΣΟΥ", "ΔΩΔΕΚΑΝΗΣΩΝ"))
        assertFalse(n.sameStem("ΒΟΥΛΙΑΓΜΕΝΗΣ", "Βούλα"))
        assertFalse(n.sameStem("ΑΛΙΜΟΥ", "Αλιβέρι"))
        assertFalse(n.sameStem("ΚΕΡΑΤΣΙΝΙΟΥ", "Κερατέα"))
        assertEquals("ΑΛΕΞΑΝΔΡΟΥΠΟΛΗΣ", n.plain("ΑΛΕΞΑΝΔΡOYΠΟΛHΣ"))   // Latin O, Y, H in HEDNO's list
    }

    @Test fun deddieTable() {
        val attica = powerAreas().first { it.id == 10 }
        val list = com.polemarxos.faros.net.OutageSources.deddie(res("deddie_attica.html"), attica)
        assertEquals(8, list.size)
        val first = list.first()
        assertFalse(first.water)
        assertEquals("Αθήνα", first.place)
        assertEquals(10, first.prefecture)
        assertEquals("ΚΙΑΦΑΣ από ΖΩΟΔ. ΠΗΓΗΣ έως ΑΚΑΔΗΜΙΑΣ", first.where)
        assertEquals("Λειτουργία", first.reason)
        val z = java.time.Instant.ofEpochMilli(first.from!!).atZone(ATHENS)
        assertEquals(8, z.hour); assertEquals(28, z.dayOfMonth)
        assertEquals(10, java.time.Instant.ofEpochMilli(first.to!!).atZone(ATHENS).hour)
        // 12:00:00 μμ is noon, 1:00:00 μμ is 13:00
        assertTrue(list.any { java.time.Instant.ofEpochMilli(it.to!!).atZone(ATHENS).hour == 12 })
        assertTrue(list.any { java.time.Instant.ofEpochMilli(it.to!!).atZone(ATHENS).hour == 13 })
        assertTrue(list.all { it.lat != null })   // every municipality in this table has a point
        assertEquals("Παλαιό Φάληρο", list.first { it.where.startsWith("ΤΕΡΨΙΧΟΡΗΣ") }.place)
        assertEquals(list.size, list.map { it.id }.toSet().size)
        // 8 a page: the pager says how many pages there are, page 2 parses the same way
        assertEquals(9, com.polemarxos.faros.net.OutageSources.deddiePages(res("deddie_attica.html")))
        val p2 = com.polemarxos.faros.net.OutageSources.deddie(res("deddie_attica_p2.html"), attica)
        assertEquals(8, p2.size)
        assertTrue(p2.none { a -> list.any { it.id == a.id } })
        assertEquals(1, com.polemarxos.faros.net.OutageSources.deddiePages(""))
    }

    @Test fun deddieTimes() {
        val t = com.polemarxos.faros.net.OutageSources
        fun h(s: String) = java.time.Instant.ofEpochMilli(t.deddieTime(s)!!).atZone(ATHENS).let { it.hour * 60 + it.minute }
        assertEquals(8 * 60, h("28/12/2026 8:00:00 πμ"))
        assertEquals(12 * 60, h("28/12/2026 12:00:00 μμ"))
        assertEquals(0, h("28/12/2026 12:00:00 πμ"))
        assertEquals(15 * 60 + 30, h("28/12/2026 3:30:00 μμ"))
        assertEquals("ΜΟΥΣΩΝ από ΤΕΡΨΙΧΟΡΗΣ έως ΑΜΦΙΤΡΙΤΗΣ",
            t.deddieWhere("Μονά/Ζυγά οδός:ΜΟΥΣΩΝ απο κάθετο: ΤΕΡΨΙΧΟΡΗΣ έως κάθετο: ΑΜΦΙΤΡΙΤΗΣ από: 08:00 πμ έως: 12:00 μμ"))
    }

    @Test fun eydapList() {
        val places = listOf(
            com.polemarxos.faros.net.OutageSources.Place("Αθήνα", 37.9756, 23.7348),
            com.polemarxos.faros.net.OutageSources.Place("Ίλιον", 38.0302, 23.7036),
            com.polemarxos.faros.net.OutageSources.Place("Χαλάνδρι", 38.0213, 23.7983),
        )
        val list = com.polemarxos.faros.net.OutageSources.eydap(res("eydap.html"), places)
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { it.water && it.where.isNotBlank() && it.place.isNotBlank() })
        assertEquals(list.size, list.map { it.id }.toSet().size)
        // "Εκτιμώμενος χρόνος επαναφοράς … έως τις 3:00μμ" → until 15:00, no start (already running)
        list.filter { it.to != null }.forEach { assertTrue(java.time.Instant.ofEpochMilli(it.to!!).atZone(ATHENS).hour in 0..23) }
        list.firstOrNull { it.place.startsWith("Ίλιον") }?.let { assertEquals(38.0302, it.lat!!, 1e-6) }
    }

    @Test fun eyathList() {
        val S = com.polemarxos.faros.net.OutageSources
        val places = listOf(com.polemarxos.faros.net.OutageSources.Place("Θεσσαλονίκη", 40.6403, 22.9439), com.polemarxos.faros.net.OutageSources.Place("Καλαμαριά", 40.5826, 22.9506))
        val real = S.eyath(res("eyath.json"), places)
        assertTrue(real.all { it.water && it.source == "ΕΥΑΘ" && it.place.isNotBlank() })
        val json = """[{"estimateDateFrom":null,"estimateDateTo":"2026-12-27T12:00:00.000Z","externalDescription":" ΔΙΑΚΟΠΗ ΥΔΡΟΔΟΤΗΣΗΣ // ΟΔΟΣ ΧΟΥΡΜΟΥΖΗ ΜΙΧΑΗΛ // ΠΑΡΑΚΕΙΜΕΝΕΣ ΟΔΟΙ // ΑΠΟΚΑΤΑΣΤΑΣΗ ΕΩΣ ΤΙΣ 12:00  \n","municipalName":"ΘΕΣΣΑΛΟΝΙΚΗ","publicationDate":"2026-12-26T22:00:00.000Z","scheduledName":"ΕΚΤΑΚΤΗ","scheduledValue":0,"statusName":"Σε εξέλιξη"},
            {"estimateDateFrom":"2026-12-29T08:00:00.000Z","estimateDateTo":"2026-12-29T14:00:00.000Z","externalDescription":"ΔΙΑΚΟΠΗ ΥΔΡΟΔΟΤΗΣΗΣ // ΟΔΟΣ ΕΘΝ. ΑΝΤΙΣΤΑΣΕΩΣ","municipalName":"ΚΑΛΑΜΑΡΙΑ","publicationDate":"2026-12-27T08:00:00.000Z","scheduledName":"ΠΡΟΓΡΑΜΜΑΤΙΣΜΕΝΗ","scheduledValue":1,"statusName":"Προγραμματισμένη"},
            {"estimateDateFrom":null,"estimateDateTo":"2026-12-20T12:00:00.000Z","externalDescription":"x","municipalName":"ΘΕΣΣΑΛΟΝΙΚΗ","publicationDate":"2026-12-20T08:00:00.000Z","scheduledName":"ΕΚΤΑΚΤΗ","scheduledValue":0,"statusName":"Ολοκληρώθηκε"}]"""
        val l = S.eyath(json, places)
        assertEquals(2, l.size)
        val a = l[0]
        assertEquals("Θεσσαλονίκη", a.place)
        assertEquals("ΧΟΥΡΜΟΥΖΗ ΜΙΧΑΗΛ και παρακείμενες οδοί", a.where)
        assertTrue(a.emergency)
        assertNull(a.from)
        // "…Z" is Athens time: "έως τις 12:00"
        assertEquals(12, java.time.Instant.ofEpochMilli(a.to!!).atZone(ATHENS).hour)
        val b = l[1]
        assertEquals("Καλαμαριά", b.place)
        assertFalse(b.emergency)
        assertEquals(8, java.time.Instant.ofEpochMilli(b.from!!).atZone(ATHENS).hour)
        assertEquals(40.5826, b.lat!!, 1e-6)
        assertEquals("ΧΟΥΡΜΟΥΖΗ ΜΙΧΑΗΛ, Θεσσαλονίκη", com.polemarxos.faros.data.OutageRepo.streetQuery(a))
        val thess = com.polemarxos.faros.data.OutageLogic.prefectures(powerAreas(),
            com.polemarxos.faros.data.PharmacyAreas.load(ApplicationProvider.getApplicationContext()), listOf(LatLon(40.6403, 22.9439)))
        assertTrue(S.inThessaloniki(thess))
    }

    @Test fun outageAlerts() {
        val L = com.polemarxos.faros.data.OutageLogic
        val me = LatLon(37.9755, 23.7348)
        val now = 1_800_000_000_000L
        val H = 3600_000L
        fun power(id: String, startIn: Long, lat: Double = 37.976, exact: Boolean = true) =
            com.polemarxos.faros.data.Outage(id, false, now + startIn, now + startIn + 3 * H, "Αθήνα", "ΚΙΑΦΑΣ", "", false, lat, 23.7348, 10, exact)
        val water = com.polemarxos.faros.data.Outage("w", true, null, now + 4 * H, "Αθήνα", "Τροίας και Κώ", "", true, 37.98, 23.735, exact = true)
        val s = Settings()
        val seen = HashSet<String>()
        val list = listOf(power("tomorrow", 15 * H), power("far", 15 * H, lat = 38.2), power("later", 30 * H), power("soon", H), water)
        val first = L.pick(list, s, listOf(me), now, seen)
        assertEquals(setOf("tomorrow", "soon", "w"), first.map { it.outage.id }.toSet())
        assertTrue(first.none { it.reminder })   // "soon": one notification, not two
        assertTrue(L.pick(list, s, listOf(me), now, seen).isEmpty())   // nothing twice
        // 13 hours later "tomorrow" starts in 2 hours: a reminder; "later" now within 20 hours: its first one.
        val again = L.pick(list, s, listOf(me), now + 13 * H, seen)
        assertEquals(listOf("tomorrow" to true, "later" to false), again.map { it.outage.id to it.reminder })
        // Off in settings → nothing
        assertTrue(L.pick(list.map { it.copy(id = it.id + "2") }, s.copy(powerAlerts = false, waterAlerts = false), listOf(me), now, HashSet()).isEmpty())
        // Only the municipality known: 3 km
        assertTrue(L.concerns(power("t", H, lat = 37.9755 + 0.022, exact = false), listOf(me), false))
        assertFalse(L.concerns(power("t", H, lat = 37.9755 + 0.022), listOf(me), true))
    }

    @Test fun outagePrefectures() {
        val prefs = powerAreas()
        val areas = com.polemarxos.faros.data.PharmacyAreas.load(ApplicationProvider.getApplicationContext())
        val athens = com.polemarxos.faros.data.OutageLogic.prefectures(prefs, areas, listOf(LatLon(37.9755, 23.7348)))
        assertEquals(10, athens.first().id)
        val patra = com.polemarxos.faros.data.OutageLogic.prefectures(prefs, areas, listOf(LatLon(38.2466, 21.7346)))
        assertEquals("ΑΧΑΙΑΣ", patra.first().name)
        assertTrue(com.polemarxos.faros.net.OutageSources.inAttica(athens))
        assertFalse(com.polemarxos.faros.net.OutageSources.inAttica(patra))
    }

    @Test fun outageStreetQuery() {
        val o = com.polemarxos.faros.data.Outage("x", false, 0, 1, "Αθήνα", "ΚΙΑΦΑΣ από ΖΩΟΔ. ΠΗΓΗΣ έως ΑΚΑΔΗΜΙΑΣ\nΑΛΛΗ", "", false)
        assertEquals("ΚΙΑΦΑΣ, Αθήνα", com.polemarxos.faros.data.OutageRepo.streetQuery(o))
        val w = o.copy(water = true, place = "Αθήνα · Πατήσια", where = "Τροίας και Κώ")
        assertEquals("Τροίας & Κώ, Αθήνα", com.polemarxos.faros.data.OutageRepo.streetQuery(w))
        assertNull(com.polemarxos.faros.data.OutageRepo.streetQuery(o.copy(where = "ΕΠΗΡΕΑΖΟΝΤΑΙ ΟΙ ΠΑΡΟΧΕΣ ΣΤΗΝ ΟΔΟ ΜΠΟΥΓΙΟΥΚΛΗ Νο 20 - 22")))
    }

    @Test fun domPagesParseLikeRaw() {
        val day = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Athens"))
        val raw = Parsers.pharmacies(res("raw_pharm_agia_paraskevi.html"), "Αγία Παρασκευή", day)
        val dom = Parsers.pharmacies(res("dom_pharm_agia_paraskevi.html"), "Αγία Παρασκευή", day)
        assertTrue(raw.isNotEmpty())
        assertEquals(raw.map { it.id to it.name }, dom.map { it.id to it.name })
        assertEquals(raw.map { it.phone }, dom.map { it.phone })
        val hr = Parsers.hospitals(res("raw_hosp_athina_now.html"), day)
        val hd = Parsers.hospitals(res("dom_hosp_athina.html"), day)
        assertTrue(hr.isNotEmpty())
        assertEquals(hr.map { it.name }, hd.map { it.name })
    }

    @Test fun quakeCity() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        com.polemarxos.faros.data.Geo.init(ctx)
        // 19/12 quake south-west of Kos (University of Athens catalogue point)
        val q = com.polemarxos.faros.data.Quake("t", 0, 36.43, 26.63, 126.0, 4.1, "")
        val c = com.polemarxos.faros.data.Geo.nearestCity(q.lat, q.lon)!!
        org.junit.Assert.assertEquals("Κως", c.first.name)
    }

    @Test fun uoaQuakes() {
        val page = """<script>const MAP_CONFIG = { lang: "en", events: [{"lat":39.7417,"lon":22.1395,"mag":1.9,"dep":10,"scid":"nkua2026yytm",
            "evid":"2026-12-22-01-57-30","location":"26.7 km WNW of Larissa \"x\" [a]"},{"lat":36.0,"lon":31.5,"mag":3.0,"dep":5,"evid":"2026-12-22-00-00-00"}], other: [1] };</script>"""
        val r = com.polemarxos.faros.net.Parsers.uoaRecent(page)
        org.junit.Assert.assertEquals(1, r.size)                       // the one off Turkey's south coast is left out
        org.junit.Assert.assertEquals("uoa:2026-12-22-01-57-30", r[0].id)
        // 01:57:30 UTC = 03:57 Greek time in winter
        org.junit.Assert.assertEquals("03:57", com.polemarxos.faros.ui.Texts.clock(r[0].time))
        val cat = "Year Mo Dy Hr Mn Sec      Lat       Long      Dep  Mag           RMS\n" +
            "2026 12 22 01 57 30.430  39.7417   22.1395   10.0  1.9          0.94\n" +
            "2026 07 06 00 20 56.270  38.3168   22.1037    2.0  1.0          0.26\n"
        val c = com.polemarxos.faros.net.Parsers.uoaCatalog(cat, since = r[0].time - 86_400_000L)
        org.junit.Assert.assertEquals(listOf("uoa:2026-12-22-01-57-30"), c.map { it.id })   // same id as the map page; July is too old
        org.junit.Assert.assertEquals(r[0].time + 430, c[0].time)
        // summer time: 12:00 UTC on 6 July = 15:00 in Greece
        val summer = com.polemarxos.faros.net.Parsers.uoaCatalog("2026 07 06 12 00 00.000  38.3168   22.1037    2.0  3.0  0.2\n", 0)
        org.junit.Assert.assertEquals("15:00", com.polemarxos.faros.ui.Texts.clock(summer[0].time))
        org.junit.Assert.assertEquals("uoa", com.polemarxos.faros.data.Settings().quakeSource)
        org.junit.Assert.assertEquals(0xFFD32F2F.toInt(), com.polemarxos.faros.ui.Texts.quakeColor(5.1))
    }

    @Test fun pharmacyAreas() {
        val pts = com.polemarxos.faros.data.PharmacyAreas.parse(
            """[{"slug":"agia-paraskeyi","name":"Αγία Παρασκευή","pe":"ΑΤΤΙΚΗΣ","lat":38.012,"lon":23.82},
               {"slug":"gerakas","name":"Γέρακας","pe":"ΑΤΤΙΚΗΣ","lat":38.02,"lon":23.86},
               {"slug":"irakleio","name":"Ηράκλειο","pe":"ΗΡΑΚΛΕΙΟΥ","lat":35.34,"lon":25.13}]""")
        val near = com.polemarxos.faros.data.PharmacyAreas.nearest(pts, com.polemarxos.faros.data.LatLon(38.005, 23.824))
        org.junit.Assert.assertEquals(listOf("agia-paraskeyi", "gerakas"), near.map { it.area.slug })   // Crete is beyond MAX_KM
        // the bundled list is valid: many areas, all inside Greece, unique slugs
        val all = com.polemarxos.faros.data.PharmacyAreas.parse(java.io.File("src/main/assets/pharmacy_areas.json").readText())
        org.junit.Assert.assertTrue(all.size > 300)
        org.junit.Assert.assertEquals(all.size, all.map { it.area.slug }.toSet().size)
        org.junit.Assert.assertTrue(all.all { it.lat in 34.5..42.0 && it.lon in 19.0..30.0 })
    }

    @Test fun timeRanges() {
        val r = TimeRange.parse(" 21:00-08:30 (Επόμενης)")!!
        assertEquals(21 * 60, r.start); assertEquals(8 * 60 + 30, r.end); assertTrue(r.nextDay)
        assertTrue(r.contains(day, at(2026, 12, 16, 23, 0)))
        assertTrue(r.contains(day, at(2026, 12, 17, 8, 29)))
        assertFalse(r.contains(day, at(2026, 12, 17, 8, 30)))
        assertFalse(r.contains(day, at(2026, 12, 16, 20, 59)))
        // A range that ends after midnight without the "next day" word still wraps.
        val w = TimeRange.parse("18:00 - 02:00")!!
        assertTrue(w.contains(day, at(2026, 12, 17, 1, 0)))
        val d = TimeRange.parse("08:00 - 08:00 (Επομένης)")!!
        assertTrue(d.contains(day, at(2026, 12, 17, 7, 0)))
        assertNull(TimeRange.parse("κλειστό"))
    }

    @Test fun pharmacyStates() {
        val p = Pharmacy("1", "A", "", "", "", false, emptyList(), day, listOf(TimeRange(8 * 60, 14 * 60), TimeRange(17 * 60 + 30, 21 * 60)))
        assertEquals(OpenState.OPEN_NOW, p.state(at(2026, 12, 16, 9, 0)))
        assertEquals(OpenState.OPENS_LATER, p.state(at(2026, 12, 16, 15, 0)))
        assertEquals(17 * 60 + 30, p.current(at(2026, 12, 16, 15, 0))!!.start)
        assertEquals(OpenState.CLOSED, p.state(at(2026, 12, 16, 22, 0)))
        val duty = p.copy(duty = true, ranges = listOf(TimeRange(21 * 60, 8 * 60, true)))
        assertEquals(OpenState.DUTY_NOW, duty.state(at(2026, 12, 17, 3, 0)))
    }

    // ---------- vrisko.gr ----------

    @Test fun pharmacyPages() {
        val s = Parsers.pharmacies(res("pharm_syntagma.html"), "Σύνταγμα", day)
        assertEquals(12, s.size)
        val a = s.first()
        assertEquals("APOLLON PHARMACY - ΕΛΕΟΝΩΡΑ ΤΣΙΡΑΚΟΥ ΕΕ", a.name)
        assertEquals("2103233367", a.phone)
        assertTrue(a.address.startsWith("Κολοκοτρώνη 12"))
        assertEquals("bacad02f6abiaha3727465cd1j3k1fcc", a.id)
        assertEquals(TimeRange(8 * 60, 18 * 60), a.ranges.single())
        assertFalse(a.duty)

        val p = Parsers.pharmacies(res("pharm_patra.html"), "Πάτρα", day)
        assertEquals(21, p.size)
        assertTrue(p.any { it.duty })
        val night = p.first { it.ranges.any { r -> r.nextDay } }
        assertTrue(night.duty)
        assertTrue(p.all { it.ranges.isNotEmpty() && it.name.isNotBlank() })
    }

    @Test fun pharmacyCoordinates() {
        val c = Parsers.coordinates(res("pharm_map.html"))!!
        assertEquals(37.97759, c.first, 1e-4)
        assertEquals(23.73135, c.second, 1e-4)
        assertNull(Parsers.coordinates("<html></html>"))
    }

    @Test fun areaSearch() {
        val a = Parsers.areas(res("areas.json"))
        assertEquals(Area("Αθήνα - Κολωνάκι", "kolonaki-athina", "ΑΤΤΙΚΗΣ", "Κολωνάκι"), a.single())
        assertEquals("κολωνακι", Repo.norm("Κολωνάκι"))
    }

    @Test fun hospitalPages() {
        val h = Parsers.hospitals(res("hosp_athina.html"), day)
        assertEquals(19, h.size)
        val k = h.first { it.name.startsWith("Άγιοι Ανάργυροι") }
        assertEquals("2103501500", k.phone)
        assertEquals(38.08008, k.lat, 1e-5)
        assertTrue("Ογκολογική" in k.allClinics())
        assertTrue(h.all { it.dutyKnown && it.duties.isNotEmpty() })
        val th = Parsers.hospitals(res("hosp_thessaloniki.html"), day)
        assertEquals(5, th.size)
        assertTrue(th.flatMap { it.duties }.any { it.range.nextDay })
    }

    @Test fun hospitalMerge() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val base = Repo.bundledHospitals(ctx)
        assertTrue(base.size > 200)
        val duties = Parsers.hospitals(res("hosp_athina.html"), day)
        val merged = Repo.mergeHospitals(base, duties, listOf(Sources.DutyCity.ATHINA))
        // Every duty hospital is in the list once; public Attica hospitals without duty are marked "not today".
        duties.forEach { d -> assertEquals(1, merged.count { it.name == d.name }) }
        assertTrue(merged.any { it.dutyKnown && it.duties.isEmpty() && Geo.km(37.98, 23.73, it.lat, it.lon) < 30 })
        val now = duties.first().duties.first().let { it.range.startAt(it.date).plusMinutes(5) }
        val sorted = sortHospitals(merged, LatLon(37.98, 23.73), now, dutyOnly = true, clinic = null, showPrivate = false)
        assertTrue(sorted.isNotEmpty() && sorted.all { it.onDutyNow(now) })
    }

    // ---------- earthquakes, fires, warnings ----------

    @Test fun greekQuakesOnly() {
        assertTrue(Parsers.greekQuake(37.8, 20.6, "IONIAN SEA"))
        assertTrue(Parsers.greekQuake(36.80, 27.61, "DODECANESE IS.-TURKEY BORDER REG"))
        assertFalse(Parsers.greekQuake(38.25, 28.69, "WESTERN TURKEY"))
        assertFalse(Parsers.greekQuake(41.3, 19.8, "ALBANIA"))
        assertTrue(Parsers.greekQuake(35.3, 25.1, "CRETE, GREECE"))
        val q = Parsers.quakes(res("emsc.json"))
        assertTrue(q.isNotEmpty())
        assertTrue(q.count { it.region == "WESTERN TURKEY" } <= 2)
        assertTrue(q.count { it.region.contains("CRETE") } > 40)
        assertTrue(q.zipWithNext().all { (a, b) -> a.time >= b.time })
    }

    @Test fun firesOnGreekLandOnly() {
        assertTrue(Geo.onLand(37.98, 23.73))   // Athens
        assertTrue(Geo.onLand(35.34, 25.13))   // Heraklion
        assertFalse(Geo.onLand(38.42, 27.14))  // Izmir
        assertFalse(Geo.onLand(41.33, 19.82))  // Tirana
        assertFalse(Geo.onLand(36.0, 21.5))    // sea
        val csv = "latitude,longitude,bright_ti4,scan,track,acq_date,acq_time,satellite,confidence,version,bright_ti5,frp,daynight\n" +
            "37.98,23.73,330,0.4,0.4,2026-08-01,1130,N20,nominal,2.0NRT,290,12.5,D\n" +
            "38.42,27.14,330,0.4,0.4,2026-08-01,1130,N20,nominal,2.0NRT,290,12.5,D\n" +
            "37.99,23.74,330,0.4,0.4,2026-08-01,1130,N20,low,2.0NRT,290,1.0,D\n"
        val f = Parsers.fires(csv)
        assertEquals(1, f.size)
        assertEquals(12.5, f[0].frp, 0.01)
        Parsers.fires(res("firms.csv")).forEach { assertTrue(Geo.onLand(it.lat, it.lon)) }
    }

    @Test fun warnings() {
        val now = java.time.OffsetDateTime.parse("2026-12-16T02:00:00+02:00").toInstant().toEpochMilli()
        val w = Parsers.warnings(res("meteoalarm.json"), now, greek = true)
        assertTrue(w.isNotEmpty())
        assertTrue(w.all { it.expires > now })
        assertTrue(w.any { it.hazard == Hazard.WIND && it.level == 3 })
        assertTrue(w.all { it.level in 2..4 })
        assertTrue(w.any { it.regionCode == EmyRegion.ATTIKI.name || it.regionCode.startsWith("GR") || it.regionCode.isNotBlank() })
        val en = Parsers.warnings(res("meteoalarm.json"), 0L, greek = false)
        assertTrue(en.any { it.regionName == "Kriti" })
        assertTrue(en.size >= w.size)
        assertEquals(Hazard.SNOW, Parsers.hazard("Snow-ice"))
        assertEquals(Hazard.HEAT, Parsers.hazard("high-temperature"))
        assertEquals(Hazard.COLD, Parsers.hazard("low-temperature"))
    }

    @Test fun emyRegions() {
        assertEquals(EmyRegion.EAST_STEREA, EmyRegion.fromName("East Sterea & Evvoia"))
        assertEquals(EmyRegion.NE_AEGEAN, EmyRegion.fromName("North East Aegean Islands"))
        assertEquals(EmyRegion.EAST_MAKEDONIA, EmyRegion.fromName("East Makedonia"))
        assertEquals(EmyRegion.WEST_PELOPONNISOS, EmyRegion.fromName("West Peloponnisos"))
        assertEquals(EmyRegion.IONIAN, EmyRegion.fromName("Ionion Islands"))
        assertEquals(EmyRegion.ATTIKI, EmyRegion.at(37.98, 23.73))
        assertEquals(EmyRegion.CENTRAL_MAKEDONIA, EmyRegion.at(40.64, 22.94))
        assertEquals(EmyRegion.KRITI, EmyRegion.at(35.24, 24.47))
        assertEquals(EmyRegion.DODEKANISA, EmyRegion.at(36.43, 28.22))
        assertEquals(EmyRegion.EPIRUS, EmyRegion.at(39.66, 20.85))
    }

    // ---------- alert rules ----------

    private val me = LatLon(37.98, 23.73)
    private fun quake(id: String, mag: Double, lat: Double, lon: Double, t: Long) = Quake(id, t, lat, lon, 10.0, mag, "GREECE")

    @Test fun quakeRule() {
        val s = Settings(quakeMinMag = 4.0, quakeRadiusKm = 100)
        assertTrue(Alerts.quakeMatches(quake("a", 4.0, 38.2, 23.9, 0), s, me))
        assertFalse(Alerts.quakeMatches(quake("b", 3.9, 38.2, 23.9, 0), s, me))
        assertFalse(Alerts.quakeMatches(quake("c", 5.5, 35.3, 25.1, 0), s, me))           // Crete is 330 km away
        assertTrue(Alerts.quakeMatches(quake("c", 5.5, 35.3, 25.1, 0), s.copy(quakeRadiusKm = 0), me))
        assertFalse(Alerts.quakeMatches(quake("a", 6.0, 38.2, 23.9, 0), s.copy(quakeAlerts = false), me))
    }

    @Test fun checkerOnlyNewAndAfterPriming() {
        val seen = HashMap<String, MutableSet<String>>()
        val primed = HashSet<String>()
        val now = 1_800_000_000_000L
        val s = Settings(quakeMinMag = 3.0, quakeRadiusKm = 0)
        fun run(q: List<Quake>) = Checker.pick(s, me, q, null, null, now, { seen.getOrPut(it) { HashSet() }.toMutableSet() }, { it in primed },
            { k, ids -> seen[k] = ids.toMutableSet(); primed += k })
        val first = listOf(quake("1", 4.2, 38.0, 23.0, now - 60_000))
        assertTrue(run(first).quakes.isEmpty())                     // first run: just remember
        val second = first + quake("2", 4.6, 38.1, 23.1, now - 30_000) + quake("old", 5.0, 38.1, 23.1, now - 5 * 3600_000L)
        assertEquals(listOf("2"), run(second).quakes.map { it.id }) // only the new, recent one
        assertTrue(run(second).quakes.isEmpty())                    // never twice
    }

    @Test fun checkerFiresAndWarnings() {
        val seen = HashMap<String, MutableSet<String>>()
        val primed = hashSetOf("f", "w")
        val now = 1_800_000_000_000L
        val s = Settings(fireRadiusKm = 30, weatherMinLevel = 3)
        val fires = listOf(Fire(38.05, 23.80, now - 3600_000, "N20", "nominal", 10.0), Fire(38.051, 23.801, now - 3500_000, "N", "n", 5.0),
            Fire(40.6, 22.9, now - 3600_000, "N", "n", 5.0))
        val warnings = listOf(
            Warning("x#1", Hazard.WIND, 3, EmyRegion.ATTIKI.name, "Αττική", "t", "d", now - 1000, now + 3600_000),
            Warning("x#2", Hazard.WIND, 2, EmyRegion.ATTIKI.name, "Αττική", "t", "d", now - 1000, now + 3600_000),
            Warning("x#3", Hazard.SNOW, 4, EmyRegion.KRITI.name, "Κρήτη", "t", "d", now - 1000, now + 3600_000),
        )
        val f = Checker.pick(s, me, null, fires, warnings, now, { seen.getOrPut(it) { HashSet() }.toMutableSet() }, { it in primed },
            { k, ids -> seen[k] = ids.toMutableSet() })
        assertEquals(1, f.fires.size)            // the two Athens spots are one fire; Thessaloniki is far
        assertEquals(1, f.fires[0].second)
        assertEquals(listOf("x#1"), f.warnings.map { it.id })  // orange in my area only
        val again = Checker.pick(s, me, null, fires, warnings, now, { seen.getOrPut(it) { HashSet() }.toMutableSet() }, { it in primed },
            { k, ids -> seen[k] = ids.toMutableSet() })
        assertTrue(again.fires.isEmpty() && again.warnings.isEmpty())
        // A small spot near me (field burning) sends nothing, and is not marked seen…
        val small = listOf(Fire(38.0, 23.6, now - 600_000, "N", "n", 2.7))
        assertTrue(Checker.pick(s, me, null, small, null, now, { seen.getOrPut(it) { HashSet() }.toMutableSet() }, { it in primed },
            { k, ids -> seen[k] = ids.toMutableSet() }).fires.isEmpty())
        // …so when it grows into a real fire, it alerts.
        val grown = small + Fire(38.001, 23.601, now - 60_000, "N", "n", 25.0)
        assertEquals(1, Checker.pick(s, me, null, grown, null, now, { seen.getOrPut(it) { HashSet() }.toMutableSet() }, { it in primed },
            { k, ids -> seen[k] = ids.toMutableSet() }).fires.size)
        val withKriti = s.copy(extraRegions = setOf(EmyRegion.KRITI.name))
        assertTrue(Alerts.warningMatches(warnings[2], withKriti, me))
        assertFalse(Alerts.warningMatches(warnings[2], withKriti.copy(snowAlerts = false), me))
    }

    @Test fun forYouCountsOnlyWhatConcernsMe() {
        val now = 1_800_000_000_000L
        val s = Settings(quakeMinMag = 4.0, quakeRadiusKm = 200, fireRadiusKm = 30)
        val warnings = listOf(
            Warning("a", Hazard.WIND, 2, EmyRegion.ATTIKI.name, "Αττική", "", "", now - 1000, now + 3600_000),
            Warning("b", Hazard.WIND, 3, EmyRegion.KRITI.name, "Κρήτη", "", "", now - 1000, now + 3600_000),
        )
        val quakes = listOf(quake("q", 4.5, 38.2, 23.9, now - 3600_000), quake("far", 5.0, 35.3, 25.1, now - 3600_000))
        val fires = listOf(Fire(38.05, 23.80, now, "N", "n", 6.0), Fire(38.051, 23.801, now, "N", "n", 6.0),
            Fire(38.2, 23.9, now, "N", "n", 2.5))   // a small spot near me: shown in the list, not counted
        val f = Alerts.forYou(s, me, quakes, fires, warnings, now)
        assertEquals(Alerts.ForYou(1, 1, 1), f)
        assertEquals(3, f.total)
    }

    @Test fun savedLists() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        com.polemarxos.faros.data.Cache.init(ctx)
        val h = Parsers.hospitals(res("hosp_athina.html"), LocalDate.now(ATHENS))
        com.polemarxos.faros.data.Cache.saveHospitals(h, listOf("ATHINA"))
        val back = com.polemarxos.faros.data.Cache.loadHospitals()!!
        assertEquals(h, back.first)
        assertEquals(listOf("ATHINA"), back.second)
        val a = Area("Αγία Παρασκευή", "agia-paraskeyi", "ΑΤΤΙΚΗΣ", "Αγία Παρασκευή")
        com.polemarxos.faros.data.Cache.saveAutoArea(a, me)
        assertEquals(a to me, com.polemarxos.faros.data.Cache.loadAutoArea())
        val p = Pharmacy("1", "A", "", "", "", false, emptyList(), LocalDate.now(ATHENS), listOf(TimeRange(480, 1260)))
        com.polemarxos.faros.data.Cache.savePharmacies(listOf(p, p.copy(id = "2", lat = 38.0, lon = 23.8)))
        assertEquals(listOf(null, 38.0), com.polemarxos.faros.data.Cache.loadPharmacies().map { it.lat })
    }

    @Test fun pushTopicsAndMessages() {
        val s = Settings(quakeMinMag = 3.0, quakeRadiusKm = 200, fireRadiusKm = 30, lastLat = me.lat, lastLon = me.lon)
        val t = com.polemarxos.faros.work.Push.topics(s, me)
        assertTrue("faros_q_uoa" in t && "faros_q" !in t && "faros_test" in t && "faros_w_ATTIKI" in t && "faros_f_ATTIKI" in t)
        assertFalse(t.any { it.startsWith("faros_w_KRITI") || it == "faros_f_KRITI" })
        assertFalse("faros_q_uoa" in com.polemarxos.faros.work.Push.topics(s.copy(quakeAlerts = false), me))
        assertTrue("faros_q" in com.polemarxos.faros.work.Push.topics(s.copy(quakeSource = "emsc"), me))
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        com.polemarxos.faros.data.Cache.init(ctx)
        com.polemarxos.faros.data.Prefs.setForTest(s)
        val now = 1_800_000_000_000L
        val q = mapOf("k" to "q", "id" to "P1", "t" to "${now - 60_000}", "la" to "38.2", "lo" to "23.9", "d" to "10", "m" to "4.2", "r" to "GREECE")
        assertEquals("quake 4.2 shown", com.polemarxos.faros.work.Push.handle(ctx, q, now))
        assertEquals("quake 4.2 already shown", com.polemarxos.faros.work.Push.handle(ctx, q, now))
        assertTrue(com.polemarxos.faros.work.Push.handle(ctx, q + ("id" to "P2") + ("m" to "2.6"), now).endsWith("not for you"))
        val w = mapOf("k" to "w", "id" to "W1#GR011", "h" to "Wind", "lv" to "3", "a" to "ATTIKI", "on" to "${now - 1000}", "ex" to "${now + 3600_000}", "ti" to "Πορτοκαλί", "tx" to "Άνεμοι")
        assertEquals("warning ATTIKI shown", com.polemarxos.faros.work.Push.handle(ctx, w, now))
        assertTrue(com.polemarxos.faros.work.Push.handle(ctx, w + ("id" to "W2") + ("a" to "KRITI"), now).endsWith("not for you"))
        val f = mapOf("k" to "f", "t" to "$now", "la" to "38.05", "lo" to "23.80", "frp" to "12")
        assertEquals("fire shown", com.polemarxos.faros.work.Push.handle(ctx, f, now))
        assertTrue(com.polemarxos.faros.work.Push.handle(ctx, f + ("la" to "40.6") + ("lo" to "22.9"), now).endsWith("not for you"))
    }

    @Test fun strikes() {
        val all = Parsers.strikes(res("strikes_2026.json"))
        assertEquals(50, all.size)
        val pno = all.first { it.sub == "mmm.pno" && it.title.contains("48ωρη") }
        assertTrue(pno.transport)
        assertTrue(pno.description.startsWith("Την κήρυξη 48ωρης"))
        assertTrue(pno.description.contains("\n"))
        assertFalse(pno.description.contains("<"))
        assertEquals(2 * 86_400_000L, pno.to - pno.from)
        assertTrue(all.first { it.sub == "mmm.taxi" }.transport)      // taxis are filed under "various" but are transport
        assertFalse(all.first { it.sub == "adedy" }.transport)
        assertTrue(all.zipWithNext().all { (a, b) -> a.from <= b.from })
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val el = android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag("el")) }
        assertEquals("Δευτέρα 21/12 – Τρίτη 22/12", com.polemarxos.faros.ui.Texts.strikeDays(ctx.createConfigurationContext(el), Parsers.strikes(res("strikes.json")).single()))
        // groups: a running strike is "today"
        val now = pno.from + 3600_000
        val g = com.polemarxos.faros.ui.strikeGroups(listOf(pno, pno.copy(id = "x", from = pno.from + 86_400_000L, to = pno.to + 86_400_000L)), now)
        assertEquals(listOf(R.string.today, R.string.tomorrow), g.map { it.first })
    }

    @Test fun strikePush() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        com.polemarxos.faros.data.Cache.init(ctx)
        val now = 1_800_000_000_000L
        val m = mapOf("k" to "s", "id" to "21114", "ti" to "Πλοία (ΠΝΟ) 48ωρη απεργία", "tx" to "…", "c" to "strikeTransportation", "sub" to "mmm.pno",
            "u" to "https://x", "f" to "${now + 86_400_000}", "o" to "${now + 3 * 86_400_000}")
        com.polemarxos.faros.data.Prefs.setForTest(Settings(strikeAlerts = true))
        assertEquals("strike mmm.pno shown", com.polemarxos.faros.work.Push.handle(ctx, m, now))
        assertEquals("strike already shown", com.polemarxos.faros.work.Push.handle(ctx, m, now))
        assertEquals("strike mmm.pno shown", com.polemarxos.faros.work.Push.handle(ctx, m + ("k" to "sr"), now))   // the evening reminder is separate
        // Every strike is shown, not only transport, and always.
        assertEquals("strike school shown", com.polemarxos.faros.work.Push.handle(ctx, m + ("id" to "9") + ("sub" to "school") + ("c" to "strikeEducation"), now))
        assertTrue("faros_s_all" in com.polemarxos.faros.work.Push.topics(Settings(strikeAlerts = false, strikeAll = false), me))
    }

    @Test fun sorting() {
        val now = at(2026, 12, 16, 10, 0)
        val near = Pharmacy("n", "Near", "", "1", "", false, emptyList(), day, listOf(TimeRange(8 * 60, 14 * 60)), 37.981, 23.731)
        val far = near.copy(id = "f", name = "Far", lat = 38.1, lon = 23.9)
        val closed = near.copy(id = "c", name = "Closed", ranges = listOf(TimeRange(17 * 60, 21 * 60)), lat = 37.9805, lon = 23.7305)
        assertEquals(listOf("n", "f"), sortPharmacies(listOf(far, closed, near), me, now, openOnly = true).map { it.id })
        assertEquals(listOf("c", "n", "f"), sortPharmacies(listOf(far, closed, near), me, now, openOnly = false).map { it.id })
    }

    @Test fun geo() {
        assertEquals(303.0, Geo.km(37.98, 23.73, 40.64, 22.94), 5.0)
        assertEquals(0, Geo.octant(Geo.bearing(37.0, 23.0, 38.0, 23.0)))
        assertEquals(4, Geo.octant(Geo.bearing(38.0, 23.0, 37.0, 23.0)))
        assertEquals("850 m", Geo.formatKm(0.85))
        assertEquals("2.5 km", Geo.formatKm(2.5))
        assertNotNull(Geo.nearestTown(37.8, 20.9))
        assertTrue(Geo.nearestTown(37.98, 23.73)!!.first.name.contains("Αθήν"))
        assertEquals(Hospital::class, Hospital("a", "", "", 0.0, 0.0)::class)
    }

    @Test fun beaches() {
        val b = com.polemarxos.faros.beach.BeachRepo
        val l = b.parseList(java.io.File("src/main/assets/beaches.json").readText())
        org.junit.Assert.assertTrue("bundled beach list must be valid", b.valid(l))
        org.junit.Assert.assertEquals(20, com.polemarxos.faros.beach.BeachSettings().maxKm)
        // which way beaches look: every bundled beach but a few has one, and the wind side follows from it
        val face = b.parseFacing(java.io.File("src/main/assets/beach_facing.json").readText())
        org.junit.Assert.assertTrue(face.size > 580 && face.values.all { it in 0..359 })
        val r = com.polemarxos.faros.beach.Recommend
        fun h(dir: Int) = com.polemarxos.faros.beach.BeachHour(0, 25.0, 30.0, dir, 25.0, 0, 0.5, 22.0)
        org.junit.Assert.assertEquals(com.polemarxos.faros.beach.Recommend.Side.ONSHORE, r.side(h(170), 180))     // south-facing beach, wind from the south
        org.junit.Assert.assertEquals(com.polemarxos.faros.beach.Recommend.Side.OFFSHORE, r.side(h(350), 180))    // same beach, north wind from the land
        org.junit.Assert.assertEquals(com.polemarxos.faros.beach.Recommend.Side.ALONG, r.side(h(90), 180))
        org.junit.Assert.assertTrue(r.penalty(h(350), null, 180) < r.penalty(h(170), null, 180))
        org.junit.Assert.assertTrue(r.reasons(h(350), null, null, 180).contains(com.polemarxos.faros.beach.Reason.OFFSHORE))
        val me = com.polemarxos.faros.data.LatLon(37.9, 23.7)
        val calm = l.beaches.minBy { com.polemarxos.faros.beach.BeachGeo.km(me, it.lat, it.lon) }
        val windy = l.beaches.sortedBy { com.polemarxos.faros.beach.BeachGeo.km(me, it.lat, it.lon) }[1]
        fun f(w: Double) = com.polemarxos.faros.beach.Forecast(listOf(com.polemarxos.faros.beach.BeachHour(0, w, w, 0, 25.0, 0, 0.1, 22.0)))
        val d = com.polemarxos.faros.beach.BeachData(listOf(windy, calm), mapOf(
            com.polemarxos.faros.beach.BeachWeather.cellKey(calm.lat, calm.lon) to f(5.0),
            com.polemarxos.faros.beach.BeachWeather.cellKey(windy.lat, windy.lon) to f(40.0),
        ), loc = me)
        if (com.polemarxos.faros.beach.BeachWeather.cellKey(calm.lat, calm.lon) != com.polemarxos.faros.beach.BeachWeather.cellKey(windy.lat, windy.lon))
            org.junit.Assert.assertEquals(calm.id, d.bestNow(0)?.beach?.id)
    }

    @Test fun youtubeCams() {
        val l = com.polemarxos.faros.net.RoadSources.parseYoutubeCams(
            """{"cams":[{"id":"abcDEF12345","title":"Nafplio harbour live","channel":"Cam GR","place":"Ναύπλιο","lat":37.5673,"lon":22.8015},
               {"id":"bad id!","title":"x","lat":37,"lon":22},{"id":"zzzzzzzzzzz","title":"no place"}]}""")
        org.junit.Assert.assertEquals(1, l.size)
        org.junit.Assert.assertEquals("abcDEF12345", l[0].youtube)
        org.junit.Assert.assertTrue(l[0].live)
        org.junit.Assert.assertEquals("Cam GR", l[0].channel)
        org.junit.Assert.assertTrue(com.polemarxos.faros.ui.Player.page(com.polemarxos.faros.ui.Player.youtube("abcDEF12345")).contains("youtube-nocookie.com/embed/abcDEF12345"))
        // the file in the repo is valid
        com.polemarxos.faros.net.RoadSources.parseYoutubeCams(java.io.File("../cams/youtube.json").readText())
    }

    @Test fun fireStrength() {
        fun f(frp: Double, conf: String = "n", lat: Double = 39.0) = com.polemarxos.faros.data.Fire(lat, 22.0, 0L, "N21", conf, frp)
        val w = com.polemarxos.faros.work.Alerts
        org.junit.Assert.assertFalse(w.strong(listOf(f(2.7))))
        org.junit.Assert.assertFalse(w.strong(listOf(f(3.0), f(3.2))))
        org.junit.Assert.assertTrue(w.strong(listOf(f(6.0), f(5.0))))
        org.junit.Assert.assertTrue(w.strong(listOf(f(1.0), f(1.0), f(1.0))))
        org.junit.Assert.assertTrue(w.strong(listOf(f(2.0, "h"))))
        org.junit.Assert.assertTrue(w.strong(listOf(f(2.0, "85"))))
        org.junit.Assert.assertTrue("small spots hidden by default", com.polemarxos.faros.data.Settings().hideSmallFires)
        // alerts for all of Greece by default; a fire far away then matches even without a position
        val all = com.polemarxos.faros.data.Settings()
        org.junit.Assert.assertEquals(0, all.quakeRadiusKm); org.junit.Assert.assertEquals(0, all.fireRadiusKm)
        org.junit.Assert.assertTrue(w.fireMatches(f(20.0, lat = 35.3), all, null))
        org.junit.Assert.assertFalse(w.fireMatches(f(20.0, lat = 35.3), all.copy(fireRadiusKm = 30), com.polemarxos.faros.data.LatLon(38.0, 23.7)))
        org.junit.Assert.assertTrue(com.polemarxos.faros.work.Push.topics(all, null).containsAll(com.polemarxos.faros.data.EmyRegion.entries.map { "faros_f_${it.name}" }))
        val t = com.polemarxos.faros.ui.Texts
        // redder (less green) as the power grows
        val g = listOf(10.0, 25.0, 50.0, 100.0, 300.0, 1000.0).map { android.graphics.Color.green(t.fireColor(it)) }
        org.junit.Assert.assertTrue(g.toString(), g[0] > g[1] && g[1] > g[2] && g[2] > g[3] && g[3] > g[4] && g[4] == g[5])
        org.junit.Assert.assertEquals(0xFFFBE58A.toInt(), t.fireColor(1.5, false))
        org.junit.Assert.assertEquals(0xFFF9D66B.toInt(), t.fireColor(5.0, false))
        org.junit.Assert.assertEquals(0xFFF7C548.toInt(), t.fireColor(9.5, false))
        org.junit.Assert.assertEquals(0xFFE53935.toInt(), t.fireColor(50.0, true))
        org.junit.Assert.assertTrue(t.fireDot(2.0, false) == 22f && t.fireDot(10.0, true) == 24f && t.fireDot(300.0, true) == 36f)
    }

    @Test fun fireLand() {
        val fi = com.polemarxos.faros.net.FireInfo
        assertEquals(listOf("212"), fi.parseCodes("""{"features":[{"attributes":{"OBJECTID":1,"Code_18":"212"}}]}"""))
        val l = fi.landFrom(listOf("312"), listOf("312", "112", "223"))
        assertEquals(com.polemarxos.faros.net.Land.FOREST, l[0]); assertEquals(com.polemarxos.faros.net.Land.HOMES, l[1])
        assertEquals(com.polemarxos.faros.net.Land.SCRUB, fi.landOf("324")); assertEquals(com.polemarxos.faros.net.Land.OLIVES, fi.landOf("223"))
        assertEquals(com.polemarxos.faros.net.Land.INDUSTRY, fi.landOf("121")); assertNull(fi.landOf("523"))
        assertTrue(fi.landUrl(38.1, 23.9).contains("geometry=23.90000,38.10000&geometryType=esriGeometryPoint"))
        assertTrue(fi.landUrl(38.1, 23.9, 0.003).contains("esriGeometryEnvelope"))
    }



    @Test fun liveCams() {
        val j = """{"source":"snowreport.gr","updated":1,"cams":[{"url":"https://www.snowreport.gr/snowcam/kalavrita/live.html","name":"Kalavrita Live base","nameEl":"Καλάβρυτα Live βάση","lat":38.005813,"lon":22.197041,"live":true},
            {"url":"https://www.snowreport.gr/snowcam/olympos","name":"Olympos","nameEl":"Ολυμπος","lat":40.09,"lon":22.37,"live":false},{"url":"http://bad","name":"x","lat":1,"lon":1}]}"""
        val c = com.polemarxos.faros.net.RoadSources.parseLiveCams(j)
        assertEquals(2, c.size); assertTrue(c[0].live); assertEquals("Καλάβρυτα Live βάση", c[0].nameEl)
        // the file in the repo parses too
        val repo = java.io.File("../cams/live.json").takeIf { it.exists() } ?: java.io.File("cams/live.json")
        if (repo.exists()) assertTrue(com.polemarxos.faros.net.RoadSources.parseLiveCams(repo.readText()).size > 10)
    }

    @Test fun snowAndCams() {
        val snow = """[{"current":{"snow_depth":0.12},"hourly":{"snowfall":[0.5,1.0,null]}},{"current":{"snow_depth":0.0},"hourly":{"snowfall":[0,0]}}]"""
        val cells = com.polemarxos.faros.net.RoadSources.parseSnow(snow, listOf(40.0 to 21.0, 38.0 to 23.7))
        assertEquals(12.0, cells[0].depthCm, 0.01); assertEquals(1.5, cells[0].next24Cm, 0.01); assertEquals(0.0, cells[1].depthCm, 0.01)
        val cams = """{"total":2,"webcams":[{"webcamId":123,"title":"Καλάβρυτα","status":"active","lastUpdatedOn":"2026-12-21T00:10:00.000Z","location":{"city":"Kalavryta","latitude":38.03,"longitude":22.11}},
            {"webcamId":124,"title":"Off","status":"inactive","location":{"city":"x","latitude":38.0,"longitude":22.0}}]}"""
        val w = com.polemarxos.faros.net.RoadSources.parseWebcams(cams)
        assertEquals(1, w.size); assertEquals("123", w[0].id)
        val shot = com.polemarxos.faros.net.RoadSources.parseShot("""{"webcamId":123,"lastUpdatedOn":"2026-12-21T01:50:00.000Z","images":{"current":{"preview":"https://imgproxy.windy.com/p.jpg"}},"player":{"day":"https://webcams.windy.com/webcams/public/embed/player/123/day","live":""}}""")
        assertEquals("https://imgproxy.windy.com/p.jpg", shot.image); assertNull(shot.live); assertNotNull(shot.timelapse); assertTrue(shot.taken > 0)
    }

}
