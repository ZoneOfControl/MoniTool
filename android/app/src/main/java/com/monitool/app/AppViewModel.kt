package com.monitool.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.monitool.app.data.AGENT_PORT
import com.monitool.app.data.AgentClient
import com.monitool.app.data.FoundPc
import com.monitool.app.data.Prefs
import com.monitool.app.data.Pro
import com.monitool.app.data.SavedPc
import com.monitool.app.data.discoverPcs
import android.net.Uri
import com.monitool.app.data.BgMode
import com.monitool.app.data.ConnState
import com.monitool.app.data.Foreground
import com.monitool.app.data.ImageRepo
import com.monitool.app.ui.BgImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.monitool.app.i18n.S

enum class Screen { Connect, Dashboard, Sensors, Settings }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val pro = Pro(app, BuildConfig.DEBUG, BuildConfig.PAYWALL)
    /** Google Play Billing in the play build; null in the GitHub build. */
    val store = com.monitool.app.data.createStore(app) { owned -> pro.setPro(owned) }

    /** The Pro sheet: shown from a locked feature or from Settings. */
    private val _showPro = MutableStateFlow(false)
    val showPro: StateFlow<Boolean> = _showPro
    fun openPro() { if (pro.paywall) { _showPro.value = true; store?.restore() } }
    fun closePro() { _showPro.value = false }

    fun buyPro(activity: android.app.Activity) {
        if (store?.buy(activity) != true) toast(S.storeUnavailable)
    }

    /** Settings with locked choices replaced by free ones: what the dashboard and the agent use. */
    val effectiveSettings: StateFlow<com.monitool.app.data.Settings> =
        combine(prefs.settings, pro.unlocked) { s, _ -> pro.effective(s) }
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, pro.effective(prefs.settings.value))
    val client = AgentClient(viewModelScope) { pc ->
        prefs.savePc(pc)
        prefs.lastPcId = pc.id
    }

    private val _screen = MutableStateFlow(Screen.Connect)
    val screen: StateFlow<Screen> = _screen

    private val _found = MutableStateFlow<List<FoundPc>>(emptyList())
    val found: StateFlow<List<FoundPc>> = _found

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    val images = ImageRepo(app)
    private val _bg = MutableStateFlow<BgImage?>(null)
    val background: StateFlow<BgImage?> = _bg
    private val portrait = MutableStateFlow(true)
    fun setPortrait(v: Boolean) { portrait.value = v }

    /** Last game art seen, kept for a while after the game leaves the foreground (alt-tab, menus). */
    private var stickyGame: Pair<Foreground, Long>? = null

    private data class Target(val id: String, val icon: Boolean)

    private fun pickArt(fg: Foreground, portrait: Boolean): Target? {
        val id = (if (!fg.icon && portrait) fg.artP ?: fg.art else fg.art ?: fg.artP) ?: return null
        return Target(id, fg.icon)
    }

    private fun target(mode: BgMode, customVer: Int, wall: String?, fg: Foreground?, portrait: Boolean): Target? {
        val now = System.currentTimeMillis()
        val wallT = wall?.let { Target(it, false) }
        return when (mode) {
            BgMode.SKIN -> null
            BgMode.CUSTOM -> Target("custom:$customVer", false)
            BgMode.PC_WALLPAPER -> wallT
            BgMode.GAME -> {
                if (fg?.isGame == true && fg.art != null) stickyGame = fg to now
                val g = stickyGame?.takeIf { now - it.second < 120_000 }?.first
                g?.let { pickArt(it, portrait) } ?: wallT
            }
            BgMode.FULLSCREEN -> {
                if (fg != null && (fg.full || fg.isGame) && fg.art != null) stickyGame = fg to now
                val g = stickyGame?.takeIf { now - it.second < 15_000 }?.first
                g?.let { pickArt(it, portrait) } ?: wallT
            }
        }
    }

    private fun startBackgroundLoop() = viewModelScope.launch {
        combine(
            client.snapshot.map { it?.wall to it?.fg }.distinctUntilChanged(),
            effectiveSettings.map { it.bgMode to it.customBgVersion }.distinctUntilChanged(),
            portrait,
            client.state,
            kotlinx.coroutines.flow.flow { while (true) { emit(Unit); kotlinx.coroutines.delay(5000) } }, // expire sticky game art
        ) { (wall, fg), (mode, ver), port, st, _ ->
            Triple(target(mode, ver, wall, fg, port), (st as? ConnState.Connected)?.pc, mode)
        }.distinctUntilChanged().collectLatest { (t, pc, mode) ->
            when {
                t == null && mode == BgMode.SKIN -> _bg.value = null
                t == null -> Unit // no data yet: keep whatever is shown
                t.id.startsWith("custom:") -> _bg.value = images.custom(prefs.settings.value.customBgVersion)?.let { BgImage(t.id, it, false) }
                _bg.value?.key == t.id -> Unit
                pc != null && pc.id != com.monitool.app.data.Demo.ID -> images.get(pc, t.id)?.let { _bg.value = BgImage(t.id, it, t.icon) }
            }
        }
    }

    /** An image from the connected PC (album art, app icons), cached by id. */
    suspend fun image(id: String): android.graphics.Bitmap? {
        val pc = (client.state.value as? ConnState.Connected)?.pc ?: return null
        if (pc.id == com.monitool.app.data.Demo.ID) return null
        return images.get(pc, id)
    }

    fun setCustomBackground(uri: Uri) = viewModelScope.launch {
        if (images.saveCustom(uri)) prefs.updateSettings { it.copy(bgMode = BgMode.CUSTOM, customBgVersion = it.customBgVersion + 1) }
    }

    init {
        // the chosen language; Compose texts read it and redraw when it changes
        viewModelScope.launch { prefs.settings.collect { com.monitool.app.i18n.I18n.lang = com.monitool.app.i18n.Lang.resolve(it.lang) } }
        startBackgroundLoop()
        store?.start()
        // the agent sends at the effective rate: back to 1 s if Pro goes away (refund, demo left)
        viewModelScope.launch { effectiveSettings.map { it.rateMs }.distinctUntilChanged().collect { client.setRate(it) } }
        // the demo PC shows every Pro feature
        viewModelScope.launch { client.state.collect { st -> pro.setDemo((st as? ConnState.Connected)?.pc?.id == com.monitool.app.data.Demo.ID) } }
        val last = prefs.pcs.value.firstOrNull { it.id == prefs.lastPcId }
        if (last != null && prefs.settings.value.autoConnect) open(last)
        scan()
        if (BuildConfig.SELF_UPDATE) {
            com.monitool.app.data.Updater.cleanup(app)
            viewModelScope.launch {
                kotlinx.coroutines.delay(3_000) // let the connection come up first
                while (true) {
                    if (prefs.settings.value.checkUpdates) checkUpdate()
                    kotlinx.coroutines.delay(6 * 3600_000L)
                }
            }
        }
    }

    fun go(s: Screen) {
        _screen.value = s
        client.setSensors(s == Screen.Sensors)
        syncDeck()
    }

    /** Remote state is streamed only while the home screen is open and some page has a remote widget. */
    private fun syncDeck() = client.setDeck(_screen.value == Screen.Dashboard && prefs.layout.value.usesDeck())

    fun updateLayout(f: (com.monitool.app.data.Layout) -> com.monitool.app.data.Layout) {
        prefs.updateLayout(f)
        syncDeck()
    }

    /** True while the visible page has the PC volume widget: then the phone's volume keys drive the PC. */
    private val _volumePage = MutableStateFlow(false)
    val volumePage: StateFlow<Boolean> = _volumePage
    fun onPage(p: com.monitool.app.data.Page?) {
        _volumePage.value = p?.widgets?.any { it.type == com.monitool.app.data.WidgetType.VOLUME } == true
    }

    /* ---- self-update (GitHub build) ---- */

    sealed interface Update {
        val release: com.monitool.app.data.Release
        data class Available(override val release: com.monitool.app.data.Release) : Update
        data class Downloading(override val release: com.monitool.app.data.Release, val progress: Float) : Update
        data class Ready(override val release: com.monitool.app.data.Release, val file: java.io.File) : Update
        data class Failed(override val release: com.monitool.app.data.Release, val message: String) : Update
    }

    /** What the update dialog shows; null = no dialog. */
    private val _update = MutableStateFlow<Update?>(null)
    val update: StateFlow<Update?> = _update
    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking
    private val dismissed = mutableSetOf<String>()
    private var downloadJob: kotlinx.coroutines.Job? = null

    /** [manual] from Settings: shows the dialog even for a version put off earlier and reports "up to date". */
    fun checkUpdate(manual: Boolean = false) {
        if (!BuildConfig.SELF_UPDATE || _checking.value || _update.value is Update.Downloading) return
        viewModelScope.launch {
            _checking.value = true
            val r = com.monitool.app.data.Updater.latest()
            _checking.value = false
            when {
                r == null -> if (manual) toast(S.noGithub)
                !com.monitool.app.data.Updater.isNewer(r.version, BuildConfig.VERSION_NAME) ->
                    if (manual) toast(S.upToDate(BuildConfig.VERSION_NAME))
                manual || r.version !in dismissed -> if (_update.value?.release?.version != r.version) _update.value = Update.Available(r)
            }
        }
    }

    /** "Update" in the dialog: download, then the system installer. */
    fun startUpdate() {
        val u = _update.value ?: return
        val app = getApplication<Application>()
        if (u is Update.Ready) { install(u.file); return }
        if (u is Update.Downloading) return
        downloadJob = viewModelScope.launch {
            _update.value = Update.Downloading(u.release, 0f)
            runCatching {
                com.monitool.app.data.Updater.download(app, u.release) { p ->
                    val cur = _update.value
                    if (cur is Update.Downloading && p - cur.progress >= 0.01f) _update.value = cur.copy(progress = p)
                }
            }.onSuccess { f ->
                _update.value = Update.Ready(u.release, f)
                install(f)
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) return@launch
                _update.value = Update.Failed(u.release, S.downloadFailed(e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun install(f: java.io.File) {
        val app = getApplication<Application>()
        if (!com.monitool.app.data.Updater.canInstall(app)) {
            toast(S.allowSource)
            installWhenAllowed = true
            com.monitool.app.data.Updater.askInstallPermission(app)
            return
        }
        installWhenAllowed = false
        com.monitool.app.data.Updater.install(app, f)
    }

    private var installWhenAllowed = false

    /** Called when the app comes back to the screen, e.g. from the "install unknown apps" setting. */
    fun onResume() {
        val u = _update.value
        if (installWhenAllowed && u is Update.Ready && com.monitool.app.data.Updater.canInstall(getApplication())) install(u.file)
    }

    /** «Пізніше»: hide the dialog until the next launch (or a newer version). */
    fun dismissUpdate() {
        _update.value?.let { dismissed += it.release.version }
        downloadJob?.cancel()
        installWhenAllowed = false
        _update.value = null
    }

    private fun toast(s: String) = android.widget.Toast.makeText(getApplication(), s, android.widget.Toast.LENGTH_SHORT).show()

    /** Phone volume keys step the PC volume by 4 %. */
    fun volumeStep(up: Boolean) {
        val v = client.deck.value?.vol ?: return
        val nv = ((v + if (up) 0.04 else -0.04).coerceIn(0.0, 1.0) * 100).let { Math.round(it) / 100.0 }
        client.optimisticVolume(nv)
        client.cmd("vol", "v" to nv)
    }

    fun scan() {
        if (_scanning.value) return
        viewModelScope.launch {
            _scanning.value = true
            _found.value = runCatching { discoverPcs() }.getOrDefault(emptyList())
            // a saved PC may have a new IP after a router restart: update it
            _found.value.forEach { f ->
                prefs.pcs.value.firstOrNull { it.id == f.id && (it.host != f.host || it.port != f.port) }
                    ?.let { prefs.savePc(it.copy(host = f.host, port = f.port, name = f.name)) }
            }
            _scanning.value = false
        }
    }

    fun open(pc: SavedPc) {
        prefs.lastPcId = pc.id
        client.connect(pc)
        go(Screen.Dashboard)
    }

    /** The demo PC: generated data, so the app can be tried without a PC and agent. */
    fun demo() {
        client.connect(com.monitool.app.data.Demo.pc)
        go(Screen.Dashboard)
    }

    /** Free: one PC. Pairing another one asks for Pro. */
    private fun anotherPcLocked(id: String, host: String): Boolean =
        !pro.has(com.monitool.app.data.Feature.MULTI_PC) && prefs.pcs.value.any { it.id != id && it.host != host }

    fun pair(host: String, port: Int, name: String, id: String, code: String) {
        if (anotherPcLocked(id, host)) { openPro(); return }
        client.pair(SavedPc(id = id.ifEmpty { "$host:$port" }, name = name, host = host, port = port, token = ""), code)
        go(Screen.Dashboard)
    }

    fun pairManual(address: String, code: String) {
        val host = address.substringBefore(":").trim()
        val port = address.substringAfter(":", "").toIntOrNull() ?: AGENT_PORT
        if (anotherPcLocked("", host)) { openPro(); return }
        pair(host, port, host, "", code)
    }

    fun leave() {
        client.disconnect()
        go(Screen.Connect)
        scan()
    }

    fun forget(pc: SavedPc) {
        prefs.removePc(pc.id)
    }

    fun setRate(ms: Int) {
        if (ms < 1000 && !pro.has(com.monitool.app.data.Feature.FAST_REFRESH)) { openPro(); return }
        prefs.updateSettings { it.copy(rateMs = ms) }
    }
}
