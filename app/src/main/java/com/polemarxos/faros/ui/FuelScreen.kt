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
                val ok = Repo.hasLocation(w.context)
                DebugLog.add("fuelGR asks for the location → ${if (ok) "given" else "no permission"}")
                callback.invoke(origin, ok, false)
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
                v.postDelayed({ if (view === v) fixHeight(v) }, 2500)
                v.postDelayed({ probe(v, "6 s") }, 6000)
                v.postDelayed({ probe(v, "15 s") }, 15000)
            }
        }
        DebugLog.add("fuelGR: opening the map · webview ${android.webkit.WebView.getCurrentWebViewPackage()?.versionName}")
        w.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface fun log(msg: String) = DebugLog.add("fuelGR ${msg.take(200)}")
        }, "FarosFuel")
        if (!robolectric) w.loadUrl(URL)
        view = w
        return w
    }

    private const val PROBE = "(function(){" +
        "function d(i){var e=document.getElementById(i);if(!e)return i+':-';var s=getComputedStyle(e);return i+':'+s.display+'/'+s.visibility+'/'+s.opacity}" +
        "var b=document.body,m=document.getElementById('map'),r=m?m.getBoundingClientRect():null;" +
        "var c=document.elementFromPoint(innerWidth/2,innerHeight/2);" +
        "return document.title+' | text '+(b?b.innerText.length:0)+' | leaflet '+(typeof L)+' | google '+(typeof google)" +
        "+' | view '+innerWidth+'x'+innerHeight+' | map '+(r?Math.round(r.width)+'x'+Math.round(r.height)+' @'+Math.round(r.top):'none')" +
        "+' | tiles '+document.querySelectorAll('.leaflet-tile-loaded').length+'/'+document.querySelectorAll('.leaflet-tile').length" +
        "+' | markers '+document.querySelectorAll('.leaflet-marker-icon').length" +
        "+' | centre '+(c?c.tagName+'#'+c.id+'.'+String(c.className).substring(0,40):'-')" +
        "+' | '+['loading','cookies_manager','help-modal','about-modal','play_store_modal','gasstation-list'].map(d).join(' ')" +
        "+' | bg '+(b?getComputedStyle(b).backgroundColor:'-')" +
        "+' | css '+Array.prototype.map.call(document.styleSheets,function(x){var n;try{n=x.cssRules.length}catch(e){n='x'}return (x.href||'inline').split('/').pop().split('?')[0]+':'+n}).join(',')" +
        "+' | site js '+(typeof toggleSideNav)+'/'+(typeof forceDownload)})()"

    /** The page's own rules for the map's height, so the Debug log shows why it is 0. */
    private const val RULES = "(function(){var out=[];for(var i=0;i<document.styleSheets.length;i++){var r;try{r=document.styleSheets[i].cssRules}catch(e){continue}" +
        "for(var j=0;j<r.length;j++){var t=r[j].cssText;if(/(^|[ ,])(html|body|\\.map_wrapper|\\.map|#map)[ ,{]/.test(t)&&/height|position|display/.test(t))out.push(t.substring(0,160))}}" +
        "var m=document.getElementById('map'),w=document.querySelector('.map_wrapper');" +
        "function h(e){return e?Math.round(e.getBoundingClientRect().height)+'/'+getComputedStyle(e).height:'-'}" +
        "return 'html '+h(document.documentElement)+' body '+h(document.body)+' wrapper '+h(w)+' map '+h(m)+' | vh var '+getComputedStyle(document.documentElement).getPropertyValue('--vh')+' | '+out.slice(0,6).join(' ;; ')})()"

    /** Step 1: tell the page its window size changed (it may have measured it as 0). Step 2: give the map the full height. */
    private const val NUDGE = "(function(){window.dispatchEvent(new Event('resize'));var m=document.getElementById('map');return m?Math.round(m.getBoundingClientRect().height):-1})()"
    private const val FILL = "(function(){var s=document.createElement('style');s.id='faros-fill';" +
        "s.textContent='html,body{height:100%!important;margin:0}.map_wrapper{height:100%!important;min-height:100%!important}#map{height:100%!important;min-height:100%!important}';" +
        "document.head.appendChild(s);window.dispatchEvent(new Event('resize'));var m=document.getElementById('map');return m?Math.round(m.getBoundingClientRect().height):-1})()"

    /** If the map has no height, fix it and log what helped. */
    private fun fixHeight(v: WebView) {
        v.evaluateJavascript(RULES) { r -> DebugLog.add("fuelGR layout: ${r.trim('"').replace("\\\"", "\"")}") }
        v.evaluateJavascript(NUDGE) { h1 ->
            if ((h1.toIntOrNull() ?: 0) > 50) { DebugLog.add("fuelGR: map height $h1 after a resize nudge"); return@evaluateJavascript }
            v.evaluateJavascript(FILL) { h2 -> DebugLog.add("fuelGR: map height $h1 after the nudge, $h2 after giving it the full height") }
        }
    }

    /** The site's own scripts define these; if they are missing, its files did not arrive. */
    private const val SITE_JS = "(function(){return (typeof toggleSideNav)+'/'+(typeof forceDownload)})()"
    /** What the server actually sends for the style file (a stylesheet, or a waiting page). */
    private const val CSS_PEEK = "(function(){fetch('./css/app.min.css?v=2.1.9',{credentials:'include'}).then(function(r){return r.text().then(function(t){FarosFuel.log('css file → '+r.status+' '+(r.headers.get('content-type')||'')+' '+t.length+' chars: '+t.substring(0,60).replace(/\\s+/g,' '))})}).catch(function(e){FarosFuel.log('css file → '+e)});return 1})()"

    /** What is on the page and what the WebView actually draws, for the Debug log. */
    private fun probe(v: WebView, label: String) {
        if (view !== v) return
        v.evaluateJavascript(PROBE) { r -> DebugLog.add("fuelGR page $label: ${r.trim('"')}") }
        if (label == "6 s") {
            v.evaluateJavascript(CSS_PEEK, null)
            v.evaluateJavascript(SITE_JS) { r ->
                // The page came but the site's own scripts did not: load it once more.
                if (r.contains("undefined") && !retried) {
                    retried = true
                    DebugLog.add("fuelGR: the site's scripts are missing ($r) → loading the page again")
                    v.reload()
                }
            }
        }
        runCatching {
            val w = v.width; val h = v.height
            if (w <= 0 || h <= 0) { DebugLog.add("fuelGR view $label: size ${w}x$h, shown ${v.isShown}"); return@runCatching }
            val bmp = Bitmap.createBitmap(w / 4, h / 4, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.scale(0.25f, 0.25f)
            v.draw(c)
            var white = 0; var total = 0
            for (y in 0 until bmp.height step 4) for (x in 0 until bmp.width step 4) {
                val p = bmp.getPixel(x, y); total++
                if ((p shr 16 and 0xff) > 245 && (p shr 8 and 0xff) > 245 && (p and 0xff) > 245) white++
            }
            bmp.recycle()
            DebugLog.add("fuelGR view $label: ${w}x$h, shown ${v.isShown}, alpha ${v.alpha}, layer ${v.layerType}, drawn white ${white * 100 / maxOf(total, 1)}%")
        }.onFailure { DebugLog.error("fuelGR view", it) }
    }

    private var retried = false
    private var notes = 0
    /** At most 40 lines per load, so a broken page does not fill the log. */
    private fun note(msg: String) { if (notes++ < 40) DebugLog.add(msg) }
    private fun short(u: Uri) = (u.host.orEmpty() + u.path.orEmpty()).take(90)

    fun reload() {
        notes = 0
        retried = false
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
