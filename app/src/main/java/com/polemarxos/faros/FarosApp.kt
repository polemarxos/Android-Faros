package com.polemarxos.faros

import android.app.Application
import com.polemarxos.faros.data.Cache
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.work.Alerts
import org.osmdroid.config.Configuration

class FarosApp : Application() {
    override fun onCreate() {
        runCatching { com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext) }
        super.onCreate()
        com.polemarxos.faros.data.DebugLog.init(this, BuildConfig.VERSION_NAME)
        com.polemarxos.faros.net.Browser.init(this)
        Prefs.init(this)
        Cache.init(this)
        Geo.init(this)
        Alerts.channels(this)
        Configuration.getInstance().apply {
            userAgentValue = "Faros/${BuildConfig.VERSION_NAME} (com.polemarxos.faros)"
            osmdroidBasePath = filesDir.resolve("osmdroid")
            osmdroidTileCache = cacheDir.resolve("tiles")
        }
    }
}
