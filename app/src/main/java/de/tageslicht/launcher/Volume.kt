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

    init { alpha = 0f; visibility = GONE }
    override fun getContentDescription() = tr("Lautstärke", "Volume")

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
        if (live) AudioWave.read()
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
                if (on && skin == "fluffig") fuzz(c, width / 2f - size, y - size, width / 2f + size, y + size, y - size, tint)
            }
            p.shader = null
        } else {
            path.rewind(); path.addRoundRect(r, round, round, Path.Direction.CW)
            p.color = if (skin == "glas") 0x59FFFFFF else 0xB3141828.toInt(); c.drawPath(path, p)
            if (skin == "neon") { glow(skin, tint); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = tint; c.drawPath(path, p); p.clearShadowLayer(); p.style = Paint.Style.FILL }
            c.save(); c.clipPath(path)
            p.color = Color.WHITE; p.shader = fill
            if (design.volume == "welle") {
                // Die hintere Welle ist dasselbe Material im Schatten und schaut nur über der vorderen hervor.
                surface(top - 5 * d, t * .8f + 1.7f, live, -.7f)
                c.save(); c.clipPath(wave)
                if (skin == "glas") p.alpha = 90
                c.drawRect(r, p); p.shader = null; if (skin != "glas") { p.color = 0x73101424; c.drawRect(r, p) }
                c.restore()
                surface(top, t, live, 1f)
                p.color = Color.WHITE; p.shader = fill; c.drawPath(wave, p); p.shader = null
                if (skin != "fluffig" && skin != "gestrickt") { p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.color = 0x99FFFFFF.toInt(); c.drawPath(crest, p); p.style = Paint.Style.FILL }
            } else c.drawRect(r.left, top, r.right, r.bottom, p)
            p.shader = null
            // Glanz an der Seite gibt der Leiste Volumen.
            if (!slim && skin != "fluffig" && skin != "gestrickt") { p.shader = LinearGradient(r.left, 0f, r.right, 0f, intArrayOf(0x4DFFFFFF, 0x00FFFFFF, 0x33000000), null, Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null }
            c.restore()
            if (skin == "fluffig" && !slim) fuzz(c, r.left, maxOf(top, r.top), r.right, r.bottom, r.top, tint, design.volume == "welle")
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x40FFFFFF; if (skin != "fluffig" && skin != "neon") c.drawPath(path, p); p.style = Paint.Style.FILL
            if (!slim) speaker(c, r.centerX(), r.bottom - 24 * d, if (shown > .14f && Materials.bright(skin, tint)) 0xFF1B1E2B.toInt() else Color.WHITE)
        }
        if (kotlin.math.abs(target - shown) > .002f || moving) postInvalidateOnAnimation()
    }

    private val wave = Path()
    private val crest = Path()
    private val tops = FloatArray(POINTS)
    /** Ton an dieser Stelle, über die Nachbarn gemittelt. Roh wären es auf der schmalen Leiste nur Zacken. */
    private fun sound(at: Float): Float {
        var sum = 0f; var all = 0f
        for (i in 0 until AudioWave.SIZE) { val q = (i - at) / 8f; val g = kotlin.math.exp(-q * q); sum += AudioWave.wave[i] * g; all += g }
        return (sum / all * 2.6f).coerceIn(-1f, 1f)
    }
    /** Oberfläche der Welle als weiche Kurve. Läuft Musik, trägt sie deren Form. */
    private fun surface(y: Float, t: Float, live: Boolean, k: Float) {
        val n = POINTS
        // Ganz unten und ganz oben wird sie flach.
        val room = (minOf(shown, 1 - shown) * 10).coerceIn(0f, 1f)
        for (i in 0 until n) {
            val f = i / (n - 1f)
            val calm = (sin(f * 5.2f + t * 2.6f) * 3.2f + sin(f * 3.1f - t * 1.7f) * 1.4f) * d
            tops[i] = y + room * (calm + if (live) sound(f * (AudioWave.SIZE - 1)) * r.height() * .1f * k else 0f)
        }
        fun x(i: Int) = r.left + r.width() * i / (n - 1)
        crest.rewind(); crest.moveTo(x(0), tops[0])
        for (i in 1 until n - 1) crest.quadTo(x(i), tops[i], (x(i) + x(i + 1)) / 2, (tops[i] + tops[i + 1]) / 2)
        crest.lineTo(x(n - 1), tops[n - 1])
        wave.set(crest); wave.lineTo(r.right, r.bottom); wave.lineTo(r.left, r.bottom); wave.close()
    }

    private fun glow(skin: String, tint: Int) { if (skin == "neon") p.setShadowLayer(9 * d, 0f, 0f, tint) }

    /** Härchen, die über den Rand stehen. */
    private fun fuzz(c: Canvas, l: Float, t: Float, r: Float, b: Float, cap: Float, tint: Int, wavy: Boolean = false) {
        val rnd = kotlin.random.Random(2)
        p.style = Paint.Style.STROKE; p.strokeWidth = .75f * d; p.strokeCap = Paint.Cap.ROUND
        val cx = (l + r) / 2; val rx = (r - l) / 2
        repeat(((b - t) / d * 6f).toInt() + 170) {
            val y = t + rnd.nextFloat() * (b - t)
            // Oben und unten ist die Leiste rund, dort folgen die Haare dem Bogen.
            val low = maxOf(y - (b - rx), cap + rx - y, 0f); val hx = kotlin.math.sqrt((rx * rx - low * low).coerceAtLeast(0f))
            val up = it % 4 == 0
            val x = if (up) l + rnd.nextFloat() * (r - l) else cx + (if (rnd.nextBoolean()) 1 else -1) * hx
            val side = kotlin.math.sqrt((rx * rx - (x - cx) * (x - cx)).coerceAtLeast(0f))
            // Auf der Welle wachsen sie aus deren Oberfläche.
            fun top(at: Float) = maxOf(if (wavy) tops[((at - l) / (r - l) * (POINTS - 1)).roundToInt().coerceIn(0, POINTS - 1)] else t, cap + rx - side)
            val y0 = if (up) top(x) else maxOf(y, if (wavy) top(x) else y)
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
        private const val POINTS = 13
        /** Bei Klingeln oder Wecker bleiben die Tasten beim System, damit man sie stumm schalten kann. */
        fun mayHandle(c: Context): Boolean {
            val a = c.getSystemService(AudioManager::class.java)
            if (a.mode == AudioManager.MODE_RINGTONE) return false
            return a.activePlaybackConfigurations.none { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM || it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE }
        }
        fun direction(e: KeyEvent) = when (e.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> 1; KeyEvent.KEYCODE_VOLUME_DOWN -> -1; else -> 0 }
    }
}

/** Freiwillig: zeigt Lautstärkeleiste, Insel und Zentrale auch in anderen Apps. Bildschirminhalte liest nur der Switcher, und nur beim Umschalten. Sonst kommt nur der Name der App an, die vorn ist. */
class VolumeKeys : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var view: VolumeView? = null
    private var held = 0
    private val repeat = object : Runnable { override fun run() { if (held != 0) { view?.step(held); handler.postDelayed(this, 110) } } }

    private var island: Island? = null
    fun showPanel(): Boolean = island?.showPanel() == true
    fun closePanel() { island?.closePanel() }
    fun reopen(then: PanelHost.() -> Unit): Boolean = island?.reopen(then) == true
    /** Gesperrt schließt Android seine Leiste nur über „Zurück“. Die Zentrale gibt dafür kurz den Fokus ab. */
    fun backBehind() {
        focusPanel(false)
        handler.postDelayed({ if (panelOpen) performGlobalAction(GLOBAL_ACTION_BACK) }, 90)
        handler.postDelayed({ focusPanel(true) }, 260)
    }
    fun releasePanel() { island?.releasePanel() }
    fun recheck() { island?.check() }
    fun focusPanel(on: Boolean) { island?.focusPanel(on) }
    fun closeShade() { if (android.os.Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) else @Suppress("DEPRECATION", "MissingPermission") runCatching { sendBroadcast(android.content.Intent(android.content.Intent.ACTION_CLOSE_SYSTEM_DIALOGS)) } }
    private var debugging: Debugging? = null
    override fun onServiceConnected() { live = this; island?.stop(); island = Island(this).also { it.start() }; debugging?.stop(); debugging = Debugging(this).also { it.start() } }
    override fun onUnbind(i: android.content.Intent?): Boolean { end(); return super.onUnbind(i) }
    override fun onDestroy() { end(); super.onDestroy() }
    private fun end() { live = null; island?.stop(); island = null; debugging?.stop(); debugging = null }

    private val settle = Runnable { island?.check() }
    /** Merkt sich nur den Namen der App, die vorn ist. Tastatur, Leisten und die eigenen Fenster zählen nicht. */
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = e.packageName?.toString() ?: return
        if (p == "com.android.systemui" || p == "android") return
        if (p == packageName && e.className?.toString() !in setOf(MainActivity::class.java.name, LockActivity::class.java.name)) return
        if (android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(p + "/") == true) return
        front = p
        // Bei jedem App-Wechsel prüfen, ob Insel und Griff noch richtig sitzen.
        handler.removeCallbacks(settle); handler.postDelayed(settle, 250)
    }
    override fun onInterrupt() {}

    override fun onKeyEvent(e: KeyEvent): Boolean {
        val dir = VolumeView.direction(e)
        if (dir == 0) return false
        if (e.action == KeyEvent.ACTION_UP) { val mine = held != 0; held = 0; handler.removeCallbacks(repeat); return mine }
        (application as TagesApp).model.timers.let { if (it.ringing) { it.stop(); return true } }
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
        /** Die App, die gerade vorn ist. Steht nur im Speicher. */
        var front by androidx.compose.runtime.mutableStateOf<String?>(null); private set
        /** Die Zentrale liegt gerade als Fenster über allem. */
        var panelOpen by androidx.compose.runtime.mutableStateOf(false)
        fun allowed(c: Context) = android.provider.Settings.Secure.getString(c.contentResolver, "enabled_accessibility_services")?.contains(c.packageName + "/") == true
    }
}
