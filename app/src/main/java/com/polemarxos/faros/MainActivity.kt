package com.polemarxos.faros

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.polemarxos.faros.data.Area
import com.polemarxos.faros.data.Contact
import com.polemarxos.faros.data.Prefs
import com.polemarxos.faros.data.Repo
import com.polemarxos.faros.net.Sources
import com.polemarxos.faros.ui.Actions
import com.polemarxos.faros.ui.AppScreen
import com.polemarxos.faros.ui.FarosTheme
import com.polemarxos.faros.ui.Layer
import com.polemarxos.faros.ui.MapFocus
import com.polemarxos.faros.ui.Status
import com.polemarxos.faros.ui.Tab
import com.polemarxos.faros.ui.Texts
import com.polemarxos.faros.ui.UpdateState
import com.polemarxos.faros.ui.UpdateUi
import com.polemarxos.faros.data.DebugLog
import com.polemarxos.faros.update.Updater
import com.polemarxos.faros.widget.FarosWidget
import com.polemarxos.faros.work.CheckWorker
import com.polemarxos.faros.work.Checker
import com.polemarxos.faros.work.Push
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity(), Actions {

    private var tab by mutableStateOf(Tab.HOME)
    private var beachOpen by mutableStateOf<String?>(null)
    private var focus by mutableStateOf<MapFocus?>(null)
    private var status by mutableStateOf(Status())
    private var now by mutableLongStateOf(System.currentTimeMillis())
    private val snackbar = SnackbarHostState()
    private var loadJob: Job? = null
    private var imOkAfterPick = false

    private val locationLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshStatus()
        askLocationFirstTime()
    }
    private val contactLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@registerForActivityResult
        runCatching {
            contentResolver.query(
                uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0).orEmpty()
                    val number = c.getString(1).orEmpty().replace(" ", "").replace("-", "")
                    if (number.isNotBlank()) Prefs.update { s -> s.copy(contacts = (s.contacts + Contact(name.ifBlank { number }, number)).distinctBy { it.number }) }
                }
            }
        }
        if (imOkAfterPick) { imOkAfterPick = false; if (Prefs.current().contacts.isNotEmpty()) imOk() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        UpdateUi.onDownload = { downloadUpdate(it) }
        savedInstanceState?.getString("tab")?.let { t -> runCatching { tab = Tab.valueOf(t) } }

        setContent {
            val settings by Prefs.settings.collectAsState()
            val data by Repo.data.collectAsState()
            val beaches by com.polemarxos.faros.beach.BeachRepo.data.collectAsState()
            val beachSettings by com.polemarxos.faros.beach.BeachPrefs.settings.collectAsState()
            LaunchedEffect(Unit) {
                while (true) { delay(30_000); now = System.currentTimeMillis() }
            }
            FarosTheme(settings.theme, settings.dynamicColor) {
                AppScreen(
                    tab, {
                        if (it != Tab.BEACHES) beachOpen = null
                        // The Map tile always opens the map where the user is now (not where an earlier "on map" left it).
                        if (it == Tab.MAP) focus = null
                        tab = it
                    }, data, settings, status, this, now, focus, snackbar,
                    beaches = beaches, beachSettings = beachSettings, beachOpen = beachOpen,
                )
            }
        }
        CheckWorker.schedule(this)
        Repo.showSaved()
        com.polemarxos.faros.beach.BeachRepo.load(this)
        // Follow the right Firebase topics whenever the alert settings change.
        lifecycleScope.launch { Prefs.settings.collect { Push.sync(this@MainActivity) } }
        // Another earthquake source chosen in Settings: load the list again from it.
        lifecycleScope.launch {
            var last: String? = null
            Prefs.settings.collect { st ->
                if (last != null && last != st.quakeSource) com.polemarxos.faros.data.Repo.refreshQuakes()
                last = st.quakeSource
            }
        }
        refreshStatus()
        if (savedInstanceState == null) firstAsk()
        refresh()
        handle(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab.name)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        now = System.currentTimeMillis()
        autoCheckUpdate()
        refreshStatus()
        val d = Repo.data.value
        // Coming back after a while: refresh the lists.
        if (System.currentTimeMillis() - d.pharmacies.time > 10 * 60_000 && loadJob?.isActive != true && d.pharmacies.time > 0) refresh()
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            ACTION_SHOW -> {
                val layer = when (intent.getStringExtra(EXTRA_TARGET)) {
                    TARGET_QUAKE -> Layer.QUAKES
                    TARGET_FIRE -> Layer.FIRES
                    TARGET_WEATHER -> Layer.WEATHER
                    TARGET_OUTAGE -> Layer.OUTAGES
                    else -> Layer.PHARMACIES
                }
                val zoom = when (layer) { Layer.WEATHER -> 6.5; Layer.QUAKES -> 8.5; Layer.OUTAGES -> 15.0; else -> 12.0 }
                showOnMap(MapFocus(layer, intent.getDoubleExtra(EXTRA_LAT, 38.4), intent.getDoubleExtra(EXTRA_LON, 23.8), zoom))
            }
            ACTION_IM_OK -> imOk()
            ACTION_PHARMACIES -> tab = Tab.PHARMACIES
            ACTION_STRIKES -> tab = Tab.STRIKES
            ACTION_OUTAGES -> tab = Tab.OUTAGES
            else -> return
        }
        intent.action = null
    }

    private fun refreshStatus() {
        status = Status(
            notifications = Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            language = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-'),
            version = BuildConfig.VERSION_NAME,
            xiaomi = Build.MANUFACTURER.equals("Xiaomi", true) || Build.BRAND.equals("Redmi", true) || Build.BRAND.equals("POCO", true),
            push = if (Push.available(this)) Push.followed(this).size else -1,
        )
    }

    /** First start: notifications first (the alerts are the point), then location. */
    private fun firstAsk() {
        if (Build.VERSION.SDK_INT >= 33 && !status.notifications) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else askLocationFirstTime()
    }

    private fun askLocationFirstTime() {
        if (!Repo.hasLocation(this)) askLocation()
    }

    // ---------------- Actions ----------------

    private var lastRefresh = 0L

    override fun refresh() {
        // A second refresh a few seconds after the first (start + resume, after an update) only doubles the requests.
        val t = System.currentTimeMillis()
        if (loadJob?.isActive == true && t - lastRefresh < 10_000) { com.polemarxos.faros.data.DebugLog.add("refresh: skipped, one is running"); return }
        lastRefresh = t
        loadJob?.cancel()
        com.polemarxos.faros.data.DebugLog.add("refresh · location permission ${Repo.hasLocation(this)} · notifications ${status.notifications}")
        loadJob = lifecycleScope.launch {
            val greek = Texts.isGreek(this@MainActivity)
            val hazards = listOf(
                launch { Repo.refreshQuakes() },
                launch { Repo.refreshWarnings(greek) },
                launch { Repo.refreshFires() },
                launch { Repo.refreshStrikes() },
                launch { Repo.refreshSnow() },
                launch { Repo.refreshLiveCams() },
                launch { Repo.refreshWebcams(Prefs.current().windyKey) },
            )
            launch { com.polemarxos.faros.net.Browser.warmUp() }
            // Beaches: the list once a day; wind and sea only while the beaches are on screen (beachWeather()).
            launch { com.polemarxos.faros.data.PharmacyAreas.sync(this@MainActivity) }
            launch { com.polemarxos.faros.beach.BeachRepo.syncBeaches(); if (tab == Tab.BEACHES) com.polemarxos.faros.beach.BeachRepo.refreshWeather() }
            // Start the lists with the last known place right away; look again if the fresh fix is far from it.
            val quick = Repo.data.value.loc ?: Prefs.current().last
            val lists = if (quick != null && Repo.hasLocation(this@MainActivity)) listOf(
                launch { Repo.refreshHospitals(this@MainActivity, quick) },
                launch { Repo.refreshPharmacies(this@MainActivity, quick) },
            ) else emptyList()
            val loc = Repo.locate(this@MainActivity)
            launch { Repo.refreshOutages(this@MainActivity) }
            Push.sync(this@MainActivity)
            val moved = quick == null || loc == null || com.polemarxos.faros.data.Geo.km(quick, loc.lat, loc.lon) > 1.5
            if (moved || lists.isEmpty()) launch { Repo.refreshHospitals(this@MainActivity, loc) }
            launch {
                hazards.forEach { it.join() }
                val d = Repo.data.value
                runCatching {
                    Checker.run(
                        this@MainActivity,
                        d.quakes.items.takeIf { !d.quakes.error },
                        d.fires.items.takeIf { !d.fires.error },
                        d.warnings.items.takeIf { !d.warnings.error },
                    )
                }
                FarosWidget.updateAll(this@MainActivity)
            }
            if (moved || lists.isEmpty()) Repo.refreshPharmacies(this@MainActivity, loc) else lists.forEach { it.join() }
            FarosWidget.updateAll(this@MainActivity)
        }
    }

    override fun askLocation() {
        locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    override fun call(number: String) {
        openSafely(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number.filter { it.isDigit() || it == '+' })))
    }

    override fun navigate(lat: Double, lon: Double, label: String) {
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$lat,$lon")).setPackage("com.google.android.apps.maps")
        if (!openSafely(nav)) openSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$lat,$lon")))
    }

    override fun navigateTo(address: String) {
        val q = Uri.encode(address)
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q")).setPackage("com.google.android.apps.maps")
        if (!openSafely(nav)) openSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$q")))
    }

    // ---- beaches
    override fun beachWeather() { lifecycleScope.launch { com.polemarxos.faros.beach.BeachRepo.refreshWeather() } }

    override fun open(b: com.polemarxos.faros.beach.Beach?) {
        beachOpen = b?.id
        if (b != null) tab = Tab.BEACHES
    }

    override fun navigate(b: com.polemarxos.faros.beach.Beach) = navigate(b.lat, b.lon, b.el)

    override fun showOnMap(b: com.polemarxos.faros.beach.Beach) = showOnMap(MapFocus(Layer.BEACHES, b.lat, b.lon, 13.0))

    override fun showBeachesOnMap() {
        val me = Repo.data.value.loc
        showOnMap(MapFocus(Layer.BEACHES, me?.lat ?: 38.4, me?.lon ?: 24.0, if (me != null) 10.0 else 6.5))
    }

    override fun showOnMap(focus: MapFocus) {
        this.focus = focus
        tab = Tab.MAP
    }

    override suspend fun searchAreas(query: String): List<Area> = Sources.searchAreas(query)

    override fun addArea(area: Area) {
        Prefs.update { it.copy(areas = (it.areas + area).distinctBy { a -> a.slug }) }
        lifecycleScope.launch { Repo.refreshPharmacies(this@MainActivity, Repo.data.value.loc) }
    }

    override fun removeArea(area: Area) {
        Prefs.update { it.copy(areas = it.areas.filter { a -> a.slug != area.slug }) }
        lifecycleScope.launch { Repo.refreshPharmacies(this@MainActivity, Repo.data.value.loc) }
    }

    override fun imOk() {
        val s = Prefs.current()
        if (s.contacts.isEmpty()) {
            Toast.makeText(this, R.string.no_contacts, Toast.LENGTH_LONG).show()
            imOkAfterPick = true
            pickContact()
            return
        }
        val loc = Repo.data.value.loc ?: s.last
        val body = getString(R.string.im_ok_sms) + (loc?.let { "\n" + getString(R.string.im_ok_where, Texts.mapsLink(it.lat, it.lon)) } ?: "")
        val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + s.contacts.joinToString(";") { it.number })).putExtra("sms_body", body)
        if (!openSafely(sms)) {
            openSafely(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), getString(R.string.im_ok)))
        }
    }

    override fun pickContact() {
        try {
            contactLauncher.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.no_contacts_app, Toast.LENGTH_SHORT).show()
        }
    }

    override fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !status.notifications) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else openSafely(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    override fun openUrl(url: String) {
        openSafely(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    override fun setLanguage(tag: String) {
        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
    }

    override fun openBatterySettings() {
        val xiaomi = Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
        if (!openSafely(xiaomi)) openSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    override fun checkUpdate() {
        UpdateUi.state = UpdateState.Checking
        lifecycleScope.launch {
            UpdateUi.state = try {
                Updater.check()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Every time Faros is opened or brought back (at most once an hour), quietly: the update window
     * shows up only when GitHub has a newer Faros. A failed check is tried again next time.
     */
    private fun autoCheckUpdate() {
        if (Build.FINGERPRINT == "robolectric") return
        val p = getSharedPreferences("update", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - p.getLong("lastCheck", 0) < 60 * 60 * 1000L) return
        lifecycleScope.launch {
            val result = runCatching { Updater.check() }
            result.onFailure { DebugLog.add("update check failed: ${it.message ?: it.javaClass.simpleName}") }
            if (result.isFailure) return@launch
            val release = result.getOrNull()
            p.edit().putLong("lastCheck", now).apply()
            DebugLog.add("update check: ${release?.let { "new version ${it.version}" } ?: "up to date (${BuildConfig.VERSION_NAME})"}")
            if (release != null && UpdateUi.state == null) UpdateUi.state = UpdateState.Available(release)
        }
    }

    private fun downloadUpdate(release: Updater.Release) {
        if (!Updater.canInstall(this)) {
            openSafely(Updater.allowInstallIntent(this))
            return
        }
        UpdateUi.state = UpdateState.Downloading(0f)
        lifecycleScope.launch {
            try {
                val apk = Updater.download(this@MainActivity, release) { UpdateUi.state = UpdateState.Downloading(it) }
                UpdateUi.state = null
                Updater.install(this@MainActivity, apk)
            } catch (e: Exception) {
                UpdateUi.state = UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    override fun openGitHub() {
        openSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.REPO}")))
    }

    private fun openSafely(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val ACTION_SHOW = "com.polemarxos.faros.SHOW"
        const val ACTION_IM_OK = "com.polemarxos.faros.IM_OK"
        const val ACTION_PHARMACIES = "com.polemarxos.faros.PHARMACIES"
        const val ACTION_STRIKES = "com.polemarxos.faros.STRIKES"
        const val ACTION_OUTAGES = "com.polemarxos.faros.OUTAGES"
        const val EXTRA_TARGET = "target"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val TARGET_QUAKE = "quake"
        const val TARGET_FIRE = "fire"
        const val TARGET_WEATHER = "weather"
        const val TARGET_OUTAGE = "outage"
    }
}
