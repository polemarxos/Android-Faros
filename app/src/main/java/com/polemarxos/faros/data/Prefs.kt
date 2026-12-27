package com.polemarxos.faros.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Contact(val name: String, val number: String)

data class Settings(
    // Earthquakes
    val quakeAlerts: Boolean = true,
    val quakeMinMag: Double = 4.0,
    /** 0 = all of Greece */
    val quakeRadiusKm: Int = 0,   // 0 = all of Greece
    val imOkPrompt: Boolean = true,
    /** "uoa" = Seismological Laboratory of the University of Athens (default), "emsc" = EMSC. */
    val quakeSource: String = "uoa",
    /** Smallest magnitude shown in the earthquake list and on the map (0 = all). */
    val quakeShowMin: Double = 3.0,
    // Fires
    val fireAlerts: Boolean = true,
    val fireRadiusKm: Int = 0,    // 0 = all of Greece
    val hideSmallFires: Boolean = true,   // small spots hidden unless the user turns them on
    // Weather warnings (EMY)
    val weatherAlerts: Boolean = true,
    val weatherMinLevel: Int = 3,
    val floodAlerts: Boolean = true,
    val snowAlerts: Boolean = true,
    val heatAlerts: Boolean = true,
    val windAlerts: Boolean = true,
    // Strikes (apergia.gr), through Firebase only
    val strikeAlerts: Boolean = true,
    val strikeAll: Boolean = false,
    // Power and water cuts near you and your areas (HEDNO, EYDAP)
    val powerAlerts: Boolean = true,
    val waterAlerts: Boolean = true,
    /** Windy Webcams API key (free at api.windy.com/keys); empty = cameras off. */
    val windyKey: String = "",
    /** Extra EMY areas to watch besides the one you are in (EmyRegion names). */
    val extraRegions: Set<String> = emptySet(),
    // Pharmacies / hospitals
    val areas: List<Area> = emptyList(),
    val autoArea: Boolean = true,
    val showPrivate: Boolean = false,
    // "I'm OK"
    val contacts: List<Contact> = emptyList(),
    // Look
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    // Last known place (used by background checks and the widget)
    val lastLat: Double = Double.NaN,
    val lastLon: Double = Double.NaN,
) {
    val last: LatLon? get() = if (lastLat.isNaN() || lastLon.isNaN()) null else LatLon(lastLat, lastLon)
}

object Prefs {
    private var sp: SharedPreferences? = null
    private val state = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = state

    @Synchronized
    fun init(context: Context) {
        if (sp != null) return
        val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp = p
        val d = Settings()
        state.value = Settings(
            quakeAlerts = p.getBoolean("quakeAlerts", d.quakeAlerts),
            quakeMinMag = p.getFloat("quakeMinMag", d.quakeMinMag.toFloat()).toDouble(),
            quakeSource = p.getString("quakeSource", d.quakeSource) ?: d.quakeSource,
            quakeShowMin = p.getFloat("quakeShowMin", d.quakeShowMin.toFloat()).toDouble(),
            quakeRadiusKm = p.getInt("quakeRadiusKm", d.quakeRadiusKm).let { if (!p.getBoolean("allGreece2", false) && it == 200) 0 else it },
            imOkPrompt = p.getBoolean("imOkPrompt", d.imOkPrompt),
            fireAlerts = p.getBoolean("fireAlerts", d.fireAlerts),
            fireRadiusKm = p.getInt("fireRadiusKm", d.fireRadiusKm).let { if (!p.getBoolean("allGreece2", false) && it == 30) 0 else it },
            hideSmallFires = p.getBoolean("hideSmallFires", d.hideSmallFires),
            weatherAlerts = p.getBoolean("weatherAlerts", d.weatherAlerts),
            weatherMinLevel = p.getInt("weatherMinLevel", d.weatherMinLevel),
            floodAlerts = p.getBoolean("floodAlerts", d.floodAlerts),
            snowAlerts = p.getBoolean("snowAlerts", d.snowAlerts),
            heatAlerts = p.getBoolean("heatAlerts", d.heatAlerts),
            windAlerts = p.getBoolean("windAlerts", d.windAlerts),
            strikeAlerts = p.getBoolean("strikeAlerts", d.strikeAlerts),
            strikeAll = p.getBoolean("strikeAll", d.strikeAll),
            powerAlerts = p.getBoolean("powerAlerts", d.powerAlerts),
            waterAlerts = p.getBoolean("waterAlerts", d.waterAlerts),
            windyKey = p.getString("windyKey", d.windyKey).orEmpty(),
            extraRegions = p.getStringSet("extraRegions", emptySet())!!.toSet(),
            areas = runCatching {
                val a = JSONArray(p.getString("areas", "[]"))
                (0 until a.length()).map { a.getJSONObject(it) }.map { Area(it.getString("n"), it.getString("s"), it.optString("p")) }
            }.getOrDefault(emptyList()),
            autoArea = p.getBoolean("autoArea", d.autoArea),
            showPrivate = p.getBoolean("showPrivate", d.showPrivate),
            contacts = runCatching {
                val a = JSONArray(p.getString("contacts", "[]"))
                (0 until a.length()).map { a.getJSONObject(it) }.map { Contact(it.getString("n"), it.getString("t")) }
            }.getOrDefault(emptyList()),
            theme = runCatching { ThemeMode.valueOf(p.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = p.getBoolean("dynamic", d.dynamicColor),
            lastLat = p.getFloat("lastLat", Float.NaN).toDouble(),
            lastLon = p.getFloat("lastLon", Float.NaN).toDouble(),
        )
    }

    fun current(): Settings = state.value

    fun update(change: (Settings) -> Settings) = edit(change)

    fun setLast(lat: Double, lon: Double) = edit { it.copy(lastLat = lat, lastLon = lon) }

    fun setForTest(s: Settings) { state.value = s }

    @Synchronized
    private fun edit(change: (Settings) -> Settings) {
        val s = change(state.value)
        state.value = s
        sp?.edit()
            ?.putBoolean("quakeAlerts", s.quakeAlerts)
            ?.putFloat("quakeMinMag", s.quakeMinMag.toFloat())
            ?.putString("quakeSource", s.quakeSource)
            ?.putFloat("quakeShowMin", s.quakeShowMin.toFloat())
            ?.putInt("quakeRadiusKm", s.quakeRadiusKm)
            ?.putBoolean("imOkPrompt", s.imOkPrompt)
            ?.putBoolean("fireAlerts", s.fireAlerts)
            ?.putInt("fireRadiusKm", s.fireRadiusKm)
            ?.putBoolean("allGreece2", true)   // old defaults (200 / 30 km) became "all of Greece" once
            ?.putBoolean("hideSmallFires", s.hideSmallFires)
            ?.putBoolean("weatherAlerts", s.weatherAlerts)
            ?.putInt("weatherMinLevel", s.weatherMinLevel)
            ?.putBoolean("floodAlerts", s.floodAlerts)
            ?.putBoolean("snowAlerts", s.snowAlerts)
            ?.putBoolean("heatAlerts", s.heatAlerts)
            ?.putBoolean("windAlerts", s.windAlerts)
            ?.putBoolean("strikeAlerts", s.strikeAlerts)
            ?.putBoolean("strikeAll", s.strikeAll)
            ?.putBoolean("powerAlerts", s.powerAlerts)
            ?.putBoolean("waterAlerts", s.waterAlerts)
            ?.putString("windyKey", s.windyKey.trim())
            ?.putStringSet("extraRegions", s.extraRegions)
            ?.putString("areas", JSONArray(s.areas.map { JSONObject().put("n", it.name).put("s", it.slug).put("p", it.prefecture) }).toString())
            ?.putBoolean("autoArea", s.autoArea)
            ?.putBoolean("showPrivate", s.showPrivate)
            ?.putString("contacts", JSONArray(s.contacts.map { JSONObject().put("n", it.name).put("t", it.number) }).toString())
            ?.putString("theme", s.theme.name)
            ?.putBoolean("dynamic", s.dynamicColor)
            ?.putFloat("lastLat", s.lastLat.toFloat())
            ?.putFloat("lastLon", s.lastLon.toFloat())
            ?.apply()
    }
}
