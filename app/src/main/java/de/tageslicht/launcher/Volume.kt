package de.tageslicht.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.*
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import kotlin.math.sin

/** Die eigene Lautstärkeleiste, gezeichnet im gewählten Stil und in der gewählten Farbe. */
class VolumeView(context: Context) : View(context) {
    var design = Design(org.json.JSONObject())
        set(v) { field = v; invalidate() }
    var onHidden: () -> Unit = {}
    private val audio = context.getSystemService(AudioManager::class.java)
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = RectF()
    private var shown = 0f
    private var touching = false
    /** Für die Auswahl: bewegt sich nicht. */
    var still = false
    private val hide = Runnable { animate().alpha(0f).translationX(away()).setDuration(260).withEndAction { visibility = GONE; AudioWave.stop(this); onHidden() } }
    /** Feste Höhe für die Vorschau in den Einstellungen. */
    var preview = false

    init { alpha = 0f; visibility = GONE; contentDescription = "Lautstärke" }

    private val stream get() = if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
    override fun onDetachedFromWindow() { AudioWave.stop(this); super.onDetachedFromWindow() }
    private fun level() = audio.getStreamVolume(stream).toFloat() / audio.getStreamMaxVolume(stream)
    private fun away() = (if (design.volumeLeft) -1 else 1) * 70 * d

    fun step(dir: Int) { runCatching { audio.adjustStreamVolume(stream, if (dir > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }; show() }

    fun show() {
        removeCallbacks(hide)
        if (design.volume == "welle" && design.waveAudio) AudioWave.start(context, this)
        if (visibility != VISIBLE) { visibility = VISIBLE; translationX = away(); shown = level() }
        animate().cancel()
        animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).withEndAction(null)
        postDelayed(hide, 1800)
        invalidate()
    }

    fun showPreview() { preview = true; alpha = 1f; visibility = VISIBLE; shown = .6f; invalidate() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (preview) return false
        touching = e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE
        if (touching) {
            val v = (1 - (e.y - paddingEdge()) / (height - 2 * paddingEdge())).coerceIn(0f, 1f)
            shown = v
            runCatching { audio.setStreamVolume(stream, (v * audio.getStreamMaxVolume(stream)).roundToInt(), 0) }
        }
        show()
        return true
    }
    private fun paddingEdge() = 10 * d

    override fun onDraw(c: Canvas) {
        val target = if (preview) .6f else if (touching) shown else level()
        shown += (target - shown) * .25f
        val tint = design.tint
        val skin = design.skin
        val moving = !still && visibility == VISIBLE && (skin in Materials.MOVING || design.volume == "welle")
        val t = if (still) 0f else (SystemClock.uptimeMillis() % 1_000_000) / 1000f
        val e = paddingEdge()
        val slim = design.volume == "linie"
        val w = (if (slim) 10 else 46) * d
        r.set((width - w) / 2, e, (width + w) / 2, height - e)
        val live = design.volume == "welle" && design.waveAudio && !preview
        if (live) { AudioWave.read(); r.offset(AudioWave.wave[7] * AudioWave.level * 5 * d, 0f) }
        val round = w / 2
        val top = r.bottom - r.height() * shown
        p.shader = null; p.style = Paint.Style.FILL; p.alpha = 255
        val fill = Materials.shader(skin, tint, d, r, t)
        if (design.volume == "punkte") {
            val n = 11
            for (i in 0 until n) {
                val on = (n - i - .5f) / n <= shown
                val y = r.top + (i + .5f) * r.height() / n
                val size = (if (on) 8f else 5.5f) * d
                if (on) { glow(skin, tint); p.color = Color.WHITE; p.shader = fill } else { p.shader = null; p.color = 0x66202436 }
                c.drawCircle(width / 2f, y, size, p)
                p.clearShadowLayer()
                if (on && skin == "fluffig") fuzz(c, width / 2f - size, y - size, width / 2f + size, y + size, tint)
            }
            p.shader = null
        } else {
            path.rewind(); path.addRoundRect(r, round, round, Path.Direction.CW)
            p.color = if (skin == "glas") 0x59FFFFFF else 0xB3141828.toInt(); c.drawPath(path, p)
            if (skin == "neon") { glow(skin, tint); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = tint; c.drawPath(path, p); p.clearShadowLayer(); p.style = Paint.Style.FILL }
            c.save(); c.clipPath(path)
            p.color = Color.WHITE; p.shader = fill
            if (design.volume == "welle") {
                surface(top - 7 * d, t + 1.4f, live, .8f); p.alpha = 110; c.drawPath(wave, p)
                surface(top, t, live, 1f); p.alpha = 255; c.drawPath(wave, p)
            } else c.drawRect(r.left, top, r.right, r.bottom, p)
            p.shader = null
            // Glanz an der Seite gibt der Leiste Volumen.
            if (!slim && skin != "fluffig" && skin != "gestrickt") { p.shader = LinearGradient(r.left, 0f, r.right, 0f, intArrayOf(0x4DFFFFFF, 0x00FFFFFF, 0x33000000), null, Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null }
            c.restore()
            if (skin == "fluffig" && !slim) fuzz(c, r.left, maxOf(top, r.top), r.right, r.bottom, tint)
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x40FFFFFF; if (skin != "fluffig" && skin != "neon") c.drawPath(path, p); p.style = Paint.Style.FILL
            if (!slim) speaker(c, r.centerX(), r.bottom - 24 * d, if (shown > .14f && Materials.bright(skin, tint)) 0xFF1B1E2B.toInt() else Color.WHITE)
        }
        if (kotlin.math.abs(target - shown) > .002f || moving) postInvalidateOnAnimation()
    }

    private val wave = Path()
    /** Oberfläche der Welle. Läuft Musik, trägt sie deren Form. */
    private fun surface(y: Float, t: Float, live: Boolean, k: Float) {
        val n = AudioWave.SIZE
        val amp = r.height() * .2f * k
        wave.rewind(); wave.moveTo(r.left, r.bottom)
        for (i in 0 until n) {
            val calm = sin(i / (n - 1f) * 6.3f + t * 4) * (if (live) 4 - 2.5f * AudioWave.level else 4f) * d
            wave.lineTo(r.left + r.width() * i / (n - 1), y + calm + if (live) AudioWave.wave[i] * amp else 0f)
        }
        wave.lineTo(r.right, r.bottom); wave.close()
    }

    private fun glow(skin: String, tint: Int) { if (skin == "neon") p.setShadowLayer(9 * d, 0f, 0f, tint) }

    /** Härchen, die über den Rand stehen. */
    private fun fuzz(c: Canvas, l: Float, t: Float, r: Float, b: Float, tint: Int) {
        val rnd = kotlin.random.Random(2)
        p.style = Paint.Style.STROKE; p.strokeWidth = .75f * d; p.strokeCap = Paint.Cap.ROUND
        val cx = (l + r) / 2; val rx = (r - l) / 2
        repeat(((b - t) / d * 6f).toInt() + 170) {
            val y = t + rnd.nextFloat() * (b - t)
            // Unten ist die Leiste rund, dort folgen die Haare dem Bogen.
            val low = (y - (b - rx)).coerceAtLeast(0f); val hx = kotlin.math.sqrt((rx * rx - low * low).coerceAtLeast(0f))
            val up = it % 4 == 0
            val x = if (up) l + rnd.nextFloat() * (r - l) else cx + (if (rnd.nextBoolean()) 1 else -1) * hx
            val y0 = if (up) t else y
            val len = (2 + rnd.nextFloat() * 2.8f) * d
            p.color = SceneView.mix(tint, Color.WHITE, rnd.nextFloat() * .35f); p.alpha = 200
            if (up) c.drawLine(x, y0 + 2 * d, x + (rnd.nextFloat() - .5f) * len, y0 - len, p) else c.drawLine(x - (x - cx) * .05f, y0, x + (if (x > cx) len else -len), y0 + (rnd.nextFloat() - .2f) * len, p)
        }
        p.style = Paint.Style.FILL
    }

    private fun speaker(c: Canvas, x: Float, y: Float, color: Int) {
        p.color = color
        path.rewind(); path.moveTo(x - 8 * d, y - 3 * d); path.lineTo(x - 4.5f * d, y - 3 * d); path.lineTo(x, y - 7 * d); path.lineTo(x, y + 7 * d); path.lineTo(x - 4.5f * d, y + 3 * d); path.lineTo(x - 8 * d, y + 3 * d); path.close()
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.7f * d; p.strokeCap = Paint.Cap.ROUND
        if (shown < .01f) { c.drawLine(x + 3 * d, y - 3 * d, x + 8 * d, y + 3 * d, p); c.drawLine(x + 8 * d, y - 3 * d, x + 3 * d, y + 3 * d, p) }
        else { c.drawArc(x - 2 * d, y - 4 * d, x + 5 * d, y + 4 * d, -50f, 100f, false, p); if (shown > .5f) c.drawArc(x - 2 * d, y - 8 * d, x + 9 * d, y + 8 * d, -50f, 100f, false, p) }
        p.style = Paint.Style.FILL
    }

    companion object {
        /** Bei Klingeln oder Wecker bleiben die Tasten beim System, damit man sie stumm schalten kann. */
        fun mayHandle(c: Context): Boolean {
            val a = c.getSystemService(AudioManager::class.java)
            if (a.mode == AudioManager.MODE_RINGTONE) return false
            return a.activePlaybackConfigurations.none { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM || it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE }
        }
        fun direction(e: KeyEvent) = when (e.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> 1; KeyEvent.KEYCODE_VOLUME_DOWN -> -1; else -> 0 }
    }
}

/** Freiwillig: zeigt Lautstärkeleiste, Insel und Zentrale auch in anderen Apps. Liest keine Bildschirminhalte, nur die Lautstärketasten. */
class VolumeKeys : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var view: VolumeView? = null
    private var held = 0
    private val repeat = object : Runnable { override fun run() { if (held != 0) { view?.step(held); handler.postDelayed(this, 110) } } }

    private var island: Island? = null
    fun showPanel(): Boolean = island?.showPanel() == true
    fun closePanel() { island?.closePanel() }
    fun closeShade() { if (android.os.Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) else @Suppress("DEPRECATION", "MissingPermission") runCatching { sendBroadcast(android.content.Intent(android.content.Intent.ACTION_CLOSE_SYSTEM_DIALOGS)) } }
    override fun onServiceConnected() { live = this; island?.stop(); island = Island(this).also { it.start() } }
    override fun onUnbind(i: android.content.Intent?): Boolean { end(); return super.onUnbind(i) }
    override fun onDestroy() { end(); super.onDestroy() }
    private fun end() { live = null; island?.stop(); island = null }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onKeyEvent(e: KeyEvent): Boolean {
        val dir = VolumeView.direction(e)
        if (dir == 0) return false
        if (e.action == KeyEvent.ACTION_UP) { val mine = held != 0; held = 0; handler.removeCallbacks(repeat); return mine }
        if (!VolumeView.mayHandle(this)) return false
        held = dir
        bar().step(dir)
        handler.removeCallbacks(repeat); handler.postDelayed(repeat, 420)
        return true
    }

    private fun bar(): VolumeView {
        val design = (application as TagesApp).model.design
        view?.let { it.design = design; return it }
        val v = VolumeView(this)
        v.design = design
        val d = resources.displayMetrics.density
        val lp = WindowManager.LayoutParams((66 * d).toInt(), (236 * d).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.CENTER_VERTICAL or if (design.volumeLeft) Gravity.START else Gravity.END
        val wm = getSystemService(WindowManager::class.java)
        v.onHidden = { view = null; runCatching { wm.removeView(v) } }
        wm.addView(v, lp)
        view = v
        return v
    }

    companion object {
        var live by androidx.compose.runtime.mutableStateOf<VolumeKeys?>(null); private set
        fun allowed(c: Context) = android.provider.Settings.Secure.getString(c.contentResolver, "enabled_accessibility_services")?.contains(c.packageName + "/") == true
    }
}
