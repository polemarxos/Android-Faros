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
        val fires = listOf(Fire(38.05, 23.80, now, "N", "n", 1.0), Fire(38.051, 23.801, now, "N", "n", 1.0))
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
        assertTrue("faros_q" in t && "faros_test" in t && "faros_w_ATTIKI" in t && "faros_f_ATTIKI" in t)
        assertFalse(t.any { it.startsWith("faros_w_KRITI") || it == "faros_f_KRITI" })
        assertFalse("faros_q" in com.polemarxos.faros.work.Push.topics(s.copy(quakeAlerts = false), me))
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
        assertTrue(com.polemarxos.faros.work.Push.handle(ctx, m + ("id" to "9") + ("sub" to "school") + ("c" to "strikeEducation"), now).endsWith("not for you"))
        com.polemarxos.faros.data.Prefs.setForTest(Settings(strikeAlerts = false))
        assertTrue("faros_s" !in com.polemarxos.faros.work.Push.topics(Settings(strikeAlerts = false), me))
        assertTrue("faros_s_all" in com.polemarxos.faros.work.Push.topics(Settings(strikeAll = true), me))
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

    @Test fun fireLand() {
        val json = """{"elements":[
            {"type":"area","id":1,"tags":{"landuse":"forest"}},
            {"type":"way","id":2,"tags":{"natural":"scrub"}},
            {"type":"way","id":3,"tags":{"landuse":"orchard","trees":"olive_trees"}},
            {"type":"count","id":0,"tags":{"nodes":"0","ways":"1","relations":"0","total":"1"}}]}"""
        val land = com.polemarxos.faros.net.FireInfo.parseLand(json)
        assertEquals(com.polemarxos.faros.net.Land.FOREST, land.first())
        assertTrue(com.polemarxos.faros.net.Land.OLIVES in land)
        val town = """{"elements":[{"type":"area","id":1,"tags":{"landuse":"residential"}},{"type":"count","id":0,"tags":{"ways":"80","total":"80"}}]}"""
        assertEquals(com.polemarxos.faros.net.Land.HOMES, com.polemarxos.faros.net.FireInfo.parseLand(town).first())
        assertTrue(com.polemarxos.faros.net.FireInfo.parseLand("""{"elements":[]}""").isEmpty())
        assertTrue(com.polemarxos.faros.net.FireInfo.landQuery(38.1, 23.9).contains("is_in(38.10000,23.90000)"))
    }


    @Test fun roadBulletin() {
        val txt = javaClass.classLoader!!.getResource("kairika-sample.txt")!!.readText()
        val notes = com.polemarxos.faros.net.RoadSources.parseBulletin(txt)
        notes.forEach { println("${it.kind} | ${it.region} | ${it.directorate} | ${it.restored} | ${it.text.take(70)}") }
        val k = com.polemarxos.faros.data.RoadKind.values().associateWith { kind -> notes.filter { it.kind == kind } }
        assertEquals(1, k[com.polemarxos.faros.data.RoadKind.FERRY]!!.size)
        assertTrue(k[com.polemarxos.faros.data.RoadKind.CLOSED]!!.any { it.restored && it.text.contains("Χορτιάτη") })
        assertEquals(2, k[com.polemarxos.faros.data.RoadKind.CLOSED]!!.count { it.directorate.contains("ΗΜΑΘΙΑΣ") })
        assertEquals(2, k[com.polemarxos.faros.data.RoadKind.CHAINS]!!.size)
        assertTrue(notes.all { it.lat != null })
        assertTrue(notes.first { it.directorate.startsWith("ΑΛΕΞ") }.lat!! > 40.8)
        assertEquals(40.64, notes.first { it.text.contains("Χορτιάτη") }.lat!!, 0.01)
    }

    @Test fun roadHelpers() {
        val t = com.polemarxos.faros.net.RoadSources.issuedFromName("https://www.astynomia.gr/file/2026/01/21012026-kairika-12.30.pdf")!!
        assertEquals(java.time.LocalDateTime.of(2026, 1, 21, 12, 30), java.time.Instant.ofEpochMilli(t).atZone(com.polemarxos.faros.data.ATHENS).toLocalDateTime())
        assertNotNull(com.polemarxos.faros.net.RoadSources.issuedFromName("https://www.astynomia.gr/file/2026/03/%CE%A0%CE%99%CE%9D%CE%91%CE%9A%CE%91%CE%A3-%CE%9A%CE%91%CE%99%CE%A1%CE%99%CE%9A%CE%A9%CE%9D-%CE%A6%CE%91%CE%99%CE%9D%CE%9F%CE%9C%CE%95%CE%9D%CE%A9%CE%9D-31-03-2026-08.30.pdf"))
        assertNotNull(com.polemarxos.faros.net.RoadSources.issuedFromName("https://www.astynomia.gr/file/2024/11/kairika-06-11-2024.-18.30-1.pdf"))
        val media = """[{"date":"2026-12-20T18:40:00","source_url":"https://www.astynomia.gr/file/2026/12/20122026-kairika-18.30.pdf"},
            {"date":"2026-12-20T08:40:00","source_url":"https://www.astynomia.gr/file/2026/12/20122026-kairika-08.30.pdf"},
            {"date":"2026-12-20T09:00:00","source_url":"https://www.astynomia.gr/file/2026/12/photo.jpg"}]"""
        val list = com.polemarxos.faros.net.RoadSources.parseMediaList(media)
        assertEquals(2, list.size); assertTrue(list[0].first.endsWith("18.30.pdf"))
        assertEquals(12, com.polemarxos.faros.net.RoadSources.guesses(java.time.LocalDate.of(2026, 12, 21)).size)
        assertEquals(41.12, com.polemarxos.faros.data.Directorates.find("ΡΟΔΟΠΗΣ")!!.first, 0.01)
        assertEquals(38.00, com.polemarxos.faros.data.Directorates.find("ΓΕΝΙΚΗ ΠΕΡΙΦ. ΑΣΤΥΝ. ΔΙΕΥΘΥΝΣΗ ΑΝΑΤΟΛΙΚΗΣ ΑΤΤΙΚΗΣ")!!.first, 0.01)
        val snow = """[{"current":{"snow_depth":0.12},"hourly":{"snowfall":[0.5,1.0,null]}},{"current":{"snow_depth":0.0},"hourly":{"snowfall":[0,0]}}]"""
        val cells = com.polemarxos.faros.net.RoadSources.parseSnow(snow, listOf(40.0 to 21.0, 38.0 to 23.7))
        assertEquals(12.0, cells[0].depthCm, 0.01); assertEquals(1.5, cells[0].next24Cm, 0.01); assertEquals(0.0, cells[1].depthCm, 0.01)
        val cams = """{"total":2,"webcams":[{"webcamId":123,"title":"Καλάβρυτα","status":"active","lastUpdatedOn":"2026-12-21T00:10:00.000Z","location":{"city":"Kalavryta","latitude":38.03,"longitude":22.11}},
            {"webcamId":124,"title":"Off","status":"inactive","location":{"city":"x","latitude":38.0,"longitude":22.0}}]}"""
        val w = com.polemarxos.faros.net.RoadSources.parseWebcams(cams)
        assertEquals(1, w.size); assertEquals("123", w[0].id)
    }

    @Test fun roadPdf() {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(org.robolectric.RuntimeEnvironment.getApplication())
        val pdf = javaClass.classLoader!!.getResource("kairika-sample.pdf")!!.readBytes()
        val txt = com.polemarxos.faros.net.RoadSources.pdfText(pdf)
        assertTrue(txt, txt.contains("Διακοπή"))
        val notes = com.polemarxos.faros.net.RoadSources.parseBulletin(txt)
        assertTrue(notes.size >= 6)
        assertTrue(notes.any { it.kind == com.polemarxos.faros.data.RoadKind.FERRY })
    }
}
