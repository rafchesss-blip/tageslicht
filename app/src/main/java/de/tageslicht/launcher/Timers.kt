package de.tageslicht.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

class Countdown(val end: Long, val total: Long)

/** Der eigene Timer. Er steht in der Insel und klingelt auch, wenn der Bildschirm aus ist. */
class Timers(private val c: Context, private val prefs: SharedPreferences) {
    var now by mutableStateOf<Countdown?>(null); private set
    var ringing by mutableStateOf(false); private set
    private val main = Handler(Looper.getMainLooper())
    private var tone: Ringtone? = null
    private var wake: PowerManager.WakeLock? = null
    private val vibrator = @Suppress("DEPRECATION") c.getSystemService(Vibrator::class.java)
    private val give = Runnable { stop() }

    init {
        val end = prefs.getLong("timerEnd", 0)
        if (end > System.currentTimeMillis()) { now = Countdown(end, prefs.getLong("timerTotal", 60_000)); plan() }
    }

    fun start(ms: Long) { silence(); set(Countdown(System.currentTimeMillis() + ms, ms)) }
    fun add(ms: Long) { val t = now; if (ringing || t == null) start(ms) else set(Countdown(t.end + ms, t.total + ms)) }
    fun stop() { silence(); set(null) }
    private fun set(t: Countdown?) { now = t; prefs.edit { putLong("timerEnd", t?.end ?: 0); putLong("timerTotal", t?.total ?: 0) }; plan() }
    private fun plan() { Alarms.set(c, Alarms.TIMER, now?.end) }

    fun ring() {
        val t = now ?: return
        if (ringing || t.end - System.currentTimeMillis() > 1500) return
        ringing = true
        val power = c.getSystemService(PowerManager::class.java)
        // Bildschirm an, damit man sieht, was klingelt.
        @Suppress("DEPRECATION")
        wake = runCatching { power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "tageslicht:timer").apply { setReferenceCounted(false); acquire(65_000) } }.getOrNull()
        val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        tone = runCatching {
            (RingtoneManager.getRingtone(c, RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)))
                ?.apply { audioAttributes = sound; isLooping = true; play() }
        }.getOrNull()
        runCatching {
            val e = VibrationEffect.createWaveform(longArrayOf(0, 400, 250, 400, 900), 0)
            if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(e, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM)) else @Suppress("DEPRECATION") vibrator.vibrate(e, sound)
        }
        main.postDelayed(give, 60_000)
    }
    private fun silence() {
        if (!ringing) return
        ringing = false; main.removeCallbacks(give)
        runCatching { tone?.stop() }; tone = null; runCatching { vibrator.cancel() }
        runCatching { wake?.release() }; wake = null
    }

    companion object {
        fun text(ms: Long): String { val s = (ms + 999).coerceAtLeast(0) / 1000; return (if (s >= 3600) "" + s / 3600 + ":" + (s / 60 % 60).toString().padStart(2, '0') else "" + s / 60) + ":" + (s % 60).toString().padStart(2, '0') }
    }
}

/** Weckt die App zur richtigen Zeit, für den Timer und für den Wechsel der Modi. */
class Alarms : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = (c.applicationContext as TagesApp).model
        when (i.action) { TIMER -> m.timers.ring(); MODE -> m.checkMode(); Intent.ACTION_BOOT_COMPLETED -> m.checkMode() }
    }
    companion object {
        const val TIMER = "de.tageslicht.TIMER"
        const val MODE = "de.tageslicht.MODUS"
        fun set(c: Context, what: String, at: Long?) {
            val a = c.getSystemService(AlarmManager::class.java)
            val p = PendingIntent.getBroadcast(c, 0, Intent(c, Alarms::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            a.cancel(p)
            if (at == null) return
            runCatching { if (Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms()) a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) else a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) }
        }
    }
}
