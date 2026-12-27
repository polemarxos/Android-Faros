package com.polemarxos.faros.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.polemarxos.faros.net.Parsers
import com.polemarxos.faros.net.Sources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/** One list shown in the app: its items, whether it is loading and whether the last refresh failed. */
data class Feed<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
    val time: Long = 0L,
) {
    fun start() = copy(loading = true, error = false)
    fun done(list: List<T>) = Feed(list, loading = false, error = false, time = System.currentTimeMillis())
    fun failed() = copy(loading = false, error = true)
}

enum class LocState { NO_PERMISSION, SEARCHING, OK, UNAVAILABLE }

data class AppData(
    val loc: LatLon? = null,
    val locState: LocState = LocState.NO_PERMISSION,
    val autoArea: Area? = null,
    /** Nearby areas added on top of the user's own because too few pharmacies were open there. */
    val nearbyAreas: List<Area> = emptyList(),
    val pharmacies: Feed<Pharmacy> = Feed(),
    val hospitals: Feed<Hospital> = Feed(),
    val dutyCities: List<String> = emptyList(),
    val quakes: Feed<Quake> = Feed(),
    val fires: Feed<Fire> = Feed(),
    val warnings: Feed<Warning> = Feed(),
    val strikes: Feed<Strike> = Feed(),
    /** Power and water cuts near you and your areas; [outagePlaces] are those places. */
    val outages: Feed<Outage> = Feed(),
    val outagePlaces: List<LatLon> = emptyList(),
    val snow: Feed<SnowCell> = Feed(),
    val webcams: Feed<Webcam> = Feed(),
    val liveCams: Feed<LiveCam> = Feed(),
)

object Repo {
    private val state = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = state

    fun setForTest(d: AppData) { state.value = d }

    private fun update(change: (AppData) -> AppData) = synchronized(this) { state.value = change(state.value) }

    // ---------------- location ----------------

    fun hasLocation(context: Context) =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun locate(context: Context): LatLon? {
        if (!hasLocation(context)) {
            DebugLog.add("location: no permission, last saved ${Prefs.current().last}")
            update { it.copy(locState = LocState.NO_PERMISSION, loc = it.loc ?: Prefs.current().last) }
            return state.value.loc
        }
        update { it.copy(locState = LocState.SEARCHING) }
        val lm = context.getSystemService(LocationManager::class.java)
        val last = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
        // A fix from the last 10 minutes is good enough; otherwise ask for a fresh one (max 15 s).
        val fresh = if (last != null && System.currentTimeMillis() - last.time < 30 * 60_000) last else withTimeoutOrNull(15_000) {
            val provider = when {
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                else -> null
            } ?: return@withTimeoutOrNull null
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = androidx.core.os.CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(lm, provider, signal, Executors.newSingleThreadExecutor()) { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
            }
        } ?: last
        DebugLog.add("location: last known ${last?.let { "${it.provider} ${(System.currentTimeMillis() - it.time) / 60000} min old ±${it.accuracy.toInt()} m" } ?: "none"}, " +
            "used ${fresh?.let { "%.4f,%.4f (%s)".format(Locale.US, it.latitude, it.longitude, it.provider) } ?: "nothing"}")
        return if (fresh != null) {
            val ll = LatLon(fresh.latitude, fresh.longitude)
            Prefs.setLast(ll.lat, ll.lon)
            update { it.copy(loc = ll, locState = LocState.OK) }
            ll
        } else {
            update { it.copy(locState = LocState.UNAVAILABLE, loc = it.loc ?: Prefs.current().last) }
            state.value.loc
        }
    }

    // ---------------- pharmacies ----------------

    fun norm(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace('ς', 'σ').trim()

    /** Picks the vrisko.gr area of a place from what the geocoder says about it. */
    suspend fun resolveArea(context: Context, loc: LatLon): Area? {
        val geo = withContext(Dispatchers.IO) { placeNames(context, loc) }
        // Also the nearest towns of the bundled list, in case the phone's geocoder gives nothing.
        val towns = listOfNotNull(Geo.nearestTown(loc.lat, loc.lon, 0.0)?.takeIf { it.second < 15 }?.first?.name,
            Geo.nearestTown(loc.lat, loc.lon)?.takeIf { it.second < 25 }?.first?.name)
        val names = (geo + towns).distinct()
        DebugLog.add("area: geocoder ${geo.ifEmpty { listOf("—") }}, towns $towns")
        for (name in names) {
            val found = runCatching { Sources.searchAreas(name) }.getOrNull().orEmpty()
            if (found.isEmpty()) continue
            val n = norm(name)
            val pick = found.firstOrNull { norm(it.region) == n || norm(it.name) == n }
                ?: found.firstOrNull { norm(it.region).startsWith(n) || norm(it.name).startsWith(n) }
                ?: found.firstOrNull { norm(it.name).contains(n) }
                ?: continue
            DebugLog.add("area: picked ${pick.name} (${pick.slug}) from \"$name\"")
            return pick
        }
        DebugLog.add("area: none found")
        return null
    }

    @Suppress("DEPRECATION")
    private fun placeNames(context: Context, loc: LatLon): List<String> {
        if (!Geocoder.isPresent()) { DebugLog.add("geocoder: not present"); return emptyList() }
        val g = Geocoder(context, Locale.forLanguageTag("el-GR"))
        val list = runCatching { g.getFromLocation(loc.lat, loc.lon, 3) }.onFailure { DebugLog.error("geocoder", it) }.getOrNull().orEmpty()
        return list.flatMap { listOf(it.subLocality, it.locality, it.subAdminArea) }
            .filterNotNull().map { it.trim() }.filter { it.length >= 3 }.distinct()
    }

    suspend fun refreshPharmacies(context: Context, loc: LatLon?) {
        update { it.copy(pharmacies = it.pharmacies.start()) }
        try {
            val s = Prefs.current()
            var auto = state.value.autoArea
            if (auto == null) Cache.loadAutoArea()?.let { (a, at) -> auto = a; autoFor = at }
            if (s.autoArea && loc != null && (auto == null || autoFor == null || Geo.km(autoFor!!, loc.lat, loc.lon) > 1.5)) {
                auto = resolveArea(context, loc) ?: auto.takeIf { autoFor != null && Geo.km(autoFor!!, loc.lat, loc.lon) < 5 }
                autoFor = loc
                auto?.let { Cache.saveAutoArea(it, loc) }
            }
            update { it.copy(autoArea = auto) }
            val areas = (listOfNotNull(auto.takeIf { s.autoArea }) + s.areas).distinctBy { it.slug }
            if (areas.isEmpty() && !(s.autoArea && loc != null)) {   // nothing chosen and no position
                DebugLog.add("pharmacies: no area (auto ${s.autoArea}, location ${loc != null})")
                update { it.copy(pharmacies = it.pharmacies.done(emptyList()), nearbyAreas = emptyList()) }
                return
            }
            suspend fun read(list: List<Area>) = coroutineScope {
                list.map { a -> async { runCatching { Sources.pharmacies(a) }.onFailure { DebugLog.error("pharmacies ${a.slug}", it) }.getOrNull() } }.awaitAll()
            }
            val lists = read(areas).toMutableList()
            // Too few open? Add the nearest areas, from the closest outwards, until enough are open
            // (a village or island keeps going farther; capped by PharmacyAreas.MAX_AREAS / MAX_KM).
            val nearby = ArrayList<Area>()
            // Centre of the search: where you are (automatic area), else the first area you added by hand.
            val points = PharmacyAreas.load(context)
            val centre = if (s.autoArea && loc != null) loc
                else s.areas.firstNotNullOfOrNull { a -> points.firstOrNull { it.area.slug == a.slug }?.let { LatLon(it.lat, it.lon) } }
            if (centre != null) {
                val now0 = java.time.ZonedDateTime.now(ATHENS)
                fun openCount() = lists.filterNotNull().flatten().distinctBy { it.id }
                    .count { it.state(now0) == OpenState.DUTY_NOW || it.state(now0) == OpenState.OPEN_NOW }
                val queue = PharmacyAreas.nearest(points, centre).map { it.area }
                    .filter { q -> areas.none { it.slug == q.slug } }
                var i = 0
                while (openCount() < PharmacyAreas.WANT_OPEN && areas.size + nearby.size < PharmacyAreas.MAX_AREAS && i < queue.size) {
                    val batch = queue.subList(i, minOf(i + 3, queue.size, i + PharmacyAreas.MAX_AREAS - areas.size - nearby.size))
                    i += batch.size
                    nearby += batch
                    lists += read(batch)
                }
                DebugLog.add("pharmacies: +${nearby.size} nearby areas ${nearby.map { it.slug }}, ${openCount()} open now")
            }
            update { it.copy(nearbyAreas = nearby) }
            if (lists.all { it == null }) throw java.io.IOException("no pharmacy data for ${(areas + nearby).map { it.slug }}")
            val all = lists.filterNotNull().flatten().distinctBy { it.id }
                .map { p -> Cache.coords(p.id)?.let { c -> p.copy(lat = c.first, lon = c.second) } ?: p }
            // Show the list at once; fetch missing coordinates in batches (open ones first) and update as they come.
            update { it.copy(pharmacies = it.pharmacies.done(all).copy(loading = all.any { p -> p.lat == null && !p.id.startsWith("name:") })) }
            val now = java.time.ZonedDateTime.now(ATHENS)
            val missing = all.filter { it.lat == null && !it.id.startsWith("name:") }
                .sortedBy { if (it.state(now) == OpenState.DUTY_NOW || it.state(now) == OpenState.OPEN_NOW) 0 else 1 }
            var current = all
            for (batch in missing.chunked(30)) {
                val filled = fillCoords(batch).associateBy { it.id }
                current = current.map { filled[it.id] ?: it }
                val snapshot = current
                update { it.copy(pharmacies = it.pharmacies.copy(items = snapshot)) }
            }
            Cache.savePharmacies(current)
            update { it.copy(pharmacies = it.pharmacies.done(current)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error("pharmacies", e)
            update { it.copy(pharmacies = it.pharmacies.failed()) }
        }
    }

    private var autoFor: LatLon? = null

    private suspend fun fillCoords(list: List<Pharmacy>): List<Pharmacy> = coroutineScope {
        val gate = Semaphore(8)
        val found = HashMap<String, Pair<Double, Double>>()
        val out = list.map { p ->
            async {
                val c = Cache.coords(p.id) ?: gate.withPermit {
                    runCatching { Sources.pharmacyCoordinates(p.id) }.getOrNull()?.also { synchronized(found) { found[p.id] = it } }
                }
                if (c != null) p.copy(lat = c.first, lon = c.second) else p
            }
        }.awaitAll()
        Cache.putCoords(found)
        DebugLog.add("coordinates: ${found.size} of ${list.size} found")
        out
    }

    // ---------------- hospitals ----------------

    private var bundled: List<Hospital>? = null

    fun bundledHospitals(context: Context): List<Hospital> = bundled ?: Parsers.hospitalList(
        context.assets.open("hospitals.json").bufferedReader().use { it.readText() }
    ).also { bundled = it }

    /** Joins the bundled list with the Ministry duty lists. */
    fun mergeHospitals(base: List<Hospital>, duties: List<Hospital>, covered: List<Sources.DutyCity>): List<Hospital> {
        val used = HashSet<Hospital>()
        val merged = duties.map { d ->
            base.filter { it !in used && Geo.km(it.lat, it.lon, d.lat, d.lon) < 1.2 }
                .minByOrNull { Geo.km(it.lat, it.lon, d.lat, d.lon) }
                ?.let { used += it; d.copy(phone = d.phone.ifBlank { it.phone }, private = false) } ?: d
        }
        val rest = (base - used).map { h ->
            if (covered.any { it.covers(h.lat, h.lon) } && !h.private) h.copy(dutyKnown = true) else h
        }
        return merged + rest
    }

    suspend fun refreshHospitals(context: Context, loc: LatLon?) {
        update { it.copy(hospitals = it.hospitals.start()) }
        val base = withContext(Dispatchers.IO) { bundledHospitals(context) }
        try {
            val (duties, cities) = Sources.hospitalDuties(loc)
            val merged = mergeHospitals(base, duties, cities)
            withContext(Dispatchers.IO) { Cache.saveHospitals(merged, cities.map { c -> c.name }) }
            update { it.copy(hospitals = it.hospitals.done(merged), dutyCities = cities.map { c -> c.name }) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error("hospitals", e)
            update { it.copy(hospitals = Feed(base, error = true, time = System.currentTimeMillis())) }
        }
    }

    /** On start: show what was loaded earlier today at once, while the new lists load. */
    fun showSaved() {
        val today = java.time.LocalDate.now(ATHENS)
        val ph = Cache.loadPharmacies().filter { it.date == today || it.ranges.any { r -> r.nextDay } && it.date == today.minusDays(1) }
        val auto = Cache.loadAutoArea()?.first
        val hosp = Cache.loadHospitals()
        val quakes = Cache.loadQuakes()
        val strikes = Cache.loadStrikes().filter { it.to > System.currentTimeMillis() }
        val outages = Cache.loadOutages().filter { !it.over(System.currentTimeMillis()) }
        update { d ->
            d.copy(
                loc = d.loc ?: Prefs.current().last,
                autoArea = d.autoArea ?: auto,
                pharmacies = if (d.pharmacies.items.isEmpty() && ph.isNotEmpty()) d.pharmacies.copy(items = ph) else d.pharmacies,
                hospitals = if (d.hospitals.items.isEmpty() && hosp != null) d.hospitals.copy(items = hosp.first) else d.hospitals,
                dutyCities = if (d.dutyCities.isEmpty() && hosp != null) hosp.second else d.dutyCities,
                quakes = if (d.quakes.items.isEmpty() && quakes.isNotEmpty()) d.quakes.copy(items = quakes) else d.quakes,
                strikes = if (d.strikes.items.isEmpty() && strikes.isNotEmpty()) d.strikes.copy(items = strikes) else d.strikes,
                outages = if (d.outages.items.isEmpty() && outages.isNotEmpty()) d.outages.copy(items = outages) else d.outages,
            )
        }
    }

    // ---------------- hazards ----------------

    suspend fun refreshQuakes() {
        update { it.copy(quakes = it.quakes.start()) }
        try {
            val list = Sources.quakes()
            Cache.saveQuakes(list.filter { it.mag >= 2.5 })
            update { it.copy(quakes = it.quakes.done(list)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error("quakes", e)
            update { it.copy(quakes = it.quakes.failed()) }
        }
    }

    suspend fun refreshFires() {
        update { it.copy(fires = it.fires.start()) }
        try {
            val list = Sources.fires()
            update { it.copy(fires = it.fires.done(list)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error("fires", e)
            update { it.copy(fires = it.fires.failed()) }
        }
    }

    private suspend fun <T> load(name: String, get: (AppData) -> Feed<T>, set: (AppData, Feed<T>) -> AppData, fetch: () -> List<T>) {
        update { set(it, get(it).start()) }
        try {
            val list = withContext(Dispatchers.IO) { fetch() }
            update { set(it, get(it).done(list)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error(name, e)
            update { set(it, get(it).failed()) }
        }
    }

    /** Snow changes slowly: the grid is asked at most every 30 minutes. */
    suspend fun refreshSnow() {
        val s = data.value.snow
        if (s.items.isNotEmpty() && System.currentTimeMillis() - s.time < 30 * 60_000L) return
        load("snow", { it.snow }, { d, f -> d.copy(snow = f) }) { com.polemarxos.faros.net.RoadSources.snow() }
    }

    suspend fun refreshLiveCams() = load("live cams", { it.liveCams }, { d, f -> d.copy(liveCams = f) }) { com.polemarxos.faros.net.RoadSources.liveCams() }

    suspend fun refreshWebcams(key: String) {
        if (key.isBlank()) { update { it.copy(webcams = Feed()) }; return }
        val w = data.value.webcams
        if (w.items.isNotEmpty() && System.currentTimeMillis() - w.time < 6 * 3600_000L) return
        load("webcams", { it.webcams }, { d, f -> d.copy(webcams = f) }) { com.polemarxos.faros.net.RoadSources.webcams(key) }
    }

    suspend fun refreshStrikes() {
        update { it.copy(strikes = it.strikes.start()) }
        try {
            val list = Sources.strikes()
            withContext(Dispatchers.IO) { Cache.saveStrikes(list) }
            update { it.copy(strikes = it.strikes.done(list)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error("strikes", e)
            update { it.copy(strikes = it.strikes.failed()) }
        }
    }

    /** Power cuts (HEDNO, at most every 30 minutes) and water cuts (EYDAP) near you and your areas. */
    suspend fun refreshOutages(context: Context) {
        val places = OutageRepo.places(context, Prefs.current(), state.value.loc ?: Prefs.current().last)
        if (places.isEmpty()) { update { it.copy(outages = Feed(time = System.currentTimeMillis()), outagePlaces = emptyList()) }; return }
        val o = state.value.outages
        if (o.items.isNotEmpty() && places == state.value.outagePlaces && System.currentTimeMillis() - o.time < 10 * 60_000L) return
        update { it.copy(outages = it.outages.start(), outagePlaces = places) }
        try {
            val list = OutageRepo.load(context, Prefs.current(), places)
            withContext(Dispatchers.IO) { Cache.saveOutages(list); Cache.setLastFetch("outages", System.currentTimeMillis()) }
            update { it.copy(outages = it.outages.done(list)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error("outages", e)
            update { it.copy(outages = it.outages.failed()) }
        }
    }

    suspend fun refreshWarnings(greek: Boolean) {
        update { it.copy(warnings = it.warnings.start()) }
        try {
            val list = Sources.warnings(greek)
            update { it.copy(warnings = it.warnings.done(list)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DebugLog.error("warnings", e)
            update { it.copy(warnings = it.warnings.failed()) }
        }
    }

    fun greek(context: Context): Boolean {
        val l = if (Build.VERSION.SDK_INT >= 24) context.resources.configuration.locales[0] else Locale.getDefault()
        return l.language == "el"
    }
}
