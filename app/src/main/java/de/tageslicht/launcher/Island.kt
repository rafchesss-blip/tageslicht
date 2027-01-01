package de.tageslicht.launcher

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.*
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay

/** Compose erwartet eine Activity. Ein schwebendes Fenster bringt seinen Lebenslauf selbst mit. */
private class Owner : LifecycleOwner, SavedStateRegistryOwner {
    private val reg = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    init { saved.performRestore(null); reg.currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry get() = saved.savedStateRegistry
    fun awake(on: Boolean) { reg.currentState = if (on) Lifecycle.State.RESUMED else Lifecycle.State.CREATED }
    val ended get() = reg.currentState == Lifecycle.State.DESTROYED
    fun end() { reg.currentState = Lifecycle.State.DESTROYED }
}

enum class Isle(val situation: String) { WEG("ruhe"), PUNKT("ruhe"), RUHE("ruhe"), FREI("ruhe"), MUSIK("musik"), ANRUF("anruf"), HINWEIS_KLEIN("hinweis"), TIMER("timer"), GERAET("geraet"), JAHR("ruhe"), STUNDE("ruhe"), HINWEIS("hinweis"), MUSIK_GROSS("musik"), ANRUF_GROSS("anruf"), ZULETZT("musik"), TIMER_GROSS("timer"), MUSIK_LEER("musik"), TIMER_NEU("timer"), HEUTE("ruhe"), SCHNELL("ruhe"), JAHR_GROSS("ruhe"), STUNDE_GROSS("ruhe");
    val big get() = this >= HINWEIS
}

/**
 * Die Insel um die Frontkamera, dazu der Griff am oberen Rand für die eigene Zentrale.
 * Gezeichnet wird in einem Fenster, das Berührungen durchlässt. Nur ein kleines unsichtbares Fenster
 * genau über der Insel nimmt sie an, damit die App darunter bedienbar bleibt.
 */
@SuppressLint("ClickableViewAccessibility")
class Island(private val s: VolumeKeys) {
    val model get() = (s.application as TagesApp).model
    private val wm = s.getSystemService(WindowManager::class.java)
    private val owner = Owner()
    private val density = s.resources.displayMetrics.density
    private var added = false

    var open by mutableStateOf(false)
    /** Aufgeklappte Mitteilung. Bleibt stehen, auch wenn inzwischen eine neue kommt. */
    var reading by mutableStateOf<Note?>(null)
    fun fold() { open = false; reading = null; write(false) }
    /** Gerade wird eine Antwort getippt. Der Text bleibt, falls ein Anruf dazwischenkommt. */
    var typing by mutableStateOf(false); private set
    var draft by mutableStateOf("")
    /** Nur beim Tippen bekommt das Fenster den Fokus, sonst nähme es der App darunter die Tastatur weg. */
    fun write(on: Boolean) {
        if (typing == on) return
        typing = on; if (on) draft = ""
        frameLp.flags = if (on) frameLp.flags and FLAG_NOT_FOCUSABLE.inv() else frameLp.flags or FLAG_NOT_FOCUSABLE
        if (added) runCatching { wm.updateViewLayout(frame, frameLp) }
    }
    fun answer(n: Note) { reading = n; model.showPop(null); write(true) }
    fun send(n: Note) {
        val t = draft.trim(); if (t.isEmpty()) return
        if (n.reply?.send(s, t) == true) { model.buzz(); model.toast(tr("Gesendet", "Sent")); fold() } else model.toast(tr("Die Antwort ging nicht raus", "The reply was not sent"))
    }
    /** Der Countdown an Silvester, für dieses Mal weggewischt. */
    var skipYear by mutableStateOf(false)
    /** Seite der offenen Insel, null heißt: was gerade läuft. */
    var page by mutableStateOf<String?>(null)
    /** Richtung des letzten Blätterns und wie oft geblättert oder getippt wurde. */
    var turn by mutableIntStateOf(1); private set
    var used by mutableIntStateOf(0)
    fun pages() = listOfNotNull("anruf".takeIf { model.call != null }, "stunde".takeIf { model.lesson(System.currentTimeMillis()) != null }, "musik", "timer", "heute", "schnell")
    fun flip(from: String, dir: Int) { val p = pages(); page = p[(p.indexOf(from).coerceAtLeast(0) + dir).mod(p.size)]; turn = dir; used++; open = true; model.buzz() }
    fun openNote(n: Note) { reading = null; model.showPop(null); n.intent?.go(s); if (n.autoCancel) NoteService.dismiss(n.key) }
    /** Ladekabel oder Kopfhörer, gerade eben angesteckt. */
    class Plugged(val name: String, val level: Int?)
    var plugged by mutableStateOf<Plugged?>(null)
    private val sounds = s.getSystemService(android.media.AudioManager::class.java)
    private var known = false
    private val devices = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(list: Array<out android.media.AudioDeviceInfo>) {
            // Der erste Aufruf zählt nur auf, was schon da ist.
            if (!known) { known = true; return }
            // A2DP, Klinke mit und ohne Mikrofon, USB, Hörgerät und Bluetooth LE.
            val d = list.firstOrNull { it.isSink && it.type in setOf(8, 3, 4, 22, 23, 26) } ?: return
            val own = d.productName?.toString().orEmpty()
            plugged = Plugged(if (d.type == 3 || d.type == 4 || own.isBlank() || own == Build.MODEL) tr("Kopfhörer", "Headphones") else own, null)
        }
    }
    var allowed by mutableStateOf(false); private set
    /** Zählt, wie oft die Insel nach einer Pause wiederkam. */
    var back by mutableIntStateOf(0); private set
    private var bars = true
    private var screen = true
    /** Kameraloch in dp, Mitte und Höhe. Ohne Loch sitzt die Insel einfach oben in der Mitte. */
    var holeX by mutableFloatStateOf(0f); private set
    var holeY by mutableFloatStateOf(0f); private set
    var holeH by mutableFloatStateOf(0f); private set
    var width by mutableFloatStateOf(0f); private set
    private var barHeight = 0
    /** Bis dahin blendet Android im Vollbild seine Statusleiste ein. */
    private var wideUntil = 0L
    private val narrow = Runnable { check() }

    private val frame = object : FrameLayout(s) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            // Auch jede Taste der Tastatur liegt außerhalb.
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { if (!typing || Build.VERSION.SDK_INT >= 30 && rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == false) fold(); return true }
            return super.dispatchTouchEvent(e)
        }
        override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
            if (typing && e.keyCode == android.view.KeyEvent.KEYCODE_BACK) { if (e.action == android.view.KeyEvent.ACTION_UP) write(false); return true }
            return super.dispatchKeyEvent(e)
        }
        override fun onConfigurationChanged(c: Configuration?) { super.onConfigurationChanged(c); post { measure(); check() } }
    }
    private val probe = View(s.applicationContext)
    /** Der WindowManager des Dienstes legt jedes Fenster über die Statusleiste, der Fühler muss darunter. */
    private val under = s.applicationContext.getSystemService(WindowManager::class.java)
    private var probing = false
    private val touch = object : View(s) { override fun getContentDescription() = tr("Insel", "Island") }
    private val strip = View(s).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val frameLp = params(MATCH_PARENT, 10, FLAG_NOT_TOUCHABLE)
    private val touchLp = params(1, 1, 0)
    private val stripLp = params(MATCH_PARENT, 1, 0)

    private fun params(w: Int, h: Int, extra: Int) = WindowManager.LayoutParams(w, h, TYPE_ACCESSIBILITY_OVERLAY,
        FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCH_MODAL or FLAG_LAYOUT_IN_SCREEN or FLAG_LAYOUT_NO_LIMITS or FLAG_WATCH_OUTSIDE_TOUCH or FLAG_HARDWARE_ACCELERATED or extra, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    private val events = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_POWER_CONNECTED) { plugged = Plugged(tr("Lädt", "Charging"), model.level); return }
            // Home oder App-Übersicht gedrückt: die Zentrale geht mit zu.
            if (i.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS) { if (i.getStringExtra("reason") in setOf("homekey", "recentapps")) host?.closing = true; return }
            screen = i.action != Intent.ACTION_SCREEN_OFF; if (!screen) { closePanel(); fold(); model.showPop(null) }; host?.let { it.checks++ }; check(); for (t in longArrayOf(400, 1500, 4000)) frame.postDelayed({ check() }, t) }
    }

    fun start() {
        frame.setViewTreeLifecycleOwner(owner); frame.setViewTreeSavedStateRegistryOwner(owner)
        frame.addView(ComposeView(s).apply { setContent { CompositionLocalProvider(LocalDesign provides model.design, LocalContentColor provides Color.White) { IslandUi(this@Island) } } }, FrameLayout.LayoutParams(-1, -1))
        probe.setOnApplyWindowInsetsListener { _, i ->
            val b = if (Build.VERSION.SDK_INT >= 30) i.isVisible(WindowInsets.Type.statusBars()) else @Suppress("DEPRECATION") (i.systemWindowInsetTop > 0)
            if (b != bars) { bars = b; check() }
            i
        }
        val taps = GestureDetector(s, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { tapped(); return true }
            override fun onLongPress(e: MotionEvent) { model.buzz(); hold() }
            private var used = 0L
            override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
                if (a == null || used == a.downTime) return true
                val x = b.rawX - a.rawX; val y = b.rawY - a.rawY
                if (y > 10 * density && y > kotlin.math.abs(x)) { used = a.downTime; if (model.design.panelAll) panel() }
                else if (y < -10 * density && -y > kotlin.math.abs(x)) { used = a.downTime; model.buzz(); hide() }
                else if (kotlin.math.abs(x) > 30 * density) { used = a.downTime; model.buzz(); hide() }
                return true
            }
        })
        var y0 = 0f; var x0 = 0f; var done = false
        // Greift Android nach der Geste, um die eigene Leiste zu öffnen, kommt nur noch ein Abbruch an. Auch der zählt.
        fun taken(e: MotionEvent) = e.actionMasked == MotionEvent.ACTION_CANCEL && e.rawY - y0 > 1.5f * density && e.rawY - y0 > kotlin.math.abs(e.rawX - x0)
        touch.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { y0 = e.rawY; x0 = e.rawX }
            if (taken(e) && model.design.panelAll && sheet == null) panel()
            if (e.actionMasked != MotionEvent.ACTION_OUTSIDE) taps.onTouchEvent(e)
            true
        }
        strip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; x0 = e.rawX; done = false }
                MotionEvent.ACTION_UP -> if (!bars && !done && e.rawY - y0 > 4 * density) { wideUntil = android.os.SystemClock.uptimeMillis() + 3500; frame.removeCallbacks(narrow); check(); frame.postDelayed(narrow, 3600) }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL -> if (!done && (e.rawY - y0 > (if (bars) 6 else 28) * density || taken(e))) { done = true; panel() }
            }
            true
        }
        measure()
        watchBars()
        runCatching { wm.addView(strip, stripLp); wm.addView(frame, frameLp); wm.addView(touch, touchLp); added = true }
        androidx.core.content.ContextCompat.registerReceiver(s, events, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_POWER_CONNECTED); @Suppress("DEPRECATION") addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS) }, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        known = false; runCatching { sounds.registerAudioDeviceCallback(devices, android.os.Handler(android.os.Looper.getMainLooper())) }
        check()
    }

    /**
     * Spiele und Videos im Vollbild blenden die Statusleiste aus, dann verschwindet auch die Insel.
     * Die Insel liegt selbst über der Statusleiste und erfährt davon nichts. Ein unsichtbarer Streifen darunter schon.
     */
    private fun watchBars() {
        if (probing || !android.provider.Settings.canDrawOverlays(s)) return
        val lp = WindowManager.LayoutParams(1, MATCH_PARENT, TYPE_APPLICATION_OVERLAY, FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE or FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.LEFT; lp.alpha = 0f
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) lp.fitInsetsTypes = 0
        probing = runCatching { under.addView(probe, lp) }.isSuccess
    }

    fun stop() {
        if (probing) { runCatching { under.removeView(probe) }; probing = false }
        if (!added) return
        added = false
        runCatching { s.unregisterReceiver(events) }
        runCatching { sounds.unregisterAudioDeviceCallback(devices) }
        closePanel()
        owner.end()
        for (v in listOf(strip, frame, touch)) runCatching { wm.removeView(v) }
    }

    private fun measure() {
        val m = s.resources.displayMetrics
        width = m.widthPixels / density; holeX = width / 2; holeY = 0f; holeH = 0f
        barHeight = (28 * density).toInt()
        if (Build.VERSION.SDK_INT >= 30) {
            val w = wm.currentWindowMetrics
            width = w.bounds.width() / density; holeX = width / 2
            barHeight = w.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top.coerceAtLeast(barHeight)
            w.windowInsets.displayCutout?.boundingRects?.filter { it.top < 40 * density && it.height() < 120 * density }?.minByOrNull { it.top }?.let { r: Rect ->
                val size = minOf(r.width(), r.height()); holeX = r.exactCenterX() / density; holeY = (r.bottom - size / 2f) / density; holeH = size / density
            }
        }
        if (holeY == 0f) holeY = barHeight / density / 2
    }

    /** Gesperrt zeigt die Insel nichts, dort gibt es den Sperrbildschirm. Nur der Griff für die Zentrale bleibt. */
    fun check() {
        // Verzögerte Prüfungen kommen auch noch an, wenn die Bedienungshilfe schon aus ist.
        if (owner.ended) return
        watchBars()
        if (probing && Build.VERSION.SDK_INT >= 30) probe.rootWindowInsets?.let { bars = it.isVisible(WindowInsets.Type.statusBars()) }
        val portrait = s.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val awake = screen && portrait && !s.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val ok = awake && bars
        // Während der Pause zeichnet Compose nichts und bemerkt die Rückkehr nicht. Ohne diesen Anstoß bliebe die Tippfläche weg.
        if (ok && !allowed) back++
        allowed = ok
        owner.awake(ok)
        if (!added) return
        val lock = screen && portrait && !ok && LockActivity.live?.front == true && model.design.lockPanel
        // Im Vollbild bleibt nur ein schmaler Rand, damit Knöpfe oben im Spiel bedienbar sind. Nach der ersten Berührung wird er kurz breiter.
        val h = when { !model.design.panel -> 0; lock || ok && model.design.panelAll -> barHeight; awake && model.design.panelAll -> if (wideUntil > android.os.SystemClock.uptimeMillis()) barHeight else (14 * density).toInt(); else -> 0 }
        strip.visibility = if (h > 0) View.VISIBLE else View.GONE
        if (h > 0 && stripLp.height != h) { stripLp.height = h; runCatching { wm.updateViewLayout(strip, stripLp) } }
        if (!ok) place(Isle.WEG, 0f, 0f, 0f, 0f)
    }

    /** Alles in dp, gemessen vom Bildschirmrand. */
    fun place(mode: Isle, x: Float, y: Float, w: Float, h: Float) {
        if (!added) return
        val sample = model.islePreview != null
        val flags = if (mode.big && !sample) frameLp.flags and FLAG_NOT_TOUCHABLE.inv() else frameLp.flags or FLAG_NOT_TOUCHABLE
        val height = if (mode == Isle.WEG) 10 else ((y + h + 14) * density).toInt()
        if (flags != frameLp.flags || height != frameLp.height) { frameLp.flags = flags; frameLp.height = height; runCatching { wm.updateViewLayout(frame, frameLp) } }
        val small = mode != Isle.WEG && !mode.big && !sample
        touch.visibility = if (small) View.VISIBLE else View.GONE
        if (small) { touchLp.x = (x * density).toInt(); touchLp.y = (y * density).toInt(); touchLp.width = (w * density).toInt(); touchLp.height = (h * density).toInt(); runCatching { wm.updateViewLayout(touch, touchLp) } }
    }

    /** Musik aus versteckten Apps verrät die Insel nicht. */
    fun lastHeard() = model.media.last?.takeIf { l -> model.design.isle("musik") != "aus" && model.hidden.none { it.startsWith(l.pkg + "/") } }
    /** Weggewischte Musik oder ein weggewischter Anruf. Ein Tipp auf die Kamera holt beides zurück. */
    var away by mutableStateOf<String?>(null)
    fun running() = model.call?.key ?: model.media.track?.let { "musik" } ?: model.timers.now?.let { "timer" }
    fun hide() { if (NewYear.target(System.currentTimeMillis()) - System.currentTimeMillis() <= NewYear.LEAD) skipYear = true; if (reading != null || model.pop != null) { reading = null; write(false); model.showPop(null) } else away = running(); open = false }
    private fun tapped() { if (away != null && away == running() && model.pop == null) { away = null; model.buzz(); return }; val n = model.pop; if (n != null) { model.showPop(null); reading = n } else { page = null; model.refreshInfo(); open = true } }
    fun shoot() { frame.postDelayed({ s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) }, 700) }
    fun lock() { s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }
    /** Langes Drücken: die Musik-App oder was man dafür gewählt hat. */
    private fun hold() {
        val key = model.design.isleHold
        if (key == "musik" || model.call != null) { openApp(); return }
        val h = PanelHost(s, true) {}
        // Ob das Licht schon an ist, meldet Android erst einen Moment später.
        frame.postDelayed({ Actions.tile(h, key)?.let { Actions.run(this, h, it) } ?: openApp() }, 150)
        frame.postDelayed({ h.end() }, 4000)
    }
    /** Führt zu den Einstellungen der Insel. */
    fun customize() { fold(); runCatching { s.startActivity(Intent(s, MainActivity::class.java).putExtra("gestalten", 5).addFlags(FLAG_NEW)) } }
    fun openApp() { open = false; (model.call?.open ?: model.media.openApp())?.go(s) }

    private var sheet: FrameLayout? = null
    private var host: PanelHost? = null
    /** Die Zentrale als Fenster über allem, auch über Androids eigener Leiste. */
    fun showPanel(): Boolean {
        if (!added || !screen) return false
        // Schließt sie sich gerade, geht sie gleich wieder auf.
        if (sheet != null) { if (host?.closing == true) closePanel() else return true }
        val life = Owner()
        var box: FrameLayout? = null
        val h = PanelHost(s, true) { closePanel() }
        box = object : FrameLayout(s) {
            override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
                if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) { if (e.action == android.view.KeyEvent.ACTION_UP) h.back(); return true }
                return super.dispatchKeyEvent(e)
            }
            private var from = 0f; private var again = false
            override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                // Sie geht gerade zu und wird vom oberen Rand schon wieder heruntergezogen.
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { from = e.rawY; again = false }
                if (!again && h.closing && from < 48 * density && e.rawY - from > 6 * density) { again = true; frame.post { showPanel() } }
                return again || super.dispatchTouchEvent(e)
            }
            override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) h.checks++ }
        }
        box.setViewTreeLifecycleOwner(life); box.setViewTreeSavedStateRegistryOwner(life)
        box.addView(ComposeView(s).apply { setContent { CompositionLocalProvider(LocalDesign provides model.design, LocalContentColor provides Color.White) { PanelUi(h) } } }, FrameLayout.LayoutParams(-1, -1))
        box.tag = life
        val lp = params(MATCH_PARENT, MATCH_PARENT, 0)
        lp.flags = FLAG_LAYOUT_IN_SCREEN or FLAG_LAYOUT_NO_LIMITS or FLAG_HARDWARE_ACCELERATED
        if (runCatching { wm.addView(box, lp) }.isFailure) { life.end(); h.end(); return false }
        if (Build.VERSION.SDK_INT >= 33) box.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { h.back() }
        sheet = box; host = h; VolumeKeys.panelOpen = true
        return true
    }
    /** Nach dem Entsperren geht es in der Zentrale dort weiter, wo man war. */
    fun reopen(then: PanelHost.() -> Unit): Boolean = showPanel().also { if (it) frame.postDelayed({ host?.then() }, 500) }
    /** Beim Schließen gehen Berührungen schon durch, sonst schluckt das Fenster den nächsten Wisch. */
    fun releasePanel() { val b = sheet ?: return; val lp = b.layoutParams as? WindowManager.LayoutParams ?: return; lp.flags = lp.flags or FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE; runCatching { wm.updateViewLayout(b, lp) } }
    /** Ohne Fokus geht die Zurück-Taste an die Seite hinter der Zentrale. */
    fun focusPanel(on: Boolean) {
        val b = sheet ?: return; val lp = b.layoutParams as? WindowManager.LayoutParams ?: return
        lp.flags = if (on) lp.flags and FLAG_NOT_FOCUSABLE.inv() else lp.flags or FLAG_NOT_FOCUSABLE
        runCatching { wm.updateViewLayout(b, lp) }
    }
    fun closePanel() { val b = sheet ?: return; sheet = null; VolumeKeys.panelOpen = false; host?.end(); host = null; (b.tag as Owner).end(); runCatching { wm.removeView(b) }; s.closeShade() }
    fun panel() { open = false; if (model.design.panel) PanelActivity.show(s) else s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
    val saving get() = model.saving || s.getSystemService(PowerManager::class.java).isPowerSaveMode
    val context: Context get() = s
    private companion object { const val FLAG_NEW = Intent.FLAG_ACTIVITY_NEW_TASK }
}

@Composable
private fun IslandUi(h: Island) {
    val m = h.model; val d = m.design
    val sample = m.islePreview
    val call = if (sample != null) remember { Call("probe", "", "Anna", tr("Telefon", "Phone"), false, System.currentTimeMillis() - 83_000, null, android.app.PendingIntent.getActivity(h.context, 0, Intent(), android.app.PendingIntent.FLAG_IMMUTABLE), emptyList(), null) } else m.call
    val track = if (sample != null) remember { Track(tr("Lichter der Stadt", "City Lights"), tr("Beispiel", "Example"), null, true, 200_000, 70_000, android.os.SystemClock.elapsedRealtime(), 1f) } else m.media.track
    val reading = h.reading
    val ringing = m.timers.ringing
    val timer = if (sample != null) remember { Countdown(System.currentTimeMillis() + 272_000, 300_000) } else m.timers.now
    val plugged = if (sample != null) remember { Island.Plugged(tr("Lädt", "Charging"), 82) } else h.plugged
    LaunchedEffect(h.plugged) { if (h.plugged != null) { delay(4000); h.plugged = null } }
    LaunchedEffect(ringing) { if (ringing) h.reading = null else if (m.timers.now == null) h.open = false }
    val pop = if (sample != null) remember { Note("probe", m.apps.firstOrNull()?.component?.packageName ?: "", tr("Beispiel", "Example"), "Anna", tr("Kommst du heute ins Kino?", "Coming to the cinema today?"), false, null, false, tr("Kommst du heute ins Kino? Der Film fängt um acht an, ich habe schon zwei Karten.", "Coming to the cinema today? The film starts at eight, I already have two tickets.")) } else reading ?: m.pop
    var peek by remember { mutableStateOf(false) }
    LaunchedEffect(track?.title, track?.playing) { if (track?.playing == true && d.isle("musik") == "gross") { peek = true; try { delay(4500) } finally { peek = false } } }
    // Uhr für Silvester und den Stundenplan. In der letzten Minute des Jahres tickt sie jede Sekunde.
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(h.back, NewYear.probe) { while (true) { val n = System.currentTimeMillis(); clock = n; val left = NewYear.target(n) - n; if (left > NewYear.LEAD) h.skipYear = false; delay(if (left <= NewYear.LEAD) 1003 - n % 1000 else (left - NewYear.LEAD + 5).coerceAtMost(10_000)) } }
    val midnight = NewYear.target(clock); val left = midnight - clock
    val turning = sample == null && d.newYear && left <= NewYear.LEAD && !h.skipYear
    LaunchedEffect(turning && left <= 0) { if (turning && left <= 0) m.buzz() }
    val lesson = if (sample == null) remember(clock / 5000, m.mode, m.plan, m.free, d.schoolFree, Sprache.en) { m.lesson(clock) } else null
    var hushed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(d.panel, d.panelAll) { h.check() }
    LaunchedEffect(m.pop) { if (m.pop != null) { delay(d.isleStay * 1000L); m.showPop(null) } }
    LaunchedEffect(h.open, h.used, track?.playing, track?.title) { if (h.open && call == null) { delay(12_000); h.open = false } }
    LaunchedEffect(reading, h.typing) { if (reading == null) h.write(false) else if (!h.typing) { delay(15_000); h.reading = null } }
    LaunchedEffect(call?.key, call?.incoming) { if (call == null) { hushed = null; h.open = false } }
    // Nach einer Pause bleibt die Musik noch kurz stehen, falls es gleich weitergeht.
    var warm by remember { mutableStateOf(false) }
    // Ist die App selbst vorn, etwa bei einem Video, bleibt die Insel weg. Sie kommt erst, wenn im Hintergrund weiterläuft.
    val seen = m.media.pkg != null && m.media.pkg == VolumeKeys.front
    LaunchedEffect(track?.playing, seen) {
        if (seen) warm = false else if (track?.playing == true) { delay(700); warm = true } else { delay(30_000); warm = false }
        if (!warm && h.away == "musik") h.away = null
    }
    LaunchedEffect(call?.key, track == null, timer == null) { if (h.away != h.running()) h.away = null }
    val last = if (h.open && track == null) h.lastHeard() else null
    LaunchedEffect(h.open) { if (!h.open) h.page = null }
    val page = h.page?.takeIf { it in h.pages() } ?: when { call != null -> "anruf"; timer != null && (track == null || !warm) -> "timer"; track != null || last != null -> "musik"; lesson != null -> "stunde"; else -> "heute" }
    val mode = when {
        !d.island || !h.allowed -> Isle.WEG
        sample != null -> sample
        reading != null && !(call?.incoming == true && d.isle("anruf") != "aus" && hushed != call.key && h.away != call.key) -> Isle.HINWEIS
        call?.incoming == true && h.away != call.key && hushed != call.key && d.isle("anruf") != "aus" -> if (d.isle("anruf") == "gross" || h.open) Isle.ANRUF_GROSS else Isle.ANRUF
        pop != null && d.isle("hinweis") != "aus" -> if (d.isle("hinweis") == "gross") Isle.HINWEIS else Isle.HINWEIS_KLEIN
        ringing -> Isle.TIMER_GROSS
        turning && left <= 10_000 && !h.open -> Isle.JAHR_GROSS
        plugged != null && d.isle("geraet") != "aus" -> Isle.GERAET
        turning && !h.open && call == null -> Isle.JAHR
        h.away != null && h.away == h.running() -> Isle.FREI
        h.open -> when (page) {
            "anruf" -> Isle.ANRUF_GROSS
            "musik" -> if (track != null) Isle.MUSIK_GROSS else if (last != null) Isle.ZULETZT else Isle.MUSIK_LEER
            "timer" -> if (timer != null) Isle.TIMER_GROSS else Isle.TIMER_NEU
            "heute" -> Isle.HEUTE
            "stunde" -> Isle.STUNDE_GROSS
            else -> Isle.SCHNELL
        }
        call != null && d.isle("anruf") != "aus" -> Isle.ANRUF
        track != null && (warm || sample != null) && d.isle("musik") != "aus" -> if (peek) Isle.MUSIK_GROSS else Isle.MUSIK
        timer != null && d.isle("timer") != "aus" -> Isle.TIMER
        lesson != null && d.planIsle -> Isle.STUNDE
        else -> when (d.isle("ruhe")) { "aus" -> Isle.FREI; "punkt" -> Isle.PUNKT; else -> Isle.RUHE }
    }
    // Blättern geht nicht bei Mitteilungen, klingelnden Anrufen und klingelndem Timer. Ein kurz großes Lied zählt als Musik.
    val paged = sample == null && !ringing && call?.incoming != true && mode.big && mode != Isle.HINWEIS && mode != Isle.JAHR_GROSS
    val at by rememberUpdatedState(if (h.open) page else "musik")
    val sit = mode.situation
    val low = (h.holeH + 8).coerceIn(30f, 42f) * d.isleSize("H", sit)
    val top = (h.holeY - low / 2 + d.isleY).coerceAtLeast(0f)
    // Unterkante der Kamera, darunter beginnt der Inhalt. Sitzt die Insel tiefer, stört die Kamera nicht mehr.
    val head = (h.holeY + h.holeH / 2 - top).coerceAtLeast(8f) + 4
    val wide = minOf(h.width - 20, 400f) * d.isleSize("B", sit)
    val w = when (mode) { Isle.WEG, Isle.FREI -> 0f; Isle.PUNKT -> low; Isle.RUHE -> maxOf(low * 2.4f, 84f) * d.isleSize("W", sit); Isle.MUSIK, Isle.ANRUF, Isle.HINWEIS_KLEIN, Isle.TIMER, Isle.GERAET, Isle.JAHR, Isle.STUNDE -> 178f * d.isleSize("W", sit); else -> wide }.coerceAtMost(h.width - 8)
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    val px = androidx.compose.ui.platform.LocalDensity.current
    // So hoch, wie der ganze Text braucht.
    val lines = if (mode == Isle.HINWEIS && pop != null) remember(pop, w) { with(px) { measure.measure(pop.full.ifBlank { pop.app }, NoteText, maxLines = 9, overflow = TextOverflow.Ellipsis, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (w - 88).coerceAtLeast(40f).dp.roundToPx())).size.height.toDp().value } } else 0f
    val tall = when (mode) { Isle.WEG, Isle.FREI -> 0f; Isle.HINWEIS -> head + maxOf(48f, 40 + lines) + 14 + if (h.typing) 56 else if (pop?.actions.isNullOrEmpty() && pop?.reply == null) 0 else 46; Isle.MUSIK_GROSS -> head + if ((track?.duration ?: 0) > 0) 212 else 160; Isle.ANRUF_GROSS -> head + if (call?.more.isNullOrEmpty()) 78 else 122; Isle.ZULETZT, Isle.TIMER_GROSS, Isle.MUSIK_LEER -> head + 88; Isle.TIMER_NEU, Isle.HEUTE -> head + 104; Isle.STUNDE_GROSS -> head + 92; Isle.JAHR_GROSS -> head + 112; Isle.SCHNELL -> head + 28 + 76 * ((d.isleActions.size + 1).coerceAtMost(Actions.MAX) + 3).div(4); else -> low } + if (paged) 14 else 0
    val x = (h.holeX + d.isleX - w / 2).coerceIn(4f, maxOf(4f, h.width - w - 4))
    val soft = spring<Dp>(.74f, 380f)
    val aw by animateDpAsState(w.dp, soft, label = ""); val ah by animateDpAsState(tall.dp, soft, label = ""); val ax by animateDpAsState((if (w == 0f) h.holeX else x).dp, soft, label = "")
    val shown = remember { floatArrayOf(0f) }
    LaunchedEffect(mode, x, top, w, tall, sample != null, h.back) {
        // Größer sofort, kleiner erst nach der Bewegung, sonst würde die Insel abgeschnitten.
        if (!mode.big || tall < shown[0]) delay(420)
        shown[0] = tall
        // Unsichtbar heißt nicht weg: ein Tipp auf die Kamera holt die Musik zurück.
        if (mode == Isle.FREI) h.place(mode, h.holeX - 36, 0f, 72f, maxOf(h.holeY + h.holeH / 2 + 8, 32f)) else h.place(mode, x, top, w, tall)
    }
    if (aw < 6.dp) return
    val shape = RoundedCornerShape((ah / 2).coerceIn(0.dp, 34.dp))
    // Der Inhalt folgt dem Finger ein Stück.
    var pull by remember { mutableFloatStateOf(0f) }
    // Die äußere Box fängt die feste Fenstergröße ab, sonst würde die Insel darauf gestreckt.
    // Neben der großen Insel: Antippen klappt sie zu, Herunterziehen öffnet trotzdem die Zentrale.
    Box(Modifier.fillMaxSize().pointerInput(mode) { if (mode.big) { var t = 0f; detectVerticalDragGestures(onDragStart = { t = 0f }) { c, y -> t += y; c.consume(); if (t > 24.dp.toPx() && d.panelAll) { t = Float.NEGATIVE_INFINITY; h.fold(); h.panel() } } } }.pointerInput(mode) { if (mode.big) detectTapGestures { h.fold(); m.showPop(null) } }) { Box(Modifier.offset(ax, top.dp).size(aw, ah.coerceAtLeast(1.dp)).clip(shape).background(Color.Black).then(if (d.islandLook && mode.big) Modifier.card(34.dp, solid = true) else Modifier.border(1.dp, if (mode.big) Color(d.tint).copy(.35f) else Color.White.copy(.07f), shape))
        .pointerInput(mode, paged) { if (mode.big) detectHorizontalDragGestures(onDragStart = { pull = 0f }, onDragCancel = { pull = 0f }, onDragEnd = {
            val t = pull; pull = 0f
            if (kotlin.math.abs(t) > 40.dp.toPx()) { if (paged) h.flip(at, if (t < 0) 1 else -1) else { m.buzz(); h.hide() } }
        }) { c, x -> pull += x; c.consume() } }
        .pointerInput(mode) { if (mode.big) { var t = 0f; detectVerticalDragGestures(onDragStart = { t = 0f }, onDragEnd = { if (t < -16.dp.toPx()) { if (mode == Isle.JAHR_GROSS) h.skipYear = true; h.fold(); m.showPop(null); hushed = m.call?.key } }) { c, y -> t += y; c.consume() } } }) {
        AnimatedContent(mode, Modifier.fillMaxSize().padding(bottom = if (paged) 14.dp else 0.dp).graphicsLayer { translationX = if (paged) pull * .5f else 0f }, transitionSpec = { if (paged && initialState.big && targetState.big) (slideInHorizontally(tween(260)) { it * h.turn } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(260)) { -it * h.turn } + fadeOut(tween(160))) else (fadeIn(tween(200, 90)) + scaleIn(tween(240, 60), .92f)) togetherWith fadeOut(tween(90)) }, label = "") { now ->
            when (now) {
                Isle.MUSIK -> if (track != null) Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val s = (low - 10).dp
                    if (track.art != null) Image(track.art, null, Modifier.size(s).clip(RoundedCornerShape(8.dp))) else Image(Glyphs.note, null, Modifier.padding(start = 4.dp).size(18.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(d.tint)))
                    // Läuft nebenbei ein Timer, steht seine Zeit statt der Balken da.
                    if (timer != null && sample == null) Text(remaining(timer), Modifier.padding(end = 6.dp), fontSize = 14.sp, color = Color(d.tint), maxLines = 1) else Beat(h, track.playing, Modifier.padding(end = 6.dp).size(24.dp, 16.dp))
                }
                Isle.TIMER -> if (timer != null) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Image(Glyphs.timer, null, Modifier.size(18.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(d.tint)))
                    Text(remaining(timer), color = Color(d.tint), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Isle.GERAET -> if (plugged != null) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val color = if (plugged.level != null) Green else Color(d.tint)
                    Image(if (plugged.level != null) Glyphs.bolt else Glyphs.headphones, null, Modifier.size(18.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color))
                    Text(plugged.level?.let { "$it %" } ?: plugged.name, Modifier.widthIn(max = ((w - h.holeH) / 2 - 16).coerceAtLeast(30f).dp), color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Isle.JAHR -> Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("" + NewYear.year(midnight), fontSize = 14.sp, maxLines = 1)
                    Text("" + (left + 999) / 1000, color = Color(d.tint), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Isle.JAHR_GROSS -> Column(Modifier.fillMaxSize().padding(top = head.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    if (left > 0) AnimatedContent((left + 999) / 1000, transitionSpec = { (scaleIn(tween(260), 1.7f) + fadeIn(tween(200))) togetherWith fadeOut(tween(160)) }, label = "") { n -> Text("$n", fontSize = 76.sp, lineHeight = 84.sp, fontWeight = FontWeight.Light, color = Color(d.tint)) }
                    else { Text("" + NewYear.year(midnight), fontSize = 58.sp, lineHeight = 64.sp, fontWeight = FontWeight.Light, color = Color(d.tint)); Text(tr("Frohes neues Jahr!", "Happy New Year!"), fontSize = 18.sp) }
                }
                Isle.STUNDE -> if (lesson != null) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val side = Modifier.widthIn(max = ((w - h.holeH) / 2 - 16).coerceAtLeast(30f).dp)
                    Text(lesson.title, side, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${lesson.left} min", side, color = Color(d.tint), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Isle.STUNDE_GROSS -> if (lesson != null) Row(Modifier.fillMaxSize().padding(start = 22.dp, end = 20.dp, top = head.dp, bottom = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Image(Glyphs.school, null, Modifier.size(32.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(d.tint)))
                    Column { Text(lesson.title, fontSize = 22.sp, lineHeight = 27.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (lesson.soon) tr("beginnt in ${lesson.left} min", "starts in ${lesson.left} min") else tr("noch ${lesson.left} min", "${lesson.left} min left") + ", " + (lesson.next?.let { tr("dann ", "then ") + it } ?: tr("dann ist Schluss", "then you are done")), fontSize = 15.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Isle.TIMER_GROSS -> if (timer != null) Row(Modifier.fillMaxSize().padding(start = 22.dp, end = 14.dp, top = head.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (ringing) "Timer" else tr("Noch", "Left"), fontSize = 12.sp, lineHeight = 15.sp, color = Color(d.tint))
                        Text(if (ringing) tr("Fertig!", "Done!") else remaining(timer), fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false)
                    }
                    Box(Modifier.height(44.dp).clip(CircleShape).background(Color.White.copy(.14f)).clickable { h.used++; m.timers.add(60_000) }.padding(horizontal = 16.dp), Alignment.Center) { Text("+1 min", fontSize = 14.sp, maxLines = 1) }
                    Box(Modifier.height(44.dp).clip(CircleShape).background(Red).clickable { m.timers.stop(); h.open = false }.padding(horizontal = 18.dp), Alignment.Center) { Text(tr("Stopp", "Stop"), fontSize = 14.sp, maxLines = 1) }
                }
                Isle.ANRUF -> if (call != null) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Image(Glyphs.phone, null, Modifier.size(16.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Green)); if (call.incoming) Text(tr("Anruf", "Call"), color = Green, fontSize = 14.sp) else Clock(call)
                }
                Isle.HINWEIS_KLEIN -> if (pop != null) Row(Modifier.fillMaxSize().padding(start = 5.dp, end = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val app = m.appOf(pop.pkg)
                    if (app != null) Image(app.icon, null, Modifier.size((low - 10).dp)) else Image(Glyphs.bell, null, Modifier.padding(start = 6.dp).size(18.dp))
                    // Rechts von der Kamera ist Platz für den Namen.
                    Text(pop.title.ifBlank { pop.app }, Modifier.widthIn(max = ((w - h.holeH) / 2 - 16).coerceAtLeast(30f).dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Isle.HINWEIS -> if (pop != null) Column(Modifier.fillMaxSize().clickable { h.openNote(pop) }.padding(start = 16.dp, end = 18.dp, top = head.dp)) {
                    Row {
                        val app = m.appOf(pop.pkg)
                        Box(Modifier.width(54.dp).padding(top = 3.dp)) { if (app != null) Image(app.icon, null, Modifier.size(42.dp)) else Image(Glyphs.bell, null, Modifier.padding(6.dp).size(28.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(pop.app, fontSize = 12.sp, lineHeight = 15.sp, color = Color(d.tint), maxLines = 1)
                            Text(pop.title.ifBlank { pop.app }, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pop.full.ifBlank { pop.app }, maxLines = 9, overflow = TextOverflow.Ellipsis, style = NoteText)
                        }
                    }
                    if (h.typing) ReplyField(h, pop)
                    else if (pop.actions.isNotEmpty() || pop.reply != null) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { if (pop.reply != null) Box(Modifier.weight(1f).height(36.dp).clip(CircleShape).background(Color(d.tint).copy(.4f)).clickable { h.answer(pop) }.padding(horizontal = 6.dp), Alignment.Center) { Text(tr("Antworten", "Reply"), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; for ((t, i) in pop.actions) Box(Modifier.weight(1f).height(36.dp).clip(CircleShape).background(Color.White.copy(.14f)).clickable { i.go(h.context); h.reading = null; m.showPop(null) }.padding(horizontal = 6.dp), Alignment.Center) { Text(t, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                }
                Isle.MUSIK_GROSS -> if (track != null) Column(Modifier.fillMaxSize().clickable { h.openApp() }.padding(start = 20.dp, end = 16.dp, top = head.dp)) { MusicDeck(m.media, track) }
                Isle.ZULETZT -> if (last != null) Row(Modifier.fillMaxSize().clickable { h.fold(); m.media.openLast() }.padding(start = 18.dp, end = 14.dp, top = head.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0xFF17171C)).border(1.dp, Color.White.copy(.16f), CircleShape), Alignment.Center) {
                        if (last.art != null) Image(last.art, null, Modifier.size(38.dp).clip(CircleShape)) else Image(Glyphs.note, null, Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(tr("Zuletzt gehört", "Last played"), fontSize = 12.sp, lineHeight = 15.sp, color = Color(d.tint))
                        Text(last.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(last.artist, fontSize = 14.sp, lineHeight = 18.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GlyphButton(Glyphs.play, tr("Weiterhören", "Resume"), 32.dp) { m.media.resume() }
                }
                Isle.ANRUF_GROSS -> if (call != null) Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 14.dp, top = head.dp)) {
                    Row(Modifier.height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { h.openApp() }.padding(end = 10.dp)) {
                            Text(call.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (call.incoming) Text(call.app, fontSize = 13.sp, color = Soft, maxLines = 1) else Clock(call)
                        }
                        call.end?.let { e -> CallButton(Red, if (call.incoming) tr("Ablehnen", "Decline") else tr("Auflegen", "Hang up"), 135f) { e.go(h.context); h.open = false } }
                        call.answer?.let { e -> Spacer(Modifier.width(12.dp)); CallButton(Green, tr("Annehmen", "Answer"), 0f) { e.go(h.context) } }
                    }
                    if (call.more.isNotEmpty()) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) { for ((t, i) in call.more) Box(Modifier.weight(1f).height(36.dp).clip(CircleShape).background(Color.White.copy(.14f)).clickable { i.go(h.context) }, Alignment.Center) { Text(t, fontSize = 14.sp, maxLines = 1) } }
                }
                Isle.MUSIK_LEER -> Row(Modifier.fillMaxSize().padding(start = 22.dp, end = 18.dp, top = head.dp, bottom = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Image(Glyphs.note, null, Modifier.size(28.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(d.tint)))
                    Column { Text(tr("Gerade läuft nichts", "Nothing is playing"), fontSize = 16.sp); Text(tr("Starte Musik, dann steuerst du sie hier", "Start some music to control it here"), fontSize = 13.sp, color = Soft) }
                }
                Isle.TIMER_NEU -> Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = head.dp), Arrangement.spacedBy(8.dp)) {
                    Text(tr("Timer starten, Minuten", "Start timer, minutes"), fontSize = 13.sp, color = Color(d.tint))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (n in listOf(1, 3, 5, 10, 15, 30)) Box(Modifier.weight(1f).height(48.dp).clip(CircleShape).background(Color.White.copy(.14f)).clickable { m.buzz(); h.used++; h.page = "timer"; m.timers.start(n * 60_000L) }, Alignment.Center) { Text("$n", fontSize = 16.sp, maxLines = 1) } }
                }
                Isle.HEUTE -> Today(m, head)
                Isle.SCHNELL -> Quick(h, head)
                else -> Spacer(Modifier.fillMaxSize())
            }
        }
        if (paged) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) { for (p in h.pages()) Box(Modifier.size(5.dp).background(Color.White.copy(if (p == at) 1f else .35f), CircleShape)) }
    } }
}

/** Datum, Wetter, nächster Termin und Akku. */
@Composable
private fun Today(m: Model, head: Float) {
    val c = androidx.compose.ui.platform.LocalContext.current
    val tint = Color(LocalDesign.current.tint)
    val now = System.currentTimeMillis()
    Row(Modifier.fillMaxSize().padding(start = 22.dp, end = 20.dp, top = head.dp), Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Sprache.ort, "EEEdMMM"), Sprache.ort).format(java.util.Date(now)), fontSize = 13.sp, color = tint, maxLines = 1)
            Text(m.temperature?.let { "$it°" } ?: "–", fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Light)
            Text(if (m.place == null) tr("Kein Ort eingetragen", "No location set") else m.weatherText, fontSize = 13.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.weight(1f)) {
            val e = m.event
            Text(tr("Nächster Termin", "Next event"), fontSize = 13.sp, color = tint, maxLines = 1)
            Text(if (!m.calendarAllowed) tr("Kalender nicht erlaubt", "Calendar not allowed") else if (e == null) tr("Diese Woche frei", "Nothing this week") else eventTime(c, e, now) + " " + e.title, Modifier.padding(top = 4.dp).height(38.dp), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr("Akku ", "Battery ") + m.level + " %", fontSize = 13.sp, color = Soft, maxLines = 1)
        }
    }
}

/** Antwortfeld unter der Nachricht. */
@Composable
private fun ReplyField(h: Island, n: Note) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Das Fenster braucht einen Moment, bis es den Fokus wirklich hat.
    LaunchedEffect(Unit) { delay(150); focus.requestFocus(); keys?.show() }
    Row(Modifier.padding(top = 8.dp).fillMaxWidth().height(46.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        androidx.compose.foundation.text.BasicTextField(h.draft, { h.draft = it }, Modifier.weight(1f).clip(CircleShape).background(Color.White.copy(.14f)).padding(horizontal = 16.dp, vertical = 11.dp).focusRequester(focus), singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(Color.White, 15.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(LocalDesign.current.tint)),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, imeAction = androidx.compose.ui.text.input.ImeAction.Send), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { h.send(n) }),
            decorationBox = { inner -> if (h.draft.isEmpty()) Text(tr("Antwort", "Reply"), color = Color.White.copy(.5f), fontSize = 15.sp); inner() })
        GlyphButton(Glyphs.send, tr("Senden", "Send"), 22.dp, Modifier.clip(CircleShape).background(Color(LocalDesign.current.tint).copy(.45f))) { h.send(n) }
        GlyphButton(Glyphs.close, tr("Abbrechen", "Cancel"), 18.dp) { h.write(false) }
    }
}

/** Die eigenen Knöpfe, vier in einer Reihe. Das Plus führt zu den Einstellungen. */
@Composable
private fun Quick(h: Island, head: Float) {
    val m = h.model; val d = m.design
    val host = remember { PanelHost(h.context, true) {} }
    DisposableEffect(Unit) { onDispose { host.end() } }
    // Muss Android etwas fragen, macht die Insel Platz.
    LaunchedEffect(host.closing) { if (host.closing) { host.closing = false; h.fold() } }
    LaunchedEffect(host.detail) { if (host.detail == "timer") h.page = "timer"; host.detail = null }
    val state = host.checks
    val tiles = remember(state, d.isleActions, host.torch, m.apps, m.hidden, m.mode, Sprache.en) { d.isleActions.mapNotNull { Actions.tile(host, it) } }
    val all = if (d.isleActions.size < Actions.MAX) tiles + Tile("plus", tr("Mehr", "More"), Glyphs.plus) { h.customize() } else tiles
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = head.dp)) {
        for (row in all.chunked(4)) Row(Modifier.fillMaxWidth().height(76.dp)) {
            for (t in row) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val act = { m.buzz(); h.used++; if (t.key == "plus") t.act() else Actions.run(h, host, t) }
                val image = t.image
                if (image != null) Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = t.name, onClick = act), Alignment.Center) { Image(image, t.name, Modifier.size(44.dp)) }
                else GlyphButton(t.icon, t.name, 28.dp, Modifier.clip(CircleShape).background(if (t.on) Color(d.tint) else Color.White.copy(if (t.key == "plus") .07f else .14f)), onClick = act)
                Text(t.name, Modifier.padding(top = 5.dp), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private val NoteText = androidx.compose.ui.text.TextStyle(color = Color.White.copy(.85f), fontSize = 14.sp, lineHeight = 19.sp)
private val Green = Color(0xFF3DDC78)
private val Red = Color(0xFFFF5148)

@Composable private fun CallButton(color: Color, label: String, turn: Float, onClick: () -> Unit) =
    Box(Modifier.clip(CircleShape).background(color)) { GlyphButton(Glyphs.phone, label, 24.dp, Modifier.then(Modifier), turn, onClick) }

@Composable private fun Clock(c: Call) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(c.key) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val s = ((now - c.since) / 1000).coerceAtLeast(0)
    Text((if (s >= 3600) "" + s / 3600 + ":" else "") + (s / 60 % 60).toString().padStart(if (s >= 3600) 2 else 1, '0') + ":" + (s % 60).toString().padStart(2, '0'), color = Green, fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

/** Balken, die zur laufenden Musik tanzen. */
@Composable
private fun Beat(h: Island, playing: Boolean, modifier: Modifier) {
    val tint = LocalDesign.current.tint
    var tick by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(playing) { if (playing && !h.saving) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { AudioWave.start(h.context, h); try { while (true) { AudioWave.read(); tick++; delay(45) } } finally { AudioWave.stop(h) } } }
    Canvas(modifier) {
        tick
        val n = 5; val w = size.width / (n * 2 - 1)
        for (i in 0 until n) {
            var peak = 0f
            for (k in 0 until 8) peak = maxOf(peak, kotlin.math.abs(AudioWave.wave[i * 8 + k]))
            val v = if (playing) (.2f + peak * 1.1f).coerceAtMost(1f) else .16f
            drawRoundRect(Color(SceneView.mix(tint, android.graphics.Color.WHITE, i * .1f)), Offset(i * 2 * w, size.height * (1 - v) / 2), Size(w, size.height * v), CornerRadius(w / 2))
        }
    }
}
