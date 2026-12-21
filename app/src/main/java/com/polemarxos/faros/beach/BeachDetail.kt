package com.polemarxos.faros.beach

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R

@Composable
fun BeachScreen(b: Beach, data: BeachData, now: Long, actions: BeachActions, favorites: Set<String> = emptySet()) {
    val greek = BeachTexts.isGreek(LocalContext.current)
    val f = data.forecast(b)
    val h = f?.at(now)
    val km = data.km(b)
    BackHandler { actions.open(null) }
    Column(Modifier.fillMaxSize()) {
        // Faros' app bar shows Back (to the beach list) above this page.
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(b.name(greek), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(b.municipality(greek) + " · " + b.area(greek), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (greek && b.en != b.el) Text(b.en, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FavoriteButton(b.id, favorites)
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                if (h == null) {
                    Text(stringResource(if (data.loading) R.string.bch_loading_short else R.string.bch_no_weather_yet), Modifier.padding(16.dp))
                } else Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BfBadge(h.bf, 64.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.bch_now_bf, h.bf, Beaufort.name(h.bf, greek)), style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                WindArrow(h.dir, MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(windLine(h), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Text(stringResource(R.string.bch_sea_state, Beaufort.sea(h.bf, greek)), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    StatGrid {
                        Stat(Icons.Outlined.Air, stringResource(R.string.bch_wind), "${h.wind.toInt()} km/h")
                        Stat(WavesIcon, stringResource(R.string.bch_waves), h.wave?.let { BeachTexts.waves(it) } ?: "–")
                        Stat(Icons.Outlined.Thermostat, stringResource(R.string.bch_sea_temp), h.sea?.let { BeachTexts.deg(it) } ?: "–")
                        Stat(BeachTexts.skyIcon(Sky.of(h.code)), stringResource(BeachTexts.skyText(Sky.of(h.code))), BeachTexts.deg(h.temp))
                    }
                    b.face?.let { f ->
                        Text(stringResource(R.string.bch_faces, Compass.short(f, greek)) + (Recommend.side(h, f)?.takeIf { h.bf >= 2 }?.let { s ->
                            " · " + stringResource(when (s) { Recommend.Side.ONSHORE -> R.string.bch_side_on; Recommend.Side.OFFSHORE -> R.string.bch_side_off; else -> R.string.bch_side_along })
                        } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    ReasonChips(Recommend.reasons(h, km, null, b.face))
                }
            }
            if (f != null) {
                Text(stringResource(R.string.bch_next_hours), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val start = f.hours.indexOfLast { it.time <= now }.coerceAtLeast(0)
                val next = f.hours.drop(start).filterIndexed { i, _ -> i % 2 == 0 }.take(18)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    next.forEachIndexed { i, x -> HourCell(x, if (i == 0) stringResource(R.string.bch_when_now) else BeachTexts.dayTime(x.time, greek)) }
                }
            }
            km?.let { Stat(Icons.Outlined.Place, stringResource(R.string.bch_distance), BeachGeo.distText(it)) }
            ButtonRow {
                Button(onClick = { actions.navigate(b) }) {
                    Icon(Icons.Outlined.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.bch_navigate))
                }
                OutlinedButton(onClick = { actions.showOnMap(b) }) {
                    Icon(Icons.Outlined.Map, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.bch_on_map))
                }
            }
            TextButton(onClick = { actions.openUrl(b.pageUrl) }) {
                Icon(Icons.Outlined.Flag, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.bch_blue_flag_page))
            }
            Text(stringResource(R.string.bch_data_credit), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
