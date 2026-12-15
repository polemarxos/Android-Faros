package com.polemarxos.faros.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Hospital
import com.polemarxos.faros.data.LatLon
import com.polemarxos.faros.data.Settings
import java.time.Instant
import java.time.ZonedDateTime

fun sortHospitals(list: List<Hospital>, me: LatLon?, now: ZonedDateTime, dutyOnly: Boolean, clinic: String?, showPrivate: Boolean): List<Hospital> =
    list.asSequence()
        .filter { showPrivate || !it.private }
        .filter { !dutyOnly || it.onDutyNow(now) }
        .filter { clinic == null || clinic in it.clinicsNow(now) }
        .sortedWith(compareBy<Hospital> { h -> if (me != null) Geo.km(me, h.lat, h.lon) else 0.0 }.thenBy { it.name })
        .let { s -> if (me != null) s.filter { Geo.km(me, it.lat, it.lon) < 150 || it.onDutyNow(now) } else s }
        .take(60)
        .toList()

@Composable
fun HospitalScreen(data: AppData, settings: Settings, actions: Actions, now: Long) {
    val zNow = Instant.ofEpochMilli(now).atZone(ATHENS)
    var dutyOnly by rememberSaveable { mutableStateOf(false) }
    var clinic by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    val clinics = data.hospitals.items.flatMap { it.clinicsNow(zNow) }.distinct().sorted()
    val list = sortHospitals(data.hospitals.items, data.loc, zNow, dutyOnly, clinic, settings.showPrivate)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { LocationNotice(data.locState, actions::askLocation) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(!dutyOnly, { dutyOnly = false }, label = { Text(stringResource(R.string.all)) })
                FilterChip(dutyOnly, { dutyOnly = true }, label = { Text(stringResource(R.string.on_duty_now)) })
            }
        }
        if (clinics.isNotEmpty()) item {
            Row {
                Box {
                    AssistChip(
                        onClick = { menu = true },
                        label = { Text(clinic ?: stringResource(R.string.clinic_any)) },
                        leadingIcon = { Icon(Icons.Default.MedicalServices, null, Modifier.size(18.dp)) },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
                    )
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.clinic_any)) }, { clinic = null; menu = false })
                        clinics.forEach { c -> DropdownMenuItem({ Text(c) }, { clinic = c; dutyOnly = true; menu = false }) }
                    }
                }
            }
        }
        item { FeedStatus(data.hospitals, actions::refresh) }
        if (data.dutyCities.isEmpty() && !data.hospitals.loading && data.loc != null) {
            item { Notice(Icons.Default.MedicalServices, stringResource(R.string.no_duty_data)) }
        }
        if (!data.hospitals.loading && list.isEmpty()) item { Empty(stringResource(R.string.no_hospitals)) }
        items(list, key = { "${it.name}${it.lat}" }) { h -> HospitalCard(h, data.loc, zNow, actions) }
        if (list.isNotEmpty()) item { Source(stringResource(R.string.source_hospitals)) }
    }
}

@Composable
fun HospitalCard(h: Hospital, me: LatLon?, now: ZonedDateTime, actions: Actions) {
    var more by remember { mutableStateOf(false) }
    PlaceCard {
        Row(verticalAlignment = Alignment.Top) {
            Text(h.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (me != null) {
                Spacer(Modifier.width(8.dp))
                Text(Geo.formatKm(Geo.km(me, h.lat, h.lon)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (h.address.isNotBlank()) Text(h.address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(8.dp))
        val active = h.duties.filter { it.active(now) }
        when {
            active.isNotEmpty() -> {
                val end = active.maxBy { it.range.endAt(it.date) }.range
                Pill(stringResource(R.string.duty_now_until, "%02d:%02d".format(end.end / 60, end.end % 60)), Tone.teal)
            }
            h.duties.isNotEmpty() -> Pill(stringResource(R.string.duty_not_now, h.duties.joinToString(", ") { it.range.label }.take(60)), Tone.amber)
            h.dutyKnown -> Pill(stringResource(R.string.duty_not_today), Tone.red)
            h.private -> Pill(stringResource(R.string.private_clinic), Tone.grey)
            else -> Pill(stringResource(R.string.duty_unknown), Tone.grey)
        }
        val clinics = if (active.isNotEmpty()) h.clinicsNow(now) else h.allClinics()
        if (clinics.isNotEmpty()) {
            Spacer(Modifier.size(6.dp))
            val shown = if (more || clinics.size <= 5) clinics else clinics.take(5)
            Text(shown.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
            if (clinics.size > 5) TextButton(onClick = { more = !more }) {
                Text(if (more) stringResource(R.string.less) else androidx.compose.ui.res.pluralStringResource(R.plurals.more_clinics, clinics.size - 5, clinics.size - 5))
            }
        }
        CallNavButtons(h.phone, onCall = { actions.call(h.phone) }, onNavigate = { actions.navigate(h.lat, h.lon, h.name) })
    }
}
