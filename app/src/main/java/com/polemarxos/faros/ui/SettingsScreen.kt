package com.polemarxos.faros.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.Contact
import com.polemarxos.faros.data.EmyRegion
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Settings
import com.polemarxos.faros.data.ThemeMode
import kotlin.math.roundToInt

@Composable
internal fun SwitchRow(title: String, sub: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun <T> Choices(options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, onPick: (T) -> Unit) {
    // Wraps onto a second line instead of scrolling sideways.
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, label) -> FilterChip(v == selected, { onPick(v) }, label = { Text(label) }, enabled = enabled) }
    }
}

@Composable
fun SettingsScreen(s: Settings, status: Status, actions: Actions, startLog: Boolean = false) {
    val context = LocalContext.current
    var regions by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf(startLog) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (!status.notifications) item {
            Notice(Icons.Default.NotificationsOff, stringResource(R.string.notif_off), stringResource(R.string.allow), actions::askNotifications)
        }
        // ---- earthquakes ----
        item { SectionTitle(stringResource(R.string.quakes)) }
        item {
            Column {
                Text(stringResource(R.string.quake_source), style = MaterialTheme.typography.bodyLarge)
                Choices(listOf("uoa" to stringResource(R.string.quake_source_uoa), "emsc" to stringResource(R.string.quake_source_emsc)), s.quakeSource) { v ->
                    Prefs.update { it.copy(quakeSource = v) }
                }
            }
        }
        item { SwitchRow(stringResource(R.string.quake_alerts), null, s.quakeAlerts) { on -> Prefs.update { it.copy(quakeAlerts = on) } } }
        item {
            var mag by remember(s.quakeMinMag) { mutableFloatStateOf(s.quakeMinMag.toFloat()) }
            Column {
                Text(stringResource(R.string.min_mag, Texts.mag(mag.toDouble())), style = MaterialTheme.typography.bodyLarge)
                Slider(
                    mag, { mag = (it * 2).roundToInt() / 2f }, valueRange = 2.5f..6.5f, steps = 7, enabled = s.quakeAlerts,
                    onValueChangeFinished = { Prefs.update { it.copy(quakeMinMag = mag.toDouble()) } },
                )
            }
        }
        item {
            Text(stringResource(R.string.quake_radius), style = MaterialTheme.typography.bodyLarge)
            Choices(
                listOf(50 to "50 km", 100 to "100 km", 200 to "200 km", 400 to "400 km", 0 to stringResource(R.string.all_greece_chip)),
                s.quakeRadiusKm, s.quakeAlerts,
            ) { v -> Prefs.update { it.copy(quakeRadiusKm = v) } }
        }
        item { SwitchRow(stringResource(R.string.im_ok_prompt), stringResource(R.string.im_ok_prompt_sub), s.imOkPrompt, s.quakeAlerts) { on -> Prefs.update { it.copy(imOkPrompt = on) } } }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- fires ----
        item { SectionTitle(stringResource(R.string.fires)) }
        item { SwitchRow(stringResource(R.string.fire_alerts), stringResource(R.string.fire_alerts_sub), s.fireAlerts) { on -> Prefs.update { it.copy(fireAlerts = on) } } }
        item {
            Text(stringResource(R.string.fire_radius), style = MaterialTheme.typography.bodyLarge)
            Choices(listOf(10, 20, 30, 50, 100).map { it to "$it km" } + (0 to stringResource(R.string.all_greece_chip)), s.fireRadiusKm, s.fireAlerts) { v -> Prefs.update { it.copy(fireRadiusKm = v) } }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- weather ----
        item { SectionTitle(stringResource(R.string.weather)) }
        item { SwitchRow(stringResource(R.string.weather_alerts), stringResource(R.string.weather_alerts_sub), s.weatherAlerts) { on -> Prefs.update { it.copy(weatherAlerts = on) } } }
        item {
            Text(stringResource(R.string.min_level), style = MaterialTheme.typography.bodyLarge)
            Choices(
                listOf(2 to stringResource(R.string.level_yellow), 3 to stringResource(R.string.level_orange), 4 to stringResource(R.string.level_red)),
                s.weatherMinLevel, s.weatherAlerts,
            ) { v -> Prefs.update { it.copy(weatherMinLevel = v) } }
        }
        item { SwitchRow(stringResource(R.string.alert_flood), null, s.floodAlerts, s.weatherAlerts) { on -> Prefs.update { it.copy(floodAlerts = on) } } }
        item { SwitchRow(stringResource(R.string.alert_snow), null, s.snowAlerts, s.weatherAlerts) { on -> Prefs.update { it.copy(snowAlerts = on) } } }
        item { SwitchRow(stringResource(R.string.alert_heat), null, s.heatAlerts, s.weatherAlerts) { on -> Prefs.update { it.copy(heatAlerts = on) } } }
        item { SwitchRow(stringResource(R.string.alert_wind), null, s.windAlerts, s.weatherAlerts) { on -> Prefs.update { it.copy(windAlerts = on) } } }
        item {
            Row(Modifier.fillMaxWidth().clickable(enabled = s.weatherAlerts) { regions = true }.padding(vertical = 8.dp)) {
                Column {
                    Text(stringResource(R.string.extra_regions), style = MaterialTheme.typography.bodyLarge)
                    val names = EmyRegion.entries.filter { it.name in s.extraRegions }.joinToString(", ") { if (Texts.isGreek(context)) it.el else it.en }
                    Text(names.ifBlank { stringResource(R.string.extra_regions_none) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- snow & cameras: webcam key ----
        item { SectionTitle(stringResource(R.string.snow_section)) }
        item {
            var key by androidx.compose.runtime.saveable.rememberSaveable(s.windyKey) { androidx.compose.runtime.mutableStateOf(s.windyKey) }
            Column {
                androidx.compose.material3.OutlinedTextField(
                    key, { key = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.cameras_key)) },
                    supportingText = { Text(stringResource(R.string.cameras_key_sub)) },
                )
                if (key != s.windyKey) androidx.compose.material3.TextButton(onClick = { Prefs.update { it.copy(windyKey = key) }; actions.refresh() }) { Text(stringResource(R.string.save)) }
            }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- power / water ----
        item { SectionTitle(stringResource(R.string.tab_outages)) }
        item { SwitchRow(stringResource(R.string.power_alerts), stringResource(R.string.power_alerts_sub), s.powerAlerts) { on -> Prefs.update { it.copy(powerAlerts = on) } } }
        item { SwitchRow(stringResource(R.string.water_alerts), stringResource(R.string.water_alerts_sub), s.waterAlerts) { on -> Prefs.update { it.copy(waterAlerts = on) } } }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- pharmacies & hospitals ----
        item { SectionTitle(stringResource(R.string.places)) }
        item { SwitchRow(stringResource(R.string.area_auto_switch), stringResource(R.string.area_auto_sub), s.autoArea) { on -> Prefs.update { it.copy(autoArea = on) }; actions.refresh() } }
        item { SwitchRow(stringResource(R.string.show_private), stringResource(R.string.show_private_sub), s.showPrivate) { on -> Prefs.update { it.copy(showPrivate = on) } } }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- I'm OK contacts ----
        item { SectionTitle(stringResource(R.string.im_ok_contacts)) }
        if (s.contacts.isEmpty()) item { Text(stringResource(R.string.no_contacts), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        s.contacts.forEach { c ->
            item(key = "c" + c.number) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                        Text(c.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { Prefs.update { it.copy(contacts = it.contacts - c) } }) { Icon(Icons.Default.Delete, stringResource(R.string.remove)) }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = actions::pickContact) { Text(stringResource(R.string.add_contact)) }
                TextButton(onClick = { manual = true }) { Text(stringResource(R.string.add_number)) }
            }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- look ----
        item { SectionTitle(stringResource(R.string.look)) }
        item {
            Text(stringResource(R.string.theme), style = MaterialTheme.typography.bodyLarge)
            Choices(
                listOf(ThemeMode.SYSTEM to stringResource(R.string.theme_system), ThemeMode.LIGHT to stringResource(R.string.theme_light), ThemeMode.DARK to stringResource(R.string.theme_dark)),
                s.theme,
            ) { v -> Prefs.update { it.copy(theme = v) } }
        }
        item { SwitchRow(stringResource(R.string.dynamic_color), null, s.dynamicColor) { on -> Prefs.update { it.copy(dynamicColor = on) } } }
        item {
            Text(stringResource(R.string.language), style = MaterialTheme.typography.bodyLarge)
            Choices(listOf("" to stringResource(R.string.theme_system), "el" to "Ελληνικά", "en" to "English"), status.language, onPick = actions::setLanguage)
        }
        if (status.xiaomi) item {
            Row(Modifier.fillMaxWidth().clickable(onClick = actions::openBatterySettings).padding(vertical = 8.dp)) {
                Column {
                    Text(stringResource(R.string.xiaomi_title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.xiaomi_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        // ---- about ----
        item { SectionTitle(stringResource(R.string.about)) }
        item { Text(stringResource(R.string.version, status.version), style = MaterialTheme.typography.bodyLarge) }
        item {
            Text(
                if (status.push >= 0) stringResource(R.string.push_on) else stringResource(R.string.push_off),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = actions::checkUpdate) { Text(stringResource(R.string.check_updates)) }
                TextButton(onClick = actions::openGitHub) { Text("GitHub") }
            }
        }
        item {
            TextButton(onClick = { log = true }) {
                Icon(Icons.Default.BugReport, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.debug_log))
            }
        }
        item { Text(stringResource(R.string.sources_all), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp)) }
    }

    if (regions) {
        AlertDialog(
            onDismissRequest = { regions = false },
            title = { Text(stringResource(R.string.extra_regions)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    EmyRegion.entries.forEach { r ->
                        val on = r.name in s.extraRegions
                        Row(
                            Modifier.fillMaxWidth().clickable { Prefs.update { it.copy(extraRegions = if (on) it.extraRegions - r.name else it.extraRegions + r.name) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(on, null)
                            Text(if (Texts.isGreek(context)) r.el else r.en)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { regions = false }) { Text(stringResource(R.string.close)) } },
        )
    }
    if (log) DebugLogDialog { log = false }
    if (manual) {
        var name by remember { mutableStateOf("") }
        var number by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { manual = false },
            title = { Text(stringResource(R.string.add_number)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true)
                    OutlinedTextField(number, { number = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' } }, label = { Text(stringResource(R.string.phone)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                }
            },
            confirmButton = {
                TextButton(enabled = number.count { it.isDigit() } >= 5, onClick = {
                    val c = Contact(name.ifBlank { number }, number.replace(" ", ""))
                    Prefs.update { it.copy(contacts = (it.contacts + c).distinctBy { x -> x.number }) }
                    manual = false
                }) { Text(stringResource(R.string.add)) }
            },
            dismissButton = { TextButton(onClick = { manual = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun DebugLogDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(com.polemarxos.faros.data.DebugLog.text()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.debug_log)) },
        text = {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(
                    text,
                    Modifier.verticalScroll(rememberScrollState(Int.MAX_VALUE)),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Faros debug log", text))
                android.widget.Toast.makeText(context, R.string.copied, android.widget.Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.copy)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent.createChooser(
                                android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(android.content.Intent.EXTRA_TEXT, text), null,
                            )
                        )
                    }
                }) { Text(stringResource(R.string.share)) }
                TextButton(onClick = { com.polemarxos.faros.data.DebugLog.clear(); text = com.polemarxos.faros.data.DebugLog.text() }) {
                    Text(stringResource(R.string.clear))
                }
                TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
            }
        },
    )
}
