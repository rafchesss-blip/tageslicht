package de.tageslicht.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Calendar

/** Die letzte Minute des Jahres. Die Insel zählt mit und zeigt danach kurz die neue Jahreszahl. */
object NewYear {
    const val LEAD = 60_000L
    const val AFTER = 15_000L
    /** Probelauf aus den Einstellungen: ein Mitternacht, das gleich kommt. */
    var probe by mutableStateOf<Long?>(null)
    fun target(now: Long): Long {
        probe?.let { if (now < it + AFTER) return it }
        val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (now - c.timeInMillis < AFTER) return c.timeInMillis
        c.add(Calendar.YEAR, 1)
        return c.timeInMillis
    }
    /** Das Jahr, das beginnt. Im Probelauf das nächste. */
    fun year(target: Long): Int = Calendar.getInstance().apply { timeInMillis = target }.get(Calendar.YEAR) + if (target == probe) 1 else 0
}
