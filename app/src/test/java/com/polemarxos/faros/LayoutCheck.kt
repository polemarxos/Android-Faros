package com.polemarxos.faros

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Repo
import com.polemarxos.faros.ui.Actions
import com.polemarxos.faros.ui.AppScreen
import com.polemarxos.faros.ui.Tab
import com.polemarxos.faros.ui.UpdateState
import com.polemarxos.faros.ui.UpdateUi
import com.polemarxos.faros.update.Updater
import com.polemarxos.faros.widget.FarosWidget
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * GUI check: every screen and dialog at 320 dp wide with 130 % text, English + Greek, light + dark.
 * Run with  ./gradlew testDebugUnitTest -Pscreenshots --tests LayoutCheck  → PNGs in app/build/layout
 * Without -Pscreenshots it still composes every screen (catches crashes).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h1600dp-xhdpi")
class LayoutCheck {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun allScreens() {
        Geo.init(ApplicationProvider.getApplicationContext())
        val shot = Shooter(rule)
        Prefs.setForTest(Demo.settings)
        for (lang in listOf("el", "en")) for (dark in listOf(false, true)) {
            val tag = "$lang-${if (dark) "dark" else "light"}"
            for (tab in listOf(Tab.HOME, Tab.BEACHES)) {
                shot.show(lang, dark, 1.3f) { AppScreen(tab, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now, beaches = Demo.beaches) }
                shot.save("$lang-${if (dark) "dark" else "light"}-${tab.name.lowercase()}")
            }
            shot.show(lang, dark, 1.3f) { AppScreen(Tab.BEACHES, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now, beaches = Demo.beaches, beachOpen = Demo.beachList.first().id) }
            shot.save("$lang-${if (dark) "dark" else "light"}-beach")
            for (tab in listOf(Tab.PHARMACIES, Tab.HOSPITALS, Tab.FUEL, Tab.STRIKES, Tab.OUTAGES, Tab.SETTINGS)) {
                shot.show(lang, dark, 1.3f) { AppScreen(tab, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now) }
                shot.save("$tag-${tab.name.lowercase()}")
            }
            for ((i, t) in listOf(Tab.SNOW, Tab.CAMERAS).withIndex()) {
                shot.show(lang, dark, 1.3f) { AppScreen(t, {}, Demo.data, Demo.settings.copy(windyKey = if (i == 1 && dark) "" else "k".repeat(20)), Demo.status, Actions.None, Demo.now) }
                shot.save("$tag-${t.name.lowercase()}")
            }
            for (sub in 0..3) {
                shot.show(lang, dark, 1.3f) { AppScreen(listOf(Tab.WEATHER, Tab.QUAKES, Tab.FIRES, Tab.PREPARE)[sub], {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now) }
                shot.save("$tag-alerts-$sub")
            }
            shot.show(lang, dark, 1.3f) { AppScreen(Tab.GUIDE, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now, guideOpen = 0) }
            shot.save("$tag-guide")
            shot.show(lang, dark, 1.3f) { AppScreen(Tab.PHARMACIES, {}, Demo.empty, Demo.settings.copy(areas = emptyList(), contacts = emptyList()), Demo.status.copy(notifications = false), Actions.None, Demo.now) }
            shot.save("$tag-first-run")
            shot.show(lang, dark, 1.3f) { AppScreen(Tab.SETTINGS, {}, Demo.empty, Demo.settings.copy(contacts = emptyList()), Demo.status.copy(notifications = false), Actions.None, Demo.now) }
            shot.save("$tag-settings-first")
            shot.show(lang, dark, 1.3f) { AppScreen(Tab.PHARMACIES, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now, startSos = true) }
            shot.saveDialog("$tag-sos")
            com.polemarxos.faros.data.DebugLog.add("GET vrisko.gr/efimeries-farmakeion/patra/ → 200, 512 KB, 840 ms")
            com.polemarxos.faros.data.DebugLog.add("✗ GET vrisko.gr/efimeries-nosokomeion/athina/oles-oi-efimeries-nosokomeion/ → HTTP 403 (310 ms)")
            shot.show(lang, dark, 1.3f) { com.polemarxos.faros.ui.SettingsScreen(Demo.settings, Demo.status, Actions.None, startLog = true) }
            shot.saveDialog("$tag-debuglog")
            UpdateUi.state = UpdateState.Available(Updater.Release("1.1.0", "• Νέο widget\n• Πιο γρήγορη φόρτωση", "", 0))
            shot.show(lang, dark, 1.3f) { AppScreen(Tab.SETTINGS, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now) }
            shot.saveDialog("$tag-update")
            UpdateUi.state = null
        }
    }

    @Test fun map() {
        Geo.init(ApplicationProvider.getApplicationContext())
        val shot = Shooter(rule)
        for (dark in listOf(false, true)) {
            shot.show("el", dark, 1.3f) { AppScreen(Tab.MAP, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now, mapSheet = true) }
            shot.save("el-${if (dark) "dark" else "light"}-map")
            shot.saveDialog("el-${if (dark) "dark" else "light"}-map-layers")
            shot.show("el", dark, 1.3f) { AppScreen(Tab.MAP, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now, focus = com.polemarxos.faros.ui.MapFocus(com.polemarxos.faros.ui.Layer.OUTAGES, 37.97, 23.73, 13.0)) }
            shot.save("el-${if (dark) "dark" else "light"}-map-outages")
        }
    }

    @Test fun widget() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Geo.init(ctx)
        val out = File(System.getProperty("outDir") ?: ".", "app/build/layout").apply { mkdirs() }
        for ((name, data) in listOf("widget" to Demo.data, "widget-empty" to Demo.empty)) {
            for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                Repo.setForTest(data)
                Prefs.setForTest(Demo.settings.copy(lastLat = Double.NaN, lastLon = Double.NaN))
                val v = FarosWidget.views(ctx, Demo.now).apply(ctx, FrameLayout(ctx))
                val w = (300 * ctx.resources.displayMetrics.density).toInt()
                val h = (120 * ctx.resources.displayMetrics.density).toInt()
                v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                v.layout(0, 0, w, h)
                if (System.getProperty("screenshots") == "true") {
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    v.draw(Canvas(bmp))
                    File(out, "$name-${if (dark) "dark" else "light"}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        }
    }
}
