package com.polemarxos.faros

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.polemarxos.faros.data.Geo
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.ui.Actions
import com.polemarxos.faros.ui.AppScreen
import com.polemarxos.faros.ui.Tab
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** README / store pictures: 1 Pharmacies, 2 Hospitals, 3 Alerts (Greek) → store/screenshots, and the icon. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class StoreScreenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun store() {
        if (System.getProperty("screenshots") != "true") return
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Geo.init(ctx)
        val root = File(System.getProperty("outDir") ?: ".")
        val shot = Shooter(rule)
        shot.outDir = File(root, "store/screenshots").apply { mkdirs() }
        Prefs.setForTest(Demo.settings)
        listOf(Tab.PHARMACIES, Tab.HOSPITALS, Tab.WEATHER, Tab.QUAKES, Tab.STRIKES, Tab.FIRES, Tab.CAMERAS).forEachIndexed { i, tab ->
            shot.show("el", false, 1f) { AppScreen(tab, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now) }
            shot.save("${i + 1}")
        }
        // 8 Home, 9 Beaches
        listOf(Tab.HOME, Tab.BEACHES).forEachIndexed { i, tab ->
            shot.show("el", false, 1f) { AppScreen(tab, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now, beaches = Demo.beaches) }
            shot.save("${i + 8}")
        }
        // 10 Power / water cuts
        shot.show("el", false, 1f) { AppScreen(Tab.OUTAGES, {}, Demo.data, Demo.settings, Demo.status, Actions.None, Demo.now) }
        shot.save("10")
        val icon = ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher)!!
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, 512, 512)
        icon.draw(Canvas(bmp))
        File(root, "store/icon-512.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(root, "docs").mkdirs()
        File(root, "store/icon-512.png").copyTo(File(root, "docs/icon.png"), overwrite = true)
    }
}
