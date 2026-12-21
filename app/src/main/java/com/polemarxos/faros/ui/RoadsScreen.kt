package com.polemarxos.faros.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.RoadKind
import com.polemarxos.faros.data.RoadNote
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.SnowCell
import com.polemarxos.faros.data.Webcam
import com.polemarxos.faros.net.RoadSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Roads: closed roads and chains (police bulletin), snow now and in the next 24 h, road and town webcams. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun RoadsScreen(data: AppData, settings: Settings, actions: Actions, now: Long, startSub: Int = 0) {
    var sub by rememberSaveable(startSub) { mutableIntStateOf(startSub) }
    Column(Modifier.fillMaxSize()) {
        val open = data.roads.items.firstOrNull()?.notes.orEmpty().count { !it.restored && (it.kind == RoadKind.CLOSED || it.kind == RoadKind.BAN) }
        androidx.compose.material3.PrimaryTabRow(selectedTabIndex = sub) {
            listOf(R.string.roads_tab to open, R.string.snow_tab to 0, R.string.cameras to 0).forEachIndexed { i, (t, n) ->
                Tab(sub == i, { sub = i }, text = {
                    if (n > 0) androidx.compose.material3.BadgedBox(badge = { androidx.compose.material3.Badge { Text("$n") } }) {
                        Text(stringResource(t), maxLines = 1, modifier = Modifier.padding(end = 6.dp))
                    } else Text(stringResource(t), maxLines = 1)
                })
            }
        }
        when (sub) {
            0 -> RoadList(data, actions, now)
            1 -> SnowList(data, actions)
            else -> CameraList(data, settings, actions)
        }
    }
}

// ---------------- Closed roads ----------------

@Composable
private fun RoadList(data: AppData, actions: Actions, now: Long) {
    val context = LocalContext.current
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val bulletin = data.roads.items.firstOrNull()
    val me = data.loc
    val notes = bulletin?.notes.orEmpty().filter {
        when (filter) {
            1 -> it.kind == RoadKind.CLOSED || it.kind == RoadKind.BAN
            2 -> it.kind == RoadKind.CHAINS
            3 -> it.kind == RoadKind.FERRY
            else -> true
        }
    }
    // Places near you first.
    val groups = notes.groupBy { it.directorate.ifEmpty { it.region } }.entries.sortedBy { (_, l) ->
        val n = l.first()
        if (me != null && n.lat != null) Geo.km(me, n.lat, n.lon!!) else 9999.0
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                listOf(R.string.all, R.string.road_closed, R.string.road_chains, R.string.road_ferries).forEachIndexed { i, l ->
                    FilterChip(filter == i, { filter = i }, label = { Text(stringResource(l), maxLines = 1) })
                }
            }
        }
        item { FeedStatus(data.roads, actions::refresh) }
        if (bulletin != null) item {
            Notice(
                Icons.Default.Info,
                stringResource(R.string.road_bulletin, if (bulletin.issued > 0) Texts.ago(context, bulletin.issued, now) else "—"),
                stringResource(R.string.road_open_pdf),
            ) { actions.openUrl(bulletin.url) }
        }
        if (!data.roads.loading && !data.roads.error && bulletin == null) item { Empty(stringResource(R.string.road_none)) }
        else if (bulletin != null && groups.isEmpty()) item { Empty(stringResource(R.string.road_none_kind)) }
        groups.forEach { (place, list) ->
            item(key = "r$place") {
                PlaceCard {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(place.ifEmpty { "—" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            val n = list.first()
                            if (me != null && n.lat != null) Text(Geo.formatKm(Geo.km(me, n.lat, n.lon!!)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        list.forEach { RoadNoteRow(it) }
                        val n = list.first()
                        if (n.lat != null) TextButton(onClick = { actions.showOnMap(MapFocus(Layer.ROADS, n.lat, n.lon!!, 9.0)) }) { Text(stringResource(R.string.tab_map)) }
                    }
                }
            }
        }
        item { Source(stringResource(R.string.source_roads)) }
    }
}

@Composable
fun RoadNoteRow(n: RoadNote) {
    val (icon, color, label) = when (n.kind) {
        RoadKind.CLOSED -> Triple(Icons.Default.Block, Color(0xFFC62828), R.string.road_closed_one)
        RoadKind.BAN -> Triple(Icons.Default.LinkOff, Color(0xFFC62828), R.string.road_ban)
        RoadKind.CHAINS -> Triple(Icons.Default.AcUnit, Color(0xFFEF6C00), R.string.road_chains_one)
        RoadKind.FERRY -> Triple(Icons.Default.DirectionsBoat, Color(0xFF1565C0), R.string.road_ferry_one)
        RoadKind.OTHER -> Triple(Icons.Default.Info, MaterialTheme.colorScheme.onSurfaceVariant, R.string.road_other)
    }
    val c = if (n.restored) MaterialTheme.colorScheme.onSurfaceVariant else color
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = c, modifier = Modifier.size(20.dp).padding(top = 2.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                stringResource(label) + if (n.restored) " · " + stringResource(R.string.road_restored) else "",
                style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.SemiBold,
            )
            Text(n.text, style = MaterialTheme.typography.bodySmall, color = if (n.restored) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
        }
    }
}

// ---------------- Snow ----------------

@Composable
private fun SnowList(data: AppData, actions: Actions) {
    val me = data.loc
    val cells = remember(data.snow, me) {
        data.snow.items.filter { it.depthCm >= 1 || it.next24Cm >= 1 }
            .sortedWith(compareBy<SnowCell> { if (me != null && Geo.km(me, it.lat, it.lon) <= 80) 0 else 1 }.thenByDescending { it.depthCm + it.next24Cm })
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(onClick = { actions.showOnMap(MapFocus(Layer.SNOW, me?.lat ?: 39.3, me?.lon ?: 22.5, 7.0)) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AcUnit, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.snow_on_map))
            }
        }
        item { FeedStatus(data.snow, actions::refresh) }
        if (!data.snow.loading && !data.snow.error && cells.isEmpty() && data.snow.time > 0) item { Empty(stringResource(R.string.snow_none)) }
        items(cells.take(60), key = { "${it.lat},${it.lon}" }) { SnowCard(it, me) }
        item { Source(stringResource(R.string.source_snow)) }
    }
}

@Composable
fun SnowCard(c: SnowCell, me: LatLon?) {
    val context = LocalContext.current
    PlaceCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).padding(2.dp)) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawRect(Color(Texts.snowColor(c)).copy(alpha = 1f)) }
                Icon(Icons.Default.AcUnit, null, Modifier.align(Alignment.Center), tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(Texts.townNear(context, c.lat, c.lon), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (c.depthCm >= 1) Text(stringResource(R.string.snow_depth, c.depthCm.toInt()), style = MaterialTheme.typography.bodyMedium)
                if (c.next24Cm >= 1) Text(stringResource(R.string.snow_next, c.next24Cm.toInt()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                if (me != null) Text(Geo.formatKm(Geo.km(me, c.lat, c.lon)) + " · " + Texts.direction(context, me.lat, me.lon, c.lat, c.lon), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------------- Cameras ----------------

@Composable
private fun CameraList(data: AppData, settings: Settings, actions: Actions) {
    val me = data.loc
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (settings.windyKey.isBlank()) {
            item { WindyKeyCard(actions) }
            return@LazyColumn
        }
        item {
            Button(onClick = { actions.showOnMap(MapFocus(Layer.CAMERAS, me?.lat ?: 39.3, me?.lon ?: 22.5, if (me != null) 9.0 else 7.0)) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Videocam, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.cameras_on_map))
            }
        }
        item { FeedStatus(data.webcams, actions::refresh) }
        val list = if (me == null) data.webcams.items else data.webcams.items.sortedBy { Geo.km(me, it.lat, it.lon) }
        items(list.take(40), key = { it.id }) { WebcamCard(it, me, settings.windyKey, actions, startOpen = false) }
        item { Source(stringResource(R.string.source_cameras)) }
    }
}

@Composable
private fun WindyKeyCard(actions: Actions) {
    var key by rememberSaveable { mutableStateOf("") }
    PlaceCard {
        Column {
            Text(stringResource(R.string.cameras_key_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.cameras_key_text), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { actions.openUrl("https://api.windy.com/keys") }) { Text("api.windy.com/keys") }
            OutlinedTextField(
                key, { key = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.cameras_key)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { Prefs.update { it.copy(windyKey = key) }; actions.refresh() }, enabled = key.length >= 16) { Text(stringResource(R.string.save)) }
        }
    }
}

/** A webcam: name, place, distance; tap to see the latest picture (asked fresh, the link only lasts ~10 minutes). */
@Composable
fun WebcamCard(w: Webcam, me: LatLon?, key: String, actions: Actions, startOpen: Boolean = true) {
    var open by remember(w.id) { mutableStateOf(startOpen) }
    PlaceCard {
        Column(Modifier.clickable { open = !open }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Videocam, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(w.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(w.city.ifBlank { null }, me?.let { Geo.formatKm(Geo.km(it, w.lat, w.lon)) }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (open) {
                Spacer(Modifier.height(8.dp))
                val shot by produceState<Pair<android.graphics.Bitmap?, String?>?>(null, w.id) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            val (img, page) = RoadSources.webcamImage(key, w.id)
                            val bmp = img?.let { u -> RoadSources.bytes(u).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                            bmp to page
                        }.getOrElse { com.polemarxos.faros.data.DebugLog.error("webcam ${w.id}", it); null to null }
                    }
                }
                when (val s = shot) {
                    null -> Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else -> {
                        s.first?.let { Image(it.asImageBitmap(), w.title, Modifier.fillMaxWidth().aspectRatio(it.width.toFloat() / it.height.coerceAtLeast(1)), contentScale = ContentScale.Fit) }
                            ?: Text(stringResource(R.string.camera_no_image), style = MaterialTheme.typography.bodySmall)
                        Row {
                            s.second?.let { page -> TextButton(onClick = { actions.openUrl(page) }) { Text(stringResource(R.string.camera_live)) } }
                            TextButton(onClick = { actions.showOnMap(MapFocus(Layer.CAMERAS, w.lat, w.lon, 12.0)) }) { Text(stringResource(R.string.tab_map)) }
                        }
                        Text(stringResource(R.string.cameras_credit), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
