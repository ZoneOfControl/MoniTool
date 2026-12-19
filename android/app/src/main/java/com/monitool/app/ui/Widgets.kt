package com.monitool.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.data.ConnState
import com.monitool.app.data.DeckState
import com.monitool.app.data.History
import com.monitool.app.data.Settings
import com.monitool.app.data.Snapshot
import com.monitool.app.data.Widget
import com.monitool.app.data.WidgetType
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.monitool.app.i18n.S

/** Everything a widget may draw from or act on. */
class WidgetEnv(
    val state: ConnState,
    val snap: Snapshot?,
    val hist: History,
    val rtt: Double?,
    val settings: Settings,
    val deck: DeckState?,
    val loadImage: suspend (String) -> Bitmap?,
    val send: Send,
    val onVolume: (Double) -> Unit,
    /** True for a widget whose Pro feature is not unlocked: it shows a lock instead. */
    val locked: (WidgetType) -> Boolean = { false },
    val onPro: () -> Unit = {},
)


@Composable
fun WidgetContent(w: Widget, env: WidgetEnv, modifier: Modifier) {
    val s = env.snap
    val tiny = w.span.w == 1
    if (env.locked(w.type)) { ProLockCard(env.onPro, modifier); return }
    when (w.type) {
        WidgetType.CLOCK -> ClockCard(env.state, s, env.rtt, modifier)
        WidgetType.ANALOG -> AnalogClockWidget(modifier)
        WidgetType.CALENDAR -> CalendarWidget(modifier)
        WidgetType.STOPWATCH -> StopwatchWidget(w.id, modifier)
        WidgetType.TEMPS -> TempsCard(s, env.settings, modifier)
        WidgetType.CPU -> if (tiny) MiniTile("CPU", s?.cpu?.load?.let { "%.0f%%".format(it) }, LocalSkin.current.cpu, (s?.cpu?.load ?: 0.0) / 100, modifier)
            else CpuCard(s, env.hist, env.settings, modifier)
        WidgetType.GPU -> if (tiny) MiniTile("GPU", s?.gpus?.firstOrNull()?.load?.let { "%.0f%%".format(it) }, LocalSkin.current.gpu, (s?.gpus?.firstOrNull()?.load ?: 0.0) / 100, modifier)
            else GpuCard(s, env.hist, env.settings, modifier)
        WidgetType.RAM -> if (tiny) MiniTile("RAM", s?.ram?.load?.let { "%.0f%%".format(it) }, LocalSkin.current.ram, (s?.ram?.load ?: 0.0) / 100, modifier)
            else RamCard(s, env.hist, modifier)
        WidgetType.NET -> if (tiny) MiniTile("↓", s?.net?.down?.let { speedStr(it) }, LocalSkin.current.net, 0.0, modifier)
            else NetCard(s, env.hist, modifier)
        WidgetType.CORES -> CoresWidget(s, env.settings, modifier)
        WidgetType.DISKS -> DisksWidget(s, env.settings, modifier)
        WidgetType.TOP -> TopWidget(s, modifier)
        WidgetType.FANS -> FansWidget(s, modifier)
        WidgetType.PING -> PingWidget(s, env.hist, env.rtt, modifier)
        WidgetType.SYSTEM -> SystemWidget(env.state, s, modifier)
        WidgetType.PC_BATTERY -> PcBatteryWidget(s, modifier)
        WidgetType.APP -> AppWidget(s, env.loadImage, modifier)
        WidgetType.PHONE_BATTERY -> PhoneBatteryWidget(modifier)
        WidgetType.NOW_PLAYING -> DeckGate(env.deck, modifier) { NowPlayingCard(it.media, env.loadImage, env.send, modifier) }
        WidgetType.VOLUME -> DeckGate(env.deck, modifier) { VolumeCard(it, env.onVolume, env.send, modifier) }
        WidgetType.PINS -> DeckGate(env.deck, modifier) {
            if (it.pins.isEmpty()) SkinCard(modifier) {
                Text(S.noPins, color = LocalSkin.current.dim, fontSize = 12.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center))
            } else PinsCard(it.pins, env.loadImage, env.send, modifier)
        }
        WidgetType.TRACKPAD -> DeckGate(env.deck, modifier) { TrackpadCard(env.send, modifier) }
        WidgetType.KEYBOARD -> DeckGate(env.deck, modifier) { KeyboardCard(env.send, modifier) }
        WidgetType.HOTKEYS -> DeckGate(env.deck, modifier) { HotkeysCard(env.send, modifier) }
        WidgetType.MEDIA_KEYS -> DeckGate(env.deck, modifier) { d ->
            SkinCard(modifier) {
                MediaButtons(d.media?.playing == true, env.send, Modifier.fillMaxWidth().align(Alignment.Center), compact = true)
            }
        }
        WidgetType.POWER -> DeckGate(env.deck, modifier) { PowerCard(env.send, modifier) }
    }
}

/** In place of a Pro widget that is not unlocked: tap to see Pro. */
@Composable
private fun ProLockCard(onPro: () -> Unit, modifier: Modifier) {
    SkinCard(modifier.clickable(onClick = onPro)) {
        Text("🔒 Pro", color = LocalSkin.current.dim, fontSize = 13.sp,
            textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center))
    }
}

/* =========================================================== small pieces */

/** One number in a 1-cell widget, with a bar under it. */
@Composable
private fun MiniTile(label: String, value: String?, color: Color, fraction: Double, modifier: Modifier) {
    val sk = LocalSkin.current
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Label(label, color = color)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val size = (maxWidth.value / ((value ?: "–").length * 0.62f)).coerceIn(12f, 30f).sp
                Text(value ?: "–", style = sk.numStyle(size), maxLines = 1)
            }
            SkinBar(fraction.toFloat(), color, Modifier.padding(end = 0.dp))
        }
    }
}

@Composable
private fun Row2(k: String, v: String, color: Color? = null) {
    val sk = LocalSkin.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(k, color = sk.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(v, style = sk.numStyle(14.sp).copy(shadow = null, color = color ?: sk.text), maxLines = 1)
    }
}

private fun gbStr(b: Double) = if (b >= 1024.0 * 1024 * 1024 * 1024) "%.1f TB".format(b / (1024.0 * 1024 * 1024 * 1024)) else "%.0f GB".format(b / (1024.0 * 1024 * 1024))

/* =========================================================== time */

@Composable
private fun AnalogClockWidget(modifier: Modifier) {
    val sk = LocalSkin.current
    val now by produceState(LocalTime.now()) {
        while (true) { value = LocalTime.now(); delay(1000L - System.currentTimeMillis() % 1000) }
    }
    SkinCard(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2 * 0.96f
            val c = center
            if (sk.dialFace.isNotEmpty()) {
                drawCircle(Brush.sweepGradient(sk.dialBezel, c), r, c)
                drawCircle(Brush.radialGradient(sk.dialFace, c - Offset(r * 0.3f, r * 0.3f), r * 1.6f), r * 0.88f, c)
            } else {
                drawCircle(sk.dim.copy(alpha = 0.12f), r, c)
                drawCircle(sk.dim.copy(alpha = 0.5f), r, c, style = Stroke(1.5.dp.toPx()))
            }
            val tick = if (sk.dialFace.isNotEmpty()) sk.dialTicks else sk.text
            for (i in 0 until 60) {
                val a = i * 6 * PI / 180
                val big = i % 5 == 0
                if (!big && r < 60.dp.toPx()) continue
                val o = r * 0.84f; val inn = r * (if (big) 0.72f else 0.79f)
                drawLine(tick.copy(alpha = if (big) 0.9f else 0.45f),
                    Offset(c.x + cos(a).toFloat() * inn, c.y + sin(a).toFloat() * inn),
                    Offset(c.x + cos(a).toFloat() * o, c.y + sin(a).toFloat() * o),
                    (if (big) 2.5f else 1f).dp.toPx(), StrokeCap.Round)
            }
            fun hand(turns: Double, len: Float, width: Float, color: Color) {
                val a = turns * 2 * PI - PI / 2
                drawLine(color, c - Offset(cos(a).toFloat(), sin(a).toFloat()) * (len * 0.15f),
                    Offset(c.x + cos(a).toFloat() * len, c.y + sin(a).toFloat() * len), width, StrokeCap.Round)
            }
            val sec = now.second.toDouble()
            val min = now.minute + sec / 60
            val hr = now.hour % 12 + min / 60
            hand(hr / 12, r * 0.48f, 4.5.dp.toPx(), tick)
            hand(min / 60, r * 0.7f, 3.dp.toPx(), tick)
            hand(sec / 60, r * 0.76f, 1.5.dp.toPx(), if (sk.dialFace.isNotEmpty()) sk.needle else sk.cpu)
            drawCircle(if (sk.dialFace.isNotEmpty()) sk.needle else sk.cpu, 3.5.dp.toPx(), c)
        }
    }
}

@Composable
private fun CalendarWidget(modifier: Modifier) {
    val sk = LocalSkin.current
    val today by produceState(LocalDate.now()) { while (true) { delay(60_000); value = LocalDate.now() } }
    SkinCard(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val first = today.withDayOfMonth(1)
            val lead = first.dayOfWeek.value - 1 // Monday first
            val weeks = (lead + today.lengthOfMonth() + 6) / 7
            val fs = ((maxHeight.value - 28) / (weeks + 1) * 0.5f).coerceIn(9f, 18f).sp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Text(today.month.getDisplayName(TextStyle.FULL_STANDALONE, com.monitool.app.i18n.I18n.locale).replaceFirstChar { it.uppercase() } + " " + today.year,
                    style = sk.numStyle(15.sp).copy(shadow = null), maxLines = 1)
                Row(Modifier.fillMaxWidth()) {
                    DayOfWeek.entries.forEach {
                        Text(it.getDisplayName(TextStyle.SHORT_STANDALONE, com.monitool.app.i18n.I18n.locale).take(2), color = if (it.value >= 6) sk.warn else sk.dim,
                            fontSize = fs * 0.85f, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    }
                }
                for (wk in 0 until weeks) {
                    Row(Modifier.fillMaxWidth()) {
                        for (d in 0 until 7) {
                            val day = wk * 7 + d - lead + 1
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                if (day in 1..today.lengthOfMonth()) {
                                    val isToday = day == today.dayOfMonth
                                    if (isToday) Box(Modifier.size((fs.value * 1.9f).dp).clip(CircleShape).background(sk.cpu))
                                    Text("$day", fontSize = fs, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isToday) Color.Black else if (d >= 5) sk.warn.copy(alpha = 0.85f) else sk.text)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Stopwatch state lives outside composition so it keeps running while its page is off screen. */
private object Stopwatches {
    class Sw { var startedAt = 0L; var acc = 0L; var running = false
        fun elapsed() = acc + if (running) System.currentTimeMillis() - startedAt else 0 }
    val all = HashMap<String, Sw>()
}

@Composable
private fun StopwatchWidget(id: String, modifier: Modifier) {
    val sk = LocalSkin.current
    val sw = remember(id) { Stopwatches.all.getOrPut(id) { Stopwatches.Sw() } }
    var running by remember(id) { mutableStateOf(sw.running) }
    var reset by remember { mutableStateOf(0) }
    val ms by produceState(sw.elapsed(), running, reset) {
        value = sw.elapsed()
        while (running) { delay(50); value = sw.elapsed() }
    }
    SkinCard(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val text = "%d:%02d.%d".format(ms / 60_000, ms / 1000 % 60, ms / 100 % 10).let { if (ms >= 3_600_000) "%d:%s".format(ms / 3_600_000, "%02d:%02d".format(ms / 60_000 % 60, ms / 1000 % 60)) else it }
            val big = maxHeight > 90.dp
            val content: @Composable () -> Unit = {
                Text(text, style = sk.numStyle(if (big) 36.sp else 24.sp), maxLines = 1)
            }
            val buttons: @Composable (Modifier) -> Unit = { m ->
                Row(m, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkinButton(Modifier.weight(1f), accent = sk.ok, lit = running, onClick = {
                        if (sw.running) { sw.acc += System.currentTimeMillis() - sw.startedAt; sw.running = false }
                        else { sw.startedAt = System.currentTimeMillis(); sw.running = true }
                        running = sw.running
                    }) { GlyphIcon(if (running) Glyph.PAUSE else Glyph.PLAY, sk.glyphColor(), 18.dp) }
                    SkinButton(Modifier.weight(1f), onClick = { sw.acc = 0; sw.startedAt = System.currentTimeMillis(); reset++ }) {
                        Text("↺", fontSize = 15.sp, color = sk.glyphColor())
                    }
                }
            }
            if (big || maxWidth < 200.dp) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Label(S.stopwatch); content(); buttons(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Label(S.stopwatch); content() }
                buttons(Modifier.width(120.dp))
            }
        }
    }
}

/* =========================================================== PC */

@Composable
private fun CoresWidget(s: Snapshot?, st: Settings, modifier: Modifier) {
    val sk = LocalSkin.current
    val cores = s?.cpu?.cores.orEmpty()
    val temps = s?.cpu?.coreTemps.orEmpty()
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Label(S.cpuCores(cores.size), Modifier.weight(1f), color = sk.cpu)
                temps.maxOrNull()?.let { Text(S.max + temp(it, st.fahrenheit), color = sk.dim, fontSize = 11.sp) }
            }
            if (cores.isEmpty()) Text(S.noData, color = sk.dim, fontSize = 12.sp)
            else Canvas(Modifier.fillMaxWidth().weight(1f)) {
                val n = cores.size
                val gap = (if (n > 16) 2 else 4).dp.toPx()
                val bw = (size.width - gap * (n - 1)) / n
                cores.forEachIndexed { i, load ->
                    val f = (load / 100).toFloat().coerceIn(0f, 1f)
                    val x = i * (bw + gap)
                    val col = tempColor(temps.getOrNull(i), sk.cpu)
                    drawRect(col.copy(alpha = 0.15f), Offset(x, 0f), Size(bw, size.height))
                    if (sk.gauge == GaugeKind.NEON || sk.gauge == GaugeKind.PIXEL) {
                        val seg = 10; val sg = 2.dp.toPx(); val sh = (size.height - sg * (seg - 1)) / seg
                        for (k in 0 until (f * seg).toInt().coerceAtMost(seg)) drawRect(col, Offset(x, size.height - (k + 1) * sh - k * sg), Size(bw, sh))
                    } else drawRect(col, Offset(x, size.height * (1 - f)), Size(bw, size.height * f))
                }
            }
        }
    }
}

@Composable
private fun DisksWidget(s: Snapshot?, st: Settings, modifier: Modifier) {
    val sk = LocalSkin.current
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(S.disks, color = sk.disk)
            s?.volumes.orEmpty().forEach { v ->
                Column {
                    Row2(v.name, "${gbStr(v.total - v.used)} ${S.free}")
                    SkinBar((v.used / v.total).toFloat(), if (v.used / v.total > 0.9) sk.warn else sk.disk)
                }
            }
            s?.disks.orEmpty().forEach { d ->
                Row2(d.name.take(28), listOfNotNull(d.temp?.let { temp(it, st.fahrenheit) }, "↓" + speedStr(d.read), "↑" + speedStr(d.write)).joinToString("  "),
                    tempColor(d.temp, sk.text))
            }
            if (s?.volumes.isNullOrEmpty()) Text(S.noData, color = sk.dim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun TopWidget(s: Snapshot?, modifier: Modifier) {
    val sk = LocalSkin.current
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row { Label(S.processes, Modifier.weight(1f)); s?.sys?.let { Text("${it.procs} ${S.total}", color = sk.dim, fontSize = 11.sp) } }
            val max = (s?.top?.maxOfOrNull { it.cpu } ?: 1.0).coerceAtLeast(1.0)
            s?.top.orEmpty().forEach { p ->
                Column {
                    Row2(p.name, "%.0f%% · %s".format(p.cpu, if (p.mem >= 1024 * 1024 * 1024) "%.1f GB".format(p.mem / (1024.0 * 1024 * 1024)) else "%.0f MB".format(p.mem / (1024.0 * 1024))))
                    SkinBar((p.cpu / max).toFloat(), sk.cpu)
                }
            }
            if (s?.top.isNullOrEmpty()) Text(S.noData, color = sk.dim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun FansWidget(s: Snapshot?, modifier: Modifier) {
    val sk = LocalSkin.current
    val fans = s?.fans.orEmpty()
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Label(S.fans)
            val g = s?.gpus?.firstOrNull()
            if (fans.isEmpty() && g?.fan == null) Text(
                if (s?.sys?.admin == false) S.fansNeedAdmin
                else S.noFans,
                color = sk.dim, fontSize = 12.sp,
            )
            // desktop fans top out around 2–3k RPM, laptop blowers around 5–6k
            val scale = if (fans.any { it.rpm > 2500 }) maxOf(5000.0, fans.maxOf { it.rpm }) else 3000.0
            fans.forEach { f ->
                Column { Row2(f.name, "%.0f RPM".format(f.rpm)); SkinBar((f.rpm / scale).toFloat(), sk.gpu) }
            }
            g?.fan?.let { Column { Row2("GPU", g.fanRpm?.let { "%.0f RPM".format(it) } ?: "%.0f%%".format(it)); SkinBar((it / 100).toFloat(), sk.gpu) } }
        }
    }
}

@Composable
private fun PingWidget(s: Snapshot?, h: History, rtt: Double?, modifier: Modifier) {
    val sk = LocalSkin.current
    val n = s?.net
    SkinCard(modifier) {
        Sparkline(h["ping"], sk.net, Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f), max = null)
        Column(Modifier.fillMaxSize()) {
            Row { Label(S.ping(n?.target ?: ""), Modifier.weight(1f), color = sk.net); rtt?.let { Text(S.toPc(it), color = sk.dim, fontSize = 11.sp) } }
            Text(n?.ping?.let { S.msValue(it) } ?: "—", style = sk.numStyle(30.sp), maxLines = 1)
            Text(listOfNotNull(n?.jitter?.let { S.jitter(it) }, n?.loss?.let { S.loss(it) }).joinToString(" · "),
                color = if ((n?.loss ?: 0.0) > 0) sk.warn else sk.dim, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun SystemWidget(state: ConnState, s: Snapshot?, modifier: Modifier) {
    val sk = LocalSkin.current
    val sys = s?.sys
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(sys?.host ?: (state as? ConnState.Connected)?.pc?.name ?: "—", style = sk.numStyle(18.sp).copy(shadow = null), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sys?.os ?: "", color = sk.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sys?.let {
                Row2(S.uptimeLabel, uptime(it.uptime))
                Row2(S.procsThreads, "${it.procs} · ${it.threads}")
                if (!it.admin) Text(S.agentNoAdmin, color = sk.warn, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun PcBatteryWidget(s: Snapshot?, modifier: Modifier) {
    val b = s?.battery
    val sk = LocalSkin.current
    MiniTile(if (b?.plugged == true) "${S.pc} ⚡" else S.pc, b?.let { "%.0f%%".format(it.percent) } ?: "—",
        if ((b?.percent ?: 100.0) < 20) sk.warn else sk.ok, (b?.percent ?: 0.0) / 100, modifier)
}

@Composable
private fun AppWidget(s: Snapshot?, loadImage: suspend (String) -> Bitmap?, modifier: Modifier) {
    val sk = LocalSkin.current
    val fg = s?.fg
    val img by produceState<Bitmap?>(null, fg?.art) { value = fg?.art?.let { loadImage(it) } }
    SkinCard(modifier) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            img?.let {
                Image(it.asImageBitmap(), null,
                    Modifier.fillMaxHeight().aspectRatio(if (fg?.icon == false) 1.6f else 1f).clip(RoundedCornerShape(10.dp)),
                    contentScale = ContentScale.Crop, filterQuality = if (sk.id == SkinId.PIXEL) FilterQuality.None else FilterQuality.Medium)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Label(when { fg == null -> S.onPc; fg.isGame -> S.game; fg.full -> S.fullScreen; else -> S.open })
                Text(fg?.name ?: S.desktop, style = sk.numStyle(17.sp).copy(shadow = null), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/* =========================================================== phone */

@Composable
private fun PhoneBatteryWidget(modifier: Modifier) {
    val sk = LocalSkin.current
    val ctx = LocalContext.current
    var info by remember { mutableStateOf<Triple<Int, Boolean, Float>?>(null) }
    DisposableEffect(Unit) {
        fun read(i: Intent?) {
            i ?: return
            val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            if (lvl >= 0) info = Triple(lvl * 100 / scale, plugged, t)
        }
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) = read(i) }
        read(ctx.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    val (pct, plugged, t) = info ?: Triple(0, false, 0f)
    MiniTile((if (plugged) "${S.phoneShort} ⚡ " else "${S.phoneShort} ") + if (t > 0) "%.0f°".format(t) else "", info?.let { "$pct%" },
        if (pct < 20) sk.warn else sk.ok, pct / 100.0, modifier)
}
