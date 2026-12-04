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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class Screen { Connect, Dashboard, Sensors, Settings }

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

    init {
        client.setRate(prefs.settings.value.rateMs)
        val last = prefs.pcs.value.firstOrNull { it.id == prefs.lastPcId }
        if (last != null && prefs.settings.value.autoConnect) open(last)
        scan()
    }

    fun go(s: Screen) {
        _screen.value = s
        client.setSensors(s == Screen.Sensors)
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
