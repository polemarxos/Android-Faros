package com.polemarxos.faros

import androidx.test.core.app.ApplicationProvider
import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.net.Sources
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Talks to the real sources. Only with  ./gradlew testDebugUnitTest -Plive --tests LiveCheck  */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveCheck {
    /** Every HEDNO prefecture, all pages: rows parsed, municipalities found, times sane; EYDAP and EYATH. */
    @Test fun outages() = runBlocking {
        assumeTrue(System.getProperty("live") == "true")
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = com.polemarxos.faros.data.PowerAreas.load(ctx)
        var rows = 0; var named = 0; var pointed = 0
        for (p in prefs) {
            val l = com.polemarxos.faros.net.OutageSources.power(p)
            rows += l.size
            named += l.count { com.polemarxos.faros.data.PowerAreas.find(p, it.place) != null || it.lat != null }
            pointed += l.count { it.lat != null }
            l.forEach { o -> assertTrue("${p.name} ${o.place}", o.from != null && (o.to == null || o.to!! > o.from!!)) }
            if (l.isNotEmpty()) println("power ${p.name}: ${l.size}, with point ${l.count { it.lat != null }}")
        }
        println("power: $rows cuts, $named municipality known, $pointed with a point")
        val w = com.polemarxos.faros.net.OutageSources.water(com.polemarxos.faros.data.OutageRepo.waterPlaces(ctx))
        println("EYDAP: ${w.size}, with point ${w.count { it.lat != null }}: ${w.take(3).map { it.place + " | " + it.where }}")
        val y = com.polemarxos.faros.net.OutageSources.waterThessaloniki(com.polemarxos.faros.data.OutageRepo.waterPlaces(ctx, "ΘΕΣΣΑΛΟΝΙΚΗΣ"))
        println("EYATH: ${y.size}, with point ${y.count { it.lat != null }}: ${y.take(3).map { it.place + " | " + it.where }}")
    }

    @Test fun sources() = runBlocking {
        assumeTrue(System.getProperty("live") == "true")
        Geo.init(ApplicationProvider.getApplicationContext())
        val areas = Sources.searchAreas("Κολωνάκι")
        println("areas: $areas")
        assertTrue(areas.isNotEmpty())
        val ph = Sources.pharmacies(Area("Πάτρα", "patra", "ΑΧΑΪΑΣ"))
        println("pharmacies Patra: ${ph.size}, duty: ${ph.count { it.duty }}")
        assertTrue(ph.isNotEmpty())
        val one = ph.first { !it.id.startsWith("name:") }
        println("without map link: ${ph.count { it.id.startsWith("name:") }}")
        val c = Sources.pharmacyCoordinates(one.id)
        println("coords of ${one.name}: $c")
        assertTrue(c != null)
        val (h, cities) = Sources.hospitalDuties(LatLon(37.98, 23.73))
        println("hospital duties: ${h.size} in $cities")
        assertTrue(h.isNotEmpty())
        val q = Sources.quakes()
        println("quakes: ${q.size}, max ${q.maxOfOrNull { it.mag }}")
        assertTrue(q.isNotEmpty())
        val f = Sources.fires()
        println("fires in Greece: ${f.size}")
        val w = Sources.warnings(true)
        println("warnings: ${w.size} ${w.take(3).map { it.regionName + " " + it.hazard + " " + it.level }}")
    }
}
