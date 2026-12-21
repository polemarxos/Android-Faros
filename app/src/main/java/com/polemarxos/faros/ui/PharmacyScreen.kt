package com.polemarxos.faros.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.OpenState
import com.polemarxos.faros.data.Pharmacy
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Settings
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZonedDateTime

fun sortPharmacies(list: List<Pharmacy>, me: LatLon?, now: ZonedDateTime, openOnly: Boolean): List<Pharmacy> {
    val open = setOf(OpenState.DUTY_NOW, OpenState.OPEN_NOW)
    return list.filter { !openOnly || it.state(now) in open }
        .sortedWith(
            compareBy<Pharmacy> { p -> if (me != null && p.lat != null) Geo.km(me, p.lat, p.lon!!) else Double.MAX_VALUE }
                .thenBy { if (it.state(now) in open) 0 else 1 }
                .thenBy { it.name }
        )
}

@Composable
fun PharmacyScreen(data: AppData, settings: Settings, actions: Actions, now: Long) {
    val zNow = Instant.ofEpochMilli(now).atZone(ATHENS)
    var openOnly by rememberSaveable { mutableStateOf(true) }
    var addArea by remember { mutableStateOf(false) }
    val list = sortPharmacies(data.pharmacies.items, data.loc, zNow, openOnly)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { LocationNotice(data.locState, actions::askLocation) }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (settings.autoArea) {
                    AssistChip(
                        onClick = actions::refresh,
                        label = {
                            val own = data.autoArea?.name ?: stringResource(R.string.area_auto)
                            // "Αγία Παρασκευή + 3 κοντινές": nearby areas were added because few pharmacies were open.
                            Text(if (data.nearbyAreas.isEmpty()) own else own + " " + androidx.compose.ui.res.pluralStringResource(R.plurals.area_nearby, data.nearbyAreas.size, data.nearbyAreas.size))
                        },
                        leadingIcon = { Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp)) },
                    )
                }
                settings.areas.forEachIndexed { i, a ->
                    // Without the automatic area, nearby areas are searched around the first area added by hand.
                    val extra = if (!settings.autoArea && i == 0 && data.nearbyAreas.isNotEmpty())
                        " " + androidx.compose.ui.res.pluralStringResource(R.plurals.area_nearby, data.nearbyAreas.size, data.nearbyAreas.size) else ""
                    InputChip(
                        selected = false, onClick = { actions.removeArea(a) },
                        label = { Text(a.name + extra) },
                        trailingIcon = { Icon(Icons.Default.Close, stringResource(R.string.remove), Modifier.size(18.dp)) },
                    )
                }
                AssistChip(
                    onClick = { addArea = true },
                    label = { Text(stringResource(R.string.area_add)) },
                    leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) },
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(openOnly, { openOnly = true }, label = { Text(stringResource(R.string.open_now)) })
                FilterChip(!openOnly, { openOnly = false }, label = { Text(stringResource(R.string.all_today)) })
            }
        }
        item { FeedStatus(data.pharmacies, actions::refresh) }
        if (!data.pharmacies.loading && list.isEmpty()) {
            item {
                Empty(
                    when {
                        data.autoArea == null && settings.areas.isEmpty() -> stringResource(R.string.no_area)
                        openOnly && data.pharmacies.items.isNotEmpty() -> stringResource(R.string.none_open)
                        else -> stringResource(R.string.no_pharmacies)
                    }
                )
            }
        }
        items(list, key = { it.id }) { p -> PharmacyCard(p, data.loc, zNow, actions) }
        if (list.isNotEmpty()) item { Source(stringResource(R.string.source_pharmacies)) }
    }
    if (addArea) AreaDialog(actions, onPick = { actions.addArea(it); addArea = false }, onClose = { addArea = false })
}

@Composable
fun PharmacyCard(p: Pharmacy, me: LatLon?, now: ZonedDateTime, actions: Actions) {
    val state = p.state(now)
    val cur = p.current(now)
    PlaceCard {
        Row(verticalAlignment = Alignment.Top) {
            Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (me != null && p.lat != null) {
                Spacer(Modifier.width(8.dp))
                Text(Geo.formatKm(Geo.km(me, p.lat, p.lon!!)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (p.address.isNotBlank()) Text(p.address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(8.dp))
        val until = cur?.let { r -> "%02d:%02d".format(r.end / 60, r.end % 60) }.orEmpty()
        val from = cur?.let { r -> "%02d:%02d".format(r.start / 60, r.start % 60) }.orEmpty()
        when (state) {
            OpenState.DUTY_NOW -> Pill(stringResource(R.string.duty_now_until, until), Tone.teal)
            OpenState.OPEN_NOW -> Pill(stringResource(R.string.open_until, until), Tone.green)
            OpenState.OPENS_LATER -> Pill(stringResource(R.string.closed_opens, from), Tone.amber)
            OpenState.CLOSED -> Pill(stringResource(R.string.closed_now), Tone.red)
        }
        Spacer(Modifier.size(6.dp))
        val kind = when {
            p.duty -> stringResource(R.string.kind_duty)
            p.tags.any { it.startsWith("Διευρ") } -> stringResource(R.string.kind_extended)
            else -> stringResource(R.string.kind_open)
        }
        Text(
            stringResource(R.string.hours_line, kind, p.hours.ifBlank { "–" }),
            style = MaterialTheme.typography.bodyMedium,
        )
        CallNavButtons(
            p.phone,
            onCall = { actions.call(p.phone) },
            onNavigate = { if (p.lat != null) actions.navigate(p.lat, p.lon!!, p.name) else actions.navigateTo(p.name + ", " + p.address) },
        )
    }
}

@Composable
fun AreaDialog(actions: Actions, onPick: (Area) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Area>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val prefs by Prefs.settings.collectAsState()
    LaunchedEffect(query) {
        if (query.trim().length < 3) { results = emptyList(); return@LaunchedEffect }
        delay(400)
        busy = true
        results = runCatching { actions.searchAreas(query.trim()) }.getOrDefault(emptyList())
        busy = false
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.area_add)) },
        text = {
            Column {
                OutlinedTextField(
                    query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text(stringResource(R.string.area_hint)) },
                )
                if (busy) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp))
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(results, key = { it.slug }) { a ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(a) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Place, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(a.name, style = MaterialTheme.typography.bodyLarge)
                                if (a.prefecture.isNotBlank()) Text(a.prefecture, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Text(stringResource(R.string.area_auto_switch), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Switch(
                        checked = prefs.autoArea,
                        onCheckedChange = { on -> Prefs.update { it.copy(autoArea = on) }; actions.refresh() },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}
