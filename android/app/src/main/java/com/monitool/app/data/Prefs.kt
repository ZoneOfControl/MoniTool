package com.monitool.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Settings(
    val rateMs: Int = 1000,
    val keepScreenOn: Boolean = true,
    val fahrenheit: Boolean = false,
    val autoConnect: Boolean = true,
)

/** Small persistent store: paired PCs and user settings. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("monitool", Context.MODE_PRIVATE)

    private val _pcs = MutableStateFlow(loadPcs())
    val pcs: StateFlow<List<SavedPc>> = _pcs

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<Settings> = _settings

    var lastPcId: String?
        get() = sp.getString("lastPc", null)
        set(v) = sp.edit().putString("lastPc", v).apply()

    fun savePc(pc: SavedPc) {
        val list = _pcs.value.filterNot { it.id == pc.id } + pc
        writePcs(list)
    }

    fun removePc(id: String) = writePcs(_pcs.value.filterNot { it.id == id })

    fun updateSettings(f: (Settings) -> Settings) {
        val s = f(_settings.value)
        sp.edit()
            .putInt("rateMs", s.rateMs)
            .putBoolean("keepOn", s.keepScreenOn)
            .putBoolean("fahr", s.fahrenheit)
            .putBoolean("autoConnect", s.autoConnect)
            .apply()
        _settings.value = s
    }

    private fun writePcs(list: List<SavedPc>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("name", it.name).put("host", it.host).put("port", it.port).put("token", it.token))
        }
        sp.edit().putString("pcs", a.toString()).apply()
        _pcs.value = list
    }

    private fun loadPcs(): List<SavedPc> = runCatching {
        val a = JSONArray(sp.getString("pcs", "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            SavedPc(o.getString("id"), o.getString("name"), o.getString("host"), o.getInt("port"), o.getString("token"))
        }
    }.getOrDefault(emptyList())

    private fun loadSettings() = Settings(
        rateMs = sp.getInt("rateMs", 1000),
        keepScreenOn = sp.getBoolean("keepOn", true),
        fahrenheit = sp.getBoolean("fahr", false),
        autoConnect = sp.getBoolean("autoConnect", true),
    )
}
