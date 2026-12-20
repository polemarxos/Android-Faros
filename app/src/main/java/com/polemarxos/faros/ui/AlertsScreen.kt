package com.polemarxos.faros.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.Water
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hazard
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.Warning
import com.polemarxos.faros.net.Http
import com.polemarxos.faros.net.Sources
import com.polemarxos.faros.work.Alerts
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.foundation.layout.height
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(data: AppData, settings: Settings, actions: Actions, now: Long, startSub: Int = 0, onGuide: () -> Unit) {
    var sub by rememberSaveable(startSub) { mutableStateOf(startSub) }
    Column(Modifier.fillMaxSize()) {
        val mine = remember(data, settings, now / 60_000) { Alerts.forYou(settings, data.loc, data.quakes.items, data.fires.items, data.warnings.items, now) }
        androidx.compose.material3.PrimaryScrollableTabRow(selectedTabIndex = sub, edgePadding = 8.dp) {
            listOf(R.string.weather to mine.weather, R.string.quakes to mine.quakes, R.string.fires to mine.fires, R.string.prepare to 0)
                .forEachIndexed { i, (t, n) ->
                    Tab(sub == i, { sub = i }, text = {
                        if (n > 0) androidx.compose.material3.BadgedBox(badge = { androidx.compose.material3.Badge { Text("$n") } }) {
                            Text(stringResource(t), maxLines = 1, modifier = Modifier.padding(end = 6.dp))
                        } else Text(stringResource(t), maxLines = 1)
                    })
                }
        }
        when (sub) {
            0 -> WeatherList(data, settings, actions, now)
            1 -> QuakeList(data, settings, actions, now)
            2 -> FireList(data, settings, actions, now)
            else -> PrepareList(settings, actions, onGuide)
        }
    }
}

@Composable
private fun WeatherList(data: AppData, settings: Settings, actions: Actions, now: Long) {
    val context = LocalContext.current
    val mine = data.loc?.let { EmyRegion.at(it.lat, it.lon) }
    val watched = Alerts.watchedRegions(settings, data.loc)
    val list = data.warnings.items.sortedWith(compareBy<Warning> { if (it.regionCode in watched) 0 else 1 }.thenByDescending { it.level }.thenBy { it.onset })
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (mine != null) item {
            Notice(Icons.Default.Info, stringResource(R.string.your_area, if (Texts.isGreek(context)) mine.el else mine.en) + "\n" +
                stringResource(R.string.badge_info),
                stringResource(R.string.tab_map)) { actions.showOnMap(MapFocus(Layer.WEATHER, 38.5, 23.8, 6.3)) }
        }
        item { FeedStatus(data.warnings, actions::refresh) }
        if (!data.warnings.loading && list.isEmpty() && !data.warnings.error) item { Empty(stringResource(R.string.no_warnings)) }
        items(list, key = { it.id }) { w ->
            WarningCard(w, now, highlight = w.regionCode in watched)
        }
        item { Source(stringResource(R.string.source_weather)) }
    }
}

fun hazardIcon(h: Hazard): ImageVector = when (h) {
    Hazard.RAIN -> Icons.Default.WaterDrop
    Hazard.FLOOD -> Icons.Default.Water
    Hazard.THUNDER -> Icons.Default.Thunderstorm
    Hazard.SNOW, Hazard.COLD -> Icons.Default.AcUnit
    Hazard.WIND, Hazard.COAST -> Icons.Default.Air
    Hazard.HEAT -> Icons.Default.WbSunny
    Hazard.FIRE -> Icons.Default.Whatshot
    else -> Icons.Default.Cloud
}

@Composable
fun WarningCard(w: Warning, now: Long, compact: Boolean = false, highlight: Boolean = false) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val color = Color(Texts.levelColor(w.level))
    Card(
        Modifier.fillMaxWidth().padding(top = if (compact) 8.dp else 0.dp).clickable { open = !open },
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = if (highlight) 0.22f else 0.12f)),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                Icon(hazardIcon(w.hazard), null, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${Texts.hazard(context, w.hazard)} · ${Texts.level(context, w.level)}",
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                )
                if (!compact) Text(w.regionName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                val active = now in w.onset until w.expires
                Text(
                    (if (active) stringResource(R.string.active_now) + " · " else "") + Texts.period(context, w.onset, w.expires),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (w.description.isNotBlank()) {
                    Text(
                        w.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
                        maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuakeList(data: AppData, settings: Settings, actions: Actions, now: Long) {
    var all by rememberSaveable { mutableStateOf(false) }
    val min = if (all) 0.0 else 2.5
    val list = data.quakes.items.filter { it.mag >= min }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Notice(
                Icons.Default.Info,
                stringResource(
                    R.string.quake_alert_info, Texts.mag(settings.quakeMinMag),
                    if (settings.quakeRadiusKm <= 0) stringResource(R.string.all_greece) else "${settings.quakeRadiusKm} km",
                ),
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilterChip(!all, { all = false }, label = { Text("≥ 2.5") })
                androidx.compose.material3.FilterChip(all, { all = true }, label = { Text(stringResource(R.string.all)) })
                androidx.compose.material3.FilterChip(false, { actions.showOnMap(MapFocus(Layer.QUAKES, 38.4, 24.0, 6.3)) },
                    label = { Text(stringResource(R.string.tab_map)) }, leadingIcon = { Icon(Icons.Default.Map, null, Modifier.size(18.dp)) })
            }
        }
        item { FeedStatus(data.quakes, actions::refresh) }
        if (!data.quakes.loading && list.isEmpty()) item { Empty(stringResource(R.string.no_quakes)) }
        items(list.take(150), key = { it.id }) { q ->
            PlaceCard { QuakeCard(q, data.loc, now, actions, onMap = { actions.showOnMap(MapFocus(Layer.QUAKES, q.lat, q.lon, 9.0)) }, bare = true) }
        }
        item { Source(stringResource(R.string.source_quakes)) }
    }
}

@Composable
fun QuakeCard(q: Quake, me: LatLon?, now: Long, actions: Actions, onMap: (() -> Unit)?, bare: Boolean = false) {
    val context = LocalContext.current
    val color = when { q.mag >= 5 -> Tone.red; q.mag >= 4 -> Color(0xFFE65100); q.mag >= 3 -> Tone.amber; else -> Tone.grey }
    Column(if (bare) Modifier else Modifier.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = if (onMap != null) Modifier.clickable { onMap() } else Modifier) {
            Box(Modifier.size(52.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                Text(Texts.mag(q.mag), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(Texts.quakePlace(context, q), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    Texts.ago(context, q.time, now) + " · " + Texts.dayClock(q.time) + " · " + stringResource(R.string.depth_km, q.depth.toInt()),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (me != null) Text(
                    stringResource(R.string.from_you, Geo.formatKm(Geo.km(me, q.lat, q.lon))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (onMap == null && me != null && Geo.km(me, q.lat, q.lon) <= Texts.feltKm(q.mag)) {
            OutlinedButton(onClick = actions::imOk, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Default.Favorite, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.im_ok))
            }
        }
    }
}

@Composable
private fun FireList(data: AppData, settings: Settings, actions: Actions, now: Long) {
    var risk by remember { mutableStateOf(false) }
    val me = data.loc
    val groups = remember(data.fires.items, me) {
        Alerts.clusters(data.fires.items).map { g -> g.maxBy { it.frp } to g.size }
            .sortedBy { (f, _) -> if (me != null) Geo.km(me, f.lat, f.lon) else 0.0 }
    }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { risk = true }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.fire_risk_map), maxLines = 2, textAlign = TextAlign.Center) }
                FilledTonalButton(onClick = { actions.showOnMap(MapFocus(Layer.FIRES, me?.lat ?: 38.4, me?.lon ?: 23.8, if (me != null) 9.0 else 6.3)) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.fires_on_map), maxLines = 2, textAlign = TextAlign.Center)
                }
            }
        }
        item { Notice(Icons.Default.Info, stringResource(R.string.fire_info, settings.fireRadiusKm)) }
        item { FireNewsSection(data, actions, now) }
        item { FeedStatus(data.fires, actions::refresh) }
        if (!data.fires.loading && groups.isEmpty()) item { Empty(stringResource(R.string.no_fires)) }
        items(groups.take(80)) { (f, n) ->
            PlaceCard { FireCard(f, me, now, actions, count = n, bare = true) }
        }
        item { Source(stringResource(R.string.source_fires) + "\n" + stringResource(R.string.source_fire_news)) }
    }
    if (risk) FireRiskDialog(actions) { risk = false }
}

/** The latest Greek fire news, 4 at first, all with one tap. */
@Composable
private fun FireNewsSection(data: AppData, actions: Actions, now: Long) {
    var all by remember { mutableStateOf(false) }
    val news = data.fireNews.items
    PlaceCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Newspaper, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.fire_news), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            when {
                data.fireNews.loading && news.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth())
                news.isEmpty() -> Text(stringResource(R.string.no_fire_news), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> (if (all) news.take(30) else news.take(4)).forEach { NewsRow(it, actions, now) }
            }
            if (!all && news.size > 4) TextButton(onClick = { all = true }) { Text(stringResource(R.string.fire_news_more) + " (${news.size})") }
        }
    }
}

@Composable
private fun NewsRow(n: com.polemarxos.faros.net.FireNews, actions: Actions, now: Long) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().clickable { actions.openUrl(n.link) }.padding(vertical = 6.dp)) {
        Text(n.title, style = MaterialTheme.typography.bodyMedium)
        Text(
            listOf(n.source, if (n.time > 0) Texts.ago(context, n.time, now) else "").filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** News about one place (the town next to a fire spot). */
@Composable
private fun PlaceNewsDialog(place: String, actions: Actions, now: Long, onClose: () -> Unit) {
    val news by produceState<List<com.polemarxos.faros.net.FireNews>?>(null, place) {
        value = withContext(Dispatchers.IO) { runCatching { com.polemarxos.faros.net.FireInfo.news(place) }.getOrDefault(emptyList()) }
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.fire_news_place, place)) },
        text = {
            when (val list = news) {
                null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> if (list.isEmpty()) Text(stringResource(R.string.no_fire_news_place))
                else LazyColumn(Modifier.heightIn(max = 420.dp)) { items(list.take(20)) { NewsRow(it, actions, now) } }
            }
        },
    )
}

@Composable
fun FireCard(f: Fire, me: LatLon?, now: Long, actions: Actions, count: Int = 1, bare: Boolean = false) {
    val context = LocalContext.current
    Column(if (bare) Modifier else Modifier.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Color(0xFFE64A19), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Whatshot, null, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    Texts.townNear(context, f.lat, f.lon).ifBlank { "%.3f, %.3f".format(java.util.Locale.US, f.lat, f.lon) },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.fire_seen, Texts.ago(context, f.time, now)) + " · " +
                        context.resources.getQuantityString(R.plurals.spots, count, count),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (me != null) Text(
                    stringResource(R.string.from_you, Geo.formatKm(Geo.km(me, f.lat, f.lon))) + " · " +
                        Texts.direction(context, me.lat, me.lon, f.lat, f.lon),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        // What is at the spot, from OpenStreetMap (asked once per spot, kept for the session).
        val land by produceState(com.polemarxos.faros.net.FireInfo.cachedLand(f.lat, f.lon), f.lat, f.lon) {
            if (value == null && android.os.Build.FINGERPRINT != "robolectric")
                value = withContext(Dispatchers.IO) { com.polemarxos.faros.net.FireInfo.land(f.lat, f.lon) }
        }
        Text(
            land?.let { Texts.landLine(context, it) } ?: stringResource(R.string.fire_land_loading),
            Modifier.padding(start = 56.dp, top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
        )
        val town = Geo.nearestTown(f.lat, f.lon, 15.0)?.first?.name
        var newsFor by remember { mutableStateOf<String?>(null) }
        Row {
            TextButton(onClick = { actions.showOnMap(MapFocus(Layer.FIRES, f.lat, f.lon, 11.0)) }) { Text(stringResource(R.string.tab_map)) }
            if (town != null) TextButton(onClick = { newsFor = town }) { Text(stringResource(R.string.news)) }
        }
        newsFor?.let { PlaceNewsDialog(it, actions, now) { newsFor = null } }
    }
}

/** The Civil Protection daily fire-risk map (for tomorrow after it is published, otherwise for today). */
@Composable
fun FireRiskDialog(actions: Actions, onClose: () -> Unit) {
    var img by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(Unit) {
        val today = LocalDate.now(ATHENS)
        for (d in listOf(today.plusDays(1), today, today.minusDays(1))) {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    val c = URL(Sources.fireRiskUrl(d)).openConnection() as HttpURLConnection
                    c.setRequestProperty("User-Agent", Http.UA)
                    c.connectTimeout = 15_000; c.readTimeout = 20_000
                    try { if (c.responseCode == 200) c.inputStream.use { BitmapFactory.decodeStream(it) } else null } finally { c.disconnect() }
                }.getOrNull()
            }
            if (bmp != null) { img = bmp; day = d; return@LaunchedEffect }
        }
        failed = true
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.fire_risk_map)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    img != null -> {
                        Text(stringResource(R.string.fire_risk_for, "%d/%d/%d".format(day!!.dayOfMonth, day!!.monthValue, day!!.year)), style = MaterialTheme.typography.bodyMedium)
                        Image(img!!.asImageBitmap(), null, Modifier.fillMaxWidth().padding(top = 8.dp), contentScale = ContentScale.FillWidth)
                        Text(stringResource(R.string.fire_risk_legend), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    }
                    failed -> Text(stringResource(R.string.fire_risk_none))
                    else -> CircularProgressIndicator()
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = { TextButton(onClick = { actions.openUrl(Sources.FIRE_RISK_PAGE) }) { Text(stringResource(R.string.open_site)) } },
    )
}

@Composable
private fun PrepareList(settings: Settings, actions: Actions, onGuide: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PlaceCard {
                Text(stringResource(R.string.im_ok), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.im_ok_text), style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (settings.contacts.isEmpty()) stringResource(R.string.no_contacts)
                    else settings.contacts.joinToString(", ") { it.name },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Button(onClick = actions::imOk, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Icon(Icons.Default.Favorite, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.im_ok_send))
                }
                FilledTonalButton(onClick = actions::pickContact, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(stringResource(R.string.add_contact)) }
            }
        }
        item {
            PlaceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.guide), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Text(stringResource(R.string.guide_text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                Button(onClick = onGuide, modifier = Modifier.padding(top = 10.dp)) { Text(stringResource(R.string.open_guide)) }
            }
        }
        item {
            PlaceCard {
                Text(stringResource(R.string.numbers), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                EmergencyNumbers(actions)
            }
        }
    }
}
