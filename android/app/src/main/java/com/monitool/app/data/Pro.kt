package com.monitool.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Single place that decides what is free and what is Pro.
 *
 * Billing is not wired yet: when monetization is decided, replace [setPro] calls with
 * Google Play Billing (BillingClient, one-time "pro" product) and restore the purchase on start.
 * Until then everything stays unlocked in debug builds and locked in release builds.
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
}

class Pro(context: Context, debug: Boolean) {
    private val sp = context.getSharedPreferences("monitool_pro", Context.MODE_PRIVATE)
    private val _isPro = MutableStateFlow(debug || sp.getBoolean("pro", false))
    val isPro: StateFlow<Boolean> = _isPro

    /** Paywall is switched off for now: every feature is available. Flip to true to enforce it. */
    private val paywallEnabled = false

    fun has(f: Feature): Boolean = !paywallEnabled || _isPro.value

    fun setPro(v: Boolean) {
        sp.edit().putBoolean("pro", v).apply()
        _isPro.value = v
    }
}
