package com.polemarxos.faros.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Subway
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.Strike
import java.time.Instant

fun strikeIcon(s: Strike): ImageVector = when (s.sub.removePrefix("mmm.")) {
    "metro", "isap" -> Icons.Default.Subway
    "tram" -> Icons.Default.Tram
    "bus", "trolley", "ktel" -> Icons.Default.DirectionsBus
    "ose", "train", "proastiakos" -> Icons.Default.Train
    "pno", "ship", "ploia" -> Icons.Default.DirectionsBoat
    "taxi" -> Icons.Default.LocalTaxi
    "airplane", "air" -> Icons.Default.Flight
    "school", "university" -> Icons.Default.School
    "health" -> Icons.Default.LocalHospital
    "adedy", "dimos", "gsee" -> Icons.Default.AccountBalance
    "sigentrosi" -> Icons.Default.Groups
    else -> if (s.transport) Icons.Default.DirectionsBus else Icons.Default.Work
}

/** Today / Tomorrow / Later, by the day each strike is on (a running one counts as today). */
fun strikeGroups(list: List<Strike>, now: Long): List<Pair<Int, List<Strike>>> {
    val today = Instant.ofEpochMilli(now).atZone(ATHENS).toLocalDate()
    fun day(s: Strike) = if (s.active(now)) today else Instant.ofEpochMilli(s.from).atZone(ATHENS).toLocalDate()
    val live = list.filter { it.to > now }.sortedBy { it.from }
    return listOf(
        R.string.today to live.filter { day(it) == today },
        R.string.tomorrow to live.filter { day(it) == today.plusDays(1) },
        R.string.strikes_later to live.filter { day(it).isAfter(today.plusDays(1)) },
    ).filter { it.second.isNotEmpty() }
}

@Composable
fun StrikesScreen(data: AppData, settings: Settings, actions: Actions, now: Long) {
    var transportOnly by rememberSaveable { mutableStateOf(false) }
    val list = data.strikes.items.filter { !transportOnly || it.transport }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!transportOnly, { transportOnly = false }, label = { Text(stringResource(R.string.all)) })
                FilterChip(transportOnly, { transportOnly = true }, label = { Text(stringResource(R.string.transport)) })
            }
        }
        item {
            Notice(
                Icons.Default.NotificationsActive,
                stringResource(
                    when {
                        settings.strikeAll -> R.string.strike_alert_all
                        settings.strikeAlerts -> R.string.strike_alert_transport
                        else -> R.string.strike_alert_off
                    }
                ),
            )
        }
        // The same switch as in Settings, here where you see the strikes.
        item {
            SwitchRow(stringResource(R.string.strike_all), stringResource(R.string.strike_all_sub), settings.strikeAll) { on ->
                com.polemarxos.faros.data.Prefs.update { it.copy(strikeAll = on) }
            }
        }
        item { FeedStatus(data.strikes, actions::refresh) }
        val groups = strikeGroups(list, now)
        if (!data.strikes.loading && groups.isEmpty() && !data.strikes.error) item { Empty(stringResource(R.string.no_strikes)) }
        groups.forEach { (title, items) ->
            item(key = "h$title") { SectionTitle(stringResource(title), Modifier.padding(start = 4.dp)) }
            items(items, key = { it.id }) { StrikeCard(it, now, actions) }
        }
        item { Source(stringResource(R.string.source_strikes)) }
    }
}

@Composable
fun StrikeCard(s: Strike, now: Long, actions: Actions) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val color = if (s.transport) Color(0xFFC62828) else MaterialTheme.colorScheme.primary
    PlaceCard {
        Row(Modifier.clickable { open = !open }, verticalAlignment = Alignment.Top) {
            Box(Modifier.size(44.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                Icon(strikeIcon(s), null, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    (if (s.active(now)) stringResource(R.string.strike_now) + " · " else "") + Texts.strikeDays(context, s),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (s.active(now)) color else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (s.active(now)) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (s.description.isNotBlank()) Text(
                    s.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
                    maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (s.url.startsWith("http")) TextButton(onClick = { actions.openUrl(s.url) }) { Text(stringResource(R.string.read_more)) }
    }
}
