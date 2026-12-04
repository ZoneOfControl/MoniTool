package com.monitool.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.data.ConnState
import com.monitool.app.data.History
import com.monitool.app.data.Settings
import com.monitool.app.data.Snapshot
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val uk = Locale.forLanguageTag("uk")

@Composable
fun DashboardScreen(
    state: ConnState, snap: Snapshot?, hist: History, rtt: Double?, settings: Settings,
    onSensors: () -> Unit, onSettings: () -> Unit, onLeave: () -> Unit,
) {
    var controls by remember { mutableStateOf(true) }
    LaunchedEffect(controls) { if (controls) { delay(4000); controls = false } }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .clickable(remember { MutableInteractionSource() }, null) { controls = !controls }
            .safeDrawingPadding()
            .padding(10.dp),
    ) {
        val landscape = maxWidth > maxHeight
        val gap = 10.dp
        if (landscape) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(Modifier.weight(1.35f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    ClockCard(state, snap, rtt, Modifier.weight(1f).fillMaxHeight())
                    TempsCard(snap, settings, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    MetricCards(snap, hist, settings, Modifier.weight(1f).fillMaxHeight())
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                ClockCard(state, snap, rtt, Modifier.weight(1.2f).fillMaxWidth())
                TempsCard(snap, settings, Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    CpuCard(snap, hist, settings, Modifier.weight(1f).fillMaxHeight())
                    GpuCard(snap, hist, settings, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    RamCard(snap, hist, Modifier.weight(1f).fillMaxHeight())
                    NetCard(snap, hist, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }

        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Pill("Датчики", onSensors)
                Pill("Налаштування", onSettings)
                Pill("Інший ПК", onLeave)
            }
        }
    }
}

@Composable
fun Pill(text: String, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 14.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun RowScope.MetricCards(snap: Snapshot?, hist: History, s: Settings, m: Modifier) {
    CpuCard(snap, hist, s, m)
    GpuCard(snap, hist, s, m)
    RamCard(snap, hist, m)
    NetCard(snap, hist, m)
}

/* ---------------- clock ---------------- */

@Composable
private fun ClockCard(state: ConnState, snap: Snapshot?, rtt: Double?, modifier: Modifier) {
    val now by produceState(LocalDateTime.now()) {
        while (true) { value = LocalDateTime.now(); delay(1000L - System.currentTimeMillis() % 1000) }
    }
    GlassCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (dot, label) = when (state) {
                    is ConnState.Connected -> C.ok to (snap?.sys?.host ?: state.pc.name)
                    is ConnState.Connecting -> Color(0xFFFFC94A) to "Підключення до ${state.name}…"
                    is ConnState.Failed -> C.warn to state.message
                    ConnState.Idle -> C.dim to "Не підключено"
                }
                Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(6.dp))
                Text(label, color = C.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                snap?.battery?.let {
                    Text((if (it.plugged) "⚡ " else "🔋 ") + "%.0f%%".format(it.percent), color = C.dim, fontSize = 12.sp)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                val size = minOf(maxWidth.value / 3.3f, maxHeight.value * 0.62f, 140f).sp
                Column {
                    Text(
                        buildAnnotatedString {
                            append(now.format(DateTimeFormatter.ofPattern("HH:mm")))
                            withStyle(SpanStyle(fontSize = size * 0.32f, color = C.dim, fontWeight = FontWeight.Light)) {
                                append(" " + now.format(DateTimeFormatter.ofPattern("ss")))
                            }
                        },
                        color = Color.White, fontSize = size, lineHeight = size, fontWeight = FontWeight.ExtraLight, maxLines = 1,
                    )
                    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", uk)), color = Color.White,
                        fontSize = (size.value * 0.17f).coerceIn(13f, 22f).sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Stat("Інтернет", snap?.net?.ping?.let { "%.0f мс".format(it) } ?: "—",
                    snap?.net?.let { n -> listOfNotNull(n.jitter?.let { "±%.0f".format(it) }, n.loss?.takeIf { it > 0 }?.let { "втрати %.0f%%".format(it) }).joinToString(" ") })
                Stat("До ПК", rtt?.let { "%.0f мс".format(it) } ?: "—", "Wi-Fi")
                snap?.sys?.let { Stat("Аптайм", uptime(it.uptime), null) }
            }
        }
    }
}

@Composable
private fun Stat(k: String, v: String, sub: String?) {
    Column {
        Text(k.uppercase(), color = C.dim, fontSize = 10.sp, letterSpacing = 1.sp)
        Text(v, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Light)
        if (!sub.isNullOrEmpty()) Text(sub, color = C.dim, fontSize = 10.sp)
    }
}

/* ---------------- temperatures / system ---------------- */

@Composable
private fun TempsCard(snap: Snapshot?, s: Settings, modifier: Modifier) {
    GlassCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row {
                Text("ТЕМПЕРАТУРИ", color = C.dim, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (snap?.sys?.admin == false) Text("запустіть агент від адміна", color = Color(0xFFFFA24A), fontSize = 11.sp)
            }
            val g = snap?.gpus?.firstOrNull()
            val hotDisk = snap?.disks?.mapNotNull { it.temp }?.maxOrNull()
            val fan = snap?.fans?.maxByOrNull { it.rpm }
            Row(Modifier.fillMaxWidth()) {
                TempTile("CPU", snap?.cpu?.temp, s, C.cpu, Modifier.weight(1f))
                TempTile("GPU", g?.temp, s, C.gpu, Modifier.weight(1f))
                TempTile("GPU hotspot", g?.hotspot, s, C.gpu, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth()) {
                TempTile("SSD", hotDisk, s, C.disk, Modifier.weight(1f))
                Column(Modifier.weight(1f)) {
                    Text("ВЕНТИЛЯТОР", color = C.dim, fontSize = 10.sp, letterSpacing = 1.sp)
                    Text(fan?.let { "%.0f".format(it.rpm) } ?: g?.fan?.let { "%.0f%%".format(it) } ?: "—",
                        color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Light)
                    Text(fan?.let { "RPM" } ?: "", color = C.dim, fontSize = 10.sp)
                }
                Column(Modifier.weight(1f)) {
                    val d = snap?.volumes?.firstOrNull()
                    Text(("ДИСК " + (d?.name ?: "")).uppercase(), color = C.dim, fontSize = 10.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(d?.let { "%.0f%%".format(100 * it.used / it.total) } ?: "—",
                        color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Light)
                    Bar(d?.let { (it.used / it.total).toFloat() } ?: 0f, C.disk)
                }
            }
        }
    }
}

@Composable
private fun TempTile(label: String, c: Double?, s: Settings, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label.uppercase(), color = C.dim, fontSize = 10.sp, letterSpacing = 1.sp)
        Text(temp(c, s.fahrenheit), color = tempColor(c, Color.White), fontSize = 24.sp, fontWeight = FontWeight.Light)
        Bar(((c ?: 0.0) / 100.0).toFloat(), tempColor(c, color))
    }
}

@Composable
fun Bar(f: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.padding(top = 4.dp, end = 12.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x24FFFFFF))) {
        Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().background(color))
    }
}

/* ---------------- metric cards ---------------- */

@Composable
private fun MetricCard(
    label: String, right: String, color: Color, value: String, unit: String, sub: String,
    series: List<Float>, modifier: Modifier, max: Float? = 100f, second: List<Float>? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    GlassCard(modifier) {
        Sparkline(series, color, Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.45f), max = max, second = second)
        Column {
            Row {
                Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                Text(right, color = C.dim, fontSize = 12.sp)
            }
            Text(
                buildAnnotatedString {
                    append(value)
                    withStyle(SpanStyle(fontSize = 15.sp, color = C.dim)) { append(unit) }
                },
                color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Light, maxLines = 1,
            )
            Text(sub, color = C.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            extra?.invoke(this)
        }
    }
}

@Composable
private fun CpuCard(snap: Snapshot?, h: History, s: Settings, m: Modifier) {
    val c = snap?.cpu
    MetricCard(
        "CPU", temp(c?.temp, s.fahrenheit).takeIf { c?.temp != null } ?: (c?.clock?.let { "%.2f GHz".format(it / 1000) } ?: ""),
        C.cpu, c?.load?.let { "%.0f".format(it) } ?: "–", "%",
        listOfNotNull(c?.clock?.let { "%.2f GHz".format(it / 1000) }, c?.power?.takeIf { it > 0.5 }?.let { "%.0f W".format(it) },
            c?.name?.replace(Regex("\\(R\\)|\\(TM\\)|CPU|Processor|\\d+-Core"), "")?.trim()).joinToString(" · "),
        h["cpu"], m,
    )
}

@Composable
private fun GpuCard(snap: Snapshot?, h: History, s: Settings, m: Modifier) {
    val g = snap?.gpus?.firstOrNull()
    MetricCard(
        "GPU", temp(g?.temp, s.fahrenheit).takeIf { g?.temp != null } ?: "",
        C.gpu, g?.load?.let { "%.0f".format(it) } ?: "–", "%",
        if (g == null) "немає даних" else listOfNotNull(
            g.power?.let { "%.0f W".format(it) }, g.clock?.let { "%.0f MHz".format(it) },
            g.memUsed?.let { u -> g.memTotal?.let { "VRAM %.1f/%.0f GB".format(u / 1024, it / 1024) } },
        ).joinToString(" · ").ifEmpty { g.name },
        h["gpu"], m,
    )
}

@Composable
private fun RamCard(snap: Snapshot?, h: History, m: Modifier) {
    val r = snap?.ram
    MetricCard(
        "RAM", r?.let { "%.0f%%".format(it.load) } ?: "", C.ram,
        r?.let { gb(it.used) } ?: "–", "GB", r?.let { "з ${gb(it.total)} GB" } ?: "", h["ram"], m,
    )
}

@Composable
private fun NetCard(snap: Snapshot?, h: History, m: Modifier) {
    val n = snap?.net
    val (v, u) = speed(n?.down ?: 0.0)
    MetricCard(
        "МЕРЕЖА", "", C.net, if (n == null) "–" else "↓$v", " $u", n?.let { "↑ " + speedStr(it.up) } ?: "",
        h["down"], m, max = null, second = h["up"],
    )
}

