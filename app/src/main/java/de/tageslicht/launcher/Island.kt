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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
    fun end() { reg.currentState = Lifecycle.State.DESTROYED }
}

enum class Isle(val situation: String) { WEG("ruhe"), PUNKT("ruhe"), RUHE("ruhe"), FREI("ruhe"), MUSIK("musik"), ANRUF("anruf"), HINWEIS_KLEIN("hinweis"), HINWEIS("hinweis"), MUSIK_GROSS("musik"), ANRUF_GROSS("anruf"), ZULETZT("musik");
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
    fun fold() { open = false; reading = null }
    fun openNote(n: Note) { reading = null; model.showPop(null); n.intent?.go(s); if (n.autoCancel) NoteService.dismiss(n.key) }
    var allowed by mutableStateOf(false); private set
    private var bars = true
    private var screen = true
    /** Kameraloch in dp, Mitte und Höhe. Ohne Loch sitzt die Insel einfach oben in der Mitte. */
    var holeX by mutableFloatStateOf(0f); private set
    var holeY by mutableFloatStateOf(0f); private set
    var holeH by mutableFloatStateOf(0f); private set
    var width by mutableFloatStateOf(0f); private set
    private var barHeight = 0

    private val frame = object : FrameLayout(s) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { fold(); return true }
            return super.dispatchTouchEvent(e)
        }
        override fun onConfigurationChanged(c: Configuration?) { super.onConfigurationChanged(c); post { measure(); check() } }
    }
    private val probe = View(s.applicationContext)
    /** Der WindowManager des Dienstes legt jedes Fenster über die Statusleiste, der Fühler muss darunter. */
    private val under = s.applicationContext.getSystemService(WindowManager::class.java)
    private var probing = false
    private val touch = View(s).apply { contentDescription = "Insel" }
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
            // Home oder App-Übersicht gedrückt: die Zentrale geht mit zu.
            if (i.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS) { if (i.getStringExtra("reason") in setOf("homekey", "recentapps")) host?.closing = true; return }
            screen = i.action != Intent.ACTION_SCREEN_OFF; if (!screen) { closePanel(); fold(); model.showPop(null) }; check() }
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
            override fun onLongPress(e: MotionEvent) { model.buzz(); openApp() }
            private var used = 0L
            override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
                if (a == null || used == a.downTime) return true
                val x = b.rawX - a.rawX; val y = b.rawY - a.rawY
                if (y > 10 * density && y > kotlin.math.abs(x)) { used = a.downTime; if (model.design.panelAll) panel() }
                else if (y < -10 * density && -y > kotlin.math.abs(x)) { used = a.downTime; model.showPop(null) }
                else if (kotlin.math.abs(x) > 40 * density && model.media.track != null) { used = a.downTime; model.buzz(); if (x < 0) model.media.next() else model.media.previous() }
                return true
            }
        })
        touch.setOnTouchListener { _, e -> if (e.actionMasked != MotionEvent.ACTION_OUTSIDE) taps.onTouchEvent(e); true }
        var y0 = 0f; var done = false
        strip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; done = false }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL -> if (!done && e.rawY - y0 > 10 * density) { done = true; panel() }
            }
            true
        }
        measure()
        watchBars()
        runCatching { wm.addView(strip, stripLp); wm.addView(frame, frameLp); wm.addView(touch, touchLp); added = true }
        androidx.core.content.ContextCompat.registerReceiver(s, events, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT); @Suppress("DEPRECATION") addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS) }, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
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

    /** Gesperrt zeigt die Insel nichts, dort gibt es den Sperrbildschirm. */
    fun check() {
        watchBars()
        val portrait = s.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val ok = screen && bars && portrait && !s.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        allowed = ok
        owner.awake(ok)
        if (!added) return
        val h = if (ok && model.design.panel && model.design.panelAll) barHeight else 0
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
    private fun tapped() { val n = model.pop; if (n != null) { model.showPop(null); reading = n } else if (model.call != null || model.media.track != null || lastHeard() != null) open = true else panel() }
    fun openApp() { open = false; (model.call?.open ?: model.media.openApp())?.go(s) }

    private var sheet: FrameLayout? = null
    private var host: PanelHost? = null
    /** Die Zentrale als Fenster über allem, auch über Androids eigener Leiste. */
    fun showPanel(): Boolean {
        if (!added || !screen) return false
        if (sheet != null) return true
        val life = Owner()
        var box: FrameLayout? = null
        val h = PanelHost(s, true) { closePanel() }
        box = object : FrameLayout(s) {
            override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
                if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) { if (e.action == android.view.KeyEvent.ACTION_UP) h.closing = true; return true }
                return super.dispatchKeyEvent(e)
            }
            override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) h.checks++ }
        }
        box.setViewTreeLifecycleOwner(life); box.setViewTreeSavedStateRegistryOwner(life)
        box.addView(ComposeView(s).apply { setContent { CompositionLocalProvider(LocalDesign provides model.design, LocalContentColor provides Color.White) { PanelUi(h) } } }, FrameLayout.LayoutParams(-1, -1))
        box.tag = life
        val lp = params(MATCH_PARENT, MATCH_PARENT, 0)
        lp.flags = FLAG_LAYOUT_IN_SCREEN or FLAG_LAYOUT_NO_LIMITS or FLAG_HARDWARE_ACCELERATED
        if (Build.VERSION.SDK_INT >= 31) { lp.flags = lp.flags or FLAG_BLUR_BEHIND; lp.blurBehindRadius = 60 }
        if (runCatching { wm.addView(box, lp) }.isFailure) { life.end(); h.end(); return false }
        if (Build.VERSION.SDK_INT >= 33) box.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { h.closing = true }
        sheet = box; host = h
        return true
    }
    fun closePanel() { val b = sheet ?: return; sheet = null; host?.end(); host = null; (b.tag as Owner).end(); runCatching { wm.removeView(b) }; s.closeShade() }
    fun panel() { open = false; if (model.design.panel) PanelActivity.show(s) else s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
    val saving get() = model.saving || s.getSystemService(PowerManager::class.java).isPowerSaveMode
    val context: Context get() = s
}

@Composable
private fun IslandUi(h: Island) {
    val m = h.model; val d = m.design
    val sample = m.islePreview
    val call = if (sample != null) remember { Call("probe", "", "Anna", "Telefon", false, System.currentTimeMillis() - 83_000, null, android.app.PendingIntent.getActivity(h.context, 0, Intent(), android.app.PendingIntent.FLAG_IMMUTABLE), emptyList(), null) } else m.call
    val track = if (sample != null) remember { Track("Lichter der Stadt", "Beispiel", null, true, 200_000, 70_000, android.os.SystemClock.elapsedRealtime(), 1f) } else m.media.track
    val reading = h.reading
    val pop = if (sample != null) remember { Note("probe", m.apps.firstOrNull()?.component?.packageName ?: "", "Beispiel", "Anna", "Kommst du heute ins Kino?", false, null, false, "Kommst du heute ins Kino? Der Film fängt um acht an, ich habe schon zwei Karten.") } else reading ?: m.pop
    var peek by remember { mutableStateOf(false) }
    LaunchedEffect(track?.title, track?.playing) { if (track?.playing == true && d.isle("musik") == "gross") { peek = true; try { delay(4500) } finally { peek = false } } }
    var hushed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(d.panel, d.panelAll) { h.check() }
    LaunchedEffect(m.pop) { if (m.pop != null) { delay(d.isleStay * 1000L); m.showPop(null) } }
    LaunchedEffect(h.open, track?.playing, track?.title) { if (h.open && call == null) { delay(12_000); h.open = false } }
    LaunchedEffect(reading) { if (reading != null) { delay(15_000); h.reading = null } }
    LaunchedEffect(call?.key, call?.incoming) { if (call == null) { hushed = null; h.open = false } }
    // Nach einer Pause bleibt die Musik noch kurz stehen, falls es gleich weitergeht.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(track?.playing) { if (track?.playing == true) warm = true else { delay(30_000); warm = false } }
    val last = if (h.open && track == null) h.lastHeard() else null
    val mode = when {
        !d.island || !h.allowed -> Isle.WEG
        sample != null -> sample
        reading != null -> Isle.HINWEIS
        call?.incoming == true && hushed != call.key && d.isle("anruf") != "aus" -> if (d.isle("anruf") == "gross" || h.open) Isle.ANRUF_GROSS else Isle.ANRUF
        pop != null && d.isle("hinweis") != "aus" -> if (d.isle("hinweis") == "gross") Isle.HINWEIS else Isle.HINWEIS_KLEIN
        h.open && call != null -> Isle.ANRUF_GROSS
        h.open && track != null -> Isle.MUSIK_GROSS
        call != null && d.isle("anruf") != "aus" -> Isle.ANRUF
        last != null -> Isle.ZULETZT
        track != null && (track.playing || warm) && d.isle("musik") != "aus" -> if (peek) Isle.MUSIK_GROSS else Isle.MUSIK
        else -> when (d.isle("ruhe")) { "aus" -> Isle.FREI; "punkt" -> Isle.PUNKT; else -> Isle.RUHE }
    }
    val sit = mode.situation
    val low = (h.holeH + 8).coerceIn(30f, 42f) * d.isleSize("H", sit)
    val top = (h.holeY - low / 2 + d.isleY).coerceAtLeast(0f)
    // Unterkante der Kamera, darunter beginnt der Inhalt. Sitzt die Insel tiefer, stört die Kamera nicht mehr.
    val head = (h.holeY + h.holeH / 2 - top).coerceAtLeast(8f) + 4
    val wide = minOf(h.width - 20, 400f) * d.isleSize("B", sit)
    val w = when (mode) { Isle.WEG, Isle.FREI -> 0f; Isle.PUNKT -> low; Isle.RUHE -> maxOf(low * 2.4f, 84f) * d.isleSize("W", sit); Isle.MUSIK, Isle.ANRUF, Isle.HINWEIS_KLEIN -> 178f * d.isleSize("W", sit); else -> wide }.coerceAtMost(h.width - 8)
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    val px = androidx.compose.ui.platform.LocalDensity.current
    // So hoch, wie der ganze Text braucht.
    val lines = if (mode == Isle.HINWEIS && pop != null) remember(pop, w) { with(px) { measure.measure(pop.full.ifBlank { pop.app }, NoteText, maxLines = 9, overflow = TextOverflow.Ellipsis, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (w - 88).coerceAtLeast(40f).dp.roundToPx())).size.height.toDp().value } } else 0f
    val tall = when (mode) { Isle.WEG, Isle.FREI -> 0f; Isle.HINWEIS -> head + maxOf(48f, 40 + lines) + 14 + if (pop?.actions.isNullOrEmpty()) 0 else 46; Isle.MUSIK_GROSS -> head + if ((track?.duration ?: 0) > 0) 212 else 160; Isle.ANRUF_GROSS -> head + if (call?.more.isNullOrEmpty()) 78 else 122; Isle.ZULETZT -> head + 88; else -> low }
    val x = (h.holeX + d.isleX - w / 2).coerceIn(4f, maxOf(4f, h.width - w - 4))
    val soft = spring<Dp>(.74f, 380f)
    val aw by animateDpAsState(w.dp, soft, label = ""); val ah by animateDpAsState(tall.dp, soft, label = ""); val ax by animateDpAsState((if (w == 0f) h.holeX else x).dp, soft, label = "")
    LaunchedEffect(mode, x, top, w, tall, sample != null) {
        // Größer sofort, kleiner erst nach der Bewegung, sonst würde die Insel abgeschnitten.
        if (!mode.big) delay(420)
        // Unsichtbar heißt nicht weg: ein Tipp auf die Kamera holt die Musik zurück.
        if (mode == Isle.FREI) h.place(mode, h.holeX - 36, 0f, 72f, maxOf(h.holeY + h.holeH / 2 + 8, 32f)) else h.place(mode, x, top, w, tall)
    }
    if (aw < 6.dp) return
    val shape = RoundedCornerShape(minOf(ah / 2, 34.dp))
    // Die äußere Box fängt die feste Fenstergröße ab, sonst würde die Insel darauf gestreckt.
    Box(Modifier.fillMaxSize()) { Box(Modifier.offset(ax, top.dp).size(aw, ah.coerceAtLeast(1.dp)).clip(shape).background(Color.Black).then(if (d.islandLook && mode.big) Modifier.card(34.dp, solid = true) else Modifier.border(1.dp, if (mode.big) Color(d.tint).copy(.35f) else Color.White.copy(.07f), shape))
        .pointerInput(mode) { if (mode.big) { var t = 0f; detectVerticalDragGestures(onDragStart = { t = 0f }, onDragEnd = { if (t < -16.dp.toPx()) { h.fold(); m.showPop(null); hushed = m.call?.key } }) { c, y -> t += y; c.consume() } } }) {
        AnimatedContent(mode, Modifier.fillMaxSize(), transitionSpec = { (fadeIn(tween(200, 90)) + scaleIn(tween(240, 60), .92f)) togetherWith fadeOut(tween(90)) }, label = "") { now ->
            when (now) {
                Isle.MUSIK -> if (track != null) Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val s = (low - 10).dp
                    if (track.art != null) Image(track.art, null, Modifier.size(s).clip(RoundedCornerShape(8.dp))) else Image(Glyphs.note, null, Modifier.padding(start = 4.dp).size(18.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(d.tint)))
                    Beat(h, track.playing, Modifier.padding(end = 6.dp).size(24.dp, 16.dp))
                }
                Isle.ANRUF -> if (call != null) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Image(Glyphs.phone, null, Modifier.size(16.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Green)); if (call.incoming) Text("Anruf", color = Green, fontSize = 14.sp) else Clock(call)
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
                    if (pop.actions.isNotEmpty()) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { for ((t, i) in pop.actions) Box(Modifier.weight(1f).height(36.dp).clip(CircleShape).background(Color.White.copy(.14f)).clickable { i.go(h.context); h.reading = null; m.showPop(null) }.padding(horizontal = 6.dp), Alignment.Center) { Text(t, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                }
                Isle.MUSIK_GROSS -> if (track != null) Column(Modifier.fillMaxSize().clickable { h.openApp() }.padding(start = 20.dp, end = 16.dp, top = head.dp)) { MusicDeck(m.media, track) }
                Isle.ZULETZT -> if (last != null) Row(Modifier.fillMaxSize().clickable { h.fold(); m.media.openLast() }.padding(start = 18.dp, end = 14.dp, top = head.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0xFF17171C)).border(1.dp, Color.White.copy(.16f), CircleShape), Alignment.Center) {
                        if (last.art != null) Image(last.art, null, Modifier.size(38.dp).clip(CircleShape)) else Image(Glyphs.note, null, Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("Zuletzt gehört", fontSize = 12.sp, lineHeight = 15.sp, color = Color(d.tint))
                        Text(last.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(last.artist, fontSize = 14.sp, lineHeight = 18.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GlyphButton(Glyphs.play, "Weiterhören", 32.dp) { m.media.resume() }
                }
                Isle.ANRUF_GROSS -> if (call != null) Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 14.dp, top = head.dp)) {
                    Row(Modifier.height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { h.openApp() }.padding(end = 10.dp)) {
                            Text(call.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (call.incoming) Text(call.app, fontSize = 13.sp, color = Soft, maxLines = 1) else Clock(call)
                        }
                        call.end?.let { e -> CallButton(Red, if (call.incoming) "Ablehnen" else "Auflegen", 135f) { e.go(h.context); h.open = false } }
                        call.answer?.let { e -> Spacer(Modifier.width(12.dp)); CallButton(Green, "Annehmen", 0f) { e.go(h.context) } }
                    }
                    if (call.more.isNotEmpty()) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) { for ((t, i) in call.more) Box(Modifier.weight(1f).height(36.dp).clip(CircleShape).background(Color.White.copy(.14f)).clickable { i.go(h.context) }, Alignment.Center) { Text(t, fontSize = 14.sp, maxLines = 1) } }
                }
                else -> Spacer(Modifier.fillMaxSize())
            }
        }
    } }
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
