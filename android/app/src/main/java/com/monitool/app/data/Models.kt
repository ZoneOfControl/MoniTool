package com.monitool.app.data

import org.json.JSONArray
import org.json.JSONObject

/** One snapshot pushed by the PC agent. See docs/PROTOCOL.md. Every field may be missing. */
data class Snapshot(
    val ts: Long,
    val sys: Sys?,
    val cpu: Cpu?,
    val gpus: List<Gpu>,
    val ram: Ram?,
    val disks: List<Disk>,
    val volumes: List<Volume>,
    val net: Net?,
    val fans: List<Fan>,
    val battery: Battery?,
    val top: List<Proc>,
    val sensors: List<Sensor>,
    /** Image id of the PC wallpaper (download from /img/{id}). */
    val wall: String?,
    val fg: Foreground?,
)

/** Window in front on the PC. [art]: wide artwork or app icon ([icon] = true); [artP]: portrait artwork. */
data class Foreground(val kind: String, val name: String, val full: Boolean, val art: String?, val artP: String?, val icon: Boolean) {
    val isGame get() = kind == "game"
}

data class Sys(val host: String, val os: String, val uptime: Long, val procs: Int, val threads: Int, val admin: Boolean)
data class Cpu(
    val name: String, val load: Double?, val temp: Double?, val clock: Double?, val power: Double?,
    val voltage: Double?, val cores: List<Double>, val coreTemps: List<Double>,
)
data class Gpu(
    val name: String, val load: Double?, val temp: Double?, val hotspot: Double?, val memUsed: Double?,
    val memTotal: Double?, val clock: Double?, val memClock: Double?, val power: Double?, val fan: Double?, val fanRpm: Double?,
)
data class Ram(val used: Double, val total: Double, val load: Double)
data class Disk(val name: String, val temp: Double?, val read: Double, val write: Double, val activity: Double?, val usedPct: Double?)
data class Volume(val name: String, val used: Double, val total: Double)
data class Net(val down: Double, val up: Double, val ping: Double?, val jitter: Double?, val loss: Double?, val target: String?)
data class Fan(val name: String, val rpm: Double)
data class Battery(val percent: Double, val plugged: Boolean, val rate: Double?)
data class Proc(val name: String, val cpu: Double, val mem: Double)
data class Sensor(val hw: String, val type: String, val name: String, val value: Double?, val min: Double?, val max: Double?)

private fun JSONObject.d(k: String): Double? =
    if (has(k) && !isNull(k)) optDouble(k).takeUnless { it.isNaN() } else null

private fun JSONObject.s(k: String, def: String = ""): String = if (has(k) && !isNull(k)) optString(k, def) else def

private inline fun <T> JSONObject.list(k: String, f: (JSONObject) -> T): List<T> {
    val a = optJSONArray(k) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(f) }
}

private fun JSONArray?.doubles(): List<Double> =
    if (this == null) emptyList() else (0 until length()).map { optDouble(it, 0.0) }

private fun JSONObject.obj(k: String): JSONObject? = if (has(k) && !isNull(k)) optJSONObject(k) else null

fun parseSnapshot(o: JSONObject): Snapshot = Snapshot(
    ts = o.optLong("ts"),
    sys = o.obj("sys")?.let {
        Sys(it.s("host"), it.s("os"), it.optLong("uptime"), it.optInt("procs"), it.optInt("threads"), it.optBoolean("admin", true))
    },
    cpu = o.obj("cpu")?.let {
        Cpu(it.s("name", "CPU"), it.d("load"), it.d("temp"), it.d("clock"), it.d("power"), it.d("voltage"),
            it.optJSONArray("cores").doubles(), it.optJSONArray("coreTemps").doubles())
    },
    gpus = o.list("gpus") {
        Gpu(it.s("name", "GPU"), it.d("load"), it.d("temp"), it.d("hotspot"), it.d("memUsed"), it.d("memTotal"),
            it.d("clock"), it.d("memClock"), it.d("power"), it.d("fan"), it.d("fanRpm"))
    },
    ram = o.obj("ram")?.let { Ram(it.optDouble("used"), it.optDouble("total"), it.optDouble("load")) },
    disks = o.list("disks") {
        Disk(it.s("name"), it.d("temp"), it.d("read") ?: 0.0, it.d("write") ?: 0.0, it.d("activity"), it.d("usedPct"))
    },
    volumes = o.list("volumes") { Volume(it.s("name"), it.optDouble("used", 0.0), it.optDouble("total", 1.0)) },
    net = o.obj("net")?.let { Net(it.d("down") ?: 0.0, it.d("up") ?: 0.0, it.d("ping"), it.d("jitter"), it.d("loss"), it.s("target").ifEmpty { null }) },
    fans = o.list("fans") { Fan(it.s("name"), it.optDouble("rpm", 0.0)) },
    battery = o.obj("battery")?.let { Battery(it.optDouble("percent"), it.optBoolean("plugged"), it.d("rate")) },
    top = o.list("top") { Proc(it.s("name"), it.optDouble("cpu", 0.0), it.optDouble("mem", 0.0)) },
    sensors = o.list("sensors") { Sensor(it.s("hw"), it.s("type"), it.s("name"), it.d("value"), it.d("min"), it.d("max")) },
    wall = o.s("wall").ifEmpty { null },
    fg = o.obj("fg")?.let {
        Foreground(it.s("kind"), it.s("name"), it.optBoolean("full"), it.s("art").ifEmpty { null },
            it.s("artP").ifEmpty { null }, it.optBoolean("icon"))
    },
)

/** Remote deck state pushed as {"t":"deck"} while the phone is subscribed. */
data class DeckState(
    /** false: the PC owner turned off control from the phone in the tray menu. */
    val allow: Boolean,
    /** Master volume 0..1. */
    val vol: Double?,
    val mute: Boolean,
    val media: NowPlaying?,
    val pins: List<Pin>,
)

data class NowPlaying(
    val title: String, val artist: String, val app: String, val playing: Boolean,
    val art: String?, val pos: Double?, val dur: Double?,
)

/** An app pinned to the PC's taskbar; launched by [id], the phone never sends a path. */
data class Pin(val id: String, val name: String, val icon: String?)

fun parseDeck(o: JSONObject) = DeckState(
    allow = o.optBoolean("allow", true),
    vol = o.d("vol"),
    mute = o.optBoolean("mute"),
    media = o.obj("media")?.let {
        NowPlaying(it.s("title"), it.s("artist"), it.s("app"), it.optBoolean("playing"),
            it.s("art").ifEmpty { null }, it.d("pos"), it.d("dur"))
    },
    pins = o.list("pins") { Pin(it.s("id"), it.s("name"), it.s("icon").ifEmpty { null }) },
)

/** A PC the phone has paired with. */
data class SavedPc(val id: String, val name: String, val host: String, val port: Int, val token: String)

/** A PC answering the UDP discovery broadcast. */
data class FoundPc(val id: String, val name: String, val host: String, val port: Int, val ver: String)
