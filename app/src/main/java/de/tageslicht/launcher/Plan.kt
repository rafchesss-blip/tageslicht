@file:OptIn(ExperimentalLayoutApi::class)

package de.tageslicht.launcher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Der Stundenplan: Zeiten in Minuten ab Mitternacht und die Fächer von Montag bis Freitag. */
class Plan(val times: List<Pair<Int, Int>>, val days: List<List<String>>) {
    /** Was gerade ist: Fach oder Pause, wie lange noch und was danach kommt. soon heißt, die Schule beginnt erst. */
    class Now(val title: String, val left: Int, val next: String?, val soon: Boolean = false)

    fun at(now: Long): Now? {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        val day = days.getOrNull(c.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY) ?: return null
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val list = times.mapIndexedNotNull { i, t -> day.getOrNull(i)?.trim()?.ifEmpty { null }?.takeIf { t.second > t.first }?.let { Triple(t.first, t.second, it) } }.sortedBy { it.first }
        if (list.isEmpty()) return null
        val pause = tr("Pause", "Break")
        val i = list.indexOfFirst { m < it.second }
        if (i < 0) return null
        val (from, to, name) = list[i]
        if (m >= from) return Now(name, to - m, list.getOrNull(i + 1)?.let { if (it.first > to) pause else it.third })
        return if (i > 0) Now(pause, from - m, name) else if (from - m <= 20) Now(name, from - m, null, true) else null
    }

    fun json() = JSONObject().put("zeiten", JSONArray(times.map { JSONArray(listOf(it.first, it.second)) })).put("tage", JSONArray(days.map { JSONArray(it) }))
    fun time(i: Int, end: Boolean, v: Int) = Plan(times.mapIndexed { n, t -> if (n != i) t else if (end) t.first to v else v to v + (t.second - t.first).coerceAtLeast(5) }, days)
    fun subject(day: Int, i: Int, v: String) = Plan(times, days.mapIndexed { n, d -> if (n != day) d else List(times.size) { k -> if (k == i) v.take(40) else d.getOrElse(k) { "" } } })
    fun longer() = times.last().second.let { Plan(times + (it to it + 45), days) }
    fun shorter() = Plan(times.dropLast(1), days.map { it.take(times.size - 1) })

    companion object {
        val START = Plan(listOf(480 to 525, 530 to 575, 595 to 640, 645 to 690, 705 to 750, 755 to 800), List(5) { emptyList() })
        fun of(s: String?): Plan = runCatching {
            val j = JSONObject(s!!); val t = j.getJSONArray("zeiten"); val d = j.getJSONArray("tage")
            Plan(List(t.length().coerceIn(1, 14)) { t.getJSONArray(it).run { getInt(0).coerceIn(0, 1439) to getInt(1).coerceIn(0, 1439) } }, List(5) { n -> d.optJSONArray(n)?.let { a -> List(a.length().coerceAtMost(14)) { a.optString(it).take(40) } } ?: emptyList() })
        }.getOrDefault(START)
    }
}

@Composable
fun PlanEditor(a: MainActivity) {
    val m = a.model; val p = m.plan
    var day by remember { mutableIntStateOf((Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY).let { if (it in 0..4) it else 0 }) }
    fun clock(v: Int) = "%d:%02d".format(v / 60, v % 60)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { listOf(tr("Mo", "Mon"), tr("Di", "Tue"), tr("Mi", "Wed"), tr("Do", "Thu"), tr("Fr", "Fri")).forEachIndexed { i, n -> Chip(n, day == i) { day = i } } }
    p.times.forEachIndexed { i, t ->
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            for (end in listOf(false, true)) { val v = if (end) t.second else t.first; Chip(clock(v), false) { android.app.TimePickerDialog(a, { _, h, min -> m.changePlan(m.plan.time(i, end, h * 60 + min)) }, v / 60, v % 60, true).show() } }
            val shape = RoundedCornerShape(14.dp)
            // Eigener Zustand, sonst springt beim schnellen Tippen der Cursor.
            var text by remember(day, i) { mutableStateOf(p.days[day].getOrElse(i) { "" }) }
            BasicTextField(text, { text = it.take(40); m.changePlan(m.plan.subject(day, i, text)) }, Modifier.weight(1f).clip(shape).background(Color.White.copy(.1f)).padding(12.dp, 10.dp), singleLine = true, textStyle = TextStyle(Color.White, 16.sp), cursorBrush = SolidColor(Color(LocalDesign.current.tint)),
                decorationBox = { inner -> if (text.isEmpty()) Text(tr("Fach", "Subject"), color = Color.White.copy(.45f), fontSize = 16.sp); inner() })
        }
    }
    Row { if (p.times.size < 14) TextButton({ m.changePlan(p.longer()) }) { Text(tr("Stunde dazu", "Add lesson")) }; if (p.times.size > 1) TextButton({ m.changePlan(p.shorter()) }) { Text(tr("Letzte weg", "Remove last")) } }
}
