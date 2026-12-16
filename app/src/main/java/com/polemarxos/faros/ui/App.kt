package com.polemarxos.faros.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.polemarxos.faros.R
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.Settings

enum class Tab { PHARMACIES, HOSPITALS, MAP, ALERTS, SETTINGS, GUIDE }

enum class Layer { PHARMACIES, HOSPITALS, QUAKES, FIRES, WEATHER }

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
    val main = tab in listOf(Tab.PHARMACIES, Tab.HOSPITALS, Tab.MAP, Tab.ALERTS)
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
                val warnCount = androidx.compose.runtime.remember(data, settings, now / 60_000) {
                    com.polemarxos.faros.work.Alerts.forYou(settings, data.loc, data.quakes.items, data.fires.items, data.warnings.items, now).total
                }
                listOf(
                    Triple(Tab.PHARMACIES, Icons.Default.LocalPharmacy, R.string.tab_pharmacies),
                    Triple(Tab.HOSPITALS, Icons.Default.LocalHospital, R.string.tab_hospitals),
                    Triple(Tab.MAP, Icons.Default.Map, R.string.tab_map),
                    Triple(Tab.ALERTS, Icons.Default.Warning, R.string.tab_alerts),
                ).forEach { (t, icon, label) ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { onTab(t) },
                        icon = {
                            if (t == Tab.ALERTS && warnCount > 0) BadgedBox(badge = { Badge { Text("$warnCount") } }) { Icon(icon, null) }
                            else Icon(icon, null)
                        },
                        label = { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.PHARMACIES -> PharmacyScreen(data, settings, actions, now)
                Tab.HOSPITALS -> HospitalScreen(data, settings, actions, now)
                Tab.MAP -> MapScreen(data, settings, actions, now, focus)
                Tab.ALERTS -> AlertsScreen(data, settings, actions, now, alertsTab) { onTab(Tab.GUIDE) }
                Tab.SETTINGS -> SettingsScreen(settings, status, actions)
                Tab.GUIDE -> GuideScreen(guideOpen)
            }
        }
    }
    if (sos) SosDialog(actions, settings) { sos = false }
    UpdateDialog()
}
