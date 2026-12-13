package com.monitool.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import com.monitool.app.i18n.S

/** Where the dashboard background comes from. */
enum class BgMode {
    SKIN, CUSTOM, PC_WALLPAPER, GAME, FULLSCREEN;

    val title: String get() = S.bgTitle(this)
    val hint: String get() = S.bgHint(this)
}

data class Settings(
    val rateMs: Int = 1000,
    val keepScreenOn: Boolean = true,
    val fahrenheit: Boolean = false,
    val autoConnect: Boolean = true,
    /** ask GitHub for a newer version (GitHub build only) */
    val checkUpdates: Boolean = true,
    val skin: String = "GLASS",
    val bgMode: BgMode = BgMode.PC_WALLPAPER,
    /** 0..1 */
    val bgBlur: Float = 0.35f,
    /** 0..1 darkening on top of photos */
    val bgDim: Float = 0.35f,
    /** bumped every time the custom picture is replaced, so it reloads */
    val customBgVersion: Int = 0,
    /** language code (see Lang); "" = the phone's language */
    val lang: String = "",
    /** burn-in: nudge the whole dashboard a few pixels every minute */
    val burnShift: Boolean = true,
    /** burn-in: dim the dashboard after this many minutes without a touch; 0 = never */
    val dimAfterMin: Int = 15,
)

/** Small persistent store: paired PCs and user settings. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("monitool", Context.MODE_PRIVATE)

    private val _pcs = MutableStateFlow(loadPcs())
    val pcs: StateFlow<List<SavedPc>> = _pcs

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<Settings> = _settings

    private val _layout = MutableStateFlow(Layout.parse(sp.getString("layout", null)) ?: Layout.default)
    /** Home screen pages and their widgets. */
    val layout: StateFlow<Layout> = _layout

    fun updateLayout(f: (Layout) -> Layout) {
        val l = f(_layout.value)
        _layout.value = l
        sp.edit().putString("layout", l.toJson()).apply()
    }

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
            .putBoolean("checkUpdates", s.checkUpdates)
            .putString("skin", s.skin)
            .putString("bgMode", s.bgMode.name)
            .putFloat("bgBlur", s.bgBlur)
            .putFloat("bgDim", s.bgDim)
            .putInt("customBgVersion", s.customBgVersion)
            .putString("lang", s.lang)
            .putBoolean("burnShift", s.burnShift)
            .putInt("dimAfterMin", s.dimAfterMin)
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
        checkUpdates = sp.getBoolean("checkUpdates", true),
        skin = sp.getString("skin", "GLASS") ?: "GLASS",
        bgMode = runCatching { BgMode.valueOf(sp.getString("bgMode", null)!!) }.getOrDefault(BgMode.PC_WALLPAPER),
        bgBlur = sp.getFloat("bgBlur", 0.35f),
        bgDim = sp.getFloat("bgDim", 0.35f),
        customBgVersion = sp.getInt("customBgVersion", 0),
        lang = sp.getString("lang", "") ?: "",
        burnShift = sp.getBoolean("burnShift", true),
        dimAfterMin = sp.getInt("dimAfterMin", 15),
    )
}
