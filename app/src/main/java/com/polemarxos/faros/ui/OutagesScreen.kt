package com.polemarxos.faros.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Outage
import com.polemarxos.faros.data.OutageLogic
import com.polemarxos.faros.data.Settings
import java.time.Instant

/** Colours of the two kinds (amber = power, blue = water), the same in the list, on the map and on Home. */
object OutageColors {
    const val POWER = 0xFFB26A00
    const val WATER = 0xFF1E6FB8
    fun of(o: Outage) = Color(if (o.water) WATER else POWER)
}

/** Map marker: amber dot with a bolt, or blue dot with a drop. */
fun outageDot(context: Context, water: Boolean, sizeDp: Float = 26f): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val s = (sizeDp * d).toInt().coerceAtLeast(12)
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = android.graphics.Color.WHITE; c.drawCircle(s / 2f, s / 2f, s / 2f, p)
    p.color = (if (water) OutageColors.WATER else OutageColors.POWER).toInt(); c.drawCircle(s / 2f, s / 2f, s / 2f - 2 * d, p)
    p.color = android.graphics.Color.WHITE
    val u = s / 24f
    val path = Path()
    if (water) {
        path.moveTo(12f * u, 4.5f * u)
        path.cubicTo(12f * u, 4.5f * u, 6.8f * u, 10.6f * u, 6.8f * u, 14.2f * u)
        path.cubicTo(6.8f * u, 17.2f * u, 9.1f * u, 19.5f * u, 12f * u, 19.5f * u)
        path.cubicTo(14.9f * u, 19.5f * u, 17.2f * u, 17.2f * u, 17.2f * u, 14.2f * u)
        path.cubicTo(17.2f * u, 10.6f * u, 12f * u, 4.5f * u, 12f * u, 4.5f * u)
    } else {
        path.moveTo(13.2f * u, 3.8f * u); path.lineTo(6.8f * u, 13.4f * u); path.lineTo(11.2f * u, 13.4f * u)
        path.lineTo(10.4f * u, 20.2f * u); path.lineTo(17.2f * u, 10.4f * u); path.lineTo(12.6f * u, 10.4f * u)
    }
    path.close()
    c.drawPath(path, p)
    return BitmapDrawable(context.resources, bmp)
}

@Composable
fun OutageBadge(o: Outage, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Box(Modifier.size(size).background(OutageColors.of(o), CircleShape), contentAlignment = Alignment.Center) {
        Icon(if (o.water) Icons.Default.WaterDrop else Icons.Default.Bolt, null, Modifier.size(size * 0.58f), tint = Color.White)
    }
}

/** Today (and running) / Tomorrow / Later. */
fun outageGroups(list: List<Outage>, now: Long): List<Pair<Int, List<Outage>>> {
    val today = Instant.ofEpochMilli(now).atZone(ATHENS).toLocalDate()
    fun day(o: Outage) = if (o.running(now) || o.from == null) today else Instant.ofEpochMilli(o.from).atZone(ATHENS).toLocalDate()
    return listOf(
        R.string.today to list.filter { !day(it).isAfter(today) },
        R.string.tomorrow to list.filter { day(it) == today.plusDays(1) },
        R.string.outage_later to list.filter { day(it).isAfter(today.plusDays(1)) },
    ).filter { it.second.isNotEmpty() }
}

@Composable
fun OutagesScreen(data: AppData, settings: Settings, actions: Actions, now: Long) {
    var kind by rememberSaveable { mutableStateOf(0) }   // 0 all, 1 power, 2 water
    val places = data.outagePlaces.ifEmpty { listOfNotNull(data.loc) }
    val all = OutageLogic.shown(data.outages.items, places, now)
    val list = all.filter { kind == 0 || (kind == 2) == it.water }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            if (!settings.powerAlerts && !settings.waterAlerts) Notice(Icons.Default.NotificationsOff, stringResource(R.string.outage_alert_off))
            else Notice(Icons.Default.NotificationsActive, stringResource(R.string.outage_alert_note))
        }
        if (places.isEmpty() && !data.outages.loading) item {
            Notice(Icons.Default.LocationOff, stringResource(R.string.outages_no_place), stringResource(R.string.allow), actions::askLocation)
        }
        item { FeedStatus(data.outages, actions::refresh) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(kind == 0, { kind = 0 }, label = { Text(stringResource(R.string.outage_all)) })
                FilterChip(kind == 1, { kind = 1 }, label = { Text(stringResource(R.string.outage_power)) },
                    leadingIcon = { Icon(Icons.Default.Bolt, null, Modifier.size(18.dp), tint = Color(OutageColors.POWER)) })
                FilterChip(kind == 2, { kind = 2 }, label = { Text(stringResource(R.string.outage_water)) },
                    leadingIcon = { Icon(Icons.Default.WaterDrop, null, Modifier.size(18.dp), tint = Color(OutageColors.WATER)) })
            }
        }
        val groups = outageGroups(list, now)
        if (!data.outages.loading && groups.isEmpty() && !data.outages.error && places.isNotEmpty()) item { Empty(stringResource(R.string.no_outages)) }
        groups.forEach { (title, items) ->
            item(key = "h$title") { SectionTitle(stringResource(title), Modifier.padding(start = 4.dp)) }
            items(items, key = { it.id }) { OutageCard(it, places, now, actions) }
        }
        item { Source(stringResource(R.string.source_outages)) }
    }
}

@Composable
fun OutageCard(o: Outage, places: List<com.polemarxos.faros.data.LatLon>, now: Long, actions: Actions, onMap: Boolean = true) {
    val context = LocalContext.current
    val color = OutageColors.of(o)
    val km = OutageLogic.km(o, places)
    PlaceCard {
        Row(
            Modifier.then(if (onMap && o.lat != null && o.lon != null) Modifier.clickable { actions.showOnMap(MapFocus(Layer.OUTAGES, o.lat, o.lon, 15.0)) } else Modifier),
            verticalAlignment = Alignment.Top,
        ) {
            OutageBadge(o, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (o.water) R.string.outage_water else R.string.outage_power) + " · " + o.place,
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (o.running(now)) Tag(stringResource(R.string.outage_now), color, strong = true)
                    Tag(Texts.outageTime(context, o, now), color)
                    if (o.emergency) Tag(stringResource(R.string.outage_emergency), color)
                    km?.let { Tag(Geo.formatKm(it), MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (o.where.isNotBlank()) Text(o.where, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                val src = if (o.water) "ΕΥΔΑΠ" else "ΔΕΔΔΗΕ"
                Text(listOf(src, o.reason).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                if (o.lat != null && !o.exact) Text(stringResource(R.string.outage_town_point), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color, strong: Boolean = false) {
    Text(
        text,
        Modifier.background(if (strong) color else color.copy(alpha = 0.14f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = if (strong) Color.White else color,
        fontWeight = FontWeight.SemiBold,
    )
}
