package com.monitool.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.data.Sensor
import com.monitool.app.data.Settings
import com.monitool.app.data.Snapshot

private val typeNames = mapOf(
    "Temperature" to "Температури", "Load" to "Навантаження", "Clock" to "Частоти", "Power" to "Потужність",
    "Voltage" to "Напруги", "Fan" to "Вентилятори", "Control" to "Керування вентиляторами", "SmallData" to "Памʼять",
    "Data" to "Дані", "Throughput" to "Швидкість", "Current" to "Струм", "Level" to "Рівень", "Frequency" to "Частота",
    "Energy" to "Енергія", "Factor" to "Коефіцієнт", "Flow" to "Потік", "TimeSpan" to "Час",
)

fun fmtSensor(type: String, v: Double?, f: Boolean): String {
    if (v == null) return "—"
    return when (type) {
        "Temperature" -> temp(v, f)
        "Load", "Control", "Level" -> "%.0f%%".format(v)
        "Clock", "Frequency" -> "%.0f MHz".format(v)
        "Power" -> "%.1f W".format(v)
        "Voltage" -> "%.3f V".format(v)
        "Current" -> "%.2f A".format(v)
        "Fan" -> "%.0f RPM".format(v)
        "SmallData" -> "%.0f MB".format(v)
        "Data" -> "%.1f GB".format(v)
        "Throughput" -> speedStr(v)
        "Energy" -> "%.0f mWh".format(v)
        else -> "%.2f".format(v)
    }
}

private sealed interface Row_ {
    data class Head(val text: String) : Row_
    data class Sub(val text: String) : Row_
    data class Item(val s: Sensor) : Row_
}

@Composable
fun SensorsScreen(snap: Snapshot?, settings: Settings, locked: Boolean, onBack: () -> Unit) {
    val rows = buildList<Row_> {
        snap?.top?.takeIf { it.isNotEmpty() }?.let { top ->
            add(Row_.Head("Топ процесів"))
            top.forEach { add(Row_.Item(Sensor("", "proc", it.name, it.cpu, it.mem, null))) }
        }
        snap?.sensors.orEmpty().groupBy { it.hw }.forEach { (hw, list) ->
            add(Row_.Head(hw))
            list.groupBy { it.type }.forEach { (type, items) ->
                add(Row_.Sub(typeNames[type] ?: type))
                items.forEach { add(Row_.Item(it)) }
            }
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Text("← Назад", color = C.cpu, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp, top = 4.dp, bottom = 4.dp))
            Text("Усі датчики", color = Color.White, fontSize = 20.sp, modifier = Modifier.weight(1f))
        }
        if (locked) {
            GlassCard(Modifier.fillMaxWidth()) { Text("Повний список датчиків доступний у MoniTool Pro.", color = Color.White) }
            return
        }
        if (rows.isEmpty()) {
            Text("Чекаю на дані від ПК…", color = C.dim, modifier = Modifier.padding(top = 20.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(rows) { r ->
                when (r) {
                    is Row_.Head -> Text(r.text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                    is Row_.Sub -> Text(r.text.uppercase(), color = C.cpu, fontSize = 11.sp, letterSpacing = 1.sp,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    is Row_.Item -> SensorRow(r.s, settings.fahrenheit)
                }
            }
        }
    }
}

@Composable
private fun SensorRow(s: Sensor, f: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(s.name, color = C.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (s.type == "proc") {
            Text("%.1f%%".format(s.value ?: 0.0), color = Color.White, fontSize = 14.sp, modifier = Modifier.width(70.dp))
            Text("%.0f MB".format((s.min ?: 0.0) / 1048576), color = C.dim, fontSize = 14.sp, modifier = Modifier.width(80.dp))
        } else {
            Text(fmtSensor(s.type, s.value, f), color = Color.White, fontSize = 14.sp, modifier = Modifier.width(96.dp))
            Text(fmtSensor(s.type, s.max, f), color = C.dim, fontSize = 12.sp, modifier = Modifier.width(84.dp).padding(top = 2.dp))
        }
    }
}
