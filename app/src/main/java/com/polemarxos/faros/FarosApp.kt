package com.polemarxos.faros

import android.app.Application
import com.polemarxos.faros.data.Cache
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.work.Alerts
import org.osmdroid.config.Configuration

class FarosApp : Application() {
    override fun onCreate() {
        super.onCreate()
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
