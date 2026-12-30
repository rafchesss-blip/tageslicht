package de.tageslicht.launcher

import java.util.Calendar

/** Ferien oder Feiertag, erster und letzter Tag als 2026-12-31. */
class FreeTime(val from: String, val to: String, val name: String)

/** Schule, Zuhause und Schlafen: jeder Modus hat eigene Apps auf dem Homescreen und eigene Hintergründe. */
object Modes {
    val ALL get() = listOf("normal" to "Normal", "schule" to tr("Schule", "School"), "zuhause" to tr("Zuhause", "Home"), "schlafen" to tr("Schlafen", "Sleep"))
    val SCENE = mapOf("schule" to "berge", "zuhause" to "meer", "schlafen" to "nordlicht")
    val LANDS = listOf("BW" to "Baden-Württemberg", "BY" to "Bayern", "BE" to "Berlin", "BB" to "Brandenburg", "HB" to "Bremen", "HH" to "Hamburg", "HE" to "Hessen", "MV" to "Mecklenburg-Vorpommern", "NI" to "Niedersachsen", "NW" to "Nordrhein-Westfalen", "RP" to "Rheinland-Pfalz", "SL" to "Saarland", "SN" to "Sachsen", "ST" to "Sachsen-Anhalt", "SH" to "Schleswig-Holstein", "TH" to "Thüringen")
    private val TIMES = mapOf("schule" to (480 to 780), "zuhause" to (840 to 1260), "schlafen" to (1320 to 420))
    fun name(k: String) = ALL.find { it.first == k }?.second ?: "Normal"
    fun from(d: Design, k: String) = d.j.optInt("von_" + k, TIMES[k]?.first ?: 0)
    fun to(d: Design, k: String) = d.j.optInt("bis_" + k, TIMES[k]?.second ?: 0)
    fun auto(d: Design, k: String) = d.j.optBoolean("auto_" + k, false)
    fun day(c: Calendar) = "%04d-%02d-%02d".format(java.util.Locale.ROOT, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))

    /** Der Modus, der jetzt nach Uhrzeit dran wäre. null, wenn nichts eingestellt ist. */
    fun at(d: Design, now: Long, free: List<FreeTime>): String? {
        val on = listOf("schlafen", "schule", "zuhause").filter { auto(d, it) }
        if (on.isEmpty()) return null
        val c = Calendar.getInstance().apply { timeInMillis = now }
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val weekend = c.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
        val today = day(c)
        val off = weekend || d.schoolFree && free.any { today >= it.from && today <= it.to }
        return on.firstOrNull { k ->
            val a = from(d, k); val b = to(d, k)
            (k != "schule" || !off) && if (a <= b) m in a until b else m >= a || m < b
        } ?: "normal"
    }
    /** Wann es sich lohnt, wieder nachzusehen: an der nächsten Grenze, spätestens nach einer Woche. */
    fun next(d: Design, now: Long, free: List<FreeTime>): Long? {
        val first = at(d, now, free) ?: return null
        val marks = (listOf(0) + ALL.drop(1).filter { auto(d, it.first) }.flatMap { listOf(from(d, it.first), to(d, it.first)) }).distinct().sorted()
        val c = Calendar.getInstance()
        for (add in 0..7) for (m in marks) {
            c.timeInMillis = now; c.add(Calendar.DAY_OF_MONTH, add); c.set(Calendar.HOUR_OF_DAY, m / 60); c.set(Calendar.MINUTE, m % 60); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
            if (c.timeInMillis > now && at(d, c.timeInMillis, free) != first) return c.timeInMillis
        }
        return c.timeInMillis
    }
}
