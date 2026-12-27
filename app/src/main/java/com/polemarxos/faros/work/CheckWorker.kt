package com.polemarxos.faros.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.polemarxos.faros.data.Cache
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Repo
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.Warning
import com.polemarxos.faros.net.Sources
import com.polemarxos.faros.widget.FarosWidget
import java.util.concurrent.TimeUnit

/** Every 15 minutes: new earthquakes, fires near you and weather warnings for your area → notifications. */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Prefs.init(applicationContext)
        Cache.init(applicationContext)
        Geo.init(applicationContext)
        Checker.run(applicationContext)
        FarosWidget.updateAll(applicationContext)
        Push.sync(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NAME = "faros-check"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}

object Checker {
    /** Results of one check: what would be alerted (used by the tests too). */
    data class Found(val quakes: List<Quake>, val fires: List<Pair<Fire, Int>>, val warnings: List<Warning>)

    /** Decides what is new. The first time a kind is checked, everything is marked seen without alerting. */
    fun pick(
        s: Settings,
        me: LatLon?,
        quakes: List<Quake>?,
        fires: List<Fire>?,
        warnings: List<Warning>?,
        now: Long,
        seen: (String) -> MutableSet<String>,
        primed: (String) -> Boolean,
        save: (String, Set<String>) -> Unit,
    ): Found {
        val outQ = ArrayList<Quake>()
        if (quakes != null) {
            val seenQ = seen("q")
            // Only recent ones: an old earthquake that shows up late is not news.
            val fresh = quakes.filter { now - it.time < 3 * 3600_000L && it.id !in seenQ && Alerts.quakeMatches(it, s, me) }
            if (primed("q")) outQ += fresh.sortedBy { it.time }.takeLast(3)
            seenQ += quakes.map { it.id }
            save("q", seenQ)
        }
        val outF = ArrayList<Pair<Fire, Int>>()
        if (fires != null) {
            val seenF = seen("f")
            val near = fires.filter { Alerts.fireMatches(it, s, me) && now - it.time < 12 * 3600_000L }
            val groups = Alerts.clusters(near).filter(Alerts::strong)
            val fresh = groups.filter { g -> g.none { Alerts.fireKey(it) in seenF } }
            if (primed("f") && fresh.isNotEmpty()) {
                // The nearest fire, or the strongest when the position is unknown.
                val g = if (me != null) fresh.minBy { g -> g.minOf { Geo.km(me, it.lat, it.lon) } } else fresh.maxBy(Alerts::power)
                // One notification for the nearest fire; its power is the sum of its spots.
                outF += g.maxBy { it.frp }.copy(frp = Alerts.power(g)) to fresh.size
            }
            // Small spots are not marked seen: if they grow into a real fire, it still alerts.
            seenF += groups.flatten().map { Alerts.fireKey(it) }
            save("f", seenF)
        }
        val outW = ArrayList<Warning>()
        if (warnings != null) {
            val seenW = seen("w")
            val match = warnings.filter { it.expires > now && it.id !in seenW && Alerts.warningMatches(it, s, me) }
            if (primed("w")) outW += match.take(3)
            seenW += warnings.filter { Alerts.warningMatches(it, s, me) }.map { it.id }
            save("w", seenW)
        }
        return Found(outQ, outF, outW)
    }

    /** Power and water cuts near you and your areas: asked every 30 minutes, checked against the saved list in between. */
    private suspend fun outages(context: Context, s: Settings, me: LatLon?) {
        val places = com.polemarxos.faros.data.OutageRepo.places(context, s, me)
        if (places.isEmpty()) return
        val now = System.currentTimeMillis()
        val list = if (now - Cache.lastFetch("outages") >= 30 * 60_000L) {
            com.polemarxos.faros.data.OutageRepo.load(context, s, places).also { Cache.saveOutages(it); Cache.setLastFetch("outages", now) }
        } else Cache.loadOutages()
        val seen = Cache.seen("o")
        val alerts = com.polemarxos.faros.data.OutageLogic.pick(list, s, places, now, seen)
        Cache.setSeen("o", seen)
        com.polemarxos.faros.data.DebugLog.add("check: outages ${list.size} → alerts ${alerts.size}")
        alerts.forEach { Alerts.postOutage(context, it.outage, it.reminder, now) }
    }

    /** Satellite fire files are big in summer: fetch them every 2 hours in May–October, every 6 hours otherwise. */
    fun fireInterval(now: Long): Long {
        val month = java.time.Instant.ofEpochMilli(now).atZone(com.polemarxos.faros.data.ATHENS).monthValue
        return if (month in 5..10) 2 * 3600_000L else 6 * 3600_000L
    }

    /** [quakes], [fires] and [warnings] already loaded by the app are used as they are; null = fetch here. */
    suspend fun run(context: Context, quakesIn: List<Quake>? = null, firesIn: List<Fire>? = null, warningsIn: List<Warning>? = null) {
        val s = Prefs.current()
        val me = Repo.data.value.loc ?: s.last
        val now = System.currentTimeMillis()
        val quakes = if (!s.quakeAlerts) null else quakesIn ?: runCatching { Sources.quakes(days = 1, minMag = 2.0) }.getOrNull()
        quakes?.let { list -> Cache.saveQuakes((list + Cache.loadQuakes()).distinctBy { it.id }.filter { it.mag >= 2.5 }.sortedByDescending { it.time }) }
        val fires = when {
            !s.fireAlerts || me == null -> null
            firesIn != null -> firesIn.also { Cache.setLastFireFetch(now) }
            now - Cache.lastFireFetch() >= fireInterval(now) -> runCatching { Sources.fires() }.getOrNull()?.also { Cache.setLastFireFetch(now) }
            else -> null
        }
        val warnings = if (!s.weatherAlerts) null else warningsIn ?: runCatching { Sources.warnings(Repo.greek(context)) }.getOrNull()
        val found = pick(s, me, quakes, fires, warnings, System.currentTimeMillis(), Cache::seen, Cache::primed, Cache::setSeen)
        com.polemarxos.faros.data.DebugLog.add(
            "check: quakes ${quakes?.size ?: "-"}, fires ${fires?.size ?: "-"}, warnings ${warnings?.size ?: "-"} → alerts " +
                "${found.quakes.size}/${found.fires.size}/${found.warnings.size}, place ${me?.let { "%.3f,%.3f".format(java.util.Locale.US, it.lat, it.lon) } ?: "unknown"}"
        )
        found.quakes.forEach { Alerts.postQuake(context, it, me, s) }
        found.fires.forEach { (f, n) ->
            // What is at the spot (forest, fields, homes…), if OpenStreetMap answers quickly.
            val land = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.polemarxos.faros.net.FireInfo.land(f.lat, f.lon, 8_000) }.getOrNull()
            }
            Alerts.postFire(context, f, me!!, n, land)
        }
        found.warnings.forEach { Alerts.postWarning(context, it) }
        if (s.powerAlerts || s.waterAlerts) runCatching { outages(context, s, me) }.onFailure { com.polemarxos.faros.data.DebugLog.error("check outages", it) }
        Cache.setLastCheck(System.currentTimeMillis())
    }
}
