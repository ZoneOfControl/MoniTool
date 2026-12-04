package com.monitool.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import com.monitool.app.i18n.S

object C {
    val bg = Color(0xFF120C18)
    val cpu = Color(0xFF3EE6C4)
    val gpu = Color(0xFF5FB4FF)
    val ram = Color(0xFFC78BFF)
    val net = Color(0xFFFFD24A)
    val disk = Color(0xFFFF8A6B)
    val warn = Color(0xFFFF6B5B)
    val ok = Color(0xFF3EE68A)
    val dim = Color(0x9EFFFFFF)
    val glass = Color(0x1FFFFFFF)
    val glassBorder = Color(0x2EFFFFFF)
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0x29FFFFFF), C.glass)))
            .border(1.dp, C.glassBorder, shape)
            .padding(14.dp),
        content = content,
    )
}

/** Line + soft fill sparkline. [max] null = auto-scale. */
@Composable
fun Sparkline(
    values: List<Float>, color: Color, modifier: Modifier = Modifier,
    max: Float? = 100f, second: List<Float>? = null, secondColor: Color = Color.White,
    capacity: Int = com.monitool.app.data.HISTORY,
) {
    Canvas(modifier) {
        val top = max ?: (maxOf(values.maxOrNull() ?: 0f, second?.maxOrNull() ?: 0f) * 1.15f).coerceAtLeast(1f)
        fun path(v: List<Float>): Path? {
            if (v.size < 2) return null
            val step = size.width / (capacity - 1)
            val off = (capacity - v.size) * step
            val p = Path()
            v.forEachIndexed { i, x ->
                val y = size.height - 2f - (x / top).coerceIn(0f, 1f) * (size.height - 6f)
                if (i == 0) p.moveTo(off, y) else p.lineTo(off + i * step, y)
            }
            return p
        }
        path(values)?.let { p ->
            val fill = Path().apply {
                addPath(p)
                lineTo(size.width, size.height); lineTo(size.width - (values.size - 1) * size.width / (capacity - 1), size.height); close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0f))))
            drawPath(p, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        second?.let { path(it) }?.let {
            drawPath(it, secondColor.copy(alpha = 0.8f), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
        }
    }
}

/* ---------------- formatting ---------------- */

fun speed(b: Double): Pair<String, String> = when {
    b >= 1024.0 * 1024 * 1024 -> "%.2f".format(b / (1024.0 * 1024 * 1024)) to "GB/s"
    b >= 1024.0 * 1024 -> (if (b >= 10 * 1024.0 * 1024) "%.0f" else "%.1f").format(b / (1024.0 * 1024)) to "MB/s"
    b >= 1024 -> (if (b >= 10 * 1024.0) "%.0f" else "%.1f").format(b / 1024) to "KB/s"
    else -> "%.0f".format(b) to "B/s"
}

fun speedStr(b: Double) = speed(b).let { "${it.first} ${it.second}" }

fun gb(b: Double) = "%.1f".format(b / (1024.0 * 1024 * 1024))

fun temp(c: Double?, fahrenheit: Boolean): String =
    if (c == null) "—" else if (fahrenheit) "%.0f°F".format(c * 9 / 5 + 32) else "%.0f°C".format(c)

fun uptime(s: Long): String {
    val d = s / 86400; val h = s % 86400 / 3600; val m = s % 3600 / 60
    return S.uptime(d, h, m)
}

/** Colour that turns orange/red as a temperature climbs. */
fun tempColor(c: Double?, base: Color): Color = when {
    c == null -> base
    c >= 90 -> C.warn
    c >= 80 -> Color(0xFFFFA24A)
    else -> base
}
