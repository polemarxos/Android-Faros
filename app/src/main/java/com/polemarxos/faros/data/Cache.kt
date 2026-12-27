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
        list.take(500).forEach { p ->
            a.put(
                JSONObject().put("i", p.id).put("n", p.name).put("a", p.address).put("t", p.phone).put("r", p.area)
                    .put("d", p.duty).put("day", p.date.toString()).apply { if (p.lat != null && p.lon != null) put("la", p.lat).put("lo", p.lon) }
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
                if (o.has("la")) o.getDouble("la") else null, if (o.has("lo")) o.getDouble("lo") else null,
            )
        }
    }.getOrDefault(emptyList())

    // ---- the pharmacy area found for a place (skips geocoder + search next time) ----

    fun saveAutoArea(a: Area, at: LatLon) {
        sp?.edit()?.putString("autoArea", JSONObject().put("n", a.name).put("s", a.slug).put("p", a.prefecture).put("r", a.region)
            .put("la", at.lat).put("lo", at.lon).toString())?.apply()
    }

    fun loadAutoArea(): Pair<Area, LatLon>? = runCatching {
        val o = JSONObject(sp?.getString("autoArea", null) ?: return null)
        Area(o.getString("n"), o.getString("s"), o.optString("p"), o.optString("r")) to LatLon(o.getDouble("la"), o.getDouble("lo"))
    }.getOrNull()

    // ---- hospitals with today's duties (shown at once on the next start) ----

    fun saveHospitals(list: List<Hospital>, cities: List<String>) {
        val a = JSONArray()
        list.forEach { h ->
            a.put(JSONObject().put("n", h.name).put("a", h.address).put("t", h.phone).put("la", h.lat).put("lo", h.lon)
                .put("p", h.private).put("k", h.dutyKnown)
                .put("d", JSONArray(h.duties.map { d ->
                    JSONObject().put("day", d.date.toString()).put("s", d.range.start).put("e", d.range.end).put("x", d.range.nextDay)
                        .put("c", JSONArray(d.clinics))
                })))
        }
        sp?.edit()?.putString("hospitals", JSONObject().put("day", LocalDate.now(ATHENS).toString()).put("cities", JSONArray(cities)).put("list", a).toString())?.apply()
    }

    /** Today's saved list, or null (none, or from another day). */
    fun loadHospitals(): Pair<List<Hospital>, List<String>>? = runCatching {
        val o = JSONObject(sp?.getString("hospitals", null) ?: return null)
        if (o.getString("day") != LocalDate.now(ATHENS).toString()) return null
        val a = o.getJSONArray("list")
        val c = o.getJSONArray("cities")
        (0 until a.length()).map { a.getJSONObject(it) }.map { h ->
            val d = h.getJSONArray("d")
            Hospital(
                h.getString("n"), h.optString("a"), h.optString("t"), h.getDouble("la"), h.getDouble("lo"), h.optBoolean("p"),
                (0 until d.length()).map { d.getJSONObject(it) }.map { x ->
                    val cl = x.getJSONArray("c")
                    ClinicDuty(LocalDate.parse(x.getString("day")), TimeRange(x.getInt("s"), x.getInt("e"), x.getBoolean("x")),
                        (0 until cl.length()).map { cl.getString(it) })
                },
                h.optBoolean("k"),
            )
        } to (0 until c.length()).map { c.getString(it) }
    }.getOrNull()

    // ---- strikes ----

    fun saveStrikes(list: List<Strike>) {
        val a = JSONArray()
        list.forEach { s ->
            a.put(JSONObject().put("i", s.id).put("t", s.title).put("d", s.description).put("c", s.category).put("s", s.sub)
                .put("u", s.url).put("f", s.from).put("o", s.to))
        }
        sp?.edit()?.putString("strikes", a.toString())?.apply()
    }

    fun loadStrikes(): List<Strike> = runCatching {
        val a = JSONArray(sp?.getString("strikes", "[]") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Strike(it.getString("i"), it.getString("t"), it.optString("d"), it.optString("c"), it.optString("s"), it.optString("u"), it.getLong("f"), it.getLong("o"))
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

    // ---- power / water cuts ----

    fun saveOutages(list: List<Outage>) {
        val a = JSONArray()
        list.forEach { o ->
            a.put(JSONObject().put("i", o.id).put("w", o.water).put("f", o.from ?: -1L).put("t", o.to ?: -1L).put("p", o.place)
                .put("x", o.where).put("r", o.reason).put("e", o.emergency).put("pr", o.prefecture).put("x2", o.exact)
                .apply { if (o.lat != null && o.lon != null) put("a", o.lat).put("o", o.lon) })
        }
        sp?.edit()?.putString("outages", a.toString())?.apply()
    }

    fun loadOutages(): List<Outage> = runCatching {
        val a = JSONArray(sp?.getString("outages", "[]") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Outage(it.getString("i"), it.getBoolean("w"), it.getLong("f").takeIf { v -> v >= 0 }, it.getLong("t").takeIf { v -> v >= 0 },
                it.getString("p"), it.optString("x"), it.optString("r"), it.optBoolean("e"),
                if (it.has("a")) it.getDouble("a") else null, if (it.has("o")) it.getDouble("o") else null, it.optInt("pr"), it.optBoolean("x2"))
        }
    }.getOrDefault(emptyList())

    fun lastFetch(kind: String): Long = sp?.getLong("lastFetch_$kind", 0L) ?: 0L
    fun setLastFetch(kind: String, t: Long) { sp?.edit()?.putLong("lastFetch_$kind", t)?.apply() }

    /** Places found by the phone's geocoder (street corners, municipalities): query → "lat,lon", or "" when not found. */
    fun geo(query: String): String? = sp?.getString("geo_$query", null)
    fun setGeo(query: String, value: String) {
        val p = sp ?: return
        // Kept small: past 600 answers they are all forgotten and asked again when needed.
        if (p.all.keys.count { it.startsWith("geo_") } > 600) p.edit().apply { p.all.keys.filter { it.startsWith("geo_") }.forEach { remove(it) } }.apply()
        p.edit().putString("geo_$query", value).apply()
    }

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
