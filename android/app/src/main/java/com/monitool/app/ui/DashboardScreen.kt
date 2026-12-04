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
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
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
    onSensors: () -> Unit, onSettings: () -> Unit, onLeave: () -> Unit, onRemote: () -> Unit,
) {
    val sk = Skins.of(settings.skin)
    var controls by remember { mutableStateOf(true) }
    LaunchedEffect(controls) { if (controls) { delay(4000); controls = false } }

    CompositionLocalProvider(
        LocalSkin provides sk,
        LocalTextStyle provides TextStyle(fontFamily = sk.font, color = sk.text),
    ) {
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
                        CpuCard(snap, hist, settings, Modifier.weight(1f).fillMaxHeight())
                        GpuCard(snap, hist, settings, Modifier.weight(1f).fillMaxHeight())
                        RamCard(snap, hist, Modifier.weight(1f).fillMaxHeight())
                        NetCard(snap, hist, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    ClockCard(state, snap, rtt, Modifier.weight(1.2f).fillMaxWidth())
                    TempsCard(snap, settings, Modifier.weight(1f).fillMaxWidth())
                    Row(Modifier.weight(1.1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        CpuCard(snap, hist, settings, Modifier.weight(1f).fillMaxHeight())
                        GpuCard(snap, hist, settings, Modifier.weight(1f).fillMaxHeight())
                    }
                    Row(Modifier.weight(1.1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        RamCard(snap, hist, Modifier.weight(1f).fillMaxHeight())
                        NetCard(snap, hist, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }

            AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(sk.pillBg).padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Pill("Пульт", sk.pillText, onRemote)
                    Pill("Датчики", sk.pillText, onSensors)
                    Pill("Налаштування", sk.pillText, onSettings)
                    Pill("Інший ПК", sk.pillText, onLeave)
                }
            }
        }
    }
}

@Composable
fun Pill(text: String, color: Color = Color.White, onClick: () -> Unit) {
    Text(
        text, color = color, fontSize = 14.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    val sk = LocalSkin.current
    Text(text.uppercase(), style = sk.labelStyle().let { if (color != null) it.copy(color = color, fontWeight = FontWeight.Bold) else it },
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/* ---------------- clock ---------------- */

@Composable
private fun ClockCard(state: ConnState, snap: Snapshot?, rtt: Double?, modifier: Modifier) {
    val sk = LocalSkin.current
    val now by produceState(LocalDateTime.now()) {
        while (true) { value = LocalDateTime.now(); delay(1000L - System.currentTimeMillis() % 1000) }
    }
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (dot, label) = when (state) {
                    is ConnState.Connected -> sk.ok to buildString {
                        append(snap?.sys?.host ?: state.pc.name)
                        snap?.fg?.takeIf { it.full || it.isGame }?.let { append(" · ").append(it.name) }
                    }
                    is ConnState.Connecting -> Color(0xFFFFC94A) to "Підключення до ${state.name}…"
                    is ConnState.Failed -> sk.warn to state.message
                    ConnState.Idle -> sk.dim to "Не підключено"
                }
                Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(6.dp))
                Text(label, color = sk.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                snap?.battery?.let {
                    Text((if (it.plugged) "⚡ " else "🔋 ") + "%.0f%%".format(it.percent), color = sk.dim, fontSize = 12.sp)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                val size = minOf(maxWidth.value / 3.4f, maxHeight.value * 0.62f, 140f).sp
                Column {
                    Text(
                        buildAnnotatedString {
                            append(now.format(DateTimeFormatter.ofPattern("HH:mm")))
                            withStyle(SpanStyle(fontSize = size * 0.32f, color = sk.dim)) {
                                append(" " + now.format(DateTimeFormatter.ofPattern("ss")))
                            }
                        },
                        style = sk.numStyle(size).copy(
                            lineHeight = size,
                            fontWeight = if (sk.id == SkinId.GLASS) FontWeight.ExtraLight else sk.numWeight,
                        ),
                        maxLines = 1,
                    )
                    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", uk)),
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
    val sk = LocalSkin.current
    Column {
        Label(k)
        Text(v, style = sk.numStyle(17.sp).copy(shadow = null))
        if (!sub.isNullOrEmpty()) Text(sub, color = sk.dim, fontSize = 10.sp)
    }
}

/* ---------------- temperatures / system ---------------- */

@Composable
private fun TempsCard(snap: Snapshot?, s: Settings, modifier: Modifier) {
    val sk = LocalSkin.current
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row {
                Label("Температури", Modifier.weight(1f))
                if (snap?.sys?.admin == false) Text("запустіть агент від адміна", color = sk.warn, fontSize = 11.sp)
            }
            val g = snap?.gpus?.firstOrNull()
            val hotDisk = snap?.disks?.mapNotNull { it.temp }?.maxOrNull()
            val fan = snap?.fans?.maxByOrNull { it.rpm }
            Row(Modifier.fillMaxWidth()) {
                TempTile("CPU", snap?.cpu?.temp, s, sk.cpu, Modifier.weight(1f))
                TempTile("GPU", g?.temp, s, sk.gpu, Modifier.weight(1f))
                TempTile("GPU hotspot", g?.hotspot, s, sk.gpu, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth()) {
                TempTile("SSD", hotDisk, s, sk.disk, Modifier.weight(1f))
                Column(Modifier.weight(1f)) {
                    Label("Вентилятор")
                    Text(fan?.let { "%.0f".format(it.rpm) } ?: g?.fan?.let { "%.0f%%".format(it) } ?: "—", style = sk.numStyle(24.sp))
                    Text(if (fan != null) "RPM" else "", color = sk.dim, fontSize = 10.sp)
                }
                Column(Modifier.weight(1f)) {
                    val d = snap?.volumes?.firstOrNull()
                    Label("Диск " + (d?.name ?: ""))
                    Text(d?.let { "%.0f%%".format(100 * it.used / it.total) } ?: "—", style = sk.numStyle(24.sp))
                    SkinBar(d?.let { (it.used / it.total).toFloat() } ?: 0f, sk.disk)
                }
            }
        }
    }
}

@Composable
private fun TempTile(label: String, c: Double?, s: Settings, color: Color, modifier: Modifier) {
    val sk = LocalSkin.current
    Column(modifier) {
        Label(label)
        Text(temp(c, s.fahrenheit), style = sk.numStyle(24.sp).copy(color = tempColor(c, sk.text)))
        SkinBar(((c ?: 0.0) / 100.0).toFloat(), tempColor(c, color))
    }
}

/* ---------------- metric cards ---------------- */

/**
 * One metric in the current skin's gauge style.
 * [fraction] 0..1 drives dials and neon bars; [series] the history graph.
 */
@Composable
private fun MetricCard(
    label: String, right: String, color: Color, value: String, unit: String, sub: String,
    fraction: Float, series: List<Float>, modifier: Modifier,
    max: Float? = 100f, second: List<Float>? = null, dialLabels: List<String> = listOf("0", "50", "100"),
) {
    val sk = LocalSkin.current
    SkinCard(modifier) {
        if (sk.gauge == GaugeKind.SPARK) {
            Sparkline(series, color, Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.45f), max = max, second = second)
        }
        Column(Modifier.fillMaxSize()) {
            Row {
                Label(label, Modifier.weight(1f), color = color)
                Text(right, color = sk.dim, fontSize = 12.sp)
            }
            val valueText = buildAnnotatedString {
                append(value)
                withStyle(SpanStyle(fontSize = 14.sp, color = sk.dim, shadow = null)) { append(unit) }
            }
            when (sk.gauge) {
                GaugeKind.SPARK -> {
                    Text(valueText, style = sk.numStyle(40.sp), maxLines = 1)
                    Text(sub, color = sk.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                GaugeKind.NEON -> {
                    Text(valueText, style = sk.numStyle(34.sp).copy(shadow = sk.glow?.copy(color = color)), maxLines = 1)
                    Text(sub, color = sk.dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    NeonGauge(fraction, series, max, color, Modifier.fillMaxWidth().weight(1f))
                }
                GaugeKind.PIXEL -> {
                    Text(valueText, style = sk.numStyle(32.sp), maxLines = 1)
                    Text(sub, color = sk.dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    PixelGauge(series, max, color, Modifier.fillMaxWidth().weight(1f))
                }
                GaugeKind.DIAL -> {
                    val dialValue = buildAnnotatedString {
                        append(value)
                        withStyle(SpanStyle(fontSize = 0.55.em, color = sk.dialTicks.copy(alpha = 0.6f))) { append(unit.trim()) }
                    }
                    Dial(fraction, color, Modifier.fillMaxWidth().weight(1f).padding(vertical = 4.dp), dialLabels, dialValue)
                    Text(sub, color = sk.dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }
}

private fun pct(v: Double?) = ((v ?: 0.0) / 100.0).toFloat()

@Composable
private fun CpuCard(snap: Snapshot?, h: History, s: Settings, m: Modifier) {
    val sk = LocalSkin.current
    val c = snap?.cpu
    MetricCard(
        "CPU", if (c?.temp != null) temp(c.temp, s.fahrenheit) else c?.clock?.let { "%.2f GHz".format(it / 1000) } ?: "",
        sk.cpu, c?.load?.let { "%.0f".format(it) } ?: "–", "%",
        listOfNotNull(c?.clock?.let { "%.2f GHz".format(it / 1000) }, c?.power?.takeIf { it > 0.5 }?.let { "%.0f W".format(it) },
            c?.name?.replace(Regex("\\(R\\)|\\(TM\\)|CPU|Processor|\\d+-Core|\\d+th Gen"), "")?.replace(Regex("\\s+"), " ")?.trim()).joinToString(" · "),
        pct(c?.load), h["cpu"], m,
    )
}

@Composable
private fun GpuCard(snap: Snapshot?, h: History, s: Settings, m: Modifier) {
    val sk = LocalSkin.current
    val g = snap?.gpus?.firstOrNull()
    MetricCard(
        "GPU", if (g?.temp != null) temp(g.temp, s.fahrenheit) else "",
        sk.gpu, g?.load?.let { "%.0f".format(it) } ?: "–", "%",
        if (g == null) "немає даних" else listOfNotNull(
            g.power?.let { "%.0f W".format(it) }, g.clock?.let { "%.0f MHz".format(it) },
            g.memUsed?.let { u -> g.memTotal?.let { "VRAM %.1f/%.0f GB".format(u / 1024, it / 1024) } },
        ).joinToString(" · ").ifEmpty { g.name },
        pct(g?.load), h["gpu"], m,
    )
}

@Composable
private fun RamCard(snap: Snapshot?, h: History, m: Modifier) {
    val sk = LocalSkin.current
    val r = snap?.ram
    MetricCard(
        "RAM", r?.let { "%.0f%%".format(it.load) } ?: "", sk.ram,
        r?.let { gb(it.used) } ?: "–", "GB", r?.let { "з ${gb(it.total)} GB" } ?: "",
        pct(r?.load), h["ram"], m,
        dialLabels = listOf("0", r?.let { gb(it.total / 2).substringBefore('.') } ?: "", r?.let { gb(it.total).substringBefore('.') } ?: ""),
    )
}

@Composable
private fun NetCard(snap: Snapshot?, h: History, m: Modifier) {
    val sk = LocalSkin.current
    val n = snap?.net
    val (v, u) = speed(n?.down ?: 0.0)
    val top = maxOf(h["down"].maxOrNull() ?: 0f, h["up"].maxOrNull() ?: 0f, 64 * 1024f) * 1.15f
    MetricCard(
        "Мережа", "", sk.net, if (n == null) "–" else "↓$v", " $u", n?.let { "↑ " + speedStr(it.up) } ?: "",
        ((n?.down ?: 0.0) / top).toFloat(), h["down"], m, max = null, second = h["up"],
        dialLabels = listOf("0", "", speed(top.toDouble()).let { it.first.substringBefore('.') + " " + it.second.removeSuffix("/s") }),
    )
}
