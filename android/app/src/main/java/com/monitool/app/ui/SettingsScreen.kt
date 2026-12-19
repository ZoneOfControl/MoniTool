package com.monitool.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.BuildConfig
import com.monitool.app.data.BgMode
import com.monitool.app.data.isDynamic
import com.monitool.app.data.Settings
import com.monitool.app.i18n.S

@Composable
fun SettingsScreen(
    s: Settings, unlocked: Boolean, isPro: Boolean, paywall: Boolean, onPro: () -> Unit,
    checking: Boolean, onCheckUpdate: () -> Unit,
    onRate: (Int) -> Unit, onChange: ((Settings) -> Settings) -> Unit,
    onPickImage: (android.net.Uri) -> Unit, onBack: () -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onPickImage) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                Text(S.back, color = C.cpu, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp, top = 4.dp, bottom = 4.dp))
                Text(S.settings, color = Color.White, fontSize = 20.sp)
            }

            /* ---- Pro (Google Play build) ---- */
            if (paywall) GlassCard(Modifier.fillMaxWidth().clickable(onClick = onPro)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("MoniTool Pro", color = Color.White, fontSize = 16.sp)
                        Text(if (isPro) S.proActive else S.proShort, color = C.dim, fontSize = 12.sp)
                    }
                    if (!isPro) Text(S.more, color = C.cpu, fontSize = 14.sp)
                }
            }

            /* ---- language ---- */
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(S.language, color = Color.White, fontSize = 16.sp)
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (listOf("" to S.systemLanguage) + com.monitool.app.i18n.Lang.entries.map { it.code to it.native }).forEach { (code, name) ->
                            val sel = s.lang == code
                            Text(
                                name, color = if (sel) Color.Black else Color.White, fontSize = 14.sp,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) C.cpu else Color(0x22FFFFFF))
                                    .clickable { onChange { it.copy(lang = code) } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            /* ---- skin ---- */
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(S.skinDesign, color = Color.White, fontSize = 16.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Skins.all.forEach { sk ->
                            val locked = !unlocked && sk.id != SkinId.GLASS
                            SkinPreview(sk, selected = s.skin == sk.id.name, locked = locked) {
                                if (locked) onPro() else onChange { it.copy(skin = sk.id.name) }
                            }
                        }
                    }
                }
            }

            /* ---- background ---- */
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(S.background, color = Color.White, fontSize = 16.sp)
                    BgMode.entries.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                                if (!unlocked && m.isDynamic) onPro()
                                else if (m == BgMode.CUSTOM) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                else onChange { it.copy(bgMode = m) }
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(s.bgMode == m, null, colors = RadioButtonDefaults.colors(selectedColor = C.cpu))
                            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                                Text(m.title + if (!unlocked && m.isDynamic) " · Pro" else "", color = Color.White, fontSize = 15.sp)
                                Text(m.hint, color = C.dim, fontSize = 12.sp)
                            }
                            if (m == BgMode.CUSTOM && s.bgMode == BgMode.CUSTOM) Text(S.change, color = C.cpu, fontSize = 13.sp)
                        }
                    }
                    if (s.bgMode != BgMode.SKIN) {
                        SliderRow(S.blur, s.bgBlur) { v -> onChange { it.copy(bgBlur = v) } }
                        SliderRow(S.dim, s.bgDim) { v -> onChange { it.copy(bgDim = v) } }
                    }
                }
            }

            /* ---- refresh rate ---- */
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(S.refreshRate, color = Color.White, fontSize = 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(250, 500, 1000, 2000).forEach { ms ->
                            val enabled = ms >= 1000 || unlocked
                            val sel = s.rateMs == ms
                            Text(
                                if (ms < 1000) "$ms ${S.ms}" else "${ms / 1000} ${S.sec}",
                                color = if (sel) Color.Black else if (enabled) Color.White else C.dim,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) C.cpu else Color(0x22FFFFFF))
                                    .clickable { if (enabled) onRate(ms) else onPro() }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    if (!unlocked) Text(S.fastInPro, color = C.dim, fontSize = 12.sp)
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Toggle(S.keepScreenOn, s.keepScreenOn) { v -> onChange { it.copy(keepScreenOn = v) } }
                    Toggle(S.fahrenheit, s.fahrenheit) { v -> onChange { it.copy(fahrenheit = v) } }
                    Toggle(S.autoConnect, s.autoConnect) { v -> onChange { it.copy(autoConnect = v) } }
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(S.screenCare, color = Color.White, fontSize = 16.sp)
                    Toggle(S.pixelShift, s.burnShift) { v -> onChange { it.copy(burnShift = v) } }
                    Text(S.dimAfter, color = Color.White, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 5, 15, 30).forEach { m ->
                            val sel = s.dimAfterMin == m
                            Text(
                                if (m == 0) S.never else S.minutes(m),
                                color = if (sel) Color.Black else Color.White,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) C.cpu else Color(0x22FFFFFF))
                                    .clickable { onChange { it.copy(dimAfterMin = m) } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    Text(S.dimHint, color = C.dim, fontSize = 12.sp)
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MoniTool ${BuildConfig.VERSION_NAME}" + if (isPro) " · Pro" else "", color = Color.White, modifier = Modifier.weight(1f))
                        if (BuildConfig.SELF_UPDATE) Text(
                            if (checking) S.checking else S.checkUpdates, color = C.cpu, fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(!checking, onClick = onCheckUpdate).padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    if (BuildConfig.SELF_UPDATE) Toggle(S.notifyUpdates, s.checkUpdates) { v -> onChange { it.copy(checkUpdates = v) } }
                    Text(
                        S.privacy + if (BuildConfig.SELF_UPDATE) S.privacyGithub else "",
                        color = C.dim, fontSize = 13.sp)
                }
            }
        }
    }
}

/** Live mini-preview of a skin: its background, a card and its gauge. */
@Composable
private fun SkinPreview(sk: Skin, selected: Boolean, locked: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(150.dp).clickable(onClick = onClick)) {
        Box(
            Modifier.size(150.dp, 110.dp).clip(RoundedCornerShape(14.dp))
                .border(if (selected) 3.dp else 1.dp, if (selected) C.cpu else Color(0x44FFFFFF), RoundedCornerShape(14.dp)),
        ) {
            SkinBackground(sk)
            CompositionLocalProvider(LocalSkin provides sk, LocalTextStyle provides TextStyle(fontFamily = sk.font, color = sk.text)) {
                SkinCard(Modifier.padding(10.dp).fillMaxSize()) {
                    Column {
                        Text("CPU", style = sk.labelStyle().copy(color = sk.cpu, fontSize = 9.sp))
                        when (sk.gauge) {
                            GaugeKind.DIAL -> Dial(0.62f, sk.cpu, Modifier.fillMaxWidth().height(48.dp))
                            GaugeKind.NEON -> {
                                Text("62%", style = sk.numStyle(16.sp))
                                NeonGauge(0.62f, previewSeries, 100f, sk.cpu, Modifier.fillMaxWidth().height(24.dp))
                            }
                            GaugeKind.PIXEL -> {
                                Text("62%", style = sk.numStyle(16.sp))
                                PixelGauge(previewSeries, 100f, sk.cpu, Modifier.fillMaxWidth().height(24.dp))
                            }
                            GaugeKind.SPARK -> {
                                Text("62%", style = sk.numStyle(18.sp))
                                Sparkline(previewSeries, sk.cpu, Modifier.fillMaxWidth().height(24.dp))
                            }
                        }
                    }
                }
            }
        }
        Text(sk.id.title + if (locked) " · Pro" else "", color = if (selected) C.cpu else Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

private val previewSeries = List(com.monitool.app.data.HISTORY) { i -> (50 + 30 * kotlin.math.sin(i / 6.0) + (i * 37 % 13)).toFloat() }

@Composable
private fun SliderRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.width(110.dp))
        Slider(value, onChange, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = C.cpu, activeTrackColor = C.cpu))
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.cpu))
    }
}
