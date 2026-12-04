package com.monitool.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Widget sizes are in grid cells: the grid is 4 × 6 cells in portrait and 8 × 3 in landscape. */
data class Span(val w: Int, val h: Int) {
    override fun toString() = "$w×$h"
}

enum class WidgetGroup(val title: String) {
    TIME("Час"),
    PC("Компʼютер"),
    REMOTE("Пульт"),
    PHONE("Телефон"),
}

/**
 * Every widget the catalog offers. [def] is the size it is added with, [min] the smallest it can be dragged to
 * (it can grow up to [MAX_W] × [MAX_H]);
 * [deck] widgets need the remote state from the PC; [holdToEdit] = false for surfaces that use a long press
 * themselves (the trackpad drags on a hold), those are edited via the "Редагувати" button.
 */
enum class WidgetType(
    val title: String, val hint: String, val group: WidgetGroup, val def: Span, val min: Span,
    val deck: Boolean = false, val holdToEdit: Boolean = true,
) {
    CLOCK("Годинник", "Час, дата, пінг і зʼєднання з ПК", WidgetGroup.TIME, Span(4, 2), Span(2, 1)),
    ANALOG("Стрілковий годинник", "Циферблат у стилі скіна", WidgetGroup.TIME, Span(2, 2), Span(1, 1)),
    CALENDAR("Календар", "Місяць із сьогоднішнім днем", WidgetGroup.TIME, Span(2, 2), Span(2, 2)),
    STOPWATCH("Секундомір", "Старт, пауза, скидання", WidgetGroup.TIME, Span(2, 1), Span(2, 1)),

    TEMPS("Температури", "CPU, GPU, hotspot, SSD, вентилятор, диск", WidgetGroup.PC, Span(4, 2), Span(2, 2)),
    CPU("CPU", "Навантаження, частота, потужність", WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    GPU("GPU", "Навантаження, VRAM, потужність", WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    RAM("RAM", "Зайнята памʼять", WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    NET("Мережа", "Швидкість завантаження й віддачі", WidgetGroup.PC, Span(2, 1), Span(1, 1)),
    CORES("Ядра CPU", "Навантаження й температура кожного ядра", WidgetGroup.PC, Span(4, 2), Span(2, 1)),
    DISKS("Диски", "Заповненість томів, температура й швидкість", WidgetGroup.PC, Span(2, 2), Span(2, 1)),
    TOP("Топ процесів", "Хто зараз навантажує ПК", WidgetGroup.PC, Span(2, 2), Span(2, 2)),
    FANS("Вентилятори", "Оберти кожного вентилятора", WidgetGroup.PC, Span(2, 2), Span(2, 1)),
    PING("Пінг", "Затримка, джитер і втрати пакетів", WidgetGroup.PC, Span(2, 1), Span(2, 1)),
    SYSTEM("Система", "Назва ПК, Windows, аптайм, процеси", WidgetGroup.PC, Span(2, 1), Span(2, 1)),
    PC_BATTERY("Батарея ноутбука", "Заряд і живлення ПК", WidgetGroup.PC, Span(1, 1), Span(1, 1)),
    APP("Що відкрито", "Програма або гра на передньому плані", WidgetGroup.PC, Span(2, 1), Span(2, 1)),

    NOW_PLAYING("Зараз грає", "Трек, обкладинка, ⏮ ⏯ ⏭", WidgetGroup.REMOTE, Span(4, 2), Span(2, 1), deck = true),
    VOLUME("Гучність ПК", "Повзунок або ручка, вимкнення звуку", WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),
    PINS("Програми", "Запуск програм з панелі задач ПК", WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),
    TRACKPAD("Тачпад", "Миша ПК: дотик, два пальці, перетягування", WidgetGroup.REMOTE, Span(4, 2), Span(2, 2), deck = true, holdToEdit = false),
    KEYBOARD("Клавіатура", "Надрукувати текст на ПК", WidgetGroup.REMOTE, Span(4, 1), Span(3, 1), deck = true),
    HOTKEYS("Гарячі клавіші", "Робочий стіл, Alt+Tab, скріншот…", WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),
    MEDIA_KEYS("Медіакнопки", "Лише ⏮ ⏯ ⏭ без обкладинки", WidgetGroup.REMOTE, Span(2, 1), Span(2, 1), deck = true),
    POWER("Живлення", "Блокування, сон, перезапуск, вимкнення", WidgetGroup.REMOTE, Span(4, 1), Span(2, 1), deck = true),

    PHONE_BATTERY("Батарея телефона", "Заряд і температура цього телефона", WidgetGroup.PHONE, Span(1, 1), Span(1, 1)),
    ;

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
