package com.polemarxos.faros.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.beach.BeachData
import com.polemarxos.faros.beach.BeachTexts
import com.polemarxos.faros.data.ATHENS
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.OpenState
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.work.Alerts
import java.time.Instant

/** One Home tile: what it is about, its current state in two short lines, and a colour when there is a risk. */
data class HomeTile(
    val icon: ImageVector,
    val iconColor: Color,
    val title: String,
    val line1: String,
    val line2: String = "",
    /** Background tint when the tile warns about something; null = ordinary card. */
    val alert: Color? = null,
    val open: () -> Unit,
)

/** Home: eight tiles, two in a row, always shown, each saying what is going on now (A2, chosen by the user). */
@Composable
fun HomeScreen(
    data: AppData,
    settings: Settings,
    beaches: BeachData,
    now: Long,
    onTab: (Tab) -> Unit,
    onAlerts: (Int) -> Unit,
) {
    val context = LocalContext.current
    val greek = Texts.isGreek(context)
    val z = Instant.ofEpochMilli(now).atZone(ATHENS)
    val me = data.loc
    fun km(lat: Double?, lon: Double?) = if (me != null && lat != null && lon != null) Geo.formatKm(Geo.km(me.lat, me.lon, lat, lon)) else null
    val loading = stringResource(R.string.home_loading)

    val tiles = remember(data, settings, beaches, now / 60_000, greek) {
        val list = mutableListOf<HomeTile>()
        // ---- pharmacy: nearest open now
        val ph = sortPharmacies(data.pharmacies.items, me, z, true).firstOrNull()
        list += HomeTile(
            Icons.Default.LocalPharmacy, Color(0xFF43A047), context.getString(R.string.home_pharmacy),
            ph?.name ?: if (data.pharmacies.loading) loading else context.getString(R.string.home_pharmacy_none),
            ph?.let { p -> listOfNotNull(km(p.lat, p.lon), p.current(z)?.label?.let { context.getString(if (p.state(z) == OpenState.DUTY_NOW) R.string.home_duty else R.string.home_open, it) }).joinToString(" · ") }.orEmpty(),
        ) { onTab(Tab.PHARMACIES) }
        // ---- hospital: nearest on duty now, else nearest
        val hs = sortHospitals(data.hospitals.items, me, z, true, null, settings.showPrivate).firstOrNull()
            ?: sortHospitals(data.hospitals.items, me, z, false, null, settings.showPrivate).firstOrNull()
        list += HomeTile(
            Icons.Default.LocalHospital, Color(0xFF43A047), context.getString(R.string.home_hospital),
            hs?.name ?: loading,
            hs?.let { h -> listOfNotNull(km(h.lat, h.lon), if (h.onDutyNow(z)) context.getString(R.string.home_on_duty) else null).joinToString(" · ") }.orEmpty(),
        ) { onTab(Tab.HOSPITALS) }
        // ---- weather warnings for your areas
        val watched = Alerts.watchedRegions(settings, me)
        val warns = data.warnings.items.filter { it.regionCode in watched && it.expires > now && it.onset < now + 24 * 3600_000L }
        val top = warns.maxByOrNull { it.level }
        list += HomeTile(
            Icons.Default.Thunderstorm, top?.let { Color(Texts.levelColor(it.level)) } ?: Color(0xFF78909C), context.getString(R.string.home_weather),
            top?.let { Texts.hazard(context, it.hazard) } ?: context.getString(R.string.home_weather_none),
            top?.let { w -> context.getString(R.string.home_level, context.getString(when (w.level) { 4 -> R.string.home_red; 3 -> R.string.home_orange; else -> R.string.home_yellow })) + " · " + w.regionName }.orEmpty(),
            alert = top?.let { Color(Texts.levelColor(it.level)) },
        ) { onAlerts(0) }
        // ---- strong fires near you (24 h)
        val fires = if (me == null) emptyList() else Alerts.clusters(data.fires.items.filter { now - it.time <= 24 * 3600_000L && Alerts.fireMatches(it, settings, me) }).filter(Alerts::strong)
        val nearest = fires.minByOrNull { g -> g.minOf { Geo.km(me!!.lat, me.lon, it.lat, it.lon) } }
        val firePower = nearest?.let(Alerts::power)
        list += HomeTile(
            Icons.Default.Whatshot, firePower?.let { Color(Texts.fireColor(it)) } ?: Color(0xFF78909C), context.getString(R.string.home_fires),
            if (nearest == null) context.getString(R.string.home_fires_none, settings.fireRadiusKm)
            else context.resources.getQuantityString(R.plurals.home_fires_n, fires.size, fires.size),
            nearest?.let { g -> listOfNotNull(km(g.first().lat, g.first().lon), Texts.mw(firePower!!)).joinToString(" · ") }.orEmpty(),
            alert = firePower?.let { Color(Texts.fireColor(it)) },
        ) { onAlerts(2) }
        // ---- earthquakes that would alert you (24 h)
        val q = data.quakes.items.filter { now - it.time < 24 * 3600_000L && Alerts.quakeMatches(it, settings, me) }.maxByOrNull { it.mag }
        list += HomeTile(
            Icons.Default.Vibration, if (q != null) Color(0xFFF57C00) else Color(0xFF78909C), context.getString(R.string.home_quakes),
            q?.let { "%.1f R".format(java.util.Locale.US, it.mag) + " · " + it.region.lowercase().replaceFirstChar(Char::titlecase) } ?: context.getString(R.string.home_quakes_none),
            q?.let { Texts.ago(context, it.time, now) }.orEmpty(),
            alert = if (q != null) Color(0xFFF57C00) else null,
        ) { onAlerts(1) }
        // ---- strikes today and tomorrow
        val strikes = data.strikes.items.filter { it.from < now + 36 * 3600_000L && it.to > now }.sortedBy { it.from }
        list += HomeTile(
            Icons.Default.DoNotDisturbOn, if (strikes.isNotEmpty()) Color(0xFF8D6E63) else Color(0xFF78909C), context.getString(R.string.home_strikes),
            if (strikes.isEmpty()) context.getString(R.string.home_strikes_none) else context.resources.getQuantityString(R.plurals.home_strikes_n, strikes.size, strikes.size),
            strikes.firstOrNull()?.title.orEmpty(),
            alert = if (strikes.isNotEmpty()) Color(0xFF8D6E63) else null,
        ) { onTab(Tab.STRIKES) }
        // ---- best beach now (Blue Flag, wind and waves)
        val best = beaches.bestNow(now)
        list += HomeTile(
            Icons.Default.BeachAccess, best?.let { BeachTexts.bfColor(it.hour.bf) } ?: Color(0xFF29B6F6), context.getString(R.string.home_beach),
            best?.beach?.name(greek) ?: if (beaches.loading) loading else context.getString(R.string.home_beach_none),
            best?.let { p -> listOfNotNull("${p.hour.bf} Bf", p.km?.let { Geo.formatKm(it) }).joinToString(" · ") }.orEmpty(),
        ) { onTab(Tab.BEACHES) }
        // ---- snow near you (deepest within 60 km)
        val snow = if (me == null) null else data.snow.items.filter { it.depthCm >= 1 && Geo.km(me.lat, me.lon, it.lat, it.lon) <= 60 }.maxByOrNull { it.depthCm }
        list += HomeTile(
            Icons.Default.AcUnit, if (snow != null) Color(0xFF42A5F5) else Color(0xFF78909C), context.getString(R.string.home_snow),
            snow?.let { "${it.depthCm.toInt()} cm" + (Texts.townNear(context, it.lat, it.lon).takeIf { t -> t.isNotBlank() }?.let { t -> " · $t" } ?: "") }
                ?: context.getString(R.string.home_snow_none),
            snow?.let { km(it.lat, it.lon) }.orEmpty(),
        ) { onTab(Tab.SNOW) }
        list
    }

    LazyVerticalGrid(
        GridCells.Fixed(2), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(tiles, key = { it.title }) { HomeTileCard(it) }
    }
}

@Composable
private fun HomeTileCard(t: HomeTile) {
    val base = MaterialTheme.colorScheme.surfaceContainer
    val bg = t.alert?.copy(alpha = 0.22f)?.compositeOver(base) ?: base
    Card(
        Modifier.fillMaxWidth().heightIn(min = 112.dp).clickable(onClick = t.open),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(t.icon, null, Modifier.size(26.dp), tint = t.iconColor)
            Text(t.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.line1, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (t.line2.isNotBlank()) Text(t.line2, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "More": everything that is not urgent, one row each with what is inside (E2, chosen by the user). */
@Composable
fun MoreScreen(data: AppData, beaches: BeachData, now: Long, onTab: (Tab) -> Unit) {
    val strikes = data.strikes.items.count { it.from < now + 36 * 3600_000L && it.to > now }
    val rows = listOf(
        Triple(Icons.Default.BeachAccess to Color(0xFF29B6F6), R.string.tab_beaches to stringResource(R.string.more_beaches, beaches.beaches.size), Tab.BEACHES),
        Triple(Icons.Default.LocalGasStation to Color(0xFFFFA726), R.string.tab_fuel to stringResource(R.string.more_fuel), Tab.FUEL),
        Triple(Icons.Default.AcUnit to Color(0xFF90CAF9), R.string.tab_snow to stringResource(R.string.more_snow), Tab.SNOW),
        Triple(Icons.Default.DoNotDisturbOn to Color(0xFFBDBDBD), R.string.tab_strikes to
            (if (strikes == 0) stringResource(R.string.home_strikes_none) else pluralStringResource(R.plurals.home_strikes_n, strikes, strikes)), Tab.STRIKES),
        Triple(Icons.Default.VerifiedUser to Color(0xFF66BB6A), R.string.guide to stringResource(R.string.more_guide), Tab.GUIDE),
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rows, key = { it.third.name }) { (icon, text, tab) ->
            Card(
                Modifier.fillMaxWidth().clickable { onTab(tab) },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon.first, null, Modifier.size(28.dp), tint = icon.second)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(text.first), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(text.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
