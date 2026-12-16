package com.polemarxos.faros.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.polemarxos.faros.R
import com.polemarxos.faros.data.AppData
import com.polemarxos.faros.data.DebugLog
import com.polemarxos.faros.data.Repo

/**
 * The fuelGR map (stations and their prices for all of Greece), shown inside the app.
 * It is the same public map that gocar.gr embeds. The WebView is kept while the app is open,
 * so going to another tab and back does not load the map again.
 */
object FuelWeb {
    const val URL = "https://fuelgr.gr/web/?auth_device=no_sponsor"

    private var view: WebView? = null
    var progress by mutableIntStateOf(0)
        private set
    var failed by mutableStateOf(false)
        private set
    var canGoBack by mutableStateOf(false)
        private set

    private val robolectric get() = Build.FINGERPRINT == "robolectric"

    @SuppressLint("SetJavaScriptEnabled")
    fun get(context: Context): WebView {
        view?.let { (it.parent as? ViewGroup)?.removeView(it); return it }
        val w = WebView(context)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) { progress = p }
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR || m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.WARNING)
                    note("fuelGR console ${m.messageLevel().name.lowercase()}: ${m.message().take(200)} (${m.sourceId().substringAfterLast('/').take(60)}:${m.lineNumber()})")
                return true
            }
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                // The map gets the location only if the app already has it; it never asks on its own.
                callback.invoke(origin, Repo.hasLocation(w.context), false)
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                val own = (u.scheme == "https" || u.scheme == "http") && (u.host?.endsWith("fuelgr.gr") == true)
                if (own) return false
                // Navigation, phone numbers, store links… go to the right app.
                runCatching { v.context.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return true
            }
            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) { failed = false; DebugLog.add("fuelGR page started · $url") }
            override fun onReceivedError(v: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (req.isForMainFrame) failed = true
                note("✗ fuelGR ${if (req.isForMainFrame) "page" else "part"} ${short(req.url)} → ${err.errorCode} ${err.description}")
            }
            override fun onReceivedHttpError(v: WebView, req: WebResourceRequest, resp: android.webkit.WebResourceResponse) {
                note("✗ fuelGR ${if (req.isForMainFrame) "page" else "part"} ${short(req.url)} → HTTP ${resp.statusCode}")
            }
            override fun doUpdateVisitedHistory(v: WebView, url: String?, reload: Boolean) { canGoBack = v.canGoBack() }
            override fun onPageFinished(v: WebView, url: String?) {
                canGoBack = v.canGoBack()
                DebugLog.add("fuelGR page finished · $url")
                // What is actually on the page a few seconds later (bot check, empty page or the map).
                v.postDelayed({
                    v.evaluateJavascript(
                        "(function(){var b=document.body;return document.title+' | text '+(b?b.innerText.length:0)+' | '+(b?b.innerText.replace(/\\s+/g,' ').substring(0,120):'')+' | scripts '+document.scripts.length+' | leaflet '+(typeof L)+' | google '+(typeof google)+' | '+window.innerWidth+'x'+window.innerHeight})()"
                    ) { r -> DebugLog.add("fuelGR page: ${r.trim('"')}") }
                }, 6000)
            }
        }
        DebugLog.add("fuelGR: opening the map · webview ${android.webkit.WebView.getCurrentWebViewPackage()?.versionName}")
        if (!robolectric) w.loadUrl(URL)
        view = w
        return w
    }

    private var notes = 0
    /** At most 40 lines per load, so a broken page does not fill the log. */
    private fun note(msg: String) { if (notes++ < 40) DebugLog.add(msg) }
    private fun short(u: Uri) = (u.host.orEmpty() + u.path.orEmpty()).take(90)

    fun reload() {
        notes = 0
        failed = false
        view?.let { if (it.url.isNullOrBlank()) it.loadUrl(URL) else it.reload() }
    }

    fun goBack() { view?.let { if (it.canGoBack()) it.goBack(); canGoBack = it.canGoBack() } }

    /** Called when the activity goes away, so the old screen is not kept in memory. */
    fun release() {
        view?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        view = null
        progress = 0
        canGoBack = false
    }
}

@Composable
fun FuelScreen(data: AppData, actions: Actions) {
    BackHandler(enabled = FuelWeb.canGoBack) { FuelWeb.goBack() }
    Column(Modifier.fillMaxSize()) {
        if (data.locState == com.polemarxos.faros.data.LocState.NO_PERMISSION) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { LocationNotice(data.locState, actions::askLocation) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.fuel_source), Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(onClick = { actions.openUrl(FuelWeb.URL) }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.fuel_open_browser))
            }
        }
        if (FuelWeb.progress in 1..99) LinearProgressIndicator({ FuelWeb.progress / 100f }, Modifier.fillMaxWidth())
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { FuelWeb.get(it) },
                onRelease = { (it.parent as? ViewGroup)?.removeView(it) },
                modifier = Modifier.fillMaxSize(),
            )
            if (FuelWeb.failed) Box(Modifier.fillMaxSize().padding(12.dp)) {
                Notice(Icons.Default.CloudOff, stringResource(R.string.fuel_failed), stringResource(R.string.retry)) { FuelWeb.reload() }
            }
        }
    }
}
