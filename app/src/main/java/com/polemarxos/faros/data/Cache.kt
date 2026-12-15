package com.polemarxos.faros.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Small on-device cache: pharmacy coordinates, the last lists (for the widget) and which alerts were already shown. */
object Cache {
    private var sp: SharedPreferences? = null
    private val coords = HashMap<String, Pair<Double, Double>>()

    @Synchronized
    fun init(context: Context) {
        if (sp != null) return
        val p = context.getSharedPreferences("cache", Context.MODE_PRIVATE)
        sp = p
        runCatching {
            val o = JSONObject(p.getString("coords", "{}")!!)
            o.keys().forEach { k -> val a = o.getJSONArray(k); coords[k] = a.getDouble(0) to a.getDouble(1) }
        }
    }

    @Synchronized
    fun coords(id: String): Pair<Double, Double>? = coords[id]

    @Synchronized
    fun putCoords(map: Map<String, Pair<Double, Double>>) {
        if (map.isEmpty()) return
        coords.putAll(map)
        // Keep the file small: at most 3000 pharmacies.
        while (coords.size > 3000) coords.remove(coords.keys.first())
        val o = JSONObject()
        coords.forEach { (k, v) -> o.put(k, JSONArray().put(v.first).put(v.second)) }
        sp?.edit()?.putString("coords", o.toString())?.apply()
    }

    // ---- last pharmacy list (widget) ----

    fun savePharmacies(list: List<Pharmacy>) {
        val a = JSONArray()
        list.filter { it.lat != null }.take(60).forEach { p ->
            a.put(
                JSONObject().put("i", p.id).put("n", p.name).put("a", p.address).put("t", p.phone).put("r", p.area)
                    .put("d", p.duty).put("day", p.date.toString()).put("la", p.lat).put("lo", p.lon)
                    .put("h", JSONArray(p.ranges.map { JSONArray().put(it.start).put(it.end).put(it.nextDay) }))
            )
        }
        sp?.edit()?.putString("pharmacies", a.toString())?.apply()
    }

    fun loadPharmacies(): List<Pharmacy> = runCatching {
        val a = JSONArray(sp?.getString("pharmacies", "[]") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val h = o.getJSONArray("h")
            Pharmacy(
                o.getString("i"), o.getString("n"), o.optString("a"), o.optString("t"), o.optString("r"), o.optBoolean("d"),
                emptyList(), LocalDate.parse(o.getString("day")),
                (0 until h.length()).map { h.getJSONArray(it) }.map { TimeRange(it.getInt(0), it.getInt(1), it.getBoolean(2)) },
                o.getDouble("la"), o.getDouble("lo"),
            )
        }
    }.getOrDefault(emptyList())

    // ---- last earthquake (widget) ----

    fun saveQuakes(list: List<Quake>) {
        val a = JSONArray()
        list.take(30).forEach { q ->
            a.put(JSONObject().put("i", q.id).put("t", q.time).put("la", q.lat).put("lo", q.lon).put("d", q.depth).put("m", q.mag).put("r", q.region))
        }
        sp?.edit()?.putString("quakes", a.toString())?.apply()
    }

    fun loadQuakes(): List<Quake> = runCatching {
        val a = JSONArray(sp?.getString("quakes", "[]") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Quake(it.getString("i"), it.getLong("t"), it.getDouble("la"), it.getDouble("lo"), it.getDouble("d"), it.getDouble("m"), it.optString("r"))
        }
    }.getOrDefault(emptyList())

    // ---- alerts already shown ----

    @Synchronized
    fun seen(kind: String): MutableSet<String> = sp?.getStringSet("seen_$kind", emptySet())!!.toMutableSet()

    @Synchronized
    fun setSeen(kind: String, ids: Set<String>) {
        sp?.edit()?.putStringSet("seen_$kind", ids.toList().takeLast(400).toSet())?.putBoolean("primed_$kind", true)?.apply()
    }

    /** False until the first check of [kind] ran: then old events are marked seen without alerting. */
    fun primed(kind: String) = sp?.getBoolean("primed_$kind", false) ?: false

    fun lastFireFetch(): Long = sp?.getLong("lastFire", 0L) ?: 0L
    fun setLastFireFetch(t: Long) { sp?.edit()?.putLong("lastFire", t)?.apply() }

    fun lastCheck(): Long = sp?.getLong("lastCheck", 0L) ?: 0L
    fun setLastCheck(t: Long) { sp?.edit()?.putLong("lastCheck", t)?.apply() }

    fun clearForTest() { coords.clear() }
}
