@file:OptIn(ExperimentalFoundationApi::class)

package de.tageslicht.launcher

import android.annotation.SuppressLint
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val SIDE = 20f
private const val TOP = 16f
private const val MIN = 48f

/** Hält ein fremdes Widget und merkt, wenn es gedrückt gehalten wird. Danach folgt es gleich dem Finger. */
@SuppressLint("ViewConstructor")
private class HoldFrame(c: Context) : FrameLayout(c) {
    var onHold = {}
    var onMove: (Float, Float) -> Unit = { _, _ -> }
    var onDrop = {}
    private var held = false
    private var x0 = 0f; private var y0 = 0f
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private val hold = Runnable {
        held = true
        val now = android.os.SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0).let { super.dispatchTouchEvent(it); it.recycle() }
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onHold()
    }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { held = false; x0 = e.rawX; y0 = e.rawY; removeCallbacks(hold); postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()) }
            MotionEvent.ACTION_MOVE -> if (held) onMove(e.rawX - x0, e.rawY - y0) else if (kotlin.math.hypot(e.rawX - x0, e.rawY - y0) > slop) removeCallbacks(hold)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { removeCallbacks(hold); if (held) { held = false; onDrop(); return true } }
        }
        if (!held) super.dispatchTouchEvent(e)
        return true
    }
    override fun onDetachedFromWindow() { removeCallbacks(hold); super.onDetachedFromWindow() }
}

/** Gibt neuen Widgets und denen aus älteren Versionen den ersten freien Platz. */
private fun arrange(all: List<WidgetItem>, full: Float): List<WidgetItem> {
    val done = all.filter { it.w > 0 }.toMutableList()
    for (n in all.filter { it.w <= 0 }) {
        val w = if (n.w == WidgetItem.HALF) (full - 12) / 2 else full
        val rows = (listOf(0f) + done.map { it.y + it.h + 12 }).sorted()
        val spot = rows.firstNotNullOf { y -> listOf(0f, full - w).firstOrNull { x -> done.none { x < it.x + it.w && it.x < x + w && y < it.y + it.h && it.y < y + n.h } }?.let { it to y } }
        done += n.copy(x = spot.first, y = spot.second, w = w)
    }
    return all.map { o -> done.first { it.id == o.id } }
}

/** Raster von 8 dp, damit Kanten leicht fluchten, und rechts bündig. */
private fun snap(i: WidgetItem, full: Float): WidgetItem {
    fun r(v: Float) = (v / 8).roundToInt() * 8f
    val x = r(i.x).coerceAtLeast(0f); val y = r(i.y).coerceAtLeast(0f)
    val right = if (full - i.x - i.w < 8) full else r(i.x + i.w)
    val moved = kotlin.math.abs(right - x - i.w) > 8
    return i.copy(x = x, y = y, w = (if (moved) i.w else right - x).coerceIn(MIN, full), h = r(i.h).coerceAtLeast(MIN))
}

/** Die Widget-Seite: frei gedrückt halten fügt hinzu, ein Widget gedrückt halten macht es beweglich. */
@Composable
fun WidgetPage(a: MainActivity, onAdd: () -> Unit) {
    val m = a.model
    val view = LocalView.current
    val scroll = rememberScrollState()
    val picked = a.widgetEdit
    LaunchedEffect(m.widgets) { if (picked != -1 && m.widgets.none { it.id == picked }) a.widgetEdit = -1 }
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(bottom = 122.dp)) {
        val full = maxWidth.value - 2 * SIDE
        val seen = maxHeight.value
        val dens = androidx.compose.ui.platform.LocalDensity.current.density
        LaunchedEffect(m.widgets, full) { if (m.widgets.any { it.w <= 0 }) m.saveWidgets(arrange(m.widgets, full)) }
        // Solange der Finger zieht, gilt diese Fassung, gespeichert wird beim Loslassen.
        var live by remember { mutableStateOf<WidgetItem?>(null) }
        var from by remember { mutableStateOf<WidgetItem?>(null) }
        var roll by remember { mutableFloatStateOf(0f) }
        val shown = m.widgets.filter { it.w > 0 }.map { if (it.id == live?.id) live!! else it }.map { val w = it.w.coerceAtMost(full); it.copy(w = w, x = it.x.coerceIn(0f, full - w)) }
        val latest by rememberUpdatedState(shown)
        fun begin(id: Int) { a.widgetEdit = id; from = latest.find { it.id == id }; live = from; roll = 0f }
        /** Zieht das ganze Widget (0, 0) oder eine Kante, gemessen vom Beginn der Geste in Pixeln. */
        fun pull(px: Float, py: Float, hx: Int, hy: Int) {
            val s = from ?: return
            val dx = px / dens; val dy = py / dens + roll
            var n = s
            if (hx == 0 && hy == 0) n = s.copy(x = (s.x + dx).coerceIn(0f, full - s.w), y = (s.y + dy).coerceAtLeast(0f))
            if (hx > 0) n = n.copy(w = (s.w + dx).coerceIn(MIN, full - s.x))
            if (hx < 0) { val x = (s.x + dx).coerceIn(0f, s.x + s.w - MIN); n = n.copy(x = x, w = s.x + s.w - x) }
            if (hy > 0) n = n.copy(h = (s.h + dy).coerceIn(MIN, 1200f))
            if (hy < 0) { val y = (s.y + dy).coerceIn(0f, s.y + s.h - MIN); n = n.copy(y = y, h = s.y + s.h - y) }
            live = n
            // Am Rand rollt die Seite mit.
            val at = scroll.value / dens
            val over = if (hy >= 0 && dy > 0) (n.y + n.h + TOP + 8 - at - seen).coerceIn(0f, 10f) else if (dy < 0) -(at - n.y).coerceIn(0f, 10f) else 0f
            if (over != 0f) roll += scroll.dispatchRawDelta(over * dens) / dens
        }
        fun drop() { live?.let { l -> val n = snap(l, full); m.saveWidgets(m.widgets.map { if (it.id == n.id) n else it }) }; live = null; from = null }

        val deep = shown.maxOfOrNull { it.y + it.h } ?: 0f
        Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height(maxOf(seen, deep + TOP + if (picked != -1) 160 else 24).dp).pointerInput(full) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val x = down.position.x / dens - SIDE; val y = down.position.y / dens - TOP
                    if (latest.any { val e = if (it.id == a.widgetEdit) 24 else 0; x > it.x - e && x < it.x + it.w + e && y > it.y - e && y < it.y + it.h + e }) return@awaitEachGesture
                    var tap = false
                    val ended = withTimeoutOrNull(500L) {
                        while (true) {
                            val e = awaitPointerEvent()
                            if (e.changes.any { it.isConsumed || (it.position - down.position).getDistance() > viewConfiguration.touchSlop }) break
                            if (e.changes.all { !it.pressed }) { tap = true; break }
                        }
                        true
                    }
                    if (ended == null) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); a.widgetEdit = -1; onAdd() } else if (tap) a.widgetEdit = -1
                }
            }) {
                if (m.widgets.isEmpty()) Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(Glyphs.plus, null, Modifier.size(34.dp).graphicsLayer { alpha = .8f })
                    Text(tr("Gedrückt halten, um ein Widget hinzuzufügen", "Hold to add a widget"), Modifier.padding(top = 10.dp), fontSize = 16.sp, textAlign = TextAlign.Center, style = TextStyle(shadow = Shade))
                }
                for (w in shown) key(w.id) {
                    val on = picked == w.id
                    Box(Modifier.zIndex(if (on) 1f else 0f).offset((SIDE + w.x).dp, (TOP + w.y).dp).size(w.w.dp, w.h.dp)) {
                        val info = remember(w.id) { a.widgetManager.getAppWidgetInfo(w.id) }
                        val kept = m.widgets.find { it.id == w.id } ?: w
                        if (info == null) Box(Modifier.fillMaxSize().card(24.dp).combinedClickable(onLongClick = { a.widgetEdit = w.id }) { a.widgetEdit = w.id }, Alignment.Center) { Text(tr("Nicht mehr verfügbar", "No longer available"), fontSize = 14.sp) }
                        else AndroidView({ c -> HoldFrame(c).apply { addView(a.widgetHost.createView(c.applicationContext, w.id, info).apply { setPadding(0, 0, 0, 0) }, FrameLayout.LayoutParams(-1, -1)) } }, Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)), update = { f ->
                            f.onHold = { begin(w.id) }; f.onMove = { x, y -> pull(x, y, 0, 0) }; f.onDrop = { drop() }
                            @Suppress("DEPRECATION") (f.getChildAt(0) as? android.appwidget.AppWidgetHostView)?.updateAppWidgetSize(null, kept.w.toInt(), kept.h.toInt(), kept.w.toInt(), kept.h.toInt())
                        })
                        // Beim Bearbeiten nimmt diese Schicht die Finger an, nicht das Widget.
                        if (picked != -1) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(if (on) .06f else 0f)).pointerInput(w.id) { detectTapGestures { a.widgetEdit = w.id } }.pull({ begin(w.id) }, { x, y -> pull(x, y, 0, 0) }, { drop() }).semantics { contentDescription = tr("Widget verschieben", "Move widget") })
                    }
                }
                shown.find { it.id == picked }?.let { w -> key(w.id) { Frame(w, { begin(w.id) }, ::pull, ::drop) } }
            }
        }
        // Die Leiste weicht dem gewählten Widget aus.
        val low = shown.find { it.id == picked }?.let { it.y + it.h / 2 - scroll.value / dens > seen / 2 } ?: false
        AnimatedVisibility(picked != -1, Modifier.align(if (low) Alignment.TopCenter else Alignment.BottomCenter).padding(vertical = 10.dp)) {
            Row(Modifier.card(30.dp, solid = true).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp)) {
                Tool(Glyphs.trash, tr("Entfernen", "Remove")) { val id = a.widgetEdit; a.widgetEdit = -1; if (id != -1) a.removeWidget(id) }
                Tool(Glyphs.plus, tr("Hinzufügen", "Add")) { a.widgetEdit = -1; onAdd() }
                Tool(Glyphs.check, tr("Fertig", "Done")) { a.widgetEdit = -1 }
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, onClick: () -> Unit) = Column(Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Image(icon, null, Modifier.size(24.dp)); Text(label, Modifier.padding(top = 3.dp), fontSize = 12.sp)
}

/** Meldet den Weg seit Beginn der Geste, das bleibt auch an Anschlägen genau. */
private fun Modifier.pull(begin: () -> Unit, move: (Float, Float) -> Unit, end: () -> Unit) = pointerInput(Unit) {
    var sum = Offset.Zero
    detectDragGestures(onDragStart = { sum = Offset.Zero; begin() }, onDragEnd = end, onDragCancel = end) { c, d -> c.consume(); sum += d; move(sum.x, sum.y) }
}

/** Rahmen mit Griffen an allen Ecken und Kanten. */
@Composable
private fun Frame(w: WidgetItem, begin: () -> Unit, move: (Float, Float, Int, Int) -> Unit, end: () -> Unit) {
    val tint = Color(LocalDesign.current.tint)
    Box(Modifier.zIndex(2f).offset((SIDE + w.x).dp, (TOP + w.y).dp).size(w.w.dp, w.h.dp)) {
        Box(Modifier.fillMaxSize().border(2.dp, tint, RoundedCornerShape(24.dp)))
        for (hy in -1..1) for (hx in -1..1) {
            if (hx == 0 && hy == 0 || hx == 0 && w.w < 110 || hy == 0 && w.h < 110) continue
            Box(Modifier.offset((w.w * (hx + 1) / 2 - 20).dp, (w.h * (hy + 1) / 2 - 20).dp).size(40.dp).pull(begin, { x, y -> move(x, y, hx, hy) }, end).semantics { contentDescription = tr("Größe ändern", "Resize") }, Alignment.Center) {
                Box((if (hx == 0) Modifier.size(26.dp, 8.dp) else if (hy == 0) Modifier.size(8.dp, 26.dp) else Modifier.size(16.dp)).clip(CircleShape).background(Color.White).border(2.dp, tint, CircleShape))
            }
        }
    }
}

private class Shelf(val pkg: String, val name: String, val items: List<Pair<String, AppWidgetProviderInfo>>)

/** Auswahl nach Apps sortiert, mit Vorschaubildern. */
@Composable
fun ColumnScope.WidgetPicker(a: MainActivity, close: () -> Unit) {
    val pm = a.packageManager
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    val all = remember {
        a.widgetManager.installedProviders.groupBy { it.provider.packageName }.map { (pkg, l) ->
            val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            Shelf(pkg, app, l.map { (it.loadLabel(pm) ?: app) to it }.sortedBy { it.first.lowercase() })
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    val q = query.trim()
    val list = if (q.isEmpty()) all else all.filter { s -> s.name.contains(q, true) || s.items.any { it.first.contains(q, true) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Widgets", Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Light)
        GlyphButton(Glyphs.close, tr("Schließen", "Close"), 24.dp, onClick = close)
    }
    BasicTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp).card(22.dp).padding(18.dp, 14.dp), singleLine = true, textStyle = TextStyle(Color.White, 17.sp), cursorBrush = SolidColor(Color(a.model.design.tint)),
        decorationBox = { inner -> if (query.isEmpty()) Text(tr("Widget oder App suchen", "Search widget or app"), color = Soft, fontSize = 17.sp); inner() })
    LazyColumn(Modifier.weight(1f).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        items(list, { it.pkg }) { s ->
            val wide = open == s.pkg || q.isNotEmpty() && list.size <= 3
            Column(Modifier.fillMaxWidth().card(24.dp).animateContentSize()) {
                Row(Modifier.fillMaxWidth().clickable { open = if (open == s.pkg) null else s.pkg }.padding(14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon = a.model.appOf(s.pkg)?.icon ?: remember(s.pkg) { runCatching { pm.getApplicationIcon(s.pkg).toBitmap(120, 120).asImageBitmap() }.getOrNull() }
                    if (icon != null) Image(icon, null, Modifier.size(42.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(s.name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (s.items.size == 1) "1 Widget" else "" + s.items.size + " Widgets", fontSize = 13.sp, color = Soft)
                    }
                    Image(Glyphs.down, null, Modifier.size(22.dp).graphicsLayer { rotationZ = if (wide) 180f else 0f })
                }
                if (wide) LazyRow(contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(s.items) { (label, p) -> Preview(a, label, p) { close(); a.addWidget(p) } }
                }
            }
        }
        if (list.isEmpty()) item { Text(tr("Nichts gefunden", "Nothing found"), Modifier.fillMaxWidth().padding(top = 30.dp), color = Soft, textAlign = TextAlign.Center) }
    }
}

@Composable
private fun Preview(a: MainActivity, label: String, p: AppWidgetProviderInfo, add: () -> Unit) {
    val dens = a.resources.displayMetrics.density
    val image by produceState<Pair<Boolean, ImageBitmap?>>(false to null, p.provider) {
        value = true to withContext(Dispatchers.IO) { runCatching { p.loadPreviewImage(a, 0)?.let { d ->
            val w = d.intrinsicWidth.coerceAtLeast(1); val h = d.intrinsicHeight.coerceAtLeast(1); val k = minOf(1f, 560f / maxOf(w, h))
            d.toBitmap((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1)).asImageBitmap()
        } }.getOrNull() }
    }
    fun cells(px: Int) = ((px / dens + 30) / 74).toInt().coerceIn(1, 6)
    Column(Modifier.width(158.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(.08f)).clickable(onClick = add).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) {
            val (ready, bmp) = image
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else if (ready && Build.VERSION.SDK_INT >= 31 && p.previewLayout != 0) {
                AndroidView({ c -> FrameLayout(c).apply { runCatching { addView(RemoteViews(p.provider.packageName, p.previewLayout).apply(c.applicationContext, this)) } } }, Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)))
                // Die Vorschau soll nur zeigen, der Tipp gehört der Karte.
                Box(Modifier.matchParentSize().clickable(onClick = add))
            } else if (ready) Image(Glyphs.plus, null, Modifier.size(30.dp))
        }
        Text(label, Modifier.padding(top = 8.dp), fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text("" + cells(p.minWidth) + " × " + cells(p.minHeight), fontSize = 12.sp, color = Soft)
    }
}
