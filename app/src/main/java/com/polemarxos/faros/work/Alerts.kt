package com.polemarxos.faros.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.polemarxos.faros.MainActivity
import com.polemarxos.faros.R
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hazard
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.Warning
import com.polemarxos.faros.ui.Texts

/** Which events deserve an alert (pure, unit tested) and how the alerts look. */
object Alerts {
    const val CH_QUAKE = "quakes"
    const val CH_FIRE = "fires"
    const val CH_WEATHER = "weather"
    const val CH_STRIKES = "strikes"
    const val CH_OUTAGES = "outages"

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_QUAKE, context.getString(R.string.ch_quakes), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CH_FIRE, context.getString(R.string.ch_fires), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CH_WEATHER, context.getString(R.string.ch_weather), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_STRIKES, context.getString(R.string.ch_strikes), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_OUTAGES, context.getString(R.string.ch_outages), NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
    }

    // ---------------- rules ----------------

    fun quakeMatches(q: Quake, s: Settings, me: LatLon?): Boolean {
        if (!s.quakeAlerts || q.mag + 1e-9 < s.quakeMinMag) return false
        if (s.quakeRadiusKm <= 0 || me == null) return true
        return Geo.km(me, q.lat, q.lon) <= s.quakeRadiusKm
    }

    fun fireMatches(f: Fire, s: Settings, me: LatLon?): Boolean =
        s.fireAlerts && (s.fireRadiusKm <= 0 || (me != null && Geo.km(me, f.lat, f.lon) <= s.fireRadiusKm))   // 0 = all of Greece

    /** Identity of one satellite spot (≈ 1 km cell). */
    fun fireKey(f: Fire) = "%.2f,%.2f".format(java.util.Locale.US, Math.round(f.lat * 100) / 100.0, Math.round(f.lon * 100) / 100.0)

    /** A fire worth a notification: total power ≥ [STRONG_MW], or ≥ 3 spots, or a high-confidence spot. Smaller ones are usually field burning. */
    const val STRONG_MW = 10.0
    fun power(g: List<Fire>) = g.sumOf { it.frp }
    fun strong(g: List<Fire>) = power(g) >= STRONG_MW || g.size >= 3 || g.any { it.confidence == "h" || it.confidence == "high" || (it.confidence.toIntOrNull() ?: 0) >= 80 }

    /** The spots to show: all of them, or only those of strong fires when small ones are hidden. */
    fun shown(fires: List<Fire>, hideSmall: Boolean): List<Fire> = if (!hideSmall) fires else clusters(fires).filter(::strong).flatten()

    /** Spots closer than [km] to a spot of a group belong to the same fire. */
    fun clusters(fires: List<Fire>, km: Double = 2.5): List<List<Fire>> {
        val groups = ArrayList<MutableList<Fire>>()
        for (f in fires.sortedBy { it.time }) {
            val g = groups.firstOrNull { grp -> grp.any { Geo.km(it.lat, it.lon, f.lat, f.lon) <= km } }
            if (g != null) g += f else groups += mutableListOf(f)
        }
        return groups
    }

    fun watchedRegions(s: Settings, me: LatLon?): Set<String> =
        (s.extraRegions + listOfNotNull(me?.let { EmyRegion.at(it.lat, it.lon).name })).toSet()

    fun warningMatches(w: Warning, s: Settings, me: LatLon?): Boolean {
        if (!s.weatherAlerts || w.level < s.weatherMinLevel) return false
        if (w.regionCode !in watchedRegions(s, me)) return false
        return when (w.hazard) {
            Hazard.RAIN, Hazard.FLOOD, Hazard.THUNDER -> s.floodAlerts
            Hazard.SNOW, Hazard.COLD -> s.snowAlerts
            Hazard.HEAT, Hazard.FIRE -> s.heatAlerts
            Hazard.WIND, Hazard.COAST -> s.windAlerts
            else -> true
        }
    }

    /** What concerns you right now: weather warnings for your areas, earthquakes that would alert you (24 h), fires near you. */
    data class ForYou(val weather: Int, val quakes: Int, val fires: Int) { val total get() = weather + quakes + fires }

    fun forYou(s: Settings, me: LatLon?, quakes: List<Quake>, fires: List<Fire>, warnings: List<Warning>, now: Long): ForYou {
        val watched = watchedRegions(s, me)
        return ForYou(
            weather = warnings.count { it.regionCode in watched && it.expires > now && it.onset < now + 24 * 3600_000L },
            quakes = quakes.count { now - it.time < 24 * 3600_000L && quakeMatches(it, s, me) },
            fires = clusters(fires.filter { now - it.time <= 24 * 3600_000L && fireMatches(it, s, me) }).count(::strong),
        )
    }

    // ---------------- posting ----------------

    private fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(context: Context, req: Int, target: String, lat: Double, lon: Double): PendingIntent =
        PendingIntent.getActivity(
            context, req,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW)
                .putExtra(MainActivity.EXTRA_TARGET, target).putExtra(MainActivity.EXTRA_LAT, lat).putExtra(MainActivity.EXTRA_LON, lon)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun imOk(context: Context, req: Int): PendingIntent =
        PendingIntent.getActivity(
            context, req,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_IM_OK).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    @android.annotation.SuppressLint("MissingPermission")
    fun postTest(context: Context, text: String) {
        if (!allowed(context)) return
        NotificationManagerCompat.from(context).notify(
            999,
            NotificationCompat.Builder(context, CH_QUAKE)
                .setSmallIcon(R.drawable.ic_stat_warning)
                .setContentTitle(context.getString(R.string.push_test_title))
                .setContentText(text.ifBlank { context.getString(R.string.push_test_text) })
                .setAutoCancel(true)
                .build(),
        )
    }

    @android.annotation.SuppressLint("MissingPermission")
    /**
     * The same earthquake can arrive twice under different ids (University of Athens in the app, EMSC through the
     * instant alerts): one within 2 minutes and 60 km of a quake already shown is not shown again.
     */
    fun alreadyShown(context: Context, q: Quake): Boolean {
        val p = context.getSharedPreferences("quake_shown", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val list = (p.getStringSet("shown", emptySet()) ?: emptySet()).mapNotNull { e ->
            e.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 3 }
        }.filter { now - it[0] < 48 * 3600_000.0 }
        val dup = list.any { kotlin.math.abs(it[0] - q.time) < 120_000 && Geo.km(LatLon(it[1], it[2]), q.lat, q.lon) < 60 }
        if (!dup) p.edit().putStringSet("shown", (list.map { "${it[0].toLong()},${it[1]},${it[2]}" } + "${q.time},${q.lat},${q.lon}").toSet()).apply()
        return dup
    }

    @android.annotation.SuppressLint("MissingPermission")   // allowed() checks the permission first
    fun postQuake(context: Context, q: Quake, me: LatLon?, s: Settings) {
        if (alreadyShown(context, q)) { com.polemarxos.faros.data.DebugLog.add("quake ${q.mag}: same as one already shown"); return }
        if (!allowed(context)) return
        val id = 1000 + (q.id.hashCode() and 0xffff)
        val title = context.getString(R.string.n_quake_title, Texts.mag(q.mag), Texts.quakePlace(context, q))
        val text = Texts.quakeDetail(context, q, me)
        val b = NotificationCompat.Builder(context, CH_QUAKE)
            .setSmallIcon(R.drawable.ic_stat_quake)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setWhen(q.time).setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open(context, id, MainActivity.TARGET_QUAKE, q.lat, q.lon))
            .addAction(0, context.getString(R.string.map), open(context, id + 1, MainActivity.TARGET_QUAKE, q.lat, q.lon))
        if (s.imOkPrompt && me != null && Geo.km(me, q.lat, q.lon) <= Texts.feltKm(q.mag)) {
            b.addAction(0, context.getString(R.string.im_ok), imOk(context, id + 2))
        }
        NotificationManagerCompat.from(context).notify(id, b.build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun postFire(context: Context, f: Fire, me: LatLon?, count: Int, land: List<com.polemarxos.faros.net.Land>? = null, mw: Double = f.frp) {
        if (!allowed(context)) return
        val id = 3000 + (fireKey(f).hashCode() and 0xffff)
        // Without a known position (alerts for all of Greece) the text says only where the fire is.
        val text = (if (me != null) context.getString(R.string.n_fire_text, Geo.formatKm(Geo.km(me, f.lat, f.lon)), Texts.direction(context, me.lat, me.lon, f.lat, f.lon), Texts.townNear(context, f.lat, f.lon))
            else context.getString(R.string.n_fire_text_where, Texts.townNear(context, f.lat, f.lon).ifBlank { "%.2f, %.2f".format(java.util.Locale.US, f.lat, f.lon) })) +
            "\n" + context.getString(R.string.fire_power, Texts.mw(mw)) +
            (land?.let { "\n" + Texts.landLine(context, it) } ?: "")
        val b = NotificationCompat.Builder(context, CH_FIRE)
            .setSmallIcon(R.drawable.ic_stat_fire)
            .setContentTitle(context.resources.getQuantityString(R.plurals.n_fire_title, count, count))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + "\n" + context.getString(R.string.n_fire_note)))
            .setWhen(f.time).setShowWhen(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open(context, id, MainActivity.TARGET_FIRE, f.lat, f.lon))
            .addAction(0, context.getString(R.string.map), open(context, id + 1, MainActivity.TARGET_FIRE, f.lat, f.lon))
        NotificationManagerCompat.from(context).notify(id, b.build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun postStrike(context: Context, s: com.polemarxos.faros.data.Strike, reminder: Boolean) {
        if (!allowed(context)) return
        val id = 7000 + ((if (reminder) "r" else "") + s.id).hashCode().and(0xffff)
        val title = context.getString(if (reminder) R.string.n_strike_tomorrow else R.string.n_strike_new, s.title)
        val text = Texts.strikeDays(context, s) + (if (s.description.isNotBlank()) "\n" + s.description.take(400) else "")
        val b = NotificationCompat.Builder(context, CH_STRIKES)
            .setSmallIcon(R.drawable.ic_stat_warning)
            .setContentTitle(title)
            .setContentText(Texts.strikeDays(context, s))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, id,
                    Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_STRIKES).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
        NotificationManagerCompat.from(context).notify(id, b.build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun postOutage(context: Context, o: com.polemarxos.faros.data.Outage, reminder: Boolean, now: Long) {
        if (!allowed(context)) return
        val id = 8000 + ((if (reminder) "r" else "n") + o.id).hashCode().and(0xffff)
        val title = Texts.outageTitle(context, o, now)
        val text = (if (o.water) Texts.outageTime(context, o, now) else o.place) + (if (o.where.isNotBlank()) " · " + o.where.lineSequence().first() else "")
        val b = NotificationCompat.Builder(context, CH_OUTAGES)
            .setSmallIcon(R.drawable.ic_stat_warning)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText((if (o.water) Texts.outageTime(context, o, now) + "\n" else "") + o.place + "\n" + o.where + (if (o.reason.isNotBlank()) "\n" + o.reason else "")))
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, id,
                    Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OUTAGES).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
        if (o.lat != null && o.lon != null) b.addAction(0, context.getString(R.string.map), open(context, id + 1, MainActivity.TARGET_OUTAGE, o.lat, o.lon))
        // Own tag, so a cut's notification never replaces a quake or fire one with the same number.
        NotificationManagerCompat.from(context).notify("outage", id, b.build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun postWarning(context: Context, w: Warning) {
        if (!allowed(context)) return
        val id = 5000 + (w.id.hashCode() and 0xffff)
        val region = EmyRegion.entries.firstOrNull { it.name == w.regionCode }
        val title = context.getString(R.string.n_warning_title, Texts.level(context, w.level), Texts.hazard(context, w.hazard), w.regionName)
        val text = Texts.period(context, w.onset, w.expires) + "\n" + w.description
        val b = NotificationCompat.Builder(context, CH_WEATHER)
            .setSmallIcon(R.drawable.ic_stat_warning)
            .setContentTitle(title)
            .setContentText(Texts.period(context, w.onset, w.expires))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(Texts.levelColor(w.level))
            .setAutoCancel(true)
            .setContentIntent(open(context, id, MainActivity.TARGET_WEATHER, region?.lat ?: 38.5, region?.lon ?: 23.5))
        NotificationManagerCompat.from(context).notify(id, b.build())
    }
}
