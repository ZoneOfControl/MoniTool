package com.monitool.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.monitool.app.data.Layout
import com.monitool.app.data.MAX_H
import com.monitool.app.data.Span
import com.monitool.app.data.Page
import com.monitool.app.data.Placed
import com.monitool.app.data.Widget
import com.monitool.app.data.WidgetGroup
import com.monitool.app.data.WidgetType
import com.monitool.app.data.pack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import com.monitool.app.i18n.S

/**
 * Home: swipeable pages of widgets on a 4 × 6 grid (8 × 3 in landscape).
 * Hold a widget (or tap "Edit") and everything starts to jiggle: drag to reorder, hold a dragged widget
 * at the screen edge to move it to the next page, − removes, the corner handle drags the size cell by cell.
 */
@Composable
fun HomeScreen(
    env: WidgetEnv, layout: Layout, update: ((Layout) -> Layout) -> Unit,
    onSensors: () -> Unit, onSettings: () -> Unit, onLeave: () -> Unit, onPage: (Page?) -> Unit,
) {
    val sk = Skins.of(env.settings.skin)
    val pager = rememberPagerState { layout.pages.size }
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var catalog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(controls, editing) { if (controls && !editing) { delay(4000); controls = false } }
    LaunchedEffect(pager, layout) {
        snapshotFlow { pager.currentPage }.collect { onPage(layout.pages.getOrNull(it)) }
    }
    val currentPage = layout.pages.getOrNull(pager.currentPage.coerceAtMost(layout.pages.lastIndex))

    // ---- burn-in protection ----
    // 1. every minute the whole dashboard moves to the next point of a small loop (±3 dp), so no edge or digit
    //    sits on the same pixels for hours; too slow and too small to notice.
    var shiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(env.settings.burnShift) { while (env.settings.burnShift) { delay(60_000); shiftStep++ } }
    val shift = if (env.settings.burnShift && !editing) BURN_SHIFT[shiftStep % BURN_SHIFT.size] else 0 to 0
    // 2. no touch for a while → dark overlay and the lowest backlight; the next touch only wakes it up.
    var lastTouch by remember { mutableLongStateOf(0L) }
    var dimmed by remember { mutableStateOf(false) }
    LaunchedEffect(lastTouch, env.settings.dimAfterMin, editing, catalog) {
        dimmed = false
        if (env.settings.dimAfterMin > 0 && !editing && !catalog) { delay(env.settings.dimAfterMin * 60_000L); dimmed = true }
    }
    val activity = androidx.compose.ui.platform.LocalContext.current as? com.monitool.app.MainActivity
    DisposableEffect(dimmed) {
        activity?.dimScreen(dimmed)
        onDispose { activity?.dimScreen(false) }
    }

    fun updatePage(id: String, f: (List<Widget>) -> List<Widget>) =
        update { l -> l.copy(pages = l.pages.map { if (it.id == id) it.copy(widgets = f(it.widgets)) else it }) }

    CompositionLocalProvider(LocalSkin provides sk, LocalTextStyle provides TextStyle(fontFamily = sk.font, color = sk.text)) {
        Box(
            Modifier.fillMaxSize()
                // sees every touch before the widgets do, without taking it from them
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press) lastTouch = e.changes.first().uptimeMillis
                        }
                    }
                }
                .safeDrawingPadding()
                .offset(shift.first.dp, shift.second.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = if (editing) 56.dp else 10.dp, bottom = 22.dp)) {
                val landscape = maxWidth > maxHeight
                val cols = if (landscape) 8 else 4
                val rows = if (landscape) 3 else 6
                val gap = 10.dp
                val cellW = (maxWidth - gap * (cols - 1)) / cols
                val cellH = (maxHeight - gap * (rows - 1)) / rows
                HorizontalPager(
                    pager, Modifier.fillMaxSize(), userScrollEnabled = !dragging, beyondViewportPageCount = 1,
                    key = { layout.pages.getOrNull(it)?.id ?: it },
                ) { pi ->
                    val page = layout.pages.getOrNull(pi) ?: return@HorizontalPager
                    PageGrid(
                        page, env, cols, cellW, cellH, gap, editing,
                        onEdit = { editing = true; controls = false },
                        onTapEmpty = { if (editing) editing = false else controls = !controls },
                        onDragging = { dragging = it },
                        onReorder = { from, to -> updatePage(page.id) { w -> w.toMutableList().apply { add(to, removeAt(from)) } } },
                        onRemove = { id -> updatePage(page.id) { w -> w.filterNot { it.id == id } } },
                        onSpan = { id, span -> updatePage(page.id) { w -> w.map { if (it.id == id) it.copy(span = span) else it } } },
                        onToPage = { wd, dir ->
                            val target = pi + dir
                            update { l ->
                                val pages = l.pages.map { p -> if (p.id == page.id) p.copy(widgets = p.widgets.filterNot { it.id == wd.id }) else p }.toMutableList()
                                if (target > pages.lastIndex) pages.add(Page(Layout.newId(), listOf(wd)))
                                else if (target >= 0) pages[target] = pages[target].copy(widgets = pages[target].widgets + wd)
                                l.copy(pages = pages)
                            }
                            scope.launch { delay(50); pager.animateScrollToPage(target.coerceAtLeast(0)) }
                        },
                    )
                }
            }

            // the strip under the grid brings the controls back even when widgets fill every cell
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(22.dp)
                    .pointerInput(editing) { detectTapGestures { if (!editing) controls = !controls } },
            )

            // page dots
            if (layout.pages.size > 1) Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                layout.pages.indices.forEach { i ->
                    val on = i == pager.currentPage
                    Box(Modifier.size(if (on) 8.dp else 6.dp).clip(CircleShape).background(if (on) sk.text else sk.dim.copy(alpha = 0.5f))
                        .clickable { scope.launch { pager.animateScrollToPage(i) } })
                }
            }

            // edit toolbar
            AnimatedVisibility(editing, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.padding(top = 6.dp, start = 8.dp, end = 8.dp).clip(RoundedCornerShape(50)).background(sk.pillBg)
                        .horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Pill(S.addWidgetPill, sk.pillText) { catalog = true }
                    Pill(S.addPagePill, sk.pillText) {
                        val at = pager.currentPage + 1
                        update { l -> l.copy(pages = l.pages.toMutableList().apply { add(at.coerceAtMost(size), Page(Layout.newId(), emptyList())) }) }
                        scope.launch { delay(50); pager.animateScrollToPage(at) }
                    }
                    if (layout.pages.size > 1) Pill(S.removePagePill, sk.pillText) {
                        if (currentPage?.widgets.isNullOrEmpty()) currentPage?.let { p -> update { l -> l.copy(pages = l.pages.filterNot { it.id == p.id }) } }
                        else confirmDelete = true
                    }
                    Pill(S.done, sk.cpu) { editing = false }
                }
            }

            // normal controls
            AnimatedVisibility(controls && !editing, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp, start = 8.dp, end = 8.dp), enter = fadeIn(), exit = fadeOut()) {
                // one slim line; on a narrow screen it scrolls sideways instead of wrapping into a tall blob
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(sk.pillBg).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    Pill(S.edit, sk.pillText) { editing = true; controls = false }
                    Pill(S.sensors, sk.pillText, onSensors)
                    Pill(S.settings, sk.pillText, onSettings)
                    Pill(S.otherPc, sk.pillText, onLeave)
                }
            }
        }

        // dimmed: one tap anywhere wakes the dashboard and goes no further
        if (dimmed) Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume(); lastTouch = android.os.SystemClock.uptimeMillis() } },
        )

        if (catalog) Catalog(env.locked, onDismiss = { catalog = false }) { t ->
            catalog = false
            if (env.locked(t)) { env.onPro(); return@Catalog }
            val p = currentPage ?: return@Catalog
            updatePage(p.id) { it + Layout.widget(t) }
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(S.deletePageQ) },
            text = { Text(S.deletePageHint(currentPage?.widgets?.size ?: 0)) },
            confirmButton = {
                TextButton({ confirmDelete = false; currentPage?.let { p -> update { l -> l.copy(pages = l.pages.filterNot { it.id == p.id }) } } }) { Text(S.delete) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(S.cancel) } },
        )
    }
}

/* =========================================================== one page */

@Composable
private fun PageGrid(
    page: Page, env: WidgetEnv, cols: Int, cellW: Dp, cellH: Dp, gap: Dp, editing: Boolean,
    onEdit: () -> Unit, onTapEmpty: () -> Unit, onDragging: (Boolean) -> Unit,
    onReorder: (Int, Int) -> Unit, onRemove: (String) -> Unit, onSpan: (String, Span) -> Unit,
    onToPage: (Widget, Int) -> Unit,
) {
    val density = LocalDensity.current
    val placed = remember(page.widgets, cols) { pack(page.widgets, cols) }
    val usedRows = placed.maxOfOrNull { it.row + it.h } ?: 0
    val stepX = with(density) { (cellW + gap).toPx() }
    val stepY = with(density) { (cellH + gap).toPx() }
    fun rectOf(p: Placed) = Rect(p.col * stepX, p.row * stepY, p.col * stepX + p.w * stepX - with(density) { gap.toPx() },
        p.row * stepY + p.h * stepY - with(density) { gap.toPx() })

    var dragId by remember { mutableStateOf<String?>(null) }
    var dragTopLeft by remember { mutableStateOf(Offset.Zero) }
    var edge by remember { mutableStateOf(0) } // -1 / +1 while a dragged widget is held at the left / right edge
    var pageWidth by remember { mutableStateOf(0f) }
    val latestPlaced by rememberUpdatedState(placed)
    val haptic = LocalHapticFeedback.current
    val gapPx = with(density) { gap.toPx() }

    // resize: the widget follows the finger freely, the grid snaps behind it (ghost frame) and neighbours reflow
    var resizeId by remember { mutableStateOf<String?>(null) }
    var resizeFrom by remember { mutableStateOf(Rect.Zero) }
    var resizeAcc by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(edge, dragId) {
        val id = dragId ?: return@LaunchedEffect
        val dir = edge
        if (dir == 0) return@LaunchedEffect
        delay(650)
        val wd = latestPlaced.firstOrNull { it.widget.id == id }?.widget ?: return@LaunchedEffect
        dragId = null; edge = 0; onDragging(false)
        onToPage(wd, dir)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxHeight = maxHeight
        pageWidth = with(density) { maxWidth.toPx() }
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = dragId == null)) {
            Box(
                Modifier.fillMaxWidth().height(maxOf(maxHeight, cellH * usedRows + gap * (usedRows - 1).coerceAtLeast(0)))
                    .pointerInput(Unit) { detectTapGestures(onTap = { onTapEmpty() }, onLongPress = { onEdit() }) },
            ) {
                if (page.widgets.isEmpty()) Text(
                    if (editing) S.emptyPageEditing else S.emptyPage,
                    color = LocalSkin.current.dim, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center),
                )
                resizeId?.let { id ->
                    latestPlaced.firstOrNull { it.widget.id == id }?.let { gp ->
                        val g = rectOf(gp)
                        val sk = LocalSkin.current
                        Box(
                            Modifier.offset { IntOffset(g.left.roundToInt(), g.top.roundToInt()) }
                                .size(with(density) { g.width.toDp() }, with(density) { g.height.toDp() })
                                .clip(RoundedCornerShape(20.dp)).background(sk.cpu.copy(alpha = 0.12f))
                                .border(2.dp, sk.cpu.copy(alpha = 0.8f), RoundedCornerShape(20.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text(gp.widget.span.let { "${it.w.coerceAtMost(cols)} × ${it.h}" }, color = sk.cpu, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                placed.forEachIndexed { index, p ->
                    key(p.widget.id) {
                        val isDragged = dragId == p.widget.id
                        val isResized = resizeId == p.widget.id
                        val r = rectOf(p)
                        val t = p.widget.type
                        val minW = t.min.w.coerceAtMost(cols) * stepX - gapPx
                        val minH = t.min.h * stepY - gapPx
                        WidgetSlot(
                            p, env, editing, isDragged, phase = index,
                            x = if (isDragged) dragTopLeft.x else r.left, y = if (isDragged) dragTopLeft.y else r.top,
                            w = with(density) { (if (isResized) (resizeFrom.width + resizeAcc.x).coerceIn(minW, cols * stepX - gapPx - r.left) else r.width).toDp() },
                            h = with(density) { (if (isResized) (resizeFrom.height + resizeAcc.y).coerceAtLeast(minH) else r.height).toDp() },
                            resizing = isResized,
                            onEdit = onEdit,
                            onDragStart = { dragId = p.widget.id; dragTopLeft = rectOf(latestPlaced.first { it.widget.id == p.widget.id }).topLeft; onDragging(true) },
                            onDrag = { d ->
                                dragTopLeft += d
                                val me = latestPlaced.firstOrNull { it.widget.id == p.widget.id } ?: return@WidgetSlot
                                val c = dragTopLeft + Offset(rectOf(me).width / 2, rectOf(me).height / 2)
                                edge = when { c.x < stepX * 0.25f -> -1; c.x > pageWidth - stepX * 0.25f -> 1; else -> 0 }
                                val target = latestPlaced.indexOfFirst { it.widget.id != p.widget.id && rectOf(it).contains(c) }
                                val from = latestPlaced.indexOf(me)
                                if (target >= 0 && target != from) onReorder(from, target)
                            },
                            onDragEnd = { dragId = null; edge = 0; onDragging(false) },
                            onRemove = { onRemove(p.widget.id) },
                            onResizeStart = {
                                resizeId = p.widget.id; resizeAcc = Offset.Zero
                                resizeFrom = rectOf(latestPlaced.first { it.widget.id == p.widget.id }); onDragging(true)
                            },
                            onResize = { d ->
                                resizeAcc += d
                                val cur = latestPlaced.firstOrNull { it.widget.id == p.widget.id }?.widget?.span ?: return@WidgetSlot
                                // snap at half a cell
                                val nw = ((resizeFrom.width + resizeAcc.x + gapPx) / stepX).roundToInt().coerceIn(t.min.w.coerceAtMost(cols), cols)
                                val nh = ((resizeFrom.height + resizeAcc.y + gapPx) / stepY).roundToInt().coerceIn(t.min.h, MAX_H)
                                if (nw != cur.w.coerceAtMost(cols) || nh != cur.h) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSpan(p.widget.id, Span(nw, nh))
                                }
                            },
                            onResizeEnd = { resizeId = null; onDragging(false) },
                        )
                    }
                }
            }
        }
    }
}

/* =========================================================== one widget */

@Composable
private fun WidgetSlot(
    p: Placed, env: WidgetEnv, editing: Boolean, dragged: Boolean, phase: Int,
    x: Float, y: Float, w: Dp, h: Dp,
    onEdit: () -> Unit, onDragStart: () -> Unit, onDrag: (Offset) -> Unit, onDragEnd: () -> Unit,
    onRemove: () -> Unit, resizing: Boolean,
    onResizeStart: () -> Unit, onResize: (Offset) -> Unit, onResizeEnd: () -> Unit,
) {
    val sk = LocalSkin.current
    val haptic = LocalHapticFeedback.current
    val slop = LocalViewConfiguration.current.touchSlop
    val editingNow by rememberUpdatedState(editing)
    val cbStart by rememberUpdatedState(onDragStart)
    val cbDrag by rememberUpdatedState(onDrag)
    val cbEnd by rememberUpdatedState(onDragEnd)
    val cbEdit by rememberUpdatedState(onEdit)

    // reflow glides, the dragged widget follows the finger exactly
    val ax by androidx.compose.animation.core.animateFloatAsState(x, if (dragged) tween(0) else spring(stiffness = 500f), label = "x")
    val ay by androidx.compose.animation.core.animateFloatAsState(y, if (dragged) tween(0) else spring(stiffness = 500f), label = "y")
    val aw by animateDpAsState(w, if (resizing) tween(0) else spring(stiffness = 500f), label = "w")
    val ah by animateDpAsState(h, if (resizing) tween(0) else spring(stiffness = 500f), label = "h")
    val rsStart by rememberUpdatedState(onResizeStart)
    val rsMove by rememberUpdatedState(onResize)
    val rsEnd by rememberUpdatedState(onResizeEnd)

    // the jiggle: each widget swings with its own period so the page shivers like an old iPhone's home screen
    val jiggle = rememberInfiniteTransition(label = "jiggle")
    val angle by jiggle.animateFloat(-1.1f, 1.1f, infiniteRepeatable(tween(115 + (phase * 37) % 50), RepeatMode.Reverse), label = "a")
    val bob by jiggle.animateFloat(-0.6f, 0.6f, infiniteRepeatable(tween(160 + (phase * 23) % 60), RepeatMode.Reverse), label = "b")

    Box(
        Modifier.offset { IntOffset(ax.roundToInt(), ay.roundToInt()) }
            .size(aw, ah)
            .zIndex(if (dragged || resizing) 10f else 0f)
            .graphicsLayer {
                if (editing && !dragged && !resizing) { rotationZ = angle; translationY = bob * density }
                if (dragged) { scaleX = 1.06f; scaleY = 1.06f; alpha = 0.92f }
            },
    ) {
        Box(
            Modifier.fillMaxSize()
                .then(if (dragged) Modifier.shadow(16.dp, RoundedCornerShape(22.dp)) else Modifier)
                .pointerInput(p.widget.type.holdToEdit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var dragNow = editingNow
                        if (!dragNow) {
                            if (!p.widget.type.holdToEdit) return@awaitEachGesture
                            // a still hold enters edit mode; any movement or lift lets the widget have the touch
                            val held = withTimeoutOrNull(550) {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                                    if (!c.pressed || ev.changes.size > 1 || (c.position - down.position).getDistance() > slop) return@withTimeoutOrNull false
                                }
                                @Suppress("UNREACHABLE_CODE") false
                            } == null
                            if (!held) return@awaitEachGesture
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            cbEdit()
                            dragNow = true
                        }
                        // edit mode: the widget itself gets no touches; a drag moves it
                        down.consume()
                        var moving = false
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val c = ev.changes.firstOrNull { it.id == down.id }
                            if (c == null || !c.pressed) { ev.changes.forEach { it.consume() }; break }
                            if (!moving && (c.position - down.position).getDistance() > slop) { moving = true; cbStart() }
                            if (moving) cbDrag(c.positionChange())
                            ev.changes.forEach { it.consume() }
                        }
                        if (moving) cbEnd()
                    }
                },
        ) {
            WidgetContent(p.widget, env, Modifier.fillMaxSize())
        }

        if (editing && !dragged) {
            // both controls stay inside the widget's bounds: touches outside a parent never reach its children
            RemoveBadge(sk.warn, Modifier.align(Alignment.TopStart), onRemove)
            ResizeHandle(
                sk.cpu, Modifier.align(Alignment.BottomEnd)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            rsStart()
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == down.id }
                                if (c == null || !c.pressed) break
                                rsMove(c.positionChange())
                                c.consume()
                            }
                            rsEnd()
                        }
                    },
            )
        }
    }
}

/**
 * Edit-mode corner buttons: a small dark disc with a thin ring and a drawn glyph, so they look the same
 * in every skin (no font glyphs) and stay readable over light and dark cards alike.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.cornerDisc(center: androidx.compose.ui.geometry.Offset, ring: Color) {
    val r = 13.dp.toPx()
    drawCircle(Color(0x33000000), r + 1.5.dp.toPx(), center.copy(y = center.y + 1.dp.toPx())) // soft shadow
    drawCircle(Color(0xEB16121C), r, center)
    drawCircle(ring.copy(alpha = 0.85f), r - 0.75.dp.toPx(), center, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
}

/** What you grab to resize: a ↖↘ arrow in a disc at the bottom-right corner, with a 44 dp touch area. */
@Composable
private fun ResizeHandle(color: Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier.size(44.dp)) {
        val c = androidx.compose.ui.geometry.Offset(size.width - 4.dp.toPx() - 13.dp.toPx(), size.height - 4.dp.toPx() - 13.dp.toPx())
        cornerDisc(c, color)
        val a = 5.dp.toPx(); val h = 3.5.dp.toPx(); val w = 1.8.dp.toPx()
        val cap = androidx.compose.ui.graphics.StrokeCap.Round
        val p1 = androidx.compose.ui.geometry.Offset(c.x - a, c.y - a)
        val p2 = androidx.compose.ui.geometry.Offset(c.x + a, c.y + a)
        drawLine(color, p1, p2, w, cap)
        drawLine(color, p1, p1.copy(x = p1.x + h), w, cap); drawLine(color, p1, p1.copy(y = p1.y + h), w, cap)
        drawLine(color, p2, p2.copy(x = p2.x - h), w, cap); drawLine(color, p2, p2.copy(y = p2.y - h), w, cap)
    }
}

/** Removes the widget: a − in a disc at the top-left corner, the mirror of [ResizeHandle]. */
@Composable
private fun RemoveBadge(color: Color, modifier: Modifier, onClick: () -> Unit) {
    androidx.compose.foundation.Canvas(modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick)) {
        val c = androidx.compose.ui.geometry.Offset(4.dp.toPx() + 13.dp.toPx(), 4.dp.toPx() + 13.dp.toPx())
        cornerDisc(c, color)
        val a = 5.dp.toPx()
        drawLine(color, c.copy(x = c.x - a), c.copy(x = c.x + a), 2.2.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

/* =========================================================== catalog */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Catalog(locked: (WidgetType) -> Boolean, onDismiss: () -> Unit, onPick: (WidgetType) -> Unit) {
    val sk = LocalSkin.current
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color(0xF2141018)) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            item { Text(S.addWidget, color = Color.White, fontSize = 22.sp, modifier = Modifier.padding(bottom = 8.dp)) }
            WidgetGroup.entries.forEach { g ->
                item(g.name) {
                    Text(g.title.uppercase(), color = C.dim, fontSize = 12.sp, letterSpacing = 1.sp,
                        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                }
                items(WidgetType.entries.filter { it.group == g }, key = { it.name }) { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(t) }.padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SizePreview(t.def, sk.cpu)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title + if (locked(t)) " · Pro" else "", color = Color.White, fontSize = 16.sp)
                            Text(t.hint, color = C.dim, fontSize = 12.sp)
                        }
                        Text(S.from(t.min.toString()), color = C.dim, fontSize = 11.sp)
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** A little 4-column grid with the widget's default footprint lit. */
@Composable
private fun SizePreview(span: com.monitool.app.data.Span, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(maxOf(span.h, 2).coerceAtMost(4)) { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(4) { c ->
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (c < span.w && r < span.h) color else Color(0x33FFFFFF)))
                }
            }
        }
    }
}

/** The burn-in loop, in dp: a slow walk around a 6 × 6 dp square, back to the start every 12 minutes. */
private val BURN_SHIFT = listOf(0 to 0, 2 to 1, 3 to 3, 1 to 3, -1 to 2, -3 to 3, -3 to 1, -2 to -1, -3 to -3, -1 to -3, 1 to -2, 3 to -1)
