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
import kotlinx.coroutines.launch

enum class Screen { Connect, Dashboard, Sensors, Settings, Remote }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val pro = Pro(app, BuildConfig.DEBUG)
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
            prefs.settings.map { it.bgMode to it.customBgVersion }.distinctUntilChanged(),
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
                pc != null -> images.get(pc, t.id)?.let { _bg.value = BgImage(t.id, it, t.icon) }
            }
        }
    }

    /** An image from the connected PC (album art, app icons), cached by id. */
    suspend fun image(id: String): android.graphics.Bitmap? {
        val pc = (client.state.value as? ConnState.Connected)?.pc ?: return null
        return images.get(pc, id)
    }

    fun setCustomBackground(uri: Uri) = viewModelScope.launch {
        if (images.saveCustom(uri)) prefs.updateSettings { it.copy(bgMode = BgMode.CUSTOM, customBgVersion = it.customBgVersion + 1) }
    }

    init {
        startBackgroundLoop()
        client.setRate(prefs.settings.value.rateMs)
        val last = prefs.pcs.value.firstOrNull { it.id == prefs.lastPcId }
        if (last != null && prefs.settings.value.autoConnect) open(last)
        scan()
    }

    fun go(s: Screen) {
        _screen.value = s
        client.setSensors(s == Screen.Sensors)
        client.setDeck(s == Screen.Remote)
    }

    /** Phone volume keys on the remote screen step the PC volume by 4 %. */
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

    fun pair(host: String, port: Int, name: String, id: String, code: String) {
        client.pair(SavedPc(id = id.ifEmpty { "$host:$port" }, name = name, host = host, port = port, token = ""), code)
        go(Screen.Dashboard)
    }

    fun pairManual(address: String, code: String) {
        val host = address.substringBefore(":").trim()
        val port = address.substringAfter(":", "").toIntOrNull() ?: AGENT_PORT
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
        prefs.updateSettings { it.copy(rateMs = ms) }
        client.setRate(ms)
    }
}
