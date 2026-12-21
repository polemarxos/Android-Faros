package com.polemarxos.faros.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.DebugLog

/**
 * The fuelGR map (stations and their prices for all of Greece).
 *
 * Inside a plain WebView the page loads but fuelGR's own code leaves the map with no height,
 * while it works in Chrome. So the map opens in a Chrome Custom Tab: Chrome's engine shown on top
 * of Faros, in Faros' colours, with an × that comes straight back here.
 */
object FuelMap {
    const val URL = "https://fuelgr.gr/web/?auth_device=no_sponsor"

    fun open(context: Context, toolbar: Int) = InAppTab.open(context, URL, toolbar, "fuelGR")
}

/** A web page shown inside Faros through Chrome / Firefox (Custom Tab), with an × back to the app. */
object InAppTab {
    fun open(context: Context, url: String, toolbar: Int, what: String = url) {
        val chrome = CustomTabsClient.getPackageName(context, null)
        val colors = CustomTabColorSchemeParams.Builder().setToolbarColor(toolbar).build()
        val tab = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(colors)
            .setShowTitle(true)
            .setUrlBarHidingEnabled(true)
            .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
            .build()
        if (chrome != null) tab.intent.setPackage(chrome)
        if (context !is Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        DebugLog.add("$what: opening in ${chrome ?: "the default browser (no Custom Tabs browser found)"}")
        runCatching { tab.launchUrl(context, Uri.parse(url)) }.onFailure { DebugLog.error(what, it) }
    }
}

@Composable
fun FuelScreen() {
    val context = LocalContext.current
    val toolbar = MaterialTheme.colorScheme.surface.toArgb()
    // Open the map right away the first time the tab is shown; closing it lands back here.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!opened && android.os.Build.FINGERPRINT != "robolectric") { opened = true; FuelMap.open(context, toolbar) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.LocalGasStation, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.fuel_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.fuel_text), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = { FuelMap.open(context, toolbar) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.fuel_open)) }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.fuel_source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
