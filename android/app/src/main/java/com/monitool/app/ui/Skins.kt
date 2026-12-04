package com.monitool.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class SkinId(val title: String) {
    GLASS("Рідке скло"),
    CYBER("Кіберпанк"),
    STEAM("Стімпанк"),
    PIXEL("Піксель-аніме"),
    RETRO("Ретро 60-х"),
}

/** How a metric is drawn: sparkline, neon segments, analog dial or pixel blocks. */
enum class GaugeKind { SPARK, NEON, DIAL, PIXEL }

@Immutable
class Skin(
    val id: SkinId,
    val text: Color,
    val dim: Color,
    val cpu: Color, val gpu: Color, val ram: Color, val net: Color, val disk: Color,
    val warn: Color,
    val ok: Color,
    val font: FontFamily,
    val numFont: FontFamily,
    val numWeight: FontWeight,
    val numStyle: FontStyle = FontStyle.Normal,
    val gauge: GaugeKind,
    val glow: Shadow? = null,
    val pillBg: Color = Color(0xB3000000),
    val pillText: Color = Color.White,
    /** dial colours (DIAL gauges) */
    val dialFace: List<Color> = emptyList(),
    val dialBezel: List<Color> = emptyList(),
    val dialTicks: Color = Color.Black,
    val needle: Color = Color.Red,
) {
    fun labelStyle() = TextStyle(fontFamily = font, color = dim, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium)
    fun numStyle(size: androidx.compose.ui.unit.TextUnit) =
        TextStyle(fontFamily = numFont, color = text, fontSize = size, fontWeight = numWeight, fontStyle = numStyle, shadow = glow)
}

object Skins {
    val glass = Skin(
        SkinId.GLASS, Color.White, Color(0x9EFFFFFF),
        C.cpu, C.gpu, C.ram, C.net, C.disk, C.warn, C.ok,
        FontFamily.Default, FontFamily.Default, FontWeight.Light, gauge = GaugeKind.SPARK,
    )
    val cyber = Skin(
        SkinId.CYBER, Color(0xFFE8FBFF), Color(0xFF7FA7B5),
        Color(0xFF00F0FF), Color(0xFFFF2BD6), Color(0xFFFCEE0A), Color(0xFF39FF88), Color(0xFFFF6A00),
        Color(0xFFFF2B4E), Color(0xFF39FF88),
        FontFamily.Monospace, FontFamily.Monospace, FontWeight.Bold, gauge = GaugeKind.NEON,
        glow = Shadow(Color(0xCC00F0FF), blurRadius = 14f),
        pillBg = Color(0xE6000000), pillText = Color(0xFFFCEE0A),
    )
    val steam = Skin(
        SkinId.STEAM, Color(0xFFF3E2B8), Color(0xFFC6A574),
        Color(0xFFE0A84A), Color(0xFFB87333), Color(0xFFD4B36A), Color(0xFF8FB39A), Color(0xFFCC6A3A),
        Color(0xFFD2452E), Color(0xFF9CCB7A),
        FontFamily.Serif, FontFamily.Serif, FontWeight.Normal, gauge = GaugeKind.DIAL,
        glow = Shadow(Color(0x99000000), Offset(2f, 2f), 2f),
        pillBg = Color(0xE63A2414), pillText = Color(0xFFF3E2B8),
        dialFace = listOf(Color(0xFFF4E8C8), Color(0xFFD9C08C), Color(0xFFB89A62)),
        dialBezel = listOf(Color(0xFF7A4E1C), Color(0xFFE9C873), Color(0xFF8C5A1E), Color(0xFFF2D488), Color(0xFF7A4E1C)),
        dialTicks = Color(0xFF3B2A1A), needle = Color(0xFF8E1F12),
    )
    val pixel = Skin(
        SkinId.PIXEL, Color(0xFFFFF4FB), Color(0xFFC9A8E8),
        Color(0xFF7CF7E4), Color(0xFF8EC5FF), Color(0xFFFF8AD8), Color(0xFFFFE066), Color(0xFFFFA36C),
        Color(0xFFFF5C7A), Color(0xFF7CF79A),
        FontFamily.Monospace, FontFamily.Monospace, FontWeight.Bold, gauge = GaugeKind.PIXEL,
        glow = Shadow(Color(0xFF3B1F6B), Offset(4f, 4f), 0f),
        pillBg = Color(0xF21C1238), pillText = Color(0xFFFF8AD8),
    )
    val retro = Skin(
        SkinId.RETRO, Color(0xFF2A1F17), Color(0xFF7D6A55),
        Color(0xFF1E8C88), Color(0xFF2F6DB0), Color(0xFFB0472E), Color(0xFFD9892B), Color(0xFF8A5A2B),
        Color(0xFFC8341F), Color(0xFF2E8B57),
        FontFamily.Serif, FontFamily.SansSerif, FontWeight.Medium, numStyle = FontStyle.Italic, gauge = GaugeKind.DIAL,
        pillBg = Color(0xF2F3EAD3), pillText = Color(0xFF2A1F17),
        dialFace = listOf(Color(0xFF2A2A2A), Color(0xFF151515), Color(0xFF0B0B0B)),
        dialBezel = listOf(Color(0xFFFFFFFF), Color(0xFF8E979F), Color(0xFFF2F5F7), Color(0xFF6B737B), Color(0xFFFFFFFF)),
        dialTicks = Color(0xFFF3EAD3), needle = Color(0xFFE5391C),
    )

    val all = listOf(glass, cyber, steam, pixel, retro)
    fun of(name: String) = all.firstOrNull { it.id.name == name } ?: glass
}

val LocalSkin = staticCompositionLocalOf { Skins.glass }

/* =========================================================== cards */

@Composable
fun SkinCard(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val s = LocalSkin.current
    when (s.id) {
        SkinId.GLASS -> GlassCard(modifier, content)

        SkinId.CYBER -> {
            val shape = CutCornerShape(topEnd = 18.dp, bottomStart = 18.dp)
            Box(
                modifier.clip(shape)
                    .background(Brush.verticalGradient(listOf(Color(0xE60D0A1A), Color(0xE6050509))))
                    .border(1.5.dp, Brush.linearGradient(listOf(s.cpu, s.gpu)), shape)
                    .drawWithContent {
                        drawContent()
                        var y = 0f
                        while (y < size.height) { drawRect(Color(0x0DFFFFFF), Offset(0f, y), Size(size.width, 1f)); y += 4.dp.toPx() }
                        drawRect(s.ram, Offset(0f, 0f), Size(28.dp.toPx(), 3.dp.toPx()))
                        drawRect(s.cpu, Offset(size.width - 40.dp.toPx(), size.height - 3.dp.toPx()), Size(22.dp.toPx(), 3.dp.toPx()))
                    }
                    .padding(14.dp),
                content = content,
            )
        }

        SkinId.STEAM -> {
            val shape = RoundedCornerShape(12.dp)
            Box(
                modifier.clip(shape)
                    .background(Brush.verticalGradient(listOf(Color(0xF0432A16), Color(0xF0281709))))
                    .border(3.dp, Brush.linearGradient(s.dialBezel), shape)
                    .drawWithContent {
                        drawContent()
                        val r = 4.dp.toPx(); val i = 11.dp.toPx()
                        listOf(Offset(i, i), Offset(size.width - i, i), Offset(i, size.height - i), Offset(size.width - i, size.height - i)).forEach {
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFF7DC92), Color(0xFF7A4E1C)), it - Offset(r / 3, r / 3), r * 1.4f), r, it)
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                content = content,
            )
        }

        SkinId.PIXEL -> {
            Box(
                modifier
                    .drawBehind {
                        val p = 4.dp.toPx()
                        fun notched(color: Color, inset: Float, dx: Float = 0f, dy: Float = 0f) {
                            val w = size.width - inset * 2; val h = size.height - inset * 2
                            drawRect(color, Offset(inset + p + dx, inset + dy), Size(w - 2 * p, h))
                            drawRect(color, Offset(inset + dx, inset + p + dy), Size(w, h - 2 * p))
                        }
                        notched(Color(0xFF0E0820), 0f, p, p)          // hard drop shadow
                        notched(s.ram, 0f)                              // outer frame
                        notched(Color(0xFFFFF4FB), p * 0.75f)           // light inner line
                        notched(Color(0xF21C1238), p * 1.5f)            // panel
                    }
                    .padding(start = 16.dp, top = 14.dp, end = 20.dp, bottom = 18.dp),
                content = content,
            )
        }

        SkinId.RETRO -> {
            val shape = RoundedCornerShape(26.dp)
            Box(
                modifier.clip(shape)
                    .background(Brush.verticalGradient(listOf(Color(0xF7F6EEDA), Color(0xF7E4D4AE))))
                    .border(4.dp, Brush.linearGradient(s.dialBezel), shape)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                content = content,
            )
        }
    }
}

/* =========================================================== bars */

@Composable
fun SkinBar(f: Float, color: Color, modifier: Modifier = Modifier) {
    val s = LocalSkin.current
    val v = f.coerceIn(0f, 1f)
    Canvas(modifier.padding(top = 5.dp, end = 12.dp).fillMaxWidth().height(if (s.id == SkinId.STEAM) 9.dp else 6.dp)) {
        when (s.id) {
            SkinId.GLASS, SkinId.RETRO -> {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(if (s.id == SkinId.RETRO) Color(0x33000000) else Color(0x24FFFFFF), cornerRadius = r)
                drawRoundRect(color, size = Size(size.width * v, size.height), cornerRadius = r)
            }
            SkinId.CYBER -> segments(16, v, color, Color(0x2200F0FF), gap = 2.dp.toPx())
            SkinId.PIXEL -> segments(10, v, color, Color(0x33FFFFFF), gap = 3.dp.toPx())
            SkinId.STEAM -> {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color(0xFF1A0F06), cornerRadius = r)
                drawRoundRect(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.6f))), size = Size(size.width * v, size.height), cornerRadius = r)
                drawRoundRect(Brush.linearGradient(s.dialBezel), cornerRadius = r, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}

private fun DrawScope.segments(n: Int, v: Float, on: Color, off: Color, gap: Float) {
    val w = (size.width - gap * (n - 1)) / n
    val lit = (v * n).toInt().coerceAtMost(n)
    for (i in 0 until n) drawRect(if (i < lit) on else off, Offset(i * (w + gap), 0f), Size(w, size.height))
}

/* =========================================================== gauges */

/** Analog dial for DIAL skins. [f] 0..1. */
@Composable
fun Dial(
    f: Float, accent: Color, modifier: Modifier = Modifier,
    labels: List<String> = listOf("0", "50", "100"), value: androidx.compose.ui.text.AnnotatedString? = null,
) {
    val s = LocalSkin.current
    val anim by animateFloatAsState(f.coerceIn(0f, 1f), spring(dampingRatio = 0.55f, stiffness = 60f), label = "needle")
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val r = min(size.width, size.height) / 2f
        val c = center
        val start = 150f; val sweep = 240f
        // bezel + face
        drawCircle(Brush.sweepGradient(s.dialBezel, c), r, c)
        drawCircle(Brush.radialGradient(s.dialFace, c - Offset(r * 0.2f, r * 0.25f), r * 1.1f), r * 0.88f, c)
        // red zone
        drawArc(s.warn.copy(alpha = 0.85f), start + sweep * 0.8f, sweep * 0.2f, false,
            topLeft = c - Offset(r * 0.72f, r * 0.72f), size = Size(r * 1.44f, r * 1.44f), style = Stroke(r * 0.07f))
        // accent arc showing the value
        drawArc(accent.copy(alpha = 0.55f), start, sweep * anim, false,
            topLeft = c - Offset(r * 0.6f, r * 0.6f), size = Size(r * 1.2f, r * 1.2f), style = Stroke(r * 0.05f, cap = StrokeCap.Round))
        // ticks
        for (i in 0..40) {
            val a = Math.toRadians((start + sweep * i / 40.0)).toFloat()
            val major = i % 10 == 0
            val r1 = r * (if (major) 0.66f else 0.72f); val r2 = r * 0.8f
            drawLine(s.dialTicks, c + Offset(cos(a) * r1, sin(a) * r1), c + Offset(cos(a) * r2, sin(a) * r2),
                strokeWidth = if (major) r * 0.035f else r * 0.015f)
        }
        // labels at start / middle / end
        labels.forEachIndexed { i, t ->
            val a = Math.toRadians(start + sweep * i / (labels.size - 1).toDouble()).toFloat()
            val st = TextStyle(color = s.dialTicks, fontSize = (r * 0.13f / density).sp, fontFamily = s.font, fontWeight = FontWeight.Bold)
            val m = tm.measure(t, st)
            val p = c + Offset(cos(a) * r * 0.52f, sin(a) * r * 0.52f)
            drawText(m, topLeft = p - Offset(m.size.width / 2f, m.size.height / 2f))
        }
        // current value in the gap at the bottom of the dial
        value?.let {
            val st = TextStyle(color = s.dialTicks, fontSize = (r * 0.24f / density).sp, fontFamily = s.numFont,
                fontWeight = s.numWeight, fontStyle = s.numStyle)
            val m = tm.measure(it, st)
            drawText(m, topLeft = Offset(c.x - m.size.width / 2f, c.y + r * 0.6f - m.size.height / 2f))
        }
        // needle
        rotate(start + sweep * anim, c) {
            val needle = Path().apply {
                moveTo(c.x - r * 0.12f, c.y - r * 0.025f); lineTo(c.x + r * 0.78f, c.y)
                lineTo(c.x - r * 0.12f, c.y + r * 0.025f); close()
            }
            translate(r * 0.02f, r * 0.03f) { drawPath(needle, Color(0x66000000)) }
            drawPath(needle, s.needle)
        }
        drawCircle(Brush.radialGradient(s.dialBezel, c, r * 0.12f), r * 0.09f, c)
    }
}

/** Neon segmented level + glowing step sparkline (cyberpunk). */
@Composable
fun NeonGauge(f: Float, series: List<Float>, max: Float?, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val barH = 10.dp.toPx()
        val n = 24; val gap = 2.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        val lit = (f.coerceIn(0f, 1f) * n).toInt()
        for (i in 0 until n) {
            val on = i < lit
            if (on) drawRect(color.copy(alpha = 0.35f), Offset(i * (w + gap) - 1.5f, -1.5f), Size(w + 3f, barH + 3f))
            drawRect(if (on) color else color.copy(alpha = 0.12f), Offset(i * (w + gap), 0f), Size(w, barH))
        }
        if (series.size < 2) return@Canvas
        val top = max ?: (series.maxOrNull() ?: 1f).coerceAtLeast(1f) * 1.15f
        val gTop = barH + 8.dp.toPx(); val gh = size.height - gTop
        val step = size.width / (com.monitool.app.data.HISTORY - 1)
        val off = (com.monitool.app.data.HISTORY - series.size) * step
        val p = Path()
        var prevY = 0f
        series.forEachIndexed { i, v ->
            val x = off + i * step
            val y = gTop + gh - (v / top).coerceIn(0f, 1f) * gh
            if (i == 0) p.moveTo(x, y) else { p.lineTo(x, prevY); p.lineTo(x, y) }
            prevY = y
        }
        drawPath(p, color.copy(alpha = 0.3f), style = Stroke(6.dp.toPx()))
        drawPath(p, color, style = Stroke(1.5.dp.toPx()))
    }
}

/** Blocky column chart of the history (pixel anime). */
@Composable
fun PixelGauge(series: List<Float>, max: Float?, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val px = 5.dp.toPx(); val gap = 1.5.dp.toPx()
        val cols = floor(size.width / (px + gap)).toInt()
        val rows = floor(size.height / (px + gap)).toInt().coerceAtLeast(1)
        val data = series.takeLast(cols)
        val top = max ?: (data.maxOrNull() ?: 1f).coerceAtLeast(1f) * 1.1f
        val startCol = cols - data.size
        data.forEachIndexed { i, v ->
            val h = ((v / top).coerceIn(0f, 1f) * rows).toInt().coerceAtLeast(if (v > 0) 1 else 0)
            for (r in 0 until h) {
                val c = if (r == h - 1) Color.White else color.copy(alpha = 0.5f + 0.5f * r / rows)
                drawRect(c, Offset((startCol + i) * (px + gap), size.height - (r + 1) * (px + gap)), Size(px, px))
            }
        }
    }
}

/* =========================================================== skin backgrounds */

@Composable
fun SkinBackground(skin: Skin) {
    when (skin.id) {
        SkinId.GLASS -> AuroraCanvas()
        SkinId.CYBER -> CyberBackground()
        SkinId.STEAM -> SteamBackground()
        SkinId.PIXEL -> PixelBackground()
        SkinId.RETRO -> RetroBackground()
    }
}

@Composable
private fun time(periodMs: Int): Float {
    val t by rememberInfiniteTransition(label = "bg").animateFloat(
        0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    return t
}

@Composable
fun AuroraCanvas() {
    val t = time(60_000) * 2 * PI.toFloat()
    Canvas(Modifier.fillMaxSize()) {
        drawRect(C.bg)
        val m = max(size.width, size.height)
        fun blob(color: Color, cx: Float, cy: Float, r: Float, phase: Float) {
            val c = Offset(size.width * cx + m * 0.08f * cos(t + phase), size.height * cy + m * 0.06f * sin(t * 1.3f + phase))
            drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), c, m * r), m * r, c)
        }
        blob(Color(0xCCE0483E), 0.15f, 0.1f, 0.55f, 0f)
        blob(Color(0xAAFF9A7A), 0.9f, 0.2f, 0.45f, 2f)
        blob(Color(0xAA2C6E63), 0.45f, 1.05f, 0.55f, 4f)
        blob(Color(0x997A2D5A), 0.85f, 0.95f, 0.4f, 1f)
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0x73000000)), center, m * 0.8f))
    }
}

@Composable
private fun CyberBackground() {
    val t = time(4_000)
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF07040F), Color(0xFF1A0730), Color(0xFF2B0A3D))))
        val hz = size.height * 0.58f
        // neon sun
        val sunC = Offset(size.width * 0.5f, hz)
        val sunR = min(size.width, size.height) * 0.28f
        drawCircle(Brush.verticalGradient(listOf(Color(0xFFFCEE0A), Color(0xFFFF2BD6)), sunC.y - sunR, sunC.y), sunR, sunC)
        var y = sunC.y - sunR * 0.5f; var k = 2f
        while (y < sunC.y) { drawRect(Color(0xFF1A0730), Offset(sunC.x - sunR, y), Size(sunR * 2, k)); y += 10f + k * 2; k += 1.5f }
        drawRect(Color(0xFF07040F), Offset(0f, hz), Size(size.width, size.height - hz))
        // perspective grid
        val grid = Color(0xFFFF2BD6)
        for (i in -14..14) {
            val xTop = size.width / 2 + i * size.width * 0.03f
            val xBot = size.width / 2 + i * size.width * 0.18f
            drawLine(grid.copy(alpha = 0.6f), Offset(xTop, hz), Offset(xBot, size.height), 1.5f)
        }
        for (j in 0 until 14) {
            val z = ((j + t) / 14f)
            val yy = hz + (size.height - hz) * z * z
            drawLine(grid.copy(alpha = 0.25f + 0.6f * z), Offset(0f, yy), Offset(size.width, yy), 1.5f)
        }
        drawLine(Color(0xFF00F0FF), Offset(0f, hz), Offset(size.width, hz), 2f)
    }
}

private fun gear(c: Offset, r: Float, teeth: Int): Path = Path().apply {
    val n = teeth * 4
    for (i in 0..n) {
        val a = 2 * PI * i / n
        val rr = if ((i / 2) % 2 == 0) r else r * 0.86f
        val p = Offset(c.x + (cos(a) * rr).toFloat(), c.y + (sin(a) * rr).toFloat())
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}

@Composable
private fun SteamBackground() {
    val t = time(90_000) * 360f
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.radialGradient(listOf(Color(0xFF5A3A1E), Color(0xFF2A1A0C), Color(0xFF120A04)), center, max(size.width, size.height) * 0.75f))
        val m = min(size.width, size.height)
        data class G(val x: Float, val y: Float, val r: Float, val teeth: Int, val dir: Float)
        listOf(G(0.12f, 0.2f, 0.32f, 14, 1f), G(0.42f, 0.02f, 0.18f, 9, -1.7f), G(0.9f, 0.75f, 0.42f, 18, 0.8f), G(0.62f, 1.0f, 0.2f, 10, -1.6f))
            .forEach { g ->
                val c = Offset(size.width * g.x, size.height * g.y)
                rotate(t * g.dir, c) {
                    val col = Color(0x33E6C36A)
                    drawPath(gear(c, m * g.r, g.teeth), col, style = Stroke(m * 0.012f))
                    drawCircle(col, m * g.r * 0.6f, c, style = Stroke(m * 0.008f))
                    drawCircle(col, m * g.r * 0.15f, c)
                    for (k in 0 until 6) {
                        val a = k * PI / 3
                        drawLine(col, c, c + Offset((cos(a) * m * g.r * 0.6f).toFloat(), (sin(a) * m * g.r * 0.6f).toFloat()), m * 0.01f)
                    }
                }
            }
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0x99000000)), center, max(size.width, size.height) * 0.8f))
    }
}

@Composable
private fun PixelBackground() {
    val t = time(3_000)
    val stars = remember { List(70) { Triple(Math.random().toFloat(), Math.random().toFloat() * 0.65f, Math.random().toFloat()) } }
    val city = remember { List(40) { 0.08f + Math.random().toFloat() * 0.22f } }
    Canvas(Modifier.fillMaxSize()) {
        val px = 6.dp.toPx()
        // banded (dithered-looking) sky
        val bands = listOf(Color(0xFF1B1140), Color(0xFF2E1A63), Color(0xFF4C2483), Color(0xFF7A3399), Color(0xFFB84C9E), Color(0xFFE77AA0), Color(0xFFFFB38A))
        val bh = size.height / bands.size
        bands.forEachIndexed { i, c -> drawRect(c, Offset(0f, i * bh), Size(size.width, bh + 1)) }
        stars.forEach { (x, y, ph) ->
            val on = ((t + ph) % 1f) < 0.7f
            if (on) drawRect(Color.White, Offset(floor(x * size.width / px) * px, floor(y * size.height / px) * px), Size(px / 2, px / 2))
        }
        // pixel moon
        val mc = Offset(size.width * 0.78f, size.height * 0.2f); val mr = min(size.width, size.height) * 0.09f
        var yy = mc.y - mr
        while (yy < mc.y + mr) {
            var xx = mc.x - mr
            while (xx < mc.x + mr) {
                val d = (Offset(xx, yy) - mc).getDistance()
                if (d < mr) drawRect(if ((Offset(xx + mr * 0.4f, yy - mr * 0.2f) - mc).getDistance() < mr * 0.8f) Color(0xFFFFF4C8) else Color(0xFFFFE08A), Offset(xx, yy), Size(px, px))
                xx += px
            }
            yy += px
        }
        // skyline with lit windows
        val bw = size.width / city.size
        city.forEachIndexed { i, h ->
            val top = size.height * (1f - h)
            drawRect(Color(0xFF140B2E), Offset(i * bw, top), Size(bw + 1, size.height - top))
            var wy = top + px
            while (wy < size.height - px) {
                if (((i * 7 + (wy / px).toInt() * 3) % 5) == 0) drawRect(Color(0xFFFFD36E), Offset(i * bw + bw / 3, wy), Size(px / 2, px / 2))
                wy += px * 1.5f
            }
        }
    }
}

@Composable
private fun RetroBackground() {
    val t = time(120_000) * 30f
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF1F7A78), Color(0xFF6FB3A0), Color(0xFFF2C46B), Color(0xFFE5763D))))
        val c = Offset(size.width / 2, size.height * 1.05f)
        val r = max(size.width, size.height) * 1.3f
        for (i in 0 until 24) {
            if (i % 2 == 0) drawArc(Color(0x1AFFF4D6), -180f + i * 7.5f + t % 15f, 7.5f, true, topLeft = c - Offset(r, r), size = Size(r * 2, r * 2))
        }
        // racing stripes
        val sy = size.height * 0.86f; val sh = size.height * 0.022f
        listOf(Color(0xFFF6EEDA), Color(0xFFE5763D), Color(0xFF7A3B1E)).forEachIndexed { i, col ->
            drawRect(col, Offset(0f, sy + i * sh * 1.6f), Size(size.width, sh))
        }
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0x66000000)), center, max(size.width, size.height) * 0.9f))
    }
}
