package com.polemarxos.faros.beach

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.polemarxos.faros.R

/**
 * Beaches inside Faros: two sub-tabs (Suggestion, List) like Aigialos, and the page of one beach
 * when [openId] is set (Back closes it).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BeachesScreen(data: BeachData, settings: BeachSettings, actions: BeachActions, now: Long, openId: String?) {
    // Wind and sea are fetched when the beaches are first shown, then kept for 30 minutes.
    LaunchedEffect(Unit) { BeachRepo.refreshWeather() }
    val open = openId?.let { id -> data.beaches.firstOrNull { it.id == id } }
    if (open != null) {
        BeachScreen(open, data, now, actions, settings.favorites)
        return
    }
    var sub by rememberSaveable { mutableIntStateOf(0) }
    // null = now; otherwise the time the user picked.
    var goAt by rememberSaveable { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = sub) {
            Tab(sub == 0, { sub = 0 }, text = { Text(stringResource(R.string.bch_tab_suggest), maxLines = 1) }, icon = { Icon(Icons.Default.ThumbUp, null) })
            Tab(sub == 1, { sub = 1 }, text = { Text(stringResource(R.string.bch_tab_list), maxLines = 1) }, icon = { Icon(Icons.Default.FormatListBulleted, null) })
        }
        Box(Modifier.weight(1f)) {
            if (sub == 0) SuggestScreen(data, settings, actions, now, goAt) { goAt = it }
            else ListScreen(data, settings, actions, now)
        }
    }
}
