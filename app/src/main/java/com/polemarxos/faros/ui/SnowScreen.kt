package com.polemarxos.faros.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import com.polemarxos.faros.data.LiveCam
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.SnowCell
import com.polemarxos.faros.data.Webcam
import com.polemarxos.faros.net.RoadSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------- Snow ----------------

/** Snow: where there is snow on the ground and where new snow is expected in the next 24 h. */
@Composable
fun SnowList(data: AppData, actions: Actions) {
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

/** Live streams (mountains, ski resorts) first, then Windy picture webcams near you. */
@Composable
fun CameraList(data: AppData, settings: Settings, actions: Actions) {
    val me = data.loc
    var showOff by rememberSaveable { mutableStateOf(false) }
    val live = remember(data.liveCams, me) {
        data.liveCams.items.filter { it.youtube == null }.sortedWith(compareBy<LiveCam>({ !it.live }, { if (me != null) Geo.km(me, it.lat, it.lon) else 0.0 }))
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(onClick = { actions.showOnMap(MapFocus(Layer.CAMERAS, me?.lat ?: 39.3, me?.lon ?: 22.5, if (me != null) 8.0 else 7.0)) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Videocam, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.cameras_on_map))
            }
        }
        // ---- live video ----
        item { SectionTitle(stringResource(R.string.live_cams), Modifier.padding(start = 4.dp, top = 4.dp)) }
        item { FeedStatus(data.liveCams, actions::refresh) }
        items(live.filter { it.live }, key = { "l" + it.url }) { LiveCamCard(it, me, actions) }
        val off = live.filter { !it.live }
        if (off.isNotEmpty()) item {
            TextButton(onClick = { showOff = !showOff }) { Text(stringResource(if (showOff) R.string.live_hide_off else R.string.live_show_off, off.size)) }
        }
        if (showOff) items(off, key = { "o" + it.url }) { LiveCamCard(it, me, actions) }
        item { Source(stringResource(R.string.source_live_cams)) }
        // ---- pictures (Windy) ----
        item { SectionTitle(stringResource(R.string.picture_cams), Modifier.padding(start = 4.dp, top = 8.dp)) }
        if (settings.windyKey.isBlank()) {
            item { WindyKeyCard(actions) }
        } else {
            item { FeedStatus(data.webcams, actions::refresh) }
            val list = if (me == null) data.webcams.items else data.webcams.items.sortedBy { Geo.km(me, it.lat, it.lon) }
            items(list, key = { it.id }) { WebcamCard(it, me, settings.windyKey, actions, startOpen = false) }
            item { Source(stringResource(R.string.source_cameras)) }
        }
    }
}

/** YouTube tab: Greek webcams live on YouTube now, nearest first, each playing inside Faros. */
@Composable
fun YoutubeList(data: AppData, actions: Actions) {
    val me = data.loc
    val list = remember(data.liveCams, me) {
        data.liveCams.items.filter { it.youtube != null }.sortedBy { if (me != null) Geo.km(me, it.lat, it.lon) else 0.0 }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(onClick = { actions.showOnMap(MapFocus(Layer.CAMERAS, me?.lat ?: 38.5, me?.lon ?: 24.0, 7.0)) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Videocam, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.cameras_on_map))
            }
        }
        item { FeedStatus(data.liveCams, actions::refresh) }
        if (data.liveCams.items.isNotEmpty() && list.isEmpty()) item { Text(stringResource(R.string.youtube_none), style = MaterialTheme.typography.bodyMedium) }
        items(list, key = { "y" + it.url }) { LiveCamCard(it, me, actions) }
        item { Source(stringResource(R.string.source_youtube)) }
    }
}

/** A live stream: name, distance, on air or not; "Live" opens the stream page inside Faros. */
@Composable
fun LiveCamCard(c: LiveCam, me: LatLon?, actions: Actions) {
    val context = LocalContext.current
    val toolbar = MaterialTheme.colorScheme.surface.toArgb()
    val name = if (Texts.isGreek(context)) c.nameEl else c.name
    var play by remember(c.url) { mutableStateOf(false) }
    // YouTube streams play right here in YouTube's player; the mountain streams open their owners' pages.
    val open = { if (c.youtube != null) play = true else InAppTab.open(context, c.url, toolbar, "live cam") }
    if (play && c.youtube != null) PlayerDialog(name, Player.youtube(c.youtube), stringResource(R.string.live_credit_youtube, c.channel)) { play = false }
    PlaceCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(enabled = c.live) { open() }) {
            Box(
                Modifier.size(40.dp).background(if (c.live) Color(0xFFD32F2F) else MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Videocam, null, tint = if (c.live) Color.White else MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(stringResource(if (c.live) R.string.live_on_air else R.string.live_off_air), c.place.ifBlank { null }, c.channel.ifBlank { null }, me?.let { Geo.formatKm(Geo.km(it, c.lat, c.lon)) }).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (c.live) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (c.live) TextButton(onClick = { open() }) { Text(stringResource(R.string.camera_live)) }
        }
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
                val context = LocalContext.current
                // The picture is asked again every minute while the card is open, so it stays the latest one.
                val shot by produceState<Pair<RoadSources.Shot?, android.graphics.Bitmap?>?>(null, w.id) {
                    while (true) {
                        value = withContext(Dispatchers.IO) {
                            runCatching {
                                val s = RoadSources.webcamShot(key, w.id)
                                s to s.image?.let { u -> RoadSources.bytes(u).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                            }.getOrElse { com.polemarxos.faros.data.DebugLog.error("webcam ${w.id}", it); (value?.first) to (value?.second) }
                        }
                        kotlinx.coroutines.delay(60_000)
                    }
                }
                when (val s = shot) {
                    null -> Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else -> {
                        s.second?.let { Image(it.asImageBitmap(), w.title, Modifier.fillMaxWidth().aspectRatio(it.width.toFloat() / it.height.coerceAtLeast(1)), contentScale = ContentScale.Fit) }
                            ?: Text(stringResource(R.string.camera_no_image), style = MaterialTheme.typography.bodySmall)
                        s.first?.taken?.takeIf { it > 0 }?.let {
                            Text(stringResource(R.string.camera_taken, Texts.ago(context, it, System.currentTimeMillis())), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        var play by remember(w.id) { mutableStateOf<String?>(null) }
                        play?.let { src -> PlayerDialog(w.title, src, stringResource(R.string.cameras_credit)) { play = null } }
                        Row {
                            s.first?.live?.let { page -> TextButton(onClick = { play = page }) { Text(stringResource(R.string.camera_live)) } }
                            s.first?.timelapse?.let { page -> TextButton(onClick = { play = page }) { Text(stringResource(R.string.camera_timelapse)) } }
                            TextButton(onClick = { actions.showOnMap(MapFocus(Layer.CAMERAS, w.lat, w.lon, 12.0)) }) { Text(stringResource(R.string.tab_map)) }
                        }
                        Text(stringResource(R.string.cameras_credit), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
