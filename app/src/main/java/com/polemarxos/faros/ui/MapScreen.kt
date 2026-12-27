package com.polemarxos.faros.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Fire
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hospital
import com.polemarxos.faros.data.OpenState
import com.polemarxos.faros.data.Pharmacy
import com.polemarxos.faros.data.Quake
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.Warning
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.time.Instant

private sealed interface Picked {
    data class P(val p: Pharmacy) : Picked
    data class H(val h: Hospital) : Picked
    data class Q(val q: Quake) : Picked
    data class F(val f: Fire) : Picked
    data class W(val region: EmyRegion, val list: List<Warning>) : Picked
    data class S(val cell: com.polemarxos.faros.data.SnowCell) : Picked
    data class C(val cam: com.polemarxos.faros.data.Webcam) : Picked
    data class L(val cam: com.polemarxos.faros.data.LiveCam) : Picked
    data class B(val beach: com.polemarxos.faros.beach.Beach) : Picked
    data class O(val list: List<com.polemarxos.faros.data.Outage>) : Picked
}

private fun dot(context: Context, color: Int, sizeDp: Float, label: String? = null): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val s = (sizeDp * d).toInt().coerceAtLeast(8)
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = android.graphics.Color.WHITE
    c.drawCircle(s / 2f, s / 2f, s / 2f, p)
    p.color = color
    c.drawCircle(s / 2f, s / 2f, s / 2f - 2 * d, p)
    if (label != null) {
        p.color = android.graphics.Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = s * 0.38f
        c.drawText(label, s / 2f, s / 2f - (p.descent() + p.ascent()) / 2, p)
    }
    return BitmapDrawable(context.resources, bmp)
}

/**
 * Earthquake marker: dot in the magnitude's colour with the magnitude inside. [ring] adds a thick outline
 * (used to blink the earthquakes of the last 24 hours); room for it is always kept so the dot doesn't move.
 */
private fun quakeDot(context: Context, color: Int, sizeDp: Float, label: String, ring: Boolean): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val pad = (5 * d).toInt()
    val inner = dot(context, color, sizeDp, label).bitmap
    val s = inner.width + 2 * pad
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    if (ring) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.5f * d; this.color = color }
        c.drawCircle(s / 2f, s / 2f, s / 2f - 2 * d, p)
    }
    c.drawBitmap(inner, pad.toFloat(), pad.toFloat(), null)
    return BitmapDrawable(context.resources, bmp)
}

/** Fire marker: coloured dot with a white edge and a white flame inside. */
private fun fireDot(context: Context, color: Int, sizeDp: Float): BitmapDrawable {
    val bmp = dot(context, color, sizeDp).bitmap
    val c = Canvas(bmp)
    val s = bmp.width
    androidx.core.content.ContextCompat.getDrawable(context, com.polemarxos.faros.R.drawable.ic_flame)?.apply {
        val m = (s * 0.22f).toInt()
        setBounds(m, m, s - m, s - m); draw(c)
    }
    return BitmapDrawable(context.resources, bmp)
}

@Composable
fun MapScreen(data: AppData, settings: Settings, actions: Actions, now: Long, focus: MapFocus?, beaches: com.polemarxos.faros.beach.BeachData = com.polemarxos.faros.beach.BeachData(), startSheet: Boolean = false) {
    val context = LocalContext.current
    var layer by rememberSaveable { mutableStateOf(focus?.layer ?: Layer.PHARMACIES) }
    androidx.compose.runtime.LaunchedEffect(layer) { if (layer == Layer.BEACHES) actions.beachWeather() }
    var picked by remember { mutableStateOf<Picked?>(null) }
    val zNow = Instant.ofEpochMilli(now).atZone(ATHENS)
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 5.5
            controller.setZoom(7.0)
            controller.setCenter(GeoPoint(38.4, 23.8))
        }
    }
    DisposableEffect(map) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }
    // A notification or list tap says where to look; otherwise your place, close up (also when it arrives later).
    LaunchedEffect(focus?.stamp, data.loc == null) {
        if (focus != null) {
            layer = focus.layer
            map.controller.setZoom(focus.zoom)
            map.controller.setCenter(GeoPoint(focus.lat, focus.lon))
        } else data.loc?.let {
            map.controller.setZoom(15.0)
            map.controller.setCenter(GeoPoint(it.lat, it.lon))
        }
    }

    val primary = MaterialTheme.colorScheme.primary.toArgb()
    // Earthquakes of the last 24 hours: (marker, icon with outline, icon without) — the outline blinks.
    val blinking = remember { mutableListOf<Triple<Marker, android.graphics.drawable.Drawable, android.graphics.drawable.Drawable>>() }
    LaunchedEffect(layer) {
        var on = true
        while (layer == Layer.QUAKES) {
            kotlinx.coroutines.delay(650)
            on = !on
            blinking.toList().forEach { (m, a, b) -> m.icon = if (on) a else b }
            if (blinking.isNotEmpty()) map.invalidate()
        }
    }
    // Rebuild the markers whenever the data or the layer changes.
    LaunchedEffect(layer, data, settings.showPrivate, settings.hideSmallFires, settings.quakeShowMin, now, beaches) {
        map.overlays.clear()
        blinking.clear()
        when (layer) {
            Layer.PHARMACIES -> data.pharmacies.items.filter { it.lat != null }.forEach { p ->
                val st = p.state(zNow)
                val color = when (st) { OpenState.DUTY_NOW -> Tone.teal; OpenState.OPEN_NOW -> Tone.green; else -> Tone.grey }.toArgb()
                map.overlays += Marker(map).apply {
                    position = GeoPoint(p.lat!!, p.lon!!)
                    icon = dot(context, color, if (st == OpenState.DUTY_NOW || st == OpenState.OPEN_NOW) 26f else 18f, "+")
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.P(p); true }
                }
            }
            Layer.HOSPITALS -> data.hospitals.items.filter { settings.showPrivate || !it.private }.forEach { h ->
                val duty = h.onDutyNow(zNow)
                map.overlays += Marker(map).apply {
                    position = GeoPoint(h.lat, h.lon)
                    icon = dot(context, (if (duty) Tone.teal else if (h.private) Tone.grey else Tone.red).toArgb(), if (duty) 28f else 20f, "H")
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.H(h); true }
                }
            }
            // Colour = magnitude (same scale as the list), number in every circle, the filter chosen in the list;
            // earthquakes of the last 24 hours blink with an outline.
            Layer.QUAKES -> data.quakes.items.filter { it.mag >= settings.quakeShowMin }.sortedBy { it.mag }.forEach { q ->
                val color = Texts.quakeColor(q.mag)
                val size = (22 + q.mag * 4).toFloat()
                val plain = quakeDot(context, color, size, Texts.mag(q.mag), false)
                map.overlays += Marker(map).apply {
                    position = GeoPoint(q.lat, q.lon)
                    icon = plain
                    if (now - q.time < 24 * 3600_000L) blinking += Triple(this, quakeDot(context, color, size, Texts.mag(q.mag), true), plain)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.Q(q); true }
                }
            }
            // Each spot takes the colour and size of its whole fire (group of nearby spots).
            Layer.FIRES -> com.polemarxos.faros.work.Alerts.clusters(com.polemarxos.faros.work.Alerts.shown(data.fires.items, settings.hideSmallFires)).forEach { g ->
                val strong = com.polemarxos.faros.work.Alerts.strong(g)
                val power = com.polemarxos.faros.work.Alerts.power(g)
                g.forEach { f -> map.overlays += Marker(map).apply {
                    position = GeoPoint(f.lat, f.lon)
                    icon = fireDot(context, Texts.fireColor(power, strong), Texts.fireDot(power, strong))
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.F(f); true }
                } }
            }
            Layer.SNOW -> data.snow.items.filter { it.depthCm >= 1 || it.next24Cm >= 1 }.forEach { c ->
                val h = 0.15
                map.overlays += Polygon(map).apply {
                    points = listOf(GeoPoint(c.lat - h, c.lon - h), GeoPoint(c.lat - h, c.lon + h), GeoPoint(c.lat + h, c.lon + h), GeoPoint(c.lat + h, c.lon - h))
                    fillPaint.color = Texts.snowColor(c)
                    outlinePaint.color = android.graphics.Color.WHITE
                    outlinePaint.strokeWidth = 2f
                    setOnClickListener { _, _, _ -> picked = Picked.S(c); true }
                }
                // The centimetres on each square, so it can be read without tapping.
                val cm = if (c.depthCm >= 1) c.depthCm.toInt() else c.next24Cm.toInt()
                map.overlays += Marker(map).apply {
                    position = GeoPoint(c.lat, c.lon)
                    icon = dot(context, Texts.snowColor(c) or 0xFF000000.toInt(), 26f, if (c.depthCm >= 1) "$cm" else "+$cm")
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.S(c); true }
                }
            }
            // Beaches: a dot in the Beaufort colour with the Bf number now (as in Aigialos).
            Layer.BEACHES -> beaches.beaches.forEach { b ->
                val h = beaches.forecast(b)?.at(now)
                map.overlays += Marker(map).apply {
                    position = GeoPoint(b.lat, b.lon)
                    icon = dot(context, h?.let { com.polemarxos.faros.beach.BeachTexts.bfColor(it.bf).toArgb() } ?: android.graphics.Color.rgb(120, 130, 145), 24f, h?.bf?.toString() ?: "?")
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.B(b); true }
                }
            }
            Layer.OUTAGES -> com.polemarxos.faros.data.OutageLogic.shown(data.outages.items, data.outagePlaces.ifEmpty { listOfNotNull(data.loc) }, now)
                .filter { it.lat != null && it.lon != null }
                // Cuts at the same point (one municipality, one street) share a marker; tapping it lists them all.
                .groupBy { "%.4f,%.4f,%b".format(java.util.Locale.US, it.lat, it.lon, it.water) }.values.forEach { g ->
                    val o = g.first()
                    map.overlays += Marker(map).apply {
                        position = GeoPoint(o.lat!!, o.lon!!)
                        icon = outageDot(context, o.water, if (g.any { it.running(now) }) 30f else 26f)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        setOnMarkerClickListener { _, _ -> picked = Picked.O(g); true }
                    }
                }
            Layer.CAMERAS -> data.webcams.items.forEach { w ->
                // (live streams are drawn after these, on top)
                map.overlays += Marker(map).apply {
                    position = GeoPoint(w.lat, w.lon)
                    icon = camDot(context, CamKind.WINDY, sizeDp = 22f)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.C(w); true }
                }
            }
            else -> {}
        }
        if (layer == Layer.CAMERAS) data.liveCams.items.sortedBy { it.live }.forEach { c ->
            map.overlays += Marker(map).apply {
                position = GeoPoint(c.lat, c.lon)
                icon = camDot(context, c.kind, c.live, 26f)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener { _, _ -> picked = Picked.L(c); true }
            }
        }
        when (layer) {
            Layer.WEATHER -> data.warnings.items.filter { it.onset <= now + 36 * 3600_000L }.groupBy { it.regionCode }.forEach { (code, list) ->
                val r = EmyRegion.entries.firstOrNull { it.name == code } ?: return@forEach
                val top = list.maxOf { it.level }
                val c = Texts.levelColor(top)
                map.overlays += Polygon(map).apply {
                    points = Polygon.pointsAsCircle(GeoPoint(r.lat, r.lon), 55_000.0)
                    fillPaint.color = (c and 0x00FFFFFF) or 0x55000000
                    outlinePaint.color = c
                    outlinePaint.strokeWidth = 3f
                    setOnClickListener { _, _, _ -> picked = Picked.W(r, list); true }
                }
                map.overlays += Marker(map).apply {
                    position = GeoPoint(r.lat, r.lon)
                    icon = dot(context, c, 30f, "!")
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> picked = Picked.W(r, list); true }
                }
            }
            else -> {}
        }
        data.loc?.let { me ->
            map.overlays += Marker(map).apply {
                position = GeoPoint(me.lat, me.lon)
                icon = dot(context, primary, 18f)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setInfoWindow(null)
            }
        }
        map.invalidate()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ map }, Modifier.fillMaxSize())
        // Layers: the current layer's name top left; tapping it opens a sheet with all eight layers at once.
        var sheet by remember { mutableStateOf(startSheet) }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 3.dp, shadowElevation = 3.dp, onClick = { sheet = true }) {
                Row(Modifier.padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LayerBadge(layer, 28.dp)
                    androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
                    Text(stringResource(HomeSections.title(layerTab(layer))), style = MaterialTheme.typography.titleSmall)
                    Icon(Icons.Default.ArrowDropDown, stringResource(R.string.map_layers), Modifier.padding(start = 2.dp))
                }
            }
        }
        if (sheet) LayerSheet(layer, { layer = it; picked = null; sheet = false }) { sheet = false }
        SmallFloatingActionButton(
            onClick = {
                val me = data.loc
                if (me == null) actions.askLocation() else { map.controller.setZoom(15.0); map.controller.animateTo(GeoPoint(me.lat, me.lon)) }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
        ) { Icon(Icons.Default.MyLocation, stringResource(R.string.my_location)) }
        Text(
            stringResource(R.string.osm_credit), Modifier.align(Alignment.BottomStart).padding(6.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        picked?.let { pk ->
            Surface(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp),
                shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 6.dp,
            ) {
                Box {
                    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                        when (pk) {
                            is Picked.P -> PharmacyCard(pk.p, data.loc, zNow, actions)
                            is Picked.H -> HospitalCard(pk.h, data.loc, zNow, actions)
                            is Picked.Q -> QuakeCard(pk.q, data.loc, now, actions, onMap = null)
                            is Picked.F -> com.polemarxos.faros.work.Alerts.clusters(data.fires.items).firstOrNull { pk.f in it }.orEmpty().ifEmpty { listOf(pk.f) }.let { g ->
                                FireCard(pk.f.copy(frp = com.polemarxos.faros.work.Alerts.power(g)), data.loc, now, actions, count = g.size, strong = com.polemarxos.faros.work.Alerts.strong(g))
                            }
                            is Picked.S -> SnowCard(pk.cell, data.loc)
                            is Picked.C -> WebcamCard(pk.cam, data.loc, settings.windyKey, actions)
                            is Picked.L -> LiveCamCard(pk.cam, data.loc, actions)
                            is Picked.B -> BeachMapCard(pk.beach, beaches.copy(loc = data.loc), now, actions)
                            is Picked.O -> Column(Modifier.padding(top = 6.dp)) {
                                pk.list.forEach { OutageCard(it, data.outagePlaces.ifEmpty { listOfNotNull(data.loc) }, now, actions, onMap = false) }
                            }
                            is Picked.W -> Column(Modifier.padding(14.dp)) {
                                Text(if (Texts.isGreek(context)) pk.region.el else pk.region.en, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                pk.list.forEach { WarningCard(it, now, compact = true) }
                            }
                        }
                    }
                    IconButton(onClick = { picked = null }, modifier = Modifier.align(Alignment.TopEnd).size(36.dp)) {
                        Icon(Icons.Default.Close, stringResource(R.string.close))
                    }
                }
            }
        }
    }
}

/** A beach on the map: name, Bf now, wind and waves, and buttons for its page and the way there. */
@Composable
private fun BeachMapCard(b: com.polemarxos.faros.beach.Beach, beaches: com.polemarxos.faros.beach.BeachData, now: Long, actions: Actions) {
    val greek = Texts.isGreek(LocalContext.current)
    val h = beaches.forecast(b)?.at(now)
    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        com.polemarxos.faros.beach.BfBadge(h?.bf, 48.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(b.name(greek), style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(listOfNotNull(b.area(greek), beaches.km(b)?.let { com.polemarxos.faros.data.Geo.formatKm(it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (h != null) Text(com.polemarxos.faros.beach.windLine(h), style = MaterialTheme.typography.labelMedium)
            Row {
                androidx.compose.material3.TextButton(onClick = { actions.open(b) }) { Text(stringResource(R.string.bch_details)) }
                androidx.compose.material3.TextButton(onClick = { actions.navigate(b) }) { Text(stringResource(R.string.bch_navigate)) }
            }
        }
    }
}

/** The Home section that matches a map layer (same icon, colour and name). */
fun layerTab(l: Layer): Tab = when (l) {
    Layer.PHARMACIES -> Tab.PHARMACIES
    Layer.HOSPITALS -> Tab.HOSPITALS
    Layer.WEATHER -> Tab.WEATHER
    Layer.QUAKES -> Tab.QUAKES
    Layer.FIRES -> Tab.FIRES
    Layer.SNOW -> Tab.SNOW
    Layer.CAMERAS -> Tab.CAMERAS
    Layer.BEACHES -> Tab.BEACHES
    Layer.OUTAGES -> Tab.OUTAGES
}

@Composable
private fun LayerBadge(l: Layer, size: androidx.compose.ui.unit.Dp) {
    val t = layerTab(l)
    Box(Modifier.size(size).background(HomeSections.color(t), androidx.compose.foundation.shape.RoundedCornerShape(size * 0.3f)), contentAlignment = Alignment.Center) {
        Icon(HomeSections.icon(t), null, Modifier.size(size * 0.58f), tint = androidx.compose.ui.graphics.Color.White)
    }
}

/** All nine layers in rows of four; the current one has a ring. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun LayerSheet(current: Layer, onPick: (Layer) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            Text(stringResource(R.string.map_layers_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 14.dp))
            listOf(
                Layer.PHARMACIES, Layer.HOSPITALS, Layer.WEATHER, Layer.QUAKES,
                Layer.FIRES, Layer.SNOW, Layer.CAMERAS, Layer.BEACHES,
                Layer.OUTAGES,
            ).chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                    row.forEach { l ->
                        val on = l == current
                        Column(
                            Modifier.weight(1f).clickable { onPick(l) }.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(58.dp).then(
                                    if (on) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) else Modifier,
                                ).padding(4.dp),
                                contentAlignment = Alignment.Center,
                            ) { LayerBadge(l, 48.dp) }
                            androidx.compose.foundation.text.BasicText(
                                stringResource(HomeSections.title(layerTab(l))), Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Bold else null,
                                ),
                                maxLines = 1, softWrap = false,
                                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize, stepSize = 0.5.sp),
                            )
                        }
                    }
                    repeat(4 - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
