package com.polemarxos.faros.beach

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import com.polemarxos.faros.data.LocState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import java.time.Instant

@Composable
fun SuggestScreen(data: BeachData, settings: BeachSettings, actions: BeachActions, now: Long, goAt: Long?, onGoAt: (Long?) -> Unit) {
    val time = goAt ?: now
    var pickTime by remember { androidx.compose.runtime.mutableStateOf(false) }
    var pickKm by remember { androidx.compose.runtime.mutableStateOf(false) }
    if (pickTime) GoTimeDialog(now, goAt, { onGoAt(it); pickTime = false }) { pickTime = false }
    if (pickKm) DistanceDialog(settings.maxKm, { km -> BeachPrefs.update { it.copy(maxKm = km) }; pickKm = false }) { pickKm = false }
    val maxKm = if (data.loc == null) null else settings.maxKm
    val picks = remember(data, maxKm, time) {
        val p = Recommend.picks(data.beaches, data::forecast, data.loc, maxKm, time)
        if (p.isEmpty() && maxKm != null && data.weather.isNotEmpty()) Recommend.picks(data.beaches, data::forecast, data.loc, null, time) to true
        else p to false
    }
    val (list, widened) = picks
    val month = Instant.ofEpochMilli(now).atZone(ATHENS).monthValue

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.bch_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (data.weatherTime > 0) stringResource(R.string.bch_updated_at, BeachTexts.time(data.weatherTime)) else stringResource(R.string.bch_subtitle),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = actions::refresh) { Icon(Icons.Outlined.Refresh, stringResource(R.string.bch_refresh)) }
            }
        }
        item {
            Text(stringResource(R.string.bch_when_go), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // "Now", or any day and hour of the coming week that the user picks.
                FilterChip(goAt == null, { onGoAt(null) }, label = { Text(stringResource(R.string.bch_when_now)) })
                FilterChip(goAt != null, { pickTime = true }, label = {
                    Text(goAt?.let { BeachTexts.dayTime(it, BeachTexts.isGreek(LocalContext.current)) } ?: stringResource(R.string.bch_when_pick))
                }, leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp)) })
            }
            if (data.loc != null) {
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.bch_how_far), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // 20 km (default), 50 km, or a distance the user picks.
                    Recommend.distances.forEach { d ->
                        FilterChip(settings.maxKm == d, { BeachPrefs.update { it.copy(maxKm = d) } }, label = { Text("$d km") })
                    }
                    val custom = settings.maxKm !in Recommend.distances
                    FilterChip(custom, { pickKm = true }, label = {
                        Text(when {
                            !custom -> stringResource(R.string.bch_km_pick)
                            settings.maxKm == null -> stringResource(R.string.bch_all_greece)
                            else -> stringResource(R.string.bch_within_km, settings.maxKm)
                        })
                    }, leadingIcon = { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp)) })
                }
            }
        }
        if (data.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.bch_loading_weather, data.beaches.size), style = MaterialTheme.typography.bodySmall) }
        data.error?.let { e ->
            item {
                BeachNotice(Icons.Outlined.Info, stringResource(R.string.bch_weather_error, e)) { TextButton(onClick = actions::refresh) { Text(stringResource(R.string.bch_retry)) } }
            }
        }
        if (data.loc == null) {
            item {
                BeachNotice(Icons.Outlined.LocationOff, stringResource(if (data.locState == LocState.SEARCHING) R.string.bch_finding_location else R.string.bch_no_location)) {
                    if (data.locState != LocState.SEARCHING) TextButton(onClick = actions::askLocation) { Text(stringResource(R.string.bch_allow_location)) }
                }
            }
        }
        if (month in 11..12 || month in 1..4) item { BeachNotice(Icons.Outlined.Info, stringResource(R.string.bch_off_season)) {} }
        if (widened && maxKm != null) item { BeachNotice(Icons.Outlined.Info, stringResource(R.string.bch_none_in_range, maxKm)) {} }
        val best = list.firstOrNull()
        if (best != null) {
            item { BestCard(best, goAt == null, actions) }
            if (list.size > 1) item { Text(stringResource(R.string.bch_other_picks), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(list.drop(1), key = { it.beach.id }) { p -> PickRow(p, actions) }
        } else if (!data.loading && data.weather.isEmpty() && data.error == null) {
            item { Text(stringResource(R.string.bch_no_weather_yet), style = MaterialTheme.typography.bodyMedium) }
        }
        item {
            Text(stringResource(R.string.bch_data_credit), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun BeachNotice(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, action: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            action()
        }
    }
}

@Composable
private fun BestCard(p: Pick, now: Boolean, actions: BeachActions) {
    val greek = BeachTexts.isGreek(LocalContext.current)
    val h = p.hour
    ElevatedCard(
        Modifier.fillMaxWidth().clickable { actions.open(p.beach) },
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(if (now) R.string.bch_best_pick else R.string.bch_best_pick_later), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.beach.name(greek), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(p.beach.municipality(greek) + " · " + p.beach.area(greek), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(8.dp))
                BfBadge(h.bf, 56.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WindArrow(h.dir, MaterialTheme.colorScheme.onPrimaryContainer)
                Text(windLine(h), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            StatGrid {
                Stat(WavesIcon, stringResource(R.string.bch_waves), h.wave?.let { BeachTexts.waves(it) } ?: "–")
                Stat(Icons.Outlined.Thermostat, stringResource(R.string.bch_sea_temp), h.sea?.let { BeachTexts.deg(it) } ?: "–")
                Stat(BeachTexts.skyIcon(Sky.of(h.code)), stringResource(BeachTexts.skyText(Sky.of(h.code))), BeachTexts.deg(h.temp))
                p.km?.let { Stat(Icons.Outlined.Place, stringResource(R.string.bch_distance), BeachGeo.distText(it)) }
            }
            ReasonChips(p.reasons)
            ButtonRow {
                Button(onClick = { actions.navigate(p.beach) }) {
                    Icon(Icons.Outlined.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.bch_navigate))
                }
                OutlinedButton(onClick = { actions.showOnMap(p.beach) }) {
                    Icon(Icons.Outlined.Map, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.bch_on_map))
                }
            }
        }
    }
}

@Composable
fun PickRow(p: Pick, actions: BeachActions) {
    val greek = BeachTexts.isGreek(LocalContext.current)
    Card(Modifier.fillMaxWidth().clickable { actions.open(p.beach) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BfBadge(p.hour.bf, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.beach.name(greek), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(p.beach.area(greek), p.km?.let { BeachGeo.distText(it) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WindArrow(p.hour.dir, size = 14.dp)
                    Text(listOfNotNull(
                        Compass.short(p.hour.dir, greek),
                        p.hour.wave?.let { BeachTexts.waves(it) },
                        p.hour.sea?.let { stringResource(R.string.bch_sea_short, BeachTexts.deg(it)) },
                    ).joinToString(" · "), style = MaterialTheme.typography.labelMedium)
                }
            }
            IconButton(onClick = { actions.navigate(p.beach) }) { Icon(Icons.Outlined.Directions, stringResource(R.string.bch_navigate), tint = MaterialTheme.colorScheme.primary) }
        }
    }
}

/** Pick a day (today … 6 days on, as far as the forecast goes) and then an hour. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun GoTimeDialog(now: Long, current: Long?, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val today = java.time.Instant.ofEpochMilli(now).atZone(ATHENS).toLocalDate()
    val start = current?.let { java.time.Instant.ofEpochMilli(it).atZone(ATHENS) } ?: java.time.Instant.ofEpochMilli(now).atZone(ATHENS).plusHours(1)
    var day by remember { androidx.compose.runtime.mutableStateOf<java.time.LocalDate?>(null) }
    val utc = java.time.ZoneOffset.UTC
    if (day == null) {
        val state = androidx.compose.material3.rememberDatePickerState(
            initialSelectedDateMillis = start.toLocalDate().atStartOfDay(utc).toInstant().toEpochMilli(),
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val d = java.time.Instant.ofEpochMilli(utcTimeMillis).atZone(utc).toLocalDate()
                    return !d.isBefore(today) && !d.isAfter(today.plusDays(6))
                }
                override fun isSelectableYear(year: Int) = year in today.year..today.plusDays(6).year
            },
        )
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { day = java.time.Instant.ofEpochMilli(it).atZone(utc).toLocalDate() } }) { Text(stringResource(R.string.bch_next)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.bch_cancel)) } },
        ) { androidx.compose.material3.DatePicker(state, showModeToggle = false) }
    } else {
        val state = androidx.compose.material3.rememberTimePickerState(start.hour, 0, is24Hour = true)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.bch_when_hour)) },
            text = { androidx.compose.material3.TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    val t = day!!.atTime(state.hour, state.minute).atZone(ATHENS).toInstant().toEpochMilli()
                    onPick(maxOf(t, now))
                }) { Text(stringResource(R.string.bch_ok)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.bch_cancel)) } },
        )
    }
}

/** Any distance from 5 to 300 km, or all of Greece. */
@Composable
private fun DistanceDialog(current: Int?, onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    var km by remember { androidx.compose.runtime.mutableFloatStateOf((current ?: 100).coerceIn(5, 300).toFloat()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bch_how_far)) },
        text = {
            Column {
                Text(stringResource(R.string.bch_within_km, km.toInt()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                androidx.compose.material3.Slider(km, { km = (it / 5).toInt() * 5f }, valueRange = 5f..300f)
                TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.bch_all_greece)) }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(km.toInt()) }) { Text(stringResource(R.string.bch_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.bch_cancel)) } },
    )
}
