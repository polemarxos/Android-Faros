package com.polemarxos.faros.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.work.Alerts

/** The sections on Home, in the order the user chose (map second to last), with their colour and title. */
object HomeSections {
    val order = listOf(
        Tab.PHARMACIES, Tab.HOSPITALS, Tab.WEATHER,
        Tab.QUAKES, Tab.FIRES, Tab.CAMERAS,
        Tab.BEACHES, Tab.FUEL, Tab.SNOW,
        Tab.STRIKES, Tab.OUTAGES, Tab.MAP, Tab.PREPARE,
    )

    fun color(t: Tab): Color = Color(
        when (t) {
            Tab.PHARMACIES, Tab.HOSPITALS -> 0xFF2E7D32
            Tab.WEATHER -> 0xFFEF8F00
            Tab.QUAKES -> 0xFFE65100
            Tab.FIRES -> 0xFFC62828
            Tab.CAMERAS -> 0xFFD32F2F
            Tab.BEACHES -> 0xFF0288D1
            Tab.FUEL -> 0xFFEF6C00
            Tab.SNOW -> 0xFF1565C0
            Tab.STRIKES -> 0xFF616161
            Tab.OUTAGES -> OutageColors.POWER
            Tab.MAP -> 0xFF0277BD
            else -> 0xFF388E3C
        },
    )

    fun title(t: Tab): Int = when (t) {
        Tab.PHARMACIES -> R.string.tab_pharmacies
        Tab.HOSPITALS -> R.string.tab_hospitals
        Tab.WEATHER -> R.string.weather
        Tab.QUAKES -> R.string.quakes
        Tab.FIRES -> R.string.fires
        Tab.CAMERAS -> R.string.cameras
        Tab.BEACHES -> R.string.tab_beaches
        Tab.FUEL -> R.string.tab_fuel
        Tab.SNOW -> R.string.tab_snow
        Tab.STRIKES -> R.string.tab_strikes
        Tab.OUTAGES -> R.string.tab_outages_short
        Tab.MAP -> R.string.tab_map
        Tab.PREPARE -> R.string.prepare
        Tab.SETTINGS -> R.string.settings
        Tab.GUIDE -> R.string.guide
        Tab.HOME -> R.string.app_name
    }

    @Composable
    fun icon(t: Tab): Painter = when (t) {
        Tab.QUAKES -> painterResource(R.drawable.ic_seismo)
        else -> rememberVectorPainter(
            when (t) {
                Tab.PHARMACIES -> Icons.Default.LocalPharmacy
                Tab.HOSPITALS -> Icons.Default.LocalHospital
                Tab.WEATHER -> Icons.Default.Thunderstorm
                Tab.FIRES -> Icons.Default.Whatshot
                Tab.CAMERAS -> Icons.Default.Videocam
                Tab.BEACHES -> Icons.Default.BeachAccess
                Tab.FUEL -> Icons.Default.LocalGasStation
                Tab.SNOW -> Icons.Default.AcUnit
                Tab.STRIKES -> Icons.Default.DoNotDisturbOn
                Tab.OUTAGES -> Icons.Default.Bolt
                Tab.MAP -> Icons.Default.Map
                else -> Icons.Default.VerifiedUser
            },
        )
    }
}

/** Home (H1 + S3, chosen by the user): 13 sections, three in a row, white icons on coloured rounded squares, a number where something concerns you. */
@Composable
fun HomeScreen(data: AppData, settings: Settings, now: Long, onTab: (Tab) -> Unit) {
    val mine = remember(data, settings, now / 60_000) { Alerts.forYou(settings, data.loc, data.quakes.items, data.fires.items, data.warnings.items, now) }
    val strikes = data.strikes.items.count { it.from < now + 36 * 3600_000L && it.to > now }
    val outages = remember(data.outages, data.outagePlaces, now / 60_000) {
        data.outages.items.count { !it.over(now) && (it.from ?: 0L) < now + 36 * 3600_000L && com.polemarxos.faros.data.OutageLogic.concerns(it, data.outagePlaces, it.exact) }
    }
    fun badge(t: Tab) = when (t) {
        Tab.WEATHER -> mine.weather
        Tab.QUAKES -> mine.quakes
        Tab.FIRES -> mine.fires
        Tab.STRIKES -> strikes
        Tab.OUTAGES -> outages
        else -> 0
    }
    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(HomeSections.order, key = { it.name }) { t -> HomeTile(t, badge(t)) { onTab(t) } }
    }
}

@Composable
private fun HomeTile(t: Tab, count: Int, open: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = open),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BadgedBox(badge = { if (count > 0) Badge { Text("$count") } }) {
                Box(Modifier.size(52.dp).background(HomeSections.color(t), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                    Icon(HomeSections.icon(t), null, Modifier.size(28.dp), tint = Color.White)
                }
            }
            // One line; on narrow screens with big text the name gets smaller instead of breaking mid-word.
            androidx.compose.foundation.text.BasicText(
                stringResource(HomeSections.title(t)), Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
                style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
                maxLines = 1, softWrap = false,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize, stepSize = 0.5.sp),
            )
        }
    }
}
