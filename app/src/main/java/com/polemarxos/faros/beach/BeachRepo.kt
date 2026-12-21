package com.polemarxos.faros.beach

import android.content.Context
import android.content.SharedPreferences
import com.polemarxos.faros.data.DebugLog
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.LocState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class BeachSort { DISTANCE, WIND, NAME }

data class BeachSettings(
    /** Recommendation radius in km, null = all of Greece. */
    val maxKm: Int? = 20,
    val sort: BeachSort = BeachSort.DISTANCE,
    /** Beaches the user marked with the heart; they come first in the list. */
    val favorites: Set<String> = emptySet(),
)

/** The beach screens' own two choices, kept apart from Faros' settings. */
object BeachPrefs {
    private var sp: SharedPreferences? = null
    private val _s = MutableStateFlow(BeachSettings())
    val settings: StateFlow<BeachSettings> = _s.asStateFlow()

    fun init(c: Context) {
        if (sp != null) return
        val p = c.getSharedPreferences("beaches", Context.MODE_PRIVATE)
        sp = p
        _s.value = BeachSettings(
            maxKm = p.getInt("maxKm", 20).takeIf { it > 0 },
            sort = runCatching { BeachSort.valueOf(p.getString("sort", "DISTANCE")!!) }.getOrDefault(BeachSort.DISTANCE),
            favorites = p.getStringSet("favorites", emptySet())!!.toSet(),
        )
    }

    fun update(f: (BeachSettings) -> BeachSettings) {
        val s = f(_s.value)
        _s.value = s
        sp?.edit()?.putInt("maxKm", s.maxKm ?: 0)?.putString("sort", s.sort.name)?.putStringSet("favorites", s.favorites)?.apply()
    }

    fun toggleFavorite(id: String) = update { it.copy(favorites = if (id in it.favorites) it.favorites - id else it.favorites + id) }

    fun setForTest(s: BeachSettings) { _s.value = s }
    fun long(key: String) = sp?.getLong(key, 0L) ?: 0L
    fun putLong(key: String, v: Long) { sp?.edit()?.putLong(key, v)?.apply() }
}

/** What the beach screens can ask for. */
interface BeachActions {
    fun open(b: Beach?) {}
    fun navigate(b: Beach) {}
    fun showOnMap(b: Beach) {}
    /** The map with every beach (Beaches layer). */
    fun showBeachesOnMap() {}
    fun openUrl(url: String) {}
    fun refresh() {}
    /** Wind and sea for the beaches, asked only when beaches are on screen (it is a big download). */
    fun beachWeather() {}
    fun askLocation() {}
}

data class BeachData(
    val beaches: List<Beach> = emptyList(),
    /** Weather per grid cell, see [BeachWeather.cellKey]. */
    val weather: Map<String, Forecast> = emptyMap(),
    val weatherTime: Long = 0,
    val loading: Boolean = false,
    val error: String? = null,
    /** Faros' own location, copied in by the screen. */
    val loc: LatLon? = null,
    val locState: LocState = LocState.NO_PERMISSION,
    /** Date of the beach list in use (yyyy-mm-dd). */
    val listUpdated: String = "",
) {
    fun forecast(b: Beach): Forecast? = weather[BeachWeather.cellKey(b.lat, b.lon)]
    fun km(b: Beach): Double? = loc?.let { BeachGeo.km(it, b.lat, b.lon) }

    /** Best beach for right now within [maxKm] (or the best anywhere), for the Home tile. */
    fun bestNow(now: Long, maxKm: Int? = 50): Pick? =
        Recommend.picks(beaches, ::forecast, loc, if (loc == null) null else maxKm, now, 1).firstOrNull()
            ?: if (loc != null && maxKm != null) Recommend.picks(beaches, ::forecast, loc, null, now, 1).firstOrNull() else null
}

/**
 * Blue Flag beaches with wind and sea, as in the Aigialos app: the bundled list (updated weekly in this repo's data/beaches.json; formerly from Aigialos'
 * GitHub once a day) and Open-Meteo weather, cached for 30 minutes.
 */
object BeachRepo {
    const val FRESH_MS = 30 * 60_000L
    const val LIST_URL = "https://raw.githubusercontent.com/polemarxos/Android-Faros/main/data/beaches.json"
    private val _data = MutableStateFlow(BeachData())
    val data: StateFlow<BeachData> = _data.asStateFlow()
    private var cacheFile: File? = null
    private var listFile: File? = null

    fun setForTest(d: BeachData) { _data.value = d }

    data class BeachList(val updated: String, val beaches: List<Beach>)

    fun load(c: Context) {
        BeachPrefs.init(c)
        if (_data.value.beaches.isNotEmpty()) return
        listFile = File(c.filesDir, "beaches.json")
        val bundled = parseList(c.assets.open("beaches.json").bufferedReader().use { it.readText() })
        val downloaded = runCatching { parseList(listFile!!.readText()) }.getOrNull()?.takeIf { valid(it) && it.updated > bundled.updated }
        val list = downloaded ?: bundled
        facing = runCatching { parseFacing(c.assets.open("beach_facing.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyMap())
        _data.update { it.copy(beaches = withFacing(list.beaches), listUpdated = list.updated) }
        cacheFile = File(c.filesDir, "beach-weather.json")
        runCatching {
            val (t, map) = BeachWeather.fromJson(cacheFile!!.readText())
            if (System.currentTimeMillis() - t < 48 * 3600_000L) _data.update { it.copy(weather = map, weatherTime = t) }
        }
    }

    /** Which way each beach looks out to sea (tools/beach_facing.py). */
    private var facing: Map<String, Int> = emptyMap()

    fun parseFacing(json: String): Map<String, Int> = JSONObject(json).let { o -> o.keys().asSequence().associateWith { o.getInt(it) } }

    fun withFacing(list: List<Beach>, f: Map<String, Int> = facing) = list.map { b -> f[b.id]?.let { b.copy(face = it) } ?: b }

    fun parseList(json: String) = BeachList(JSONObject(json).optString("updated", ""), parseBeaches(json))

    fun valid(l: BeachList): Boolean =
        l.updated.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && l.beaches.size >= 300 &&
            l.beaches.map { it.id }.toSet().size == l.beaches.size &&
            l.beaches.all { it.lat in 34.7..41.8 && it.lon in 19.3..29.7 && it.el.isNotBlank() && it.pe.isNotBlank() }

    fun parseBeaches(json: String): List<Beach> {
        val a = JSONObject(json).getJSONArray("beaches")
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Beach(o.getString("id"), o.getString("el"), o.getString("en"), o.getString("dm"), o.getString("dmEn"),
                o.getString("pe"), o.getString("peEn"), o.getDouble("lat"), o.getDouble("lon"))
        }
    }

    /** Once a day: the newest beach list from GitHub, used if it is newer and looks right. */
    suspend fun syncBeaches() {
        val now = System.currentTimeMillis()
        if (now - BeachPrefs.long("lastListCheck") < 24 * 3600_000L) return
        try {
            val json = withContext(Dispatchers.IO) { com.polemarxos.faros.net.Http.get(LIST_URL) }
            val l = parseList(json)
            BeachPrefs.putLong("lastListCheck", now)
            when {
                !valid(l) -> DebugLog.add("beach list: downloaded list rejected (${l.beaches.size} beaches, ${l.updated})")
                l.updated <= _data.value.listUpdated -> DebugLog.add("beach list: up to date (${_data.value.listUpdated})")
                else -> {
                    withContext(Dispatchers.IO) { listFile?.writeText(json) }
                    DebugLog.add("beach list: ${_data.value.beaches.size} → ${l.beaches.size} beaches (${l.updated})")
                    _data.update { it.copy(beaches = withFacing(l.beaches), listUpdated = l.updated) }
                }
            }
        } catch (e: Exception) {
            DebugLog.add("beach list check failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun needsWeather(now: Long = System.currentTimeMillis()) = now - _data.value.weatherTime > FRESH_MS

    suspend fun refreshWeather(force: Boolean = false) {
        val d = _data.value
        if (d.beaches.isEmpty() || d.loading || (!force && !needsWeather())) return
        _data.update { it.copy(loading = true, error = null) }
        try {
            val map = BeachWeather.fetch(BeachWeather.points(d.beaches)) { DebugLog.add("beaches: $it") }
            val now = System.currentTimeMillis()
            _data.update { it.copy(weather = map, weatherTime = now, loading = false) }
            withContext(Dispatchers.IO) { runCatching { cacheFile?.writeText(BeachWeather.toJson(now, map)) } }
        } catch (e: Exception) {
            DebugLog.add("beach weather failed: $e")
            _data.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
        }
    }
}
