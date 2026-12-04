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
enum class Feature(val title: String) {
    FAST_REFRESH("Оновлення 4 рази на секунду"),
    ALL_SENSORS("Усі датчики (вентилятори, напруги, SSD…)"),
    MULTI_PC("Кілька ПК"),
    TOP_PROCESSES("Топ процесів"),
    SKINS("Скіни: стімпанк, кіберпанк, піксель-аніме, ретро 60-х"),
    DYNAMIC_BG("Фон під гру / програму"),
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
