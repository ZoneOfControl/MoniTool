package com.monitool.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import com.monitool.app.i18n.S

/** Widget sizes are in grid cells: the grid is 4 × 6 cells in portrait and 8 × 3 in landscape. */
data class Span(val w: Int, val h: Int) {
    override fun toString() = "$w×$h"
}

enum class WidgetGroup {
    TIME, PC, REMOTE, PHONE;

    val title: String get() = S.groupTitle(this)
}

/**
 * Every widget the catalog offers. [def] is the size it is added with, [min] the smallest it can be dragged to
 * (it can grow up to [MAX_W] × [MAX_H]);
 * [deck] widgets need the remote state from the PC; [holdToEdit] = false for surfaces that use a long press
 * themselves (the trackpad drags on a hold), those are edited via the "Edit" button.
 */
enum class WidgetType(
    val group: WidgetGroup, val def: Span, val min: Span,
    val deck: Boolean = false, val holdToEdit: Boolean = true,
) {
    CLOCK(WidgetGroup.TIME, Span(4, 2), Span(2, 1)),
    ANALOG(WidgetGroup.TIME, Span(2, 2), Span(1, 1)),
    CALENDAR(WidgetGroup.TIME, Span(2, 2), Span(2, 2)),
    STOPWATCH(WidgetGroup.TIME, Span(2, 1), Span(2, 1)),

    TEMPS(WidgetGroup.PC, Span(4, 2), Span(2, 2)),
    CPU(WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    GPU(WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    RAM(WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    NET(WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    CORES(WidgetGroup.PC, Span(4, 2), Span(2, 1)),
    DISKS(WidgetGroup.PC, Span(2, 2), Span(2, 1)),
    TOP(WidgetGroup.PC, Span(2, 2), Span(2, 2)),
    FANS(WidgetGroup.PC, Span(2, 2), Span(2, 1)),
    PING(WidgetGroup.PC, Span(2, 1), Span(2, 1)),
    SYSTEM(WidgetGroup.PC, Span(2, 1), Span(2, 1)),
    PC_BATTERY(WidgetGroup.PC, Span(1, 1), Span(1, 1)),
    APP(WidgetGroup.PC, Span(2, 1), Span(2, 1)),

    NOW_PLAYING(WidgetGroup.REMOTE, Span(4, 2), Span(2, 1), deck = true),
    VOLUME(WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),
    PINS(WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),
    TRACKPAD(WidgetGroup.REMOTE, Span(4, 2), Span(2, 2), deck = true, holdToEdit = false),
    KEYBOARD(WidgetGroup.REMOTE, Span(4, 1), Span(3, 1), deck = true),
    HOTKEYS(WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),
    MEDIA_KEYS(WidgetGroup.REMOTE, Span(2, 1), Span(2, 1), deck = true),
    POWER(WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),

    PHONE_BATTERY(WidgetGroup.PHONE, Span(1, 1), Span(1, 1)),
    ;

    val title: String get() = S.widgetTitle(this)
    val hint: String get() = S.widgetHint(this)

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name }
    }
}

const val MAX_W = 8
const val MAX_H = 8

data class Widget(val id: String, val type: WidgetType, val span: Span)

/** [s] limited to what [t] allows. */
fun fit(t: WidgetType, s: Span) = Span(s.w.coerceIn(t.min.w, MAX_W), s.h.coerceIn(t.min.h, MAX_H))

data class Page(val id: String, val widgets: List<Widget>)

data class Layout(val pages: List<Page>) {
    fun usesDeck() = pages.any { p -> p.widgets.any { it.type.deck } }

    fun toJson(): String = JSONObject().put("v", 1).put("pages", JSONArray().apply {
        pages.forEach { p ->
            put(JSONObject().put("id", p.id).put("w", JSONArray().apply {
                p.widgets.forEach { put(JSONObject().put("id", it.id).put("t", it.type.name).put("w", it.span.w).put("h", it.span.h)) }
            }))
        }
    }).toString()

    companion object {
        fun newId() = UUID.randomUUID().toString().substring(0, 8)
        fun widget(t: WidgetType, span: Span = t.def) = Widget(newId(), t, fit(t, span))

        fun parse(s: String?): Layout? = runCatching {
            val a = JSONObject(s!!).getJSONArray("pages")
            Layout((0 until a.length()).map { i ->
                val p = a.getJSONObject(i)
                val w = p.getJSONArray("w")
                Page(p.getString("id"), (0 until w.length()).mapNotNull { j ->
                    val o = w.getJSONObject(j)
                    val t = WidgetType.of(o.getString("t")) ?: return@mapNotNull null // widget removed in a newer version
                    val span = fit(t, Span(o.getInt("w"), o.getInt("h")))
                    Widget(o.getString("id"), t, span)
                })
            }).takeIf { it.pages.isNotEmpty() }
        }.getOrNull()

        /** First run: the old dashboard, the remote, and a mouse & keyboard page. */
        val default = Layout(listOf(
            Page(newId(), listOf(
                widget(WidgetType.CLOCK), widget(WidgetType.TEMPS),
                widget(WidgetType.CPU), widget(WidgetType.GPU), widget(WidgetType.RAM), widget(WidgetType.NET),
            )),
            Page(newId(), listOf(
                widget(WidgetType.NOW_PLAYING), widget(WidgetType.VOLUME), widget(WidgetType.PINS), widget(WidgetType.TRACKPAD),
            )),
            Page(newId(), listOf(
                widget(WidgetType.TRACKPAD, Span(4, 3)), widget(WidgetType.KEYBOARD), widget(WidgetType.HOTKEYS), widget(WidgetType.POWER),
            )),
        ))
    }
}

/** Where each widget lands on the grid: first-fit in reading order, like a phone home screen. */
data class Placed(val widget: Widget, val col: Int, val row: Int, val w: Int, val h: Int)

fun pack(widgets: List<Widget>, cols: Int): List<Placed> {
    val taken = mutableListOf<BooleanArray>()
    fun free(r: Int, c: Int, w: Int, h: Int): Boolean {
        for (y in r until r + h) {
            while (taken.size <= y) taken.add(BooleanArray(cols))
            for (x in c until c + w) if (taken[y][x]) return false
        }
        return true
    }
    return widgets.map { wd ->
        val w = wd.span.w.coerceAtMost(cols); val h = wd.span.h
        var r = 0
        while (true) {
            val c = (0..cols - w).firstOrNull { free(r, it, w, h) }
            if (c != null) {
                for (y in r until r + h) for (x in c until c + w) taken[y][x] = true
                return@map Placed(wd, c, r, w, h)
            }
            r++
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }
}
