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
import com.monitool.app.data.Settings

@Composable
fun SettingsScreen(
    s: Settings, fastAllowed: Boolean, isPro: Boolean, checking: Boolean, onCheckUpdate: () -> Unit,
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
                Text("← Назад", color = C.cpu, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp, top = 4.dp, bottom = 4.dp))
                Text("Налаштування", color = Color.White, fontSize = 20.sp)
            }

            /* ---- skin ---- */
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Дизайн показників", color = Color.White, fontSize = 16.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Skins.all.forEach { sk ->
                            SkinPreview(sk, selected = s.skin == sk.id.name) { onChange { it.copy(skin = sk.id.name) } }
                        }
                    }
                }
            }

            /* ---- background ---- */
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Фон", color = Color.White, fontSize = 16.sp)
                    BgMode.entries.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                                if (m == BgMode.CUSTOM) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                else onChange { it.copy(bgMode = m) }
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(s.bgMode == m, null, colors = RadioButtonDefaults.colors(selectedColor = C.cpu))
                            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                                Text(m.title, color = Color.White, fontSize = 15.sp)
                                Text(m.hint, color = C.dim, fontSize = 12.sp)
                            }
                            if (m == BgMode.CUSTOM && s.bgMode == BgMode.CUSTOM) Text("Змінити", color = C.cpu, fontSize = 13.sp)
                        }
                    }
                    if (s.bgMode != BgMode.SKIN) {
                        SliderRow("Розмиття", s.bgBlur) { v -> onChange { it.copy(bgBlur = v) } }
                        SliderRow("Затемнення", s.bgDim) { v -> onChange { it.copy(bgDim = v) } }
                    }
                }
            }

            /* ---- refresh rate ---- */
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Частота оновлення", color = Color.White, fontSize = 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(250, 500, 1000, 2000).forEach { ms ->
                            val enabled = ms >= 1000 || fastAllowed
                            val sel = s.rateMs == ms
                            Text(
                                if (ms < 1000) "$ms мс" else "${ms / 1000} с",
                                color = if (sel) Color.Black else if (enabled) Color.White else C.dim,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) C.cpu else Color(0x22FFFFFF))
                                    .clickable(enabled) { onRate(ms) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    if (!fastAllowed) Text("250 і 500 мс — у Pro", color = C.dim, fontSize = 12.sp)
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Toggle("Не вимикати екран на дашборді", s.keepScreenOn) { v -> onChange { it.copy(keepScreenOn = v) } }
                    Toggle("Температура у °F", s.fahrenheit) { v -> onChange { it.copy(fahrenheit = v) } }
                    Toggle("Автопідключення до останнього ПК", s.autoConnect) { v -> onChange { it.copy(autoConnect = v) } }
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MoniTool ${BuildConfig.VERSION_NAME}" + if (isPro) " · Pro" else "", color = Color.White, modifier = Modifier.weight(1f))
                        if (BuildConfig.SELF_UPDATE) Text(
                            if (checking) "Перевіряю…" else "Перевірити оновлення", color = C.cpu, fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(!checking, onClick = onCheckUpdate).padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    if (BuildConfig.SELF_UPDATE) Toggle("Повідомляти про нові версії", s.checkUpdates) { v -> onChange { it.copy(checkUpdates = v) } }
                    Text(
                        "Показники й керування передаються лише між телефоном і вашим ПК у локальній мережі." +
                            if (BuildConfig.SELF_UPDATE) " В інтернет додаток звертається тільки до GitHub, щоб дізнатися про нову версію (можна вимкнути вище)." else "",
                        color = C.dim, fontSize = 13.sp)
                }
            }
        }
    }
}

/** Live mini-preview of a skin: its background, a card and its gauge. */
@Composable
private fun SkinPreview(sk: Skin, selected: Boolean, onClick: () -> Unit) {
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
        Text(sk.id.title, color = if (selected) C.cpu else Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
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
