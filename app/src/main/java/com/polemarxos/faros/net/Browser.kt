package com.polemarxos.faros.net

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.polemarxos.faros.data.DebugLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * vrisko.gr is behind Akamai, which answers 403 to the phone's own HTTP client (it is not a browser).
 * So its pages are fetched by the phone's WebView (real Chromium): it opens one vrisko.gr page once,
 * lets the site's scripts run, and then uses fetch() from inside that page for every request.
 */
object Browser {
    private const val HOME = "https://www.vrisko.gr/efimeries-farmakeion/"
    private var app: Context? = null
    private var web: WebView? = null
    private var loaded = false
    private val lock = Mutex()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Pair<Int, String>>>()
    private val ids = AtomicInteger()
    /** Set once fetch() was refused on this phone: pages are then opened directly (see [visit]). */
    @Volatile private var visitOnly = false

    /** Off in unit tests (no WebView there): then the plain HTTP client is used. */
    val enabled get() = app != null && android.os.Build.FINGERPRINT != "robolectric"

    fun init(context: Context) { app = context.applicationContext }

    @Suppress("unused")
    private class Bridge {
        @JavascriptInterface
        fun done(id: Int, status: Int, body: String) { pending.remove(id)?.complete(status to body) }
    }

    /** Same Chrome version as the WebView, but a desktop one: vrisko.gr sends other pages to phones. */
    private fun desktopUa(default: String): String {
        val chrome = Regex("Chrome/[0-9.]+").find(default)?.value ?: "Chrome/131.0.0.0"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun open() {
        val done = CompletableDeferred<Int>()
        var status = 200
        withContext(Dispatchers.Main) {
            val w = web ?: WebView(app!!).also { v ->
                v.settings.javaScriptEnabled = true
                v.settings.domStorageEnabled = true
                v.settings.cacheMode = WebSettings.LOAD_DEFAULT
                v.settings.blockNetworkImage = true
                v.settings.userAgentString = desktopUa(v.settings.userAgentString)
                v.addJavascriptInterface(Bridge(), "FarosBridge")
                android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                web = v
                DebugLog.add("webview: ${v.settings.userAgentString.substringAfter("Chrome/").substringBefore(' ')}")
            }
            w.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { status = 200 }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) status = response.statusCode
                }
                override fun onPageFinished(view: WebView, url: String) { if (!done.isCompleted) done.complete(status) }
            }
            w.loadUrl(HOME)
        }
        val code = withTimeout(30_000) { done.await() }
        DebugLog.add("webview: opened vrisko.gr → $code")
        if (code != 200) throw IOException("vrisko.gr page HTTP $code")
        delay(600) // let the site's own scripts start (they set the cookies the CDN wants)
        loaded = true
    }

    /** Opens the vrisko.gr page early (at app start), so the first list does not wait for it. */
    suspend fun warmUp() {
        if (!enabled) return
        runCatching { lock.withLock { if (!loaded) open() } }.onFailure { DebugLog.error("webview warm-up", it) }
    }

    /** GET or POST [url] (on vrisko.gr) from inside the open page. Returns the body; throws on errors. */
    suspend fun request(url: String, post: Boolean = false): String {
        lock.withLock { if (!loaded) open() }
        if (visitOnly && !post) return lock.withLock { visit(url) }
        var result = send(url, post)
        if (result.first == 403) {
            // The cookies expired: open the page again and retry once.
            DebugLog.add("webview: 403, opening the page again")
            lock.withLock { loaded = false; open() }
            result = send(url, post)
        }
        if (result.first == 403 && !post) {
            // Some phones/networks: Akamai refuses fetch() from inside the page, but lets a normal page visit
            // through (the home page opens with 200). So open the page itself, like a browser tab, and read it.
            DebugLog.add("webview: fetch refused, opening the page itself")
            return lock.withLock { visit(url) }.also { visitOnly = true }
        }
        if (result.first != 200) throw IOException("HTTP ${result.first}")
        return result.second
    }

    /** Loads [url] as the page (top-level navigation) and returns its HTML. Call with [lock] held. */
    private suspend fun visit(url: String): String {
        val done = CompletableDeferred<Int>()
        var status = 200
        val t0 = System.currentTimeMillis()
        withContext(Dispatchers.Main) {
            web!!.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, u: String, favicon: Bitmap?) { status = 200 }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) status = response.statusCode
                }
                override fun onPageFinished(view: WebView, u: String) {
                    if (!done.isCompleted) done.complete(if (u.contains("/Blocked")) 451 else status)
                }
            }
            web!!.loadUrl(url)
        }
        val code = withTimeout(30_000) { done.await() }
        val html = if (code != 200) "" else {
            delay(300)
            val got = CompletableDeferred<String>()
            withContext(Dispatchers.Main) {
                web!!.evaluateJavascript("document.documentElement.outerHTML") { v ->
                    got.complete(runCatching { org.json.JSONTokener(v).nextValue() as? String }.getOrNull() ?: "")
                }
            }
            withTimeout(10_000) { got.await() }
        }
        DebugLog.add("${if (code == 200) "" else "✗ "}web page vrisko.gr${url.substringAfter("vrisko.gr").take(70)} → $code, ${html.length / 1024} KB, ${System.currentTimeMillis() - t0} ms")
        if (code != 200 || html.isEmpty()) throw IOException("HTTP $code")
        return html
    }

    private suspend fun send(url: String, post: Boolean): Pair<Int, String> {
        val id = ids.incrementAndGet()
        val wait = CompletableDeferred<Pair<Int, String>>()
        pending[id] = wait
        val t0 = System.currentTimeMillis()
        val js = """
            (function(){
              fetch(${JSONObject.quote(url)}, {method: ${if (post) "'POST'" else "'GET'"}, credentials: 'include',
                headers: ${if (post) "{'X-Requested-With':'XMLHttpRequest','Accept':'application/json, text/javascript, */*; q=0.01'}" else "{}"}})
              .then(function(r){ return r.text().then(function(t){ FarosBridge.done($id, r.url.indexOf('/Blocked') >= 0 ? 451 : r.status, t); }); })
              .catch(function(e){ FarosBridge.done($id, -1, String(e)); });
            })();
        """.trimIndent()
        withContext(Dispatchers.Main) { web!!.evaluateJavascript(js, null) }
        return try {
            withTimeout(30_000) { wait.await() }.also { (code, body) ->
                val short = url.substringAfter("vrisko.gr").take(70)
                DebugLog.add("${if (code == 200) "" else "✗ "}web ${if (post) "POST" else "GET"} vrisko.gr$short → $code, ${body.length / 1024} KB, ${System.currentTimeMillis() - t0} ms" +
                    if (code == -1) " ($body)" else "")
            }
        } finally {
            pending.remove(id)
        }
    }
}
