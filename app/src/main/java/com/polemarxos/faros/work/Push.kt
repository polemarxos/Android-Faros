package com.polemarxos.faros.work

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.polemarxos.faros.data.Cache
import com.polemarxos.faros.data.DebugLog
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.Warning
import com.polemarxos.faros.net.Parsers
import com.polemarxos.faros.widget.FarosWidget

/**
 * Instant alerts through Firebase (project notifications-whs). The helper on the user's Oracle server
 * (server/faros_push.py) sends a data message for every new event; this decides, with the user's settings,
 * whether to show it. The 15-minute check stays as a backup; both share the "seen" lists, so nothing shows twice.
 */
object Push {
    private const val PREFS = "push"

    fun available(context: Context): Boolean = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    /** Topics this phone should follow now (pure, tested). */
    fun topics(s: Settings, me: LatLon?): Set<String> {
        val t = mutableSetOf("faros_test")
        // Earthquake alerts come from the source chosen in Settings (University of Athens by default, or EMSC).
        if (s.quakeAlerts) t += if (s.quakeSource == "emsc") "faros_q" else "faros_q_uoa"
        // Every strike, always (transport ones are in this topic too).
        t += "faros_s_all"
        if (s.weatherAlerts) Alerts.watchedRegions(s, me).forEach { t += "faros_w_$it" }
        if (s.fireAlerts && s.fireRadiusKm <= 0) EmyRegion.entries.forEach { t += "faros_f_${it.name}" }   // all of Greece
        else if (s.fireAlerts && me != null) {
            EmyRegion.entries.filter { r -> r.anchors.any { Geo.km(me.lat, me.lon, it.first, it.second) <= s.fireRadiusKm + 70 } }
                .ifEmpty { listOf(EmyRegion.at(me.lat, me.lon)) }
                .forEach { t += "faros_f_${it.name}" }
        }
        return t
    }

    /** Subscribe to what is needed and leave what is not (cheap when nothing changed). */
    fun sync(context: Context) {
        if (!available(context)) return
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = Prefs.current()
        val want = topics(s, s.last)
        val have = sp.getStringSet("topics", emptySet())!!.toSet()
        if (want == have) return
        val fm = runCatching { FirebaseMessaging.getInstance() }.getOrNull() ?: return
        (want - have).forEach { t -> fm.subscribeToTopic(t).addOnCompleteListener { DebugLog.add("push: follow $t ${if (it.isSuccessful) "✓" else "✗ " + it.exception?.message}") } }
        (have - want).forEach { t -> fm.unsubscribeFromTopic(t) }
        sp.edit().putStringSet("topics", want).apply()
    }

    fun followed(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("topics", emptySet())!!.toSet()

    fun forget(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("topics").apply()

    private fun d(m: Map<String, String>, k: String) = m[k]?.toDoubleOrNull()
    private fun l(m: Map<String, String>, k: String) = m[k]?.toLongOrNull()

    /** One message from the server → maybe one notification. Returns what it did (for the log and the tests). */
    fun handle(context: Context, m: Map<String, String>, now: Long = System.currentTimeMillis()): String {
        val s = Prefs.current()
        val me = s.last
        return when (m["k"]) {
            "test" -> { Alerts.postTest(context, m["tx"].orEmpty()); "test shown" }
            "q" -> {
                val q = Quake(m["id"] ?: return "bad", l(m, "t") ?: now, d(m, "la") ?: return "bad", d(m, "lo") ?: return "bad",
                    d(m, "d") ?: 0.0, d(m, "m") ?: 0.0, m["r"].orEmpty())
                Cache.saveQuakes((listOf(q) + Cache.loadQuakes()).distinctBy { it.id })
                FarosWidget.updateAll(context)
                val seen = Cache.seen("q")
                when {
                    q.id in seen -> "quake ${q.mag} already shown"
                    !Alerts.quakeMatches(q, s, me) -> "quake ${q.mag} ${q.region}: not for you".also { seen += q.id; Cache.setSeen("q", seen) }
                    now - q.time > 3 * 3600_000L -> "quake ${q.mag}: too old"
                    else -> { seen += q.id; Cache.setSeen("q", seen); Alerts.postQuake(context, q, me, s); "quake ${q.mag} shown" }
                }
            }
            "s", "sr" -> {
                val st = com.polemarxos.faros.data.Strike(
                    m["id"] ?: return "bad", m["ti"].orEmpty(), m["tx"].orEmpty(), m["c"].orEmpty(), m["sub"].orEmpty(), m["u"].orEmpty(),
                    l(m, "f") ?: return "bad", l(m, "o") ?: return "bad",
                )
                val reminder = m["k"] == "sr"
                val key = (if (reminder) "r:" else "") + st.id
                val seen = Cache.seen("s")
                Cache.saveStrikes((listOf(st) + Cache.loadStrikes()).distinctBy { it.id }.filter { it.to > now })
                when {
                    key in seen -> "strike already shown"
                    st.to < now -> "strike over"
                    else -> { seen += key; Cache.setSeen("s", seen); Alerts.postStrike(context, st, reminder); "strike ${st.sub} shown" }
                }
            }
            "f" -> {
                val f = Fire(d(m, "la") ?: return "bad", d(m, "lo") ?: return "bad", l(m, "t") ?: now, "VIIRS", "nominal", d(m, "p") ?: d(m, "frp") ?: 0.0)
                val n = d(m, "n")?.toInt() ?: 1
                val seen = Cache.seen("f")
                val key = Alerts.fireKey(f)
                when {
                    key in seen -> "fire already shown"
                    now - f.time > 24 * 3600_000L -> "fire older than 24 h: not shown"
                    f.frp < Alerts.STRONG_MW && n < 3 -> "small fire (${com.polemarxos.faros.ui.Texts.mw(f.frp)}): no notification"
                    !Alerts.fireMatches(f, s, me) -> "fire ${me?.let { Geo.formatKm(Geo.km(it, f.lat, f.lon)) } ?: "?"} away: not for you"
                    else -> {
                        seen += key; Cache.setSeen("f", seen)
                        // Runs on Firebase's background thread: a short look-up of what is at the spot.
                        val land = runCatching { com.polemarxos.faros.net.FireInfo.land(f.lat, f.lon, 6_000) }.getOrNull()
                        Alerts.postFire(context, f, me, 1, land); "fire shown"
                    }
                }
            }
            "w" -> {
                val region = EmyRegion.entries.firstOrNull { it.name == m["a"] } ?: return "bad area"
                val greek = com.polemarxos.faros.data.Repo.greek(context)
                val w = Warning(
                    m["id"] ?: return "bad", Parsers.hazard(m["h"].orEmpty()), (m["lv"]?.toIntOrNull() ?: 2).coerceIn(2, 4),
                    region.name, if (greek) region.el else region.en,
                    (if (greek) m["ti"] else m["tien"]).orEmpty().ifBlank { m["ti"].orEmpty() }, m["tx"].orEmpty(),
                    l(m, "on") ?: now, l(m, "ex") ?: (now + 12 * 3600_000L),
                )
                val seen = Cache.seen("w")
                when {
                    w.id in seen -> "warning already shown"
                    w.expires < now -> "warning expired"
                    !Alerts.warningMatches(w, s, me) -> "warning ${w.regionCode} level ${w.level}: not for you"
                    else -> { seen += w.id; Cache.setSeen("w", seen); Alerts.postWarning(context, w); "warning ${w.regionCode} shown" }
                }
            }
            else -> "unknown"
        }
    }
}

class FarosPushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val r = runCatching { Push.handle(this, message.data) }.getOrElse { "error ${it.javaClass.simpleName}: ${it.message}" }
        DebugLog.add("push ${message.data["k"]}: $r (sent ${(System.currentTimeMillis() - message.sentTime) / 1000} s ago)")
    }

    override fun onNewToken(token: String) {
        DebugLog.add("push: new token")
        Push.forget(this)
        Push.sync(this)
    }
}
