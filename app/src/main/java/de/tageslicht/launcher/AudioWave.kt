package de.tageslicht.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Die Form des Tons, der gerade läuft. Liest nur die Ausgabe des Geräts, nimmt nichts auf und speichert nichts.
 * Android verlangt dafür trotzdem die Mikrofon-Berechtigung. Ohne sie bewegt sich die Welle nur ungefähr mit.
 */
object AudioWave {
    const val SIZE = 40
    val wave = FloatArray(SIZE)
    var level = 0f; private set
    /** true, wenn echte Daten ankommen. */
    var real = false; private set
    private val users = HashSet<Any>()
    private var vis: Visualizer? = null
    private var raw = ByteArray(0)
    private var lastRead = 0L
    private var lastSound = 0L
    /** Lauteste Stelle der letzten Sekunden. Leise Musik wird daran hochgezogen. */
    private var peak = .1f
    private var audio: AudioManager? = null

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun start(c: Context, who: Any) {
        users += who
        audio = c.applicationContext.getSystemService(AudioManager::class.java)
        if (vis != null || !allowed(c)) return
        runCatching {
            val v = Visualizer(0)
            vis = v
            v.enabled = false
            v.captureSize = 512.coerceIn(Visualizer.getCaptureSizeRange()[0], Visualizer.getCaptureSizeRange()[1])
            v.scalingMode = Visualizer.SCALING_MODE_NORMALIZED
            v.enabled = true
            raw = ByteArray(v.captureSize)
            lastSound = SystemClock.uptimeMillis()
        }.onFailure { vis?.release(); vis = null }
    }

    fun stop(who: Any) {
        users -= who
        if (users.isEmpty()) { runCatching { vis?.enabled = false; vis?.release() }; vis = null; real = false }
    }

    /** Einmal pro Bild aufrufen, mehrere Aufrufer stören sich nicht. */
    fun read() {
        val now = SystemClock.uptimeMillis()
        if (now - lastRead < 14) return
        lastRead = now
        val playing = audio?.isMusicActive == true
        val got = vis?.let { runCatching { it.getWaveForm(raw) == Visualizer.SUCCESS }.getOrDefault(false) } == true
        var sum = 0f
        if (got) for (b in raw) { val x = ((b.toInt() and 0xFF) - 128) / 128f; sum += x * x }
        val rms = if (raw.isEmpty()) 0f else sqrt(sum / raw.size)
        if (rms > .004f) lastSound = now
        peak = maxOf(rms, peak * .995f, .02f)
        val gain = .42f / peak
        real = got && now - lastSound < 2500
        val t = now % 1_000_000 / 1000f
        var out = 0f
        for (i in 0 until SIZE) {
            val goal = when {
                !playing -> 0f
                real -> { val n = raw.size / 2 / SIZE; var a = 0f; for (k in 0 until n) a += ((raw[i * n + k].toInt() and 0xFF) - 128) / 128f; (a / n * gain).coerceIn(-1f, 1f) }
                else -> (sin(i * .55f + t * 9) * .3f + sin(i * 1.3f - t * 13) * .2f) * (.55f + .45f * sin(t * 5.1f) * sin(t * 2.3f))
            }
            wave[i] += (goal - wave[i]) * .55f
            out += abs(wave[i])
        }
        level += ((if (real) rms * gain * 1.5f else out / SIZE * 1.6f).coerceIn(0f, 1f) - level) * .4f
    }
}
