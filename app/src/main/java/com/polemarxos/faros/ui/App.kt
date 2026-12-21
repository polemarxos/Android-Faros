package com.polemarxos.faros.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.Settings

enum class Tab { PHARMACIES, HOSPITALS, FUEL, MAP, ALERTS, STRIKES, SNOW, CAMERAS, YOUTUBE, SETTINGS, GUIDE }

enum class Layer { PHARMACIES, HOSPITALS, QUAKES, FIRES, WEATHER, SNOW, CAMERAS }

/** Where the map should look (set by a notification or a tap on a list item). */
data class MapFocus(val layer: Layer, val lat: Double, val lon: Double, val zoom: Double = 11.0, val stamp: Long = System.nanoTime())

/** Everything the screens can ask the activity to do. */
interface Actions {
    fun refresh() {}
    fun askLocation() {}
    fun call(number: String) {}
    fun navigate(lat: Double, lon: Double, label: String) {}
    fun navigateTo(address: String) {}
    fun showOnMap(focus: MapFocus) {}
    suspend fun searchAreas(query: String): List<Area> = emptyList()
    fun addArea(area: Area) {}
    fun removeArea(area: Area) {}
    fun imOk() {}
    fun pickContact() {}
    fun askNotifications() {}
    fun openUrl(url: String) {}
    fun setLanguage(tag: String) {}
    fun checkUpdate() {}
    fun openGitHub() {}
    fun openBatterySettings() {}

    object None : Actions
}

/** Things the screens show that come from the system, not from the data sources. */
data class Status(
    val notifications: Boolean = true,
    val language: String = "",
    val version: String = "",
    val xiaomi: Boolean = false,
    /** Firebase topics followed; -1 = instant alerts not available in this build. */
    val push: Int = -1,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreen(
    tab: Tab,
    onTab: (Tab) -> Unit,
    data: AppData,
    settings: Settings,
    status: Status,
    actions: Actions,
    now: Long = System.currentTimeMillis(),
    focus: MapFocus? = null,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    startSos: Boolean = false,
    alertsTab: Int = 0,
    guideOpen: Int = -1,
) {
    var sos by remember { mutableStateOf(startSos) }
    val main = tab in listOf(Tab.PHARMACIES, Tab.HOSPITALS, Tab.FUEL, Tab.MAP, Tab.ALERTS, Tab.STRIKES, Tab.SNOW, Tab.CAMERAS, Tab.YOUTUBE)
    // The health tab remembers which of its two lists was open last.
    var lastHealth by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Tab.PHARMACIES) }
    if (tab == Tab.PHARMACIES || tab == Tab.HOSPITALS) lastHealth = tab
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (!main) IconButton(onClick = { onTab(if (tab == Tab.GUIDE) Tab.ALERTS else Tab.PHARMACIES) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                title = {
                    Text(
                        when (tab) {
                            Tab.SETTINGS -> stringResource(R.string.settings)
                            Tab.GUIDE -> stringResource(R.string.guide)
                            else -> stringResource(R.string.app_name)
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    FilledTonalButton(
                        onClick = { sos = true },
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFD32F2F), contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.padding(end = 4.dp),
                    ) { Text(stringResource(R.string.sos), fontWeight = FontWeight.Bold) }
                    if (main) {
                        IconButton(onClick = actions::refresh) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                        IconButton(onClick = { onTab(Tab.SETTINGS) }) { Icon(Icons.Default.Settings, stringResource(R.string.settings)) }
                    }
                },
            )
        },
        bottomBar = {
            if (main) NavigationBar {
                val cfg = androidx.compose.ui.platform.LocalConfiguration.current
                val wide = cfg.screenWidthDp / cfg.fontScale >= 360
                val strikesToday = data.strikes.items.count { s ->
                    s.from < now + 36 * 3600_000L && s.to > now
                }
                val warnCount = androidx.compose.runtime.remember(data, settings, now / 60_000) {
                    com.polemarxos.faros.work.Alerts.forYou(settings, data.loc, data.quakes.items, data.fires.items, data.warnings.items, now).total
                }
                listOf(
                    Triple(Tab.PHARMACIES, Icons.Default.LocalHospital, R.string.tab_health),
                    Triple(Tab.FUEL, Icons.Default.LocalGasStation, R.string.tab_fuel),
                    Triple(Tab.MAP, Icons.Default.Map, R.string.tab_map),
                    Triple(Tab.ALERTS, Icons.Default.Warning, R.string.tab_alerts),
                    Triple(Tab.STRIKES, Icons.Default.DoNotDisturbOn, R.string.tab_strikes),
                    Triple(Tab.SNOW, Icons.Default.AcUnit, R.string.tab_snow),
                    Triple(Tab.CAMERAS, Icons.Default.Videocam, R.string.cameras),
                    Triple(Tab.YOUTUBE, Icons.Default.SmartDisplay, R.string.tab_youtube),
                ).forEach { (t0, icon, label) ->
                    val health = t0 == Tab.PHARMACIES
                    val t = if (health) lastHealth else t0
                    NavigationBarItem(
                        selected = if (health) tab == Tab.PHARMACIES || tab == Tab.HOSPITALS else tab == t,
                        // Seven tabs: on narrow screens only the chosen tab shows its name, so no name is cut.
                        alwaysShowLabel = wide,
                        onClick = { onTab(t) },
                        icon = {
                            val n = when (t) { Tab.ALERTS -> warnCount; Tab.STRIKES -> strikesToday; else -> 0 }
                            if (n > 0) BadgedBox(badge = { Badge { Text("$n") } }) { Icon(icon, null) }
                            else Icon(icon, null)
                        },
                        label = {
                            // Seven tabs: the label shrinks to fit instead of being cut ("Νοσοκομεία" on narrow phones).
                            androidx.compose.foundation.text.BasicText(
                                stringResource(label), maxLines = 1, softWrap = false,
                                style = MaterialTheme.typography.labelMedium.copy(color = androidx.compose.material3.LocalContentColor.current),
                                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.5.sp),
                            )
                        },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.PHARMACIES, Tab.HOSPITALS -> Column(Modifier.fillMaxSize()) {
                    androidx.compose.material3.PrimaryTabRow(selectedTabIndex = if (tab == Tab.PHARMACIES) 0 else 1) {
                        androidx.compose.material3.Tab(tab == Tab.PHARMACIES, { onTab(Tab.PHARMACIES) }, text = { Text(stringResource(R.string.tab_pharmacies), maxLines = 1) },
                            icon = { Icon(Icons.Default.LocalPharmacy, null) })
                        androidx.compose.material3.Tab(tab == Tab.HOSPITALS, { onTab(Tab.HOSPITALS) }, text = { Text(stringResource(R.string.tab_hospitals), maxLines = 1) },
                            icon = { Icon(Icons.Default.LocalHospital, null) })
                    }
                    Box(Modifier.weight(1f)) {
                        if (tab == Tab.PHARMACIES) PharmacyScreen(data, settings, actions, now) else HospitalScreen(data, settings, actions, now)
                    }
                }
                Tab.FUEL -> FuelScreen()
                Tab.MAP -> MapScreen(data, settings, actions, now, focus)
                Tab.ALERTS -> AlertsScreen(data, settings, actions, now, alertsTab) { onTab(Tab.GUIDE) }
                Tab.STRIKES -> StrikesScreen(data, settings, actions, now)
                Tab.SNOW -> SnowList(data, actions)
                Tab.CAMERAS -> CameraList(data, settings, actions)
                Tab.YOUTUBE -> YoutubeList(data, actions)
                Tab.SETTINGS -> SettingsScreen(settings, status, actions)
                Tab.GUIDE -> GuideScreen(guideOpen)
            }
        }
    }
    if (sos) SosDialog(actions, settings) { sos = false }
    UpdateDialog()
}
