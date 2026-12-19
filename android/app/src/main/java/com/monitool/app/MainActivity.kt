package com.monitool.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monitool.app.data.ConnState
import com.monitool.app.data.Feature
import androidx.compose.foundation.layout.fillMaxSize
import com.monitool.app.ui.BackgroundLayer
import com.monitool.app.ui.Skins
import com.monitool.app.ui.C
import com.monitool.app.ui.ConnectScreen
import com.monitool.app.ui.HomeScreen
import com.monitool.app.ui.WidgetEnv
import com.monitool.app.ui.SensorsScreen
import com.monitool.app.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // the phone's language may have changed while we were away ("" = follow it)
        com.monitool.app.i18n.I18n.lang = com.monitool.app.i18n.Lang.resolve(vm.prefs.settings.value.lang)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = C.cpu)) {
                val bg by vm.background.collectAsStateWithLifecycle()
                val st by vm.effectiveSettings.collectAsStateWithLifecycle()
                val conf = androidx.compose.ui.platform.LocalConfiguration.current
                androidx.compose.runtime.LaunchedEffect(conf.orientation) {
                    vm.setPortrait(conf.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                }
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    BackgroundLayer(bg, Skins.of(st.skin), st.bgBlur, st.bgDim)
                    App(vm)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    /** On a page with the PC volume widget, the phone's volume keys turn the PC's volume. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val k = event.keyCode
        if (vm.screen.value == Screen.Dashboard && vm.volumePage.value && vm.client.deck.value?.allow == true &&
            (k == android.view.KeyEvent.KEYCODE_VOLUME_UP || k == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) vm.volumeStep(k == android.view.KeyEvent.KEYCODE_VOLUME_UP)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * While the dashboard is open, Wi-Fi stays out of power save: otherwise Android holds packets and sends them
     * in bursts every ~100 ms, and the trackpad moves the PC's pointer in jerks. Released when the app is hidden.
     */
    private val wifiLock by lazy {
        val wm = applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager
        @Suppress("DEPRECATION")
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            else android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wm.createWifiLock(mode, "MoniTool:dashboard").apply { setReferenceCounted(false) }
    }
    private var onDashboard = false

    private fun syncWifiLock() = runCatching {
        val want = onDashboard && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        if (want && !wifiLock.isHeld) wifiLock.acquire() else if (!want && wifiLock.isHeld) wifiLock.release()
    }

    override fun onStart() {
        super.onStart()
        syncWifiLock()
    }

    override fun onStop() {
        super.onStop()
        if (wifiLock.isHeld) wifiLock.release()
    }

    /** Burn-in protection: the dashboard asks for the lowest backlight while nobody touches it. */
    fun dimScreen(on: Boolean) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (on) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    /** Full screen + keep-awake only while the dashboard is visible. */
    fun dashboardMode(on: Boolean, keepOn: Boolean) {
        onDashboard = on
        syncWifiLock()
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            ctl.show(WindowInsetsCompat.Type.systemBars())
        }
        if (on && keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
private fun App(vm: AppViewModel) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val state by vm.client.state.collectAsStateWithLifecycle()
    val snap by vm.client.snapshot.collectAsStateWithLifecycle()
    val hist by vm.client.history.collectAsStateWithLifecycle()
    val rtt by vm.client.rtt.collectAsStateWithLifecycle()
    val settings by vm.prefs.settings.collectAsStateWithLifecycle()
    val pcs by vm.prefs.pcs.collectAsStateWithLifecycle()
    val found by vm.found.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val isPro by vm.pro.isPro.collectAsStateWithLifecycle()
    val unlocked by vm.pro.unlocked.collectAsStateWithLifecycle()
    val effective by vm.effectiveSettings.collectAsStateWithLifecycle()
    val showPro by vm.showPro.collectAsStateWithLifecycle()
    val activity = androidx.compose.ui.platform.LocalContext.current as MainActivity

    DisposableEffect(screen, settings.keepScreenOn) {
        activity.dashboardMode(screen == Screen.Dashboard, settings.keepScreenOn)
        onDispose { }
    }

    // pairing failure → back to the connect screen with the error shown
    val failed = state as? ConnState.Failed
    androidx.compose.runtime.LaunchedEffect(failed) {
        if (failed?.needsPairing == true) vm.go(Screen.Connect)
    }

    val update by vm.update.collectAsStateWithLifecycle()
    update?.let { com.monitool.app.ui.UpdateDialog(it, onUpdate = vm::startUpdate, onLater = vm::dismissUpdate) }

    if (showPro) {
        val price by (vm.store?.price ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsStateWithLifecycle()
        com.monitool.app.ui.ProDialog(isPro, price, onBuy = { vm.buyPro(activity) }, onRestore = { vm.store?.restore() }, onDismiss = vm::closePro)
    }

    when (screen) {
        Screen.Connect -> ConnectScreen(
            saved = pcs, found = found, scanning = scanning, lastError = failed,
            onScan = vm::scan, onOpen = vm::open, onForget = vm::forget,
            onPair = vm::pair, onPairManual = vm::pairManual, onDemo = vm::demo,
        )
        Screen.Dashboard -> {
            BackHandler { vm.leave() }
            val deck by vm.client.deck.collectAsStateWithLifecycle()
            val layout by vm.prefs.layout.collectAsStateWithLifecycle()
            val env = WidgetEnv(state, snap, hist, rtt, effective, deck, vm::image, vm.client::cmd,
                onVolume = { v -> vm.client.optimisticVolume(v); vm.client.cmd("vol", "v" to v) },
                locked = { t -> !unlocked && !vm.pro.has(t) }, onPro = vm::openPro)
            HomeScreen(env, layout, vm::updateLayout,
                onSensors = { vm.go(Screen.Sensors) }, onSettings = { vm.go(Screen.Settings) }, onLeave = vm::leave,
                onPage = vm::onPage)
        }
        Screen.Sensors -> {
            BackHandler { vm.go(Screen.Dashboard) }
            SensorsScreen(snap, effective, locked = !unlocked && !vm.pro.has(Feature.ALL_SENSORS), onPro = vm::openPro) { vm.go(Screen.Dashboard) }
        }
        Screen.Settings -> {
            BackHandler { vm.go(Screen.Dashboard) }
            val checking by vm.checking.collectAsStateWithLifecycle()
            SettingsScreen(settings, unlocked, isPro, vm.pro.paywall, onPro = vm::openPro, checking = checking, onCheckUpdate = { vm.checkUpdate(manual = true) },
                onRate = vm::setRate, onChange = vm.prefs::updateSettings,
                onPickImage = vm::setCustomBackground) { vm.go(Screen.Dashboard) }
        }
    }
}
