package com.polemarxos.faros.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.polemarxos.faros.MainActivity
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.Cache
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.OpenState
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Repo
import com.polemarxos.faros.ui.Texts
import java.time.Instant

/** Home Screen widget: the nearest pharmacy open now and the latest notable earthquake. */
class FarosWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Prefs.init(context); Cache.init(context); Geo.init(context)
        val v = views(context)
        ids.forEach { manager.updateAppWidget(it, v) }
    }

    companion object {
        fun updateAll(context: Context) {
            val m = AppWidgetManager.getInstance(context) ?: return
            val ids = m.getAppWidgetIds(ComponentName(context, FarosWidget::class.java))
            if (ids.isEmpty()) return
            val v = views(context)
            ids.forEach { m.updateAppWidget(it, v) }
        }

        private fun open(context: Context, req: Int, action: String, extra: Intent.() -> Unit = {}): PendingIntent =
            PendingIntent.getActivity(
                context, req,
                Intent(context, MainActivity::class.java).setAction(action).apply(extra)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        fun views(context: Context, now: Long = System.currentTimeMillis()): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_faros)
            val me = Repo.data.value.loc ?: Prefs.current().last
            val zNow = Instant.ofEpochMilli(now).atZone(ATHENS)
            val pharmacies = Repo.data.value.pharmacies.items.ifEmpty { Cache.loadPharmacies() }
            val open = pharmacies.filter { it.lat != null && it.state(zNow).let { s -> s == OpenState.DUTY_NOW || s == OpenState.OPEN_NOW } }
            val best = if (me != null) open.minByOrNull { Geo.km(me, it.lat!!, it.lon!!) } else open.firstOrNull()
            if (best != null) {
                v.setTextViewText(R.id.w_pharmacy, best.name)
                val until = best.current(zNow)?.let { "%02d:%02d".format(it.end / 60, it.end % 60) }.orEmpty()
                val dist = if (me != null) Geo.formatKm(Geo.km(me, best.lat!!, best.lon!!)) + " · " else ""
                v.setTextViewText(R.id.w_pharmacy_sub, dist + context.getString(R.string.open_until, until))
                v.setOnClickPendingIntent(R.id.w_nav, PendingIntent.getActivity(
                    context, 41,
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("google.navigation:q=${best.lat},${best.lon}")).setPackage("com.google.android.apps.maps"),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ))
                v.setViewVisibility(R.id.w_nav, View.VISIBLE)
            } else {
                v.setTextViewText(R.id.w_pharmacy, context.getString(R.string.w_no_pharmacy))
                v.setTextViewText(R.id.w_pharmacy_sub, context.getString(R.string.w_open_app))
                v.setViewVisibility(R.id.w_nav, View.GONE)
            }
            val quakes = Repo.data.value.quakes.items.ifEmpty { Cache.loadQuakes() }
            val q = quakes.filter { it.mag >= 3.0 && now - it.time < 3 * 86_400_000L }.maxByOrNull { it.time }
            if (q != null) {
                v.setTextViewText(R.id.w_quake_mag, Texts.mag(q.mag))
                v.setTextViewText(R.id.w_quake, Texts.quakePlace(context, q))
                v.setTextViewText(R.id.w_quake_sub, Texts.agoAt(context, q.time, now) + (me?.let { " · " + context.getString(R.string.from_you, Geo.formatKm(Geo.km(it, q.lat, q.lon))) } ?: ""))
            } else {
                v.setTextViewText(R.id.w_quake_mag, "–")
                v.setTextViewText(R.id.w_quake, context.getString(R.string.w_no_quake))
                v.setTextViewText(R.id.w_quake_sub, "")
            }
            v.setOnClickPendingIntent(R.id.w_top, open(context, 40, MainActivity.ACTION_PHARMACIES))
            v.setOnClickPendingIntent(R.id.w_quake_row, open(context, 42, MainActivity.ACTION_SHOW) {
                putExtra(MainActivity.EXTRA_TARGET, MainActivity.TARGET_QUAKE)
                putExtra(MainActivity.EXTRA_LAT, q?.lat ?: 38.4); putExtra(MainActivity.EXTRA_LON, q?.lon ?: 23.8)
            })
            return v
        }
    }
}
