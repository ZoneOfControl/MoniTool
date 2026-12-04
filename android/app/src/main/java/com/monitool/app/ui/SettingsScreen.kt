package com.monitool.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.BuildConfig
import com.monitool.app.data.Settings

@Composable
fun SettingsScreen(
    s: Settings, fastAllowed: Boolean, isPro: Boolean,
    onRate: (Int) -> Unit, onChange: ((Settings) -> Settings) -> Unit, onBack: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                Text("← Назад", color = C.cpu, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp, top = 4.dp, bottom = 4.dp))
                Text("Налаштування", color = Color.White, fontSize = 20.sp)
            }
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
                                modifier = Modifier
                                    .then(if (sel) Modifier.chip(C.cpu) else Modifier.chip(Color(0x22FFFFFF)))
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
                    Text("MoniTool ${BuildConfig.VERSION_NAME}" + if (isPro) " · Pro" else "", color = Color.White)
                    Text("Дані передаються лише між телефоном і вашим ПК у локальній мережі. Додаток нічого не надсилає в інтернет.",
                        color = C.dim, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun Modifier.chip(c: Color) = clip(RoundedCornerShape(50)).background(c)

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.cpu))
    }
}
