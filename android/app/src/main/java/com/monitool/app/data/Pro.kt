package com.monitool.app.data

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single place that decides what is free and what is Pro.
 *
 * Free: the dashboard with the main widgets, one PC, the Glass skin, volume, now playing, media keys,
 * taskbar apps and power. Pro (one-time purchase "pro" in Google Play): everything in [Feature].
 * The paywall is on only in the Google Play build ([com.monitool.app.BuildConfig.PAYWALL]); the GitHub build
 * has no way to pay, so everything stays free there. Debug builds and the demo PC are always unlocked.
 */
enum class Feature {
    /** refresh 4 times a second */
    FAST_REFRESH,
    /** every sensor: fans, voltages, SSD… */
    ALL_SENSORS,
    MULTI_PC,
    TOP_PROCESSES,
    /** steampunk, cyberpunk, pixel anime, retro 60s */
    SKINS,
    /** background that follows the game / app */
    DYNAMIC_BG,
    /** trackpad, keyboard and hotkeys: driving the PC from the phone */
    REMOTE_INPUT,
}

/** The Pro feature a widget needs, if any. */
val WidgetType.feature: Feature?
    get() = when (this) {
        WidgetType.TOP -> Feature.TOP_PROCESSES
        WidgetType.TRACKPAD, WidgetType.KEYBOARD, WidgetType.HOTKEYS -> Feature.REMOTE_INPUT
        else -> null
    }

val BgMode.isDynamic get() = this == BgMode.GAME || this == BgMode.FULLSCREEN

/** The purchase side: Google Play Billing in the play build, nothing in the GitHub build. */
interface Store {
    /** Localized price of Pro, null until Google Play answers. */
    val price: StateFlow<String?>
    fun start()
    /** Opens the Google Play purchase sheet; false if the product is not available (yet). */
    fun buy(activity: Activity): Boolean
    /** Asks Google Play again which purchases this account owns. */
    fun restore()
}

class Pro(context: Context, private val debug: Boolean, val paywall: Boolean) {
    private val sp = context.getSharedPreferences("monitool_pro", Context.MODE_PRIVATE)
    private val _isPro = MutableStateFlow(debug || sp.getBoolean("pro", false))
    /** Bought (or a debug build). */
    val isPro: StateFlow<Boolean> = _isPro.asStateFlow()

    private var demo = false
    private val _unlocked = MutableStateFlow(compute())
    /** Every feature available right now: no paywall, bought, or the demo PC is open. */
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    private fun compute() = !paywall || _isPro.value || demo

    fun has(f: Feature): Boolean = _unlocked.value

    fun has(t: WidgetType): Boolean = t.feature?.let(::has) ?: true

    fun setDemo(v: Boolean) {
        demo = v
        _unlocked.value = compute()
    }

    /** Called by the store with what Google Play says this account owns. */
    fun setPro(v: Boolean) {
        sp.edit().putBoolean("pro", v).apply()
        _isPro.value = debug || v
        _unlocked.value = compute()
    }

    /** What the UI and the agent should actually use: locked choices fall back to free ones. */
    fun effective(s: Settings): Settings {
        if (_unlocked.value) return s
        return s.copy(
            skin = "GLASS",
            bgMode = if (s.bgMode.isDynamic) BgMode.PC_WALLPAPER else s.bgMode,
            rateMs = s.rateMs.coerceAtLeast(1000),
        )
    }
}
