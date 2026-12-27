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
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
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

enum class Tab { HOME, PHARMACIES, HOSPITALS, WEATHER, QUAKES, FIRES, CAMERAS, BEACHES, FUEL, SNOW, STRIKES, OUTAGES, MAP, PREPARE, SETTINGS, GUIDE }

enum class Layer { PHARMACIES, HOSPITALS, QUAKES, FIRES, WEATHER, SNOW, CAMERAS, BEACHES, OUTAGES }

/** Where the map should look (set by a notification or a tap on a list item). */
data class MapFocus(val layer: Layer, val lat: Double, val lon: Double, val zoom: Double = 11.0, val stamp: Long = System.nanoTime())

/** Everything the screens can ask the activity to do. */
interface Actions : com.polemarxos.faros.beach.BeachActions {
    override fun refresh() {}
    override fun askLocation() {}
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
    override fun openUrl(url: String) {}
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
    guideOpen: Int = -1,
    beaches: com.polemarxos.faros.beach.BeachData = com.polemarxos.faros.beach.BeachData(),
    beachSettings: com.polemarxos.faros.beach.BeachSettings = com.polemarxos.faros.beach.BeachSettings(),
    beachOpen: String? = null,
    mapSheet: Boolean = false,
) {
    var sos by remember { mutableStateOf(startSos) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Back: the guide goes back to Preparedness, a beach's page to the beach list, every other page to Home.
    val back: () -> Unit = {
        when {
            tab == Tab.GUIDE -> onTab(Tab.PREPARE)
            tab == Tab.BEACHES && beachOpen != null -> actions.open(null)
            else -> onTab(Tab.HOME)
        }
    }
    androidx.activity.compose.BackHandler(enabled = tab != Tab.HOME, onBack = back)
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (tab != Tab.HOME) IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                title = {
                    // "Ηλεκτροδότηση / Υδροδότηση" does not fit beside SOS: two lines, smaller if needed, never cut mid-word.
                    if (tab == Tab.OUTAGES) androidx.compose.foundation.text.BasicText(
                        stringResource(R.string.tab_outages_title),
                        style = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, lineHeight = 20.sp),
                        maxLines = 2, softWrap = false,
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize, stepSize = 0.5.sp),
                    ) else Text(
                        when (tab) {
                            Tab.HOME -> stringResource(R.string.app_name)
                            Tab.BEACHES -> beaches.beaches.firstOrNull { it.id == beachOpen }?.name(Texts.isGreek(context)) ?: stringResource(R.string.tab_beaches)
                            else -> stringResource(HomeSections.title(tab))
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
                    if (tab != Tab.SETTINGS && tab != Tab.GUIDE) IconButton(onClick = actions::refresh) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                    if (tab == Tab.HOME) IconButton(onClick = { onTab(Tab.SETTINGS) }) { Icon(Icons.Default.Settings, stringResource(R.string.settings)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.HOME -> HomeScreen(data, settings, now, onTab)
                Tab.PHARMACIES -> PharmacyScreen(data, settings, actions, now)
                Tab.HOSPITALS -> HospitalScreen(data, settings, actions, now)
                Tab.WEATHER -> AlertPage(0, data, settings, actions, now) { onTab(Tab.GUIDE) }
                Tab.QUAKES -> AlertPage(1, data, settings, actions, now) { onTab(Tab.GUIDE) }
                Tab.FIRES -> AlertPage(2, data, settings, actions, now) { onTab(Tab.GUIDE) }
                Tab.PREPARE -> AlertPage(3, data, settings, actions, now) { onTab(Tab.GUIDE) }
                Tab.BEACHES -> androidx.compose.runtime.key(Unit) {
                    androidx.compose.runtime.LaunchedEffect(Unit) { actions.beachWeather() }
                    com.polemarxos.faros.beach.BeachesScreen(beaches.copy(loc = data.loc, locState = data.locState), beachSettings, actions, now, beachOpen) }
                Tab.FUEL -> FuelScreen()
                Tab.MAP -> MapScreen(data, settings, actions, now, focus, beaches, mapSheet)
                Tab.STRIKES -> StrikesScreen(data, settings, actions, now)
                Tab.OUTAGES -> OutagesScreen(data, settings, actions, now)
                Tab.SNOW -> SnowList(data, actions)
                Tab.CAMERAS -> CameraList(data, settings, actions)
                Tab.SETTINGS -> SettingsScreen(settings, status, actions)
                Tab.GUIDE -> GuideScreen(guideOpen)
            }
        }
    }
    if (sos) SosDialog(actions, settings) { sos = false }
    UpdateDialog()
}
