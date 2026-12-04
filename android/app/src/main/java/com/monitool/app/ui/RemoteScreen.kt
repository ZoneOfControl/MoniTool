package com.monitool.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.data.ConnState
import com.monitool.app.data.DeckState
import com.monitool.app.data.NowPlaying
import com.monitool.app.data.Pin
import com.monitool.app.data.Settings
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal typealias Send = (String, Array<out Pair<String, Any>>) -> Unit

internal fun Send.go(a: String, vararg p: Pair<String, Any>) = this(a, p)

/** Shown in place of a remote widget until the PC sends its state, or when control is off on the PC. */
@Composable
internal fun DeckGate(deck: DeckState?, modifier: Modifier, content: @Composable (DeckState) -> Unit) {
    val sk = LocalSkin.current
    when {
        deck == null -> SkinCard(modifier) {
            Text("Чекаю на ПК…", color = sk.dim, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
        }
        !deck.allow -> SkinCard(modifier) {
            Text("Керування вимкнено на ПК:\nтрей → «Дозволити керування з телефона»", color = sk.dim, fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center))
        }
        else -> content(deck)
    }
}

@Composable
internal fun CardLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = LocalSkin.current.labelStyle(), maxLines = 1, modifier = modifier)
}

/* =========================================================== skin buttons */

internal fun Skin.buttonShape(): Shape = when (id) {
    SkinId.GLASS -> RoundedCornerShape(16.dp)
    SkinId.CYBER -> CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp)
    SkinId.STEAM -> RoundedCornerShape(10.dp)
    SkinId.PIXEL -> RectangleShape
    SkinId.RETRO -> RoundedCornerShape(50)
}

/**
 * A push button in the skin's material. [progress] 0..1 fills it from the left (hold-to-confirm).
 * [accent] tints the border/glyph; [lit] marks a toggle that is on.
 */
@Composable
internal fun SkinButton(
    modifier: Modifier = Modifier, accent: Color? = null, lit: Boolean = false, progress: Float = 0f,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
    padding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val sk = LocalSkin.current
    val a = accent ?: sk.cpu
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, label = "press")
    val shape = sk.buttonShape()
    val bg: Brush = when (sk.id) {
        SkinId.GLASS -> SolidColor(if (lit) a.copy(alpha = 0.28f) else Color(0x24FFFFFF))
        SkinId.CYBER -> SolidColor(if (lit) a.copy(alpha = 0.25f) else Color(0xE60A0814))
        SkinId.STEAM -> Brush.verticalGradient(listOf(Color(0xFF5A3A1E), Color(0xFF2E1B0C)))
        SkinId.PIXEL -> SolidColor(if (lit) a.copy(alpha = 0.45f) else Color(0xFF2A1B52))
        SkinId.RETRO -> Brush.verticalGradient(listOf(Color(0xFFFFF8E6), Color(0xFFE4D4AE)))
    }
    var m = modifier.scale(scale)
    if (sk.id == SkinId.PIXEL) m = m.drawBehind {
        val p = 4.dp.toPx()
        if (!pressed) drawRect(Color(0xFF0E0820), Offset(p, p), size) // hard shadow; pressing "sinks" the block
    }
    m = m.clip(shape).background(bg)
        .drawBehind { if (progress > 0f) drawRect(a.copy(alpha = 0.45f), size = Size(size.width * progress, size.height)) }
    m = when (sk.id) {
        SkinId.GLASS -> m.border(1.dp, if (lit) a else C.glassBorder, shape)
        SkinId.CYBER -> m.border(1.5.dp, a, shape)
        SkinId.STEAM, SkinId.RETRO -> m.border(2.5.dp, Brush.linearGradient(sk.dialBezel), shape)
        SkinId.PIXEL -> m.border(3.dp, if (lit) a else sk.ram, shape)
    }
    if (onClick != null) m = m.clickable(interaction, null, onClick = onClick)
    Box(m.padding(padding), contentAlignment = Alignment.Center) { content() }
}

/* =========================================================== glyphs */

internal enum class Glyph { PREV, PLAY, PAUSE, NEXT, SPEAKER, MUTED, ENTER, BACKSPACE }

@Composable
internal fun GlyphIcon(g: Glyph, color: Color, size: Dp = 22.dp) {
    Canvas(Modifier.size(size)) { drawGlyph(g, color) }
}

private fun DrawScope.drawGlyph(g: Glyph, c: Color) {
    val w = size.width; val h = size.height
    fun tri(x0: Float, x1: Float) = Path().apply { moveTo(x0, h * 0.18f); lineTo(x1, h / 2); lineTo(x0, h * 0.82f); close() }
    val stroke = Stroke(w * 0.09f, cap = StrokeCap.Round)
    when (g) {
        Glyph.PLAY -> drawPath(tri(w * 0.25f, w * 0.85f), c)
        Glyph.PAUSE -> {
            drawRoundRect(c, Offset(w * 0.22f, h * 0.18f), Size(w * 0.2f, h * 0.64f), CornerRadius(w * 0.04f))
            drawRoundRect(c, Offset(w * 0.58f, h * 0.18f), Size(w * 0.2f, h * 0.64f), CornerRadius(w * 0.04f))
        }
        Glyph.NEXT -> { drawPath(tri(w * 0.12f, w * 0.52f), c); drawPath(tri(w * 0.48f, w * 0.88f), c) }
        Glyph.PREV -> {
            fun l(x0: Float, x1: Float) = Path().apply { moveTo(x0, h * 0.18f); lineTo(x1, h / 2); lineTo(x0, h * 0.82f); close() }
            drawPath(l(w * 0.88f, w * 0.48f), c); drawPath(l(w * 0.52f, w * 0.12f), c)
        }
        Glyph.SPEAKER, Glyph.MUTED -> {
            drawPath(Path().apply {
                moveTo(w * 0.1f, h * 0.38f); lineTo(w * 0.28f, h * 0.38f); lineTo(w * 0.52f, h * 0.16f)
                lineTo(w * 0.52f, h * 0.84f); lineTo(w * 0.28f, h * 0.62f); lineTo(w * 0.1f, h * 0.62f); close()
            }, c)
            if (g == Glyph.SPEAKER) {
                drawArc(c, -50f, 100f, false, Offset(w * 0.42f, h * 0.3f), Size(w * 0.3f, h * 0.4f), style = stroke)
                drawArc(c, -50f, 100f, false, Offset(w * 0.4f, h * 0.14f), Size(w * 0.5f, h * 0.72f), style = stroke)
            } else {
                drawLine(c, Offset(w * 0.64f, h * 0.36f), Offset(w * 0.92f, h * 0.64f), stroke.width, StrokeCap.Round)
                drawLine(c, Offset(w * 0.92f, h * 0.36f), Offset(w * 0.64f, h * 0.64f), stroke.width, StrokeCap.Round)
            }
        }
        Glyph.ENTER -> {
            drawLine(c, Offset(w * 0.82f, h * 0.2f), Offset(w * 0.82f, h * 0.6f), stroke.width, StrokeCap.Round)
            drawLine(c, Offset(w * 0.82f, h * 0.6f), Offset(w * 0.2f, h * 0.6f), stroke.width, StrokeCap.Round)
            drawPath(Path().apply { moveTo(w * 0.1f, h * 0.6f); lineTo(w * 0.34f, h * 0.42f); lineTo(w * 0.34f, h * 0.78f); close() }, c)
        }
        Glyph.BACKSPACE -> {
            drawPath(Path().apply {
                moveTo(w * 0.08f, h / 2); lineTo(w * 0.32f, h * 0.22f); lineTo(w * 0.92f, h * 0.22f)
                lineTo(w * 0.92f, h * 0.78f); lineTo(w * 0.32f, h * 0.78f); close()
            }, c, style = Stroke(w * 0.07f))
            drawLine(c, Offset(w * 0.48f, h * 0.38f), Offset(w * 0.72f, h * 0.62f), stroke.width * 0.8f, StrokeCap.Round)
            drawLine(c, Offset(w * 0.72f, h * 0.38f), Offset(w * 0.48f, h * 0.62f), stroke.width * 0.8f, StrokeCap.Round)
        }
    }
}

/** Glyph colour that reads on the skin's button face. */
internal fun Skin.glyphColor() = if (id == SkinId.RETRO) text else if (id == SkinId.STEAM) Color(0xFFF2D488) else text

/* =========================================================== now playing */

@Composable
internal fun NowPlayingCard(m: NowPlaying?, loadImage: suspend (String) -> Bitmap?, send: Send, modifier: Modifier) {
    val sk = LocalSkin.current
    val art by produceState<Bitmap?>(null, m?.art) { value = m?.art?.let { loadImage(it) } }
    // the pixel skin gets its album art as 32×32 pixel art
    val shown = remember(art, sk.id) {
        art?.let { if (sk.id == SkinId.PIXEL) Bitmap.createScaledBitmap(it, 32, 32, true) else it }?.asImageBitmap()
    }
    val playing = m?.playing == true
    val cover: @Composable (Dp) -> Unit = { size ->
        Box(
            Modifier.size(size).clip(if (sk.id == SkinId.PIXEL) RectangleShape else RoundedCornerShape(12.dp))
                .background(sk.dim.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                filterQuality = if (sk.id == SkinId.PIXEL) FilterQuality.None else FilterQuality.Medium)
            else GlyphIcon(Glyph.PLAY, sk.dim.copy(alpha = 0.5f), size * 0.36f)
        }
    }
    val titles: @Composable (Modifier) -> Unit = { mod ->
        Column(mod) {
            CardLabel(m?.app?.ifEmpty { null } ?: "Зараз грає")
            Text(m?.title ?: "Нічого не грає", style = sk.numStyle(17.sp).copy(shadow = null),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!m?.artist.isNullOrEmpty()) Text(m!!.artist, color = sk.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    SkinCard(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val maxHeight = maxHeight; val maxWidth = maxWidth
            when {
                maxHeight < 80.dp -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    cover(maxHeight)
                    Spacer(Modifier.width(10.dp))
                    titles(Modifier.weight(1f))
                    MediaButtons(playing, send, Modifier.width(150.dp), compact = true)
                }
                maxWidth < 220.dp -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        cover(minOf(56.dp, maxHeight * 0.3f))
                        Spacer(Modifier.width(8.dp))
                        CardLabel(m?.app?.ifEmpty { null } ?: "Зараз грає", Modifier.weight(1f))
                    }
                    Text(m?.title ?: "Нічого не грає", style = sk.numStyle(15.sp).copy(shadow = null), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    MediaButtons(playing, send, Modifier.fillMaxWidth(), compact = true)
                }
                else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        cover(minOf(maxHeight * 0.5f, 160.dp))
                        Spacer(Modifier.width(14.dp))
                        titles(Modifier.weight(1f))
                    }
                    if (m?.dur != null && m.dur > 0) {
                        Column {
                            SkinBar(((m.pos ?: 0.0) / m.dur).toFloat(), sk.net)
                            Row(Modifier.fillMaxWidth().padding(end = 12.dp)) {
                                Text(mmss(m.pos), color = sk.dim, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                Text(mmss(m.dur), color = sk.dim, fontSize = 11.sp)
                            }
                        }
                    }
                    MediaButtons(playing, send, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** ⏮ ⏯ ⏭ in the skin's buttons. */
@Composable
internal fun MediaButtons(playing: Boolean, send: Send, modifier: Modifier, compact: Boolean = false) {
    val sk = LocalSkin.current
    val g = if (compact) 18.dp else 22.dp
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
        SkinButton(Modifier.weight(1f), onClick = { send.go("media", "k" to "prev") }) { GlyphIcon(Glyph.PREV, sk.glyphColor(), g) }
        SkinButton(Modifier.weight(1.4f), accent = sk.net, lit = playing, onClick = { send.go("media", "k" to "play") }) {
            GlyphIcon(if (playing) Glyph.PAUSE else Glyph.PLAY, sk.glyphColor(), g + 4.dp)
        }
        SkinButton(Modifier.weight(1f), onClick = { send.go("media", "k" to "next") }) { GlyphIcon(Glyph.NEXT, sk.glyphColor(), g) }
    }
}

private fun mmss(s: Double?): String {
    val t = (s ?: 0.0).toLong()
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t % 3600 / 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}

/* =========================================================== volume */

@Composable
internal fun VolumeCard(deck: DeckState, onVolume: (Double) -> Unit, send: Send, modifier: Modifier) {
    val sk = LocalSkin.current
    val vol = deck.vol ?: 0.0
    val haptic = LocalHapticFeedback.current
    var lastSent by remember { mutableStateOf(-1) }
    val change: (Float) -> Unit = { f ->
        val pct = Math.round(f.coerceIn(0f, 1f) * 100)
        if (pct != lastSent) {
            if (pct % 10 == 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) // a detent every 10 %
            lastSent = pct
            onVolume(pct / 100.0)
        }
    }
    SkinCard(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val maxHeight = maxHeight; val maxWidth = maxWidth
            val tall = maxHeight > 90.dp
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    CardLabel("Гучність ПК")
                    Text(if (deck.vol == null) "—" else "%.0f%%".format(vol * 100),
                        style = sk.numStyle(if (tall) 30.sp else 22.sp).copy(color = if (deck.mute) sk.dim else sk.text))
                    if (tall && maxWidth > 260.dp) Text(if (deck.mute) "звук вимкнено" else "кнопки гучності телефона теж працюють", color = sk.dim, fontSize = 10.sp)
                    if (sk.gauge != GaugeKind.DIAL) {
                        Spacer(Modifier.height(4.dp))
                        LinearVolume(vol.toFloat(), deck.mute, change, Modifier.fillMaxWidth().height(if (tall) 40.dp else 26.dp))
                    }
                }
                if (sk.gauge == GaugeKind.DIAL) {
                    Spacer(Modifier.width(6.dp))
                    VolumeKnob(vol.toFloat(), deck.mute, change, Modifier.size(minOf(maxHeight, 140.dp, maxWidth * 0.45f)))
                }
                Spacer(Modifier.width(8.dp))
                SkinButton(accent = sk.warn, lit = deck.mute, onClick = { send.go("mute") }) {
                    GlyphIcon(if (deck.mute) Glyph.MUTED else Glyph.SPEAKER, if (deck.mute) sk.warn else sk.glyphColor(), 22.dp)
                }
            }
        }
    }
}

/** Horizontal fader: a smooth glass bar, neon segments or pixel blocks. Drag or tap anywhere on it. */
@Composable
private fun LinearVolume(v: Float, muted: Boolean, onChange: (Float) -> Unit, modifier: Modifier) {
    val sk = LocalSkin.current
    val cb by rememberUpdatedState(onChange)
    val color = if (muted) sk.dim else sk.net
    Canvas(
        modifier
            .pointerInput(Unit) { detectTapGestures { cb(it.x / size.width) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { cb(it.x / size.width) }) { ch, _ -> cb(ch.position.x / size.width) }
            },
    ) {
        val f = v.coerceIn(0f, 1f)
        when (sk.gauge) {
            GaugeKind.NEON, GaugeKind.PIXEL -> {
                val n = if (sk.gauge == GaugeKind.NEON) 20 else 12
                val gap = (if (sk.gauge == GaugeKind.NEON) 3 else 5).dp.toPx()
                val w = (size.width - gap * (n - 1)) / n
                for (i in 0 until n) {
                    val on = i < Math.round(f * n)
                    // neon: bars grow taller to the right like an EQ; pixel: equal blocks
                    val hh = if (sk.gauge == GaugeKind.NEON) size.height * (0.35f + 0.65f * i / (n - 1)) else size.height * 0.7f
                    drawRect(if (on) color else color.copy(alpha = 0.15f), Offset(i * (w + gap), size.height - hh), Size(w, hh))
                }
            }
            else -> {
                val th = 10.dp.toPx(); val y = size.height / 2 - th / 2
                drawRoundRect(Color(0x24FFFFFF), Offset(0f, y), Size(size.width, th), CornerRadius(th / 2))
                drawRoundRect(color, Offset(0f, y), Size(size.width * f, th), CornerRadius(th / 2))
                drawCircle(Color.White, 13.dp.toPx(), Offset((size.width * f).coerceIn(13.dp.toPx(), size.width - 13.dp.toPx()), size.height / 2))
            }
        }
    }
}

/** Rotary knob for the dial skins (brass in steampunk, chrome in retro): 270° sweep, turn it with a finger. */
@Composable
private fun VolumeKnob(v: Float, muted: Boolean, onChange: (Float) -> Unit, modifier: Modifier) {
    val sk = LocalSkin.current
    val cb by rememberUpdatedState(onChange)
    val start = 135f; val sweep = 270f
    Canvas(
        modifier.pointerInput(Unit) {
            fun angleToF(p: Offset): Float {
                val a = Math.toDegrees(atan2((p.y - size.height / 2).toDouble(), (p.x - size.width / 2).toDouble())).toFloat()
                var rel = (a - start + 360f) % 360f
                if (rel > sweep) rel = if (rel - sweep < (360f - sweep) / 2) sweep else 0f // dead zone at the bottom snaps to the nearest end
                return rel / sweep
            }
            detectDragGestures(onDragStart = { cb(angleToF(it)) }) { ch, _ -> cb(angleToF(ch.position)) }
        },
    ) {
        val r = size.minDimension / 2
        val c = center
        val f = v.coerceIn(0f, 1f)
        // scale ticks around the knob
        for (i in 0..10) {
            val a = Math.toRadians((start + sweep * i / 10).toDouble())
            val lit = i / 10f <= f && !muted
            val o = Offset(c.x + cos(a).toFloat() * r * 0.97f, c.y + sin(a).toFloat() * r * 0.97f)
            val inn = Offset(c.x + cos(a).toFloat() * r * 0.84f, c.y + sin(a).toFloat() * r * 0.84f)
            drawLine(if (lit) sk.net else sk.dim.copy(alpha = 0.5f), inn, o, (if (i % 5 == 0) 3 else 2).dp.toPx(), StrokeCap.Round)
        }
        val kr = r * 0.72f
        drawCircle(Brush.sweepGradient(sk.dialBezel, c), kr, c) // knurled bezel
        drawCircle(Brush.radialGradient(sk.dialFace, c - Offset(kr * 0.3f, kr * 0.3f), kr * 1.4f), kr * 0.82f, c)
        // grip ridges
        for (i in 0 until 24) {
            val a = Math.toRadians(i * 15.0)
            drawLine(Color(0x33000000), Offset(c.x + cos(a).toFloat() * kr * 0.84f, c.y + sin(a).toFloat() * kr * 0.84f),
                Offset(c.x + cos(a).toFloat() * kr * 0.98f, c.y + sin(a).toFloat() * kr * 0.98f), 1.5.dp.toPx())
        }
        val a = Math.toRadians((start + sweep * f).toDouble())
        drawLine(sk.needle, Offset(c.x + cos(a).toFloat() * kr * 0.25f, c.y + sin(a).toFloat() * kr * 0.25f),
            Offset(c.x + cos(a).toFloat() * kr * 0.72f, c.y + sin(a).toFloat() * kr * 0.72f), 4.dp.toPx(), StrokeCap.Round)
        drawCircle(sk.dialTicks.copy(alpha = 0.6f), kr * 0.1f, c)
    }
}

/* =========================================================== taskbar apps */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PinsCard(pins: List<Pin>, loadImage: suspend (String) -> Bitmap?, send: Send, modifier: Modifier) {
    val sk = LocalSkin.current
    val haptic = LocalHapticFeedback.current
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardLabel("Програми з панелі задач")
            FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pins.forEach { p ->
                    val icon by produceState<Bitmap?>(null, p.icon) { value = p.icon?.let { loadImage(it) } }
                    var flash by remember { mutableStateOf(0) }
                    val glow = remember { Animatable(0f) }
                    LaunchedEffect(flash) { if (flash > 0) { glow.snapTo(1f); glow.animateTo(0f, tween(700, easing = LinearEasing)) } }
                    Column(
                        Modifier.width(68.dp).clip(RoundedCornerShape(12.dp))
                            .background(sk.cpu.copy(alpha = 0.3f * glow.value))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                flash++
                                send.go("launch", "id" to p.id)
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            icon?.let { Image(it.asImageBitmap(), p.name, Modifier.fillMaxSize(),
                                filterQuality = if (sk.id == SkinId.PIXEL) FilterQuality.None else FilterQuality.Medium) }
                                ?: Text(p.name.take(1), style = sk.numStyle(22.sp))
                        }
                        Text(p.name, fontSize = 10.sp, color = sk.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 2.dp))
                    }
                }
            }
        }
    }
}

/* =========================================================== trackpad */

/**
 * One finger moves the pointer (with acceleration), tap = left click, two-finger tap = right click,
 * two-finger drag = scroll, hold still for half a second then drag = drag & drop.
 */
@Composable
internal fun TrackpadCard(send: Send, modifier: Modifier) {
    val sk = LocalSkin.current
    val haptic = LocalHapticFeedback.current
    val slop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    val touch = remember { mutableFloatStateOf(0f) } // >0 while a finger is down: lights the surface
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                CardLabel("Тачпад", Modifier.weight(1f))
                Text(if (dragging) "перетягування…" else "дотик — клік · два пальці — меню / прокрутка", color = sk.dim, fontSize = 10.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Canvas(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(if (sk.id == SkinId.PIXEL) 0.dp else 12.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            touch.floatValue = 1f
                            val t0 = down.uptimeMillis
                            var maxPointers = 1
                            var travel = 0f
                            var accX = 0f; var accY = 0f; var accScroll = 0f; var accHScroll = 0f
                            var holdDrag = false
                            while (true) {
                                val ev = awaitPointerEvent()
                                val pressed = ev.changes.filter { it.pressed }
                                maxPointers = maxOf(maxPointers, pressed.size)
                                if (pressed.isEmpty()) break
                                val d = pressed.map { it.positionChange() }.reduce { a, b -> a + b } / pressed.size.toFloat()
                                travel += d.getDistance()
                                if (!holdDrag && maxPointers == 1 && travel < slop && ev.changes.first().uptimeMillis - t0 > 500) {
                                    holdDrag = true
                                    dragging = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    send.go("btn", "b" to "left", "down" to true)
                                }
                                if (pressed.size >= 2) {
                                    accScroll += d.y; accHScroll += d.x
                                    val notches = (accScroll / 6f).toInt()
                                    val hn = (accHScroll / 6f).toInt()
                                    if (notches != 0 || hn != 0) {
                                        // natural scrolling: content follows the fingers
                                        send.go("scroll", "dy" to notches * 20, "dx" to -hn * 20)
                                        accScroll -= notches * 6f; accHScroll -= hn * 6f
                                    }
                                } else if (maxPointers == 1) {
                                    // in dp, so phones with any pixel density feel the same; Windows adds its own pointer acceleration on top
                                    val dd = d / density
                                    val gain = 1.2f + (dd.getDistance() / 6f).coerceAtMost(2f) // slow = precise, fast = far
                                    accX += dd.x * gain; accY += dd.y * gain
                                    val ix = accX.toInt(); val iy = accY.toInt()
                                    if (ix != 0 || iy != 0) { send.go("move", "dx" to ix, "dy" to iy); accX -= ix; accY -= iy }
                                }
                                ev.changes.forEach { it.consume() }
                            }
                            touch.floatValue = 0f
                            if (holdDrag) {
                                send.go("btn", "b" to "left", "down" to false)
                                dragging = false
                            } else if (travel < slop * 2) {
                                send.go("click", "b" to if (maxPointers >= 2) "right" else "left")
                                scope.launch { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            }
                        }
                    },
            ) {
                // surface: dot grid, cyber gets a neon grid, pixel a chunky checker
                val step = 18.dp.toPx()
                val col = (if (touch.floatValue > 0f || dragging) sk.cpu else sk.dim).copy(alpha = if (touch.floatValue > 0f) 0.35f else 0.18f)
                when (sk.id) {
                    SkinId.CYBER -> {
                        var x = 0f; while (x < size.width) { drawLine(col, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                        var y = 0f; while (y < size.height) { drawLine(col, Offset(0f, y), Offset(size.width, y), 1f); y += step }
                    }
                    SkinId.PIXEL -> {
                        val s = 8.dp.toPx(); var i = 0
                        var y = 0f; while (y < size.height) { var x = if (i % 2 == 0) 0f else s; while (x < size.width) { drawRect(col.copy(alpha = col.alpha * 0.5f), Offset(x, y), Size(s, s)); x += 2 * s }; y += s; i++ }
                    }
                    else -> {
                        var y = step / 2; while (y < size.height) { var x = step / 2; while (x < size.width) { drawCircle(col, 1.6.dp.toPx(), Offset(x, y)); x += step }; y += step }
                    }
                }
                drawRect(col, style = Stroke(1.dp.toPx()))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinButton(Modifier.weight(1f), onClick = { send.go("click", "b" to "left") }) { Text("Лівий", fontSize = 13.sp, color = sk.glyphColor()) }
                SkinButton(Modifier.weight(1f), onClick = { send.go("click", "b" to "middle") }) { Text("•", fontSize = 13.sp, color = sk.glyphColor()) }
                SkinButton(Modifier.weight(1f), onClick = { send.go("click", "b" to "right") }) { Text("Правий", fontSize = 13.sp, color = sk.glyphColor()) }
            }
        }
    }
}

/* =========================================================== keyboard */

private val HOTKEYS = listOf(
    "Робочий стіл" to "win+d", "Alt+Tab" to "alt+tab", "Закрити" to "alt+f4", "Скріншот" to "win+shift+s",
    "Диспетчер" to "ctrl+shift+esc", "Копіювати" to "ctrl+c", "Вставити" to "ctrl+v", "Скасувати" to "ctrl+z",
    "Esc" to "esc", "Пробіл" to "space", "F11" to "f11", "←" to "left", "→" to "right", "↑" to "up", "↓" to "down",
)

/** A text line typed on the PC as Unicode; ⌫ and ↵ act on the PC when the line is empty. */
@Composable
internal fun KeyboardCard(send: Send, modifier: Modifier) {
    val sk = LocalSkin.current
    var text by remember { mutableStateOf("") }
    val submit = { if (text.isNotEmpty()) { send.go("text", "s" to text); text = "" } }
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            CardLabel("Клавіатура")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.weight(1f).clip(sk.buttonShape()).background(sk.dim.copy(alpha = 0.12f))
                        .border(1.dp, sk.dim.copy(alpha = 0.4f), sk.buttonShape()).padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    if (text.isEmpty()) Text("Надрукувати на ПК…", color = sk.dim, fontSize = 15.sp, maxLines = 1)
                    BasicTextField(
                        text, { text = it }, Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 15.sp, color = sk.text),
                        cursorBrush = SolidColor(sk.cpu), singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submit() }),
                    )
                }
                SkinButton(onClick = { if (text.isEmpty()) send.go("keys", "k" to "backspace") else text = text.dropLast(1) }) {
                    GlyphIcon(Glyph.BACKSPACE, sk.glyphColor(), 20.dp)
                }
                SkinButton(accent = sk.ok, onClick = { if (text.isEmpty()) send.go("keys", "k" to "enter") else submit() }) {
                    GlyphIcon(Glyph.ENTER, sk.glyphColor(), 20.dp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HotkeysCard(send: Send, modifier: Modifier) {
    val sk = LocalSkin.current
    SkinCard(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardLabel("Гарячі клавіші")
            FlowRow(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HOTKEYS.forEach { (label, keys) ->
                    SkinButton(onClick = { send.go("keys", "k" to keys) }) { Text(label, fontSize = 13.sp, color = sk.glyphColor()) }
                }
            }
        }
    }
}

/* =========================================================== power */

private data class PowerAction(val key: String, val label: String, val short: String, val hold: Boolean)

private val POWER = listOf(
    PowerAction("lock", "Заблокувати", "Блок", false),
    PowerAction("screen", "Вимкнути екран", "Екран", false),
    PowerAction("sleep", "Сон", "Сон", true),
    PowerAction("restart", "Перезапуск", "Рестарт", true),
    PowerAction("shutdown", "Вимкнути", "Вимк.", true),
)

/**
 * The buttons always fill the widget exactly: two rows (2 + 3) when it is tall enough,
 * otherwise one row of five with short labels, so nothing is ever cut off at the bottom.
 */
@Composable
internal fun PowerCard(send: Send, modifier: Modifier) {
    val sk = LocalSkin.current
    SkinCard(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val twoRows = maxHeight >= 96.dp
            val w = maxWidth
            val gap = if (w < 240.dp) 6.dp else 8.dp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardLabel("Живлення", Modifier.weight(1f))
                    if (w >= 260.dp) Text("сон і вимкнення — утримуйте", color = sk.dim, fontSize = 10.sp, maxLines = 1)
                }
                val rows = if (twoRows) listOf(POWER.take(2), POWER.drop(2)) else listOf(POWER)
                rows.forEach { row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { p ->
                            val label = if (twoRows || w >= 560.dp) p.label else p.short
                            PowerButton(p, label, Modifier.weight(1f).fillMaxHeight(), send)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerButton(p: PowerAction, label: String, modifier: Modifier, send: Send) {
    val sk = LocalSkin.current
    val fire = { send.go("power", "k" to p.key) }
    if (p.hold) HoldButton(label, if (p.key == "sleep") sk.gpu else sk.warn, modifier, fire)
    else SkinButton(modifier, padding = PaddingValues(horizontal = 4.dp), onClick = fire) { PowerLabel(label, sk.glyphColor()) }
}

@Composable
private fun PowerLabel(text: String, color: Color) =
    Text(text, fontSize = 13.sp, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center, fontWeight = FontWeight.Medium)

/** Fires only after being held for 1.2 s; the button fills up as you hold, so a stray tap never turns the PC off. */
@Composable
private fun HoldButton(label: String, accent: Color, modifier: Modifier, onFire: () -> Unit) {
    val sk = LocalSkin.current
    val haptic = LocalHapticFeedback.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val fire by rememberUpdatedState(onFire)
    val interaction = remember { MutableInteractionSource() }
    SkinButton(
        modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                val press = androidx.compose.foundation.interaction.PressInteraction.Press(it)
                interaction.emit(press)
                val job = scope.launch {
                    progress.snapTo(0f)
                    progress.animateTo(1f, tween(1200, easing = LinearEasing))
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    fire()
                }
                tryAwaitRelease()
                interaction.emit(androidx.compose.foundation.interaction.PressInteraction.Release(press))
                job.cancel()
                scope.launch { progress.animateTo(0f, tween(250)) }
            })
        },
        accent = accent, progress = progress.value, interaction = interaction, padding = PaddingValues(horizontal = 4.dp),
    ) {
        PowerLabel(label, if (progress.value > 0f) sk.text else sk.glyphColor())
    }
}
