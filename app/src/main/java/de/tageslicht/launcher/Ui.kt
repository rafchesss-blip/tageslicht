@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package de.tageslicht.launcher

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Date

private val Rim = Color(0x38FFFFFF)
private val SheetColor = Color(0xB80B122C)

/** Wie weit die App-Übersicht offen ist: 0 zu, 1 offen. Folgt dem Finger. */
private class DrawerState(private val scope: CoroutineScope) {
    var p by mutableFloatStateOf(0f)
    var height = 1f
    private var job: Job? = null
    fun drag(dy: Float) { job?.cancel(); p = (p - dy / height).coerceIn(0f, 1f) }
    fun settle(v: Float) = go(if (v < -600) true else if (v > 600) false else p > .75f, -v / height)
    fun go(open: Boolean, v: Float = 0f) {
        job?.cancel()
        job = scope.launch { animate(p, if (open) 1f else 0f, v, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { x, _ -> p = x.coerceIn(0f, 1f) } }
    }
}

@Composable
fun LauncherUi(a: MainActivity) {
    val m = a.model
    val scope = rememberCoroutineScope()
    val drawer = remember { DrawerState(scope) }
    val pager = rememberPagerState { 2 }
    var pickSlot by remember { mutableStateOf<Int?>(null) }
    var settings by remember { mutableStateOf(false) }
    var widgetPicker by remember { mutableStateOf(false) }
    var placeDialog by remember { mutableStateOf(false) }
    val now = a.now
    val covered by remember { derivedStateOf { drawer.p > .5f || settings || widgetPicker || a.folderPick || a.secretOpen || !m.setupDone } }

    LaunchedEffect(a.homePresses) { if (a.homePresses > 0) { a.menu = null; drawer.go(false); settings = a.openTab != null; widgetPicker = false; a.widgetEdit = -1; placeDialog = false; pager.animateScrollToPage(0) } }
    LaunchedEffect(a.openTab) { if (a.openTab != null) settings = true }
    LaunchedEffect(settings) { if (!settings) a.openTab = null }
    LaunchedEffect(Unit) { snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { a.city.parallax = it } }
    LaunchedEffect(m.lat, m.lon) { a.city.lat = m.lat; a.city.lon = m.lon; a.city.placeChanged() }
    LaunchedEffect(Unit) { snapshotFlow { m.sky }.collect { a.city.weather = it } }
    LaunchedEffect(Unit) { snapshotFlow { m.life(a.now) }.collect { a.city.life = it } }
    LaunchedEffect(m.saving) { a.applySaving() }
    LaunchedEffect(m.design.home.id, m.turn, now) { a.city.backdrop = m.design.home; a.city.turn = m.photoTurn(m.design.home) }
    LaunchedEffect(m.design.volumeLeft, m.design.volume, m.design.look, m.design.tint) { a.placeVolume() }
    val blur by animateDpAsState(if (a.menu != null || a.folder != null) 22.dp else 0.dp, label = "")
    LaunchedEffect(covered, a.menu != null || a.folder != null) {
        if (Build.VERSION.SDK_INT >= 31) a.city.setRenderEffect(if (covered || a.menu != null || a.folder != null) RenderEffect.createBlurEffect(40f, 40f, Shader.TileMode.CLAMP) else null)
    }
    LaunchedEffect(Unit) { snapshotFlow { drawer.p == 0f }.collect { if (it) pickSlot = null } }
    // Liegt etwas vor der Stadt, steht sie still.
    LaunchedEffect(Unit) { snapshotFlow { covered || a.menu != null || a.folder != null || VolumeKeys.panelOpen }.collect { a.city.calm = it } }
    // Zurück verlässt einen Launcher nie, es schließt nur, was offen ist.
    BackHandler { when {
        a.menu != null -> a.menu = null
        a.folderPick -> a.folderPick = false
        a.folder != null -> a.folder = null
        a.secretOpen -> a.secretOpen = false
        widgetPicker -> widgetPicker = false
        a.widgetEdit != -1 -> a.widgetEdit = -1
        settings -> settings = false
        drawer.p > 0 -> drawer.go(false)
        else -> scope.launch { pager.animateScrollToPage(0) }
    } }

    fun Modifier.swipe() = pointerInput(Unit) {
        val tracker = VelocityTracker()
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = { tracker.resetTracking(); total = 0f },
            onDragCancel = { drawer.go(false) },
            onDragEnd = { val v = tracker.calculateVelocity().y; if (total > 120 && drawer.p == 0f) (if (m.design.panel) PanelActivity.show(a) else a.openNotifications()) else drawer.go(total < -24.dp.toPx() && v < 600, -v / drawer.height) },
        ) { c, dy -> tracker.addPosition(c.uptimeMillis, c.position); total += dy; drawer.drag(dy); c.consume() }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Color(m.design.tint), onPrimary = Color(0xFF1B1E2B), surfaceContainer = Color(0xFF1C2546), surfaceContainerHigh = Color(0xFF1C2546))) {
        CompositionLocalProvider(LocalContentColor provides Color.White, LocalDesign provides m.design) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                drawer.height = constraints.maxHeight.toFloat()
                val full = maxHeight
                AndroidView({ a.city }, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().blur(blur).graphicsLayer { alpha = if (settings || widgetPicker || a.folderPick || a.secretOpen || !m.setupDone) 0f else (1 - drawer.p * 2).coerceIn(0f, 1f) }) {
                    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, userScrollEnabled = !covered && a.widgetEdit == -1) { page ->
                        if (page == 0) HomePage(a, now, Modifier.swipe(), { placeDialog = true }, { settings = true }) { pickSlot = it; drawer.go(true) }
                        else WidgetPage(a) { widgetPicker = true }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).swipe().navigationBarsPadding().padding(bottom = 10.dp)) {
                        Row(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp), Arrangement.spacedBy(7.dp)) {
                            repeat(2) { Box(Modifier.size(6.dp).background(Color.White.copy(if (pager.currentPage == it) 1f else .4f), RoundedCornerShape(3.dp))) }
                        }
                        SlotRow(a, 4..7) { pickSlot = it; drawer.go(true) }
                    }
                }
                // Bleibt immer aufgebaut, damit das erste Öffnen nicht ruckelt.
                val closed by remember { derivedStateOf { drawer.p == 0f } }
                Drawer(a, drawer, pickSlot, (if (closed) Modifier.clearAndSetSemantics {} else Modifier).blur(blur).graphicsLayer { translationY = (1 - drawer.p) * full.toPx() }) { settings = true }
                Sheet(a.secretOpen) { SecretSheet(a) }
                Sheet(settings && m.setupDone) { Customize(a, { placeDialog = true }) { settings = false } }
                Sheet(widgetPicker) { WidgetPicker(a) { widgetPicker = false } }
                val folder = m.folders.find { it.id == a.folder }
                if (folder != null && !a.folderPick) FolderView(a, folder, { a.folderPick = true }) { a.folder = null }
                Sheet(a.folderPick && folder != null) { if (folder != null) FolderPicker(m, folder) { a.folderPick = false } }
                a.incoming?.let { (uri, what) -> AlertDialog({ a.incoming = null }, title = { Text(if (what == "look") tr("Diesen Look laden?", "Load this look?") else tr("Sicherung laden?", "Load backup?")) },
                    text = { Text(if (what == "look") tr("Farben, Symbole, Uhr und Hintergründe ändern sich. Deine Apps und Fotos bleiben.", "Colors, icons, clock and backgrounds change. Your apps and photos stay.") else tr("Sie ersetzt deine ganze Gestaltung mit Apps, Ordnern, Modi und Stundenplan. Danach kannst du es unter „Allgemein“ einmal rückgängig machen.", "It replaces your whole setup with apps, folders, modes and timetable. You can undo this once under “General”.")) },
                    confirmButton = { TextButton({ m.restore(uri); a.incoming = null }) { Text(tr("Laden", "Load")) } }, dismissButton = { TextButton({ a.incoming = null }) { Text(tr("Abbrechen", "Cancel")) } }) }
                a.menu?.let { t -> AppMenu(a, t, { pickSlot = it; drawer.go(true) }) { a.menu = null } }
                if (placeDialog) PlaceDialog(m) { placeDialog = false }
                Sheet(!m.setupDone) { Setup(a) { m.changeSetup(true) } }
                if (m.setupDone && !m.hintSeen) AlertDialog(
                    onDismissRequest = { m.closeHint() },
                    title = { Text(tr("Willkommen in der Stadt", "Welcome to the city")) },
                    text = { Text(tr("Nach oben wischen: alle Apps\nZur Seite wischen: Widgets, dort gedrückt halten fügt welche hinzu\nApp gedrückt halten: Ordner, verstecken und mehr\nDoppelt tippen: sperren\nFreie Fläche gedrückt halten: alles gestalten\n\nSonne, Mond oder die Uhr gedrückt halten öffnet deine versteckten Apps. Merk dir das gut, es steht sonst nirgends.", "Swipe up: all apps\nSwipe sideways: widgets, hold there to add some\nHold an app: folder, hide and more\nDouble tap: lock\nHold an empty spot: customize everything\n\nHolding the sun, the moon or the clock opens your hidden apps. Remember this well, it is not written anywhere else.")) },
                    confirmButton = { TextButton({ m.closeHint() }) { Text(tr("Verstanden", "Got it")) } })
            }
        }
    }
}

@Composable
private fun HomePage(a: MainActivity, now: Long, swipe: Modifier, onPlace: () -> Unit, onSettings: () -> Unit, onPick: (Int) -> Unit) {
    val m = a.model
    var ring by remember { mutableStateOf<Offset?>(null) }
    val fill = remember { Animatable(0f) }
    LaunchedEffect(ring) { fill.snapTo(0f); if (ring != null) fill.animateTo(1f, tween(1000, easing = LinearEasing)) }
    val tapLock by rememberUpdatedState(m.design.tapLock)
    Box(Modifier.fillMaxSize().then(swipe).pointerInput(Unit) {
        var tapAt = 0L; var tapPos = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown()
            val c = a.city.bodyCenter().let { Offset(it.x, it.y) }
            val onBody = a.city.backdrop.hasBody && (down.position - c).getDistance() < 52.dp.toPx()
            if (onBody) ring = c
            var tap: Long? = null
            val ended = withTimeoutOrNull(if (onBody) 1000L else 600L) {
                while (true) {
                    val e = awaitPointerEvent()
                    e.changes.singleOrNull()?.let { if (!it.pressed && !it.isConsumed && (it.position - down.position).getDistance() <= viewConfiguration.touchSlop) tap = it.uptimeMillis }
                    if (e.changes.any { !it.pressed || it.isConsumed || (it.position - down.position).getDistance() > viewConfiguration.touchSlop }) break
                }
                true
            }
            ring = null
            val t = tap
            if (t == null || !tapLock) tapAt = 0
            else if (down.uptimeMillis - tapAt < viewConfiguration.doubleTapTimeoutMillis && (down.position - tapPos).getDistance() < 60.dp.toPx()) { tapAt = 0; a.lockNow() }
            else { tapAt = t; tapPos = down.position }
            if (ended == null) if (onBody) a.unlockSecret() else onSettings()
        }
    }) {
        ring?.let { c ->
            Canvas(Modifier.fillMaxSize()) {
                val r = 42.dp.toPx()
                drawArc(Color.White, -90f, 360 * fill.value, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        val d = m.design
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp), horizontalAlignment = if (d.clockCenter) Alignment.CenterHorizontally else Alignment.Start) {
            ClockText(now, d.font, d.clockSize, Modifier.padding(top = 8.dp).combinedClickable(null, null, onLongClickLabel = tr("Versteck", "Hidden apps"), onLongClick = { a.unlockSecret() }) { a.openClock() })
            Text(java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(Sprache.ort, "EEEEdMMMM"), Sprache.ort).format(Date(now)), Modifier.padding(start = 4.dp), fontSize = 17.sp, style = TextStyle(shadow = Shade))
            if (d.weather || d.event) Row(Modifier.padding(top = 20.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                if (d.weather) InfoCard(m.place ?: tr("Wetter", "Weather"), Modifier.weight(1f), onPlace) {
                    if (m.place == null) Text(tr("Ort eintragen", "Enter location"), fontSize = 15.sp)
                    else { Text(m.temperature?.let { "$it°" } ?: "–", fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Light); Text(m.weatherText, fontSize = 15.sp, maxLines = 1) }
                }
                val e = m.event
                if (d.event) InfoCard(tr("Nächster Termin", "Next event"), Modifier.weight(1f), { if (!m.calendarAllowed) a.askCalendar() else if (e != null) a.openEvent(e) else a.openCalendar() }) {
                    if (!m.calendarAllowed) Text(tr("Kalender erlauben", "Allow calendar"), fontSize = 15.sp)
                    else if (e == null) Text(tr("Diese Woche frei", "Nothing this week"), fontSize = 15.sp)
                    else { Text(eventTime(a, e, now), fontSize = 22.sp, maxLines = 1); Text(e.title, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            // Die Insel steuert die Musik schon. Ohne sie springt die Karte ein.
            if (d.music || VolumeKeys.live == null || !d.island || d.isle("musik") == "aus") MusicCard(m.media, Modifier.padding(top = 12.dp).fillMaxWidth()) { runCatching { m.media.openApp()?.send() } }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 122.dp), Arrangement.spacedBy(14.dp)) {
            if (d.rows > 2) SlotRow(a, 12..15, onPick)
            if (d.rows > 1) SlotRow(a, 8..11, onPick)
            SlotRow(a, 0..3, onPick)
        }
    }
}

@Composable
private fun InfoCard(title: String, modifier: Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxHeight().heightIn(min = 116.dp).card().clickable(onClick = onClick).padding(16.dp, 14.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        content()
    }

@Composable
private fun SlotRow(a: MainActivity, range: IntRange, onPick: (Int) -> Unit) {
    val m = a.model
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        for (i in range) Box(Modifier.weight(1f), Alignment.TopCenter) {
            val app = m.slotApp(i)
            val folder = m.slotFolder(i)
            if (app != null) AppIcon(a, app, i) { m.launch(app) }
            else if (folder != null) FolderIcon(a, folder, i)
            else if (m.apps.isNotEmpty()) Box(Modifier.size(m.design.iconSize.dp).clip(RoundedCornerShape(19.dp)).background(Color(0x14FFFFFF)).clickable { onPick(i) }.semantics { contentDescription = tr("App hinzufügen", "Add app") }, Alignment.Center) { Text("+", color = Color.White.copy(.6f), fontSize = 24.sp) }
        }
    }
}

/** Antippen öffnet den Ordner, gedrückt halten löst ihn auf. */
@Composable
private fun FolderIcon(a: MainActivity, f: Folder, slot: Int) {
    val d = LocalDesign.current
    val haptic = LocalHapticFeedback.current
    var ask by remember { mutableStateOf(false) }
    Column(Modifier.widthIn(min = 48.dp, max = 84.dp).heightIn(min = 48.dp).combinedClickable(onLongClickLabel = tr("Ordner auflösen", "Ungroup folder"), onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ask = true }) { a.folder = f.id }, Arrangement.Center, Alignment.CenterHorizontally) {
        FolderFace(a.model, f)
        if (d.labels && d.look != "text") Text(f.name, Modifier.padding(top = 4.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = TextStyle(shadow = Shade))
    }
    if (ask) AlertDialog({ ask = false }, title = { Text(f.name) }, text = { Text(tr("Ordner auflösen? Seine Apps kommen auf freie Plätze, der Rest bleibt in der App-Liste.", "Ungroup this folder? Its apps move to free spots, the rest stay in the app list.")) },
        confirmButton = { TextButton({ ask = false; a.model.dissolve(slot) }) { Text(tr("Auflösen", "Ungroup")) } }, dismissButton = { TextButton({ ask = false }) { Text(tr("Abbrechen", "Cancel")) } })
}

/** Nur das Bild einer App im gewählten Look. */
@Composable
fun AppFace(app: App, modifier: Modifier = Modifier) {
    val d = LocalDesign.current
    if (d.look == "text") Text(app.label, modifier, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(shadow = Shade))
    else Image(app.icon, null, modifier.size(d.iconSize.dp))
}

@Composable
fun AppIcon(a: MainActivity, app: App, slot: Int? = null, folder: String? = null, onClick: () -> Unit) {
    val d = LocalDesign.current
    val haptic = LocalHapticFeedback.current
    val place = remember { arrayOf(androidx.compose.ui.geometry.Rect.Zero) }
    val text = d.look == "text"
    Column(Modifier.widthIn(min = if (text) 48.dp else 80.dp, max = if (text) 170.dp else 84.dp).heightIn(min = 48.dp).combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); a.menu = MenuTarget(app, place[0], slot, folder) }, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) {
        AppFace(app, Modifier.onGloballyPositioned { place[0] = it.boundsInRoot() })
        if (d.labels && !text) Text(app.label, Modifier.padding(top = 4.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = TextStyle(shadow = Shade))
    }
}

@Composable
private fun Drawer(a: MainActivity, s: DrawerState, pickSlot: Int?, modifier: Modifier, onSettings: () -> Unit) {
    val m = a.model
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { snapshotFlow { s.p == 0f }.collect { if (it) { query = ""; focus.clearFocus() } } }
    val list = remember(query, m.apps, m.hidden) { m.visible.filter { it.label.contains(query.trim(), true) }.sortedBy { !it.label.startsWith(query.trim(), true) } }
    fun choose(app: App) { focus.clearFocus(); if (pickSlot != null) m.setSlot(pickSlot, app.key) else m.launch(app); s.go(false) }
    val scroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (s.p < 1 && available.y < 0) { s.drag(available.y); Offset(0f, available.y) } else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (source == NestedScrollSource.UserInput && available.y > 0) { s.drag(available.y); Offset(0f, available.y) } else Offset.Zero
            override suspend fun onPreFling(available: Velocity) = if (s.p < 1) { s.settle(available.y); available } else Velocity.Zero
        }
    }
    Column(modifier.fillMaxSize().background(SheetColor).pointerInput(Unit) {}.nestedScroll(scroll).statusBarsPadding().imePadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (pickSlot != null) tr("App auswählen", "Choose app") else tr("Alle Apps", "All apps"), Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Light)
            TextButton(onSettings) { Text(tr("Gestalten", "Customize")) }
        }
        val shape = RoundedCornerShape(20.dp)
        BasicTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(shape).background(Color(0x24FFFFFF)).border(1.dp, Rim, shape).padding(18.dp, 14.dp), singleLine = true,
            textStyle = TextStyle(Color.White, 18.sp), cursorBrush = SolidColor(Color(m.design.tint)), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { list.firstOrNull()?.let(::choose) }),
            decorationBox = { inner -> if (query.isEmpty()) Text(if (pickSlot != null) tr("App suchen", "Search apps") else tr("Suchen oder rechnen", "Search or calculate"), color = Color.White.copy(.6f), fontSize = 18.sp); inner() })
        if (pickSlot == null && query.isNotBlank()) SearchExtras(a, query)
        AppList(a, list, query.isNotBlank(), ::choose)
    }
}

@Composable
private fun Sheet(open: Boolean, content: @Composable ColumnScope.() -> Unit) = AnimatedVisibility(open, enter = fadeIn() + scaleIn(initialScale = 1.1f), exit = fadeOut() + scaleOut(targetScale = 1.1f)) {
    Column(Modifier.fillMaxSize().background(SheetColor).pointerInput(Unit) { detectVerticalDragGestures { _, _ -> } }.systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp), content = content)
}

@Composable
private fun ColumnScope.SecretSheet(a: MainActivity) {
    val m = a.model
    Text(tr("Versteckt", "Hidden"), fontSize = 30.sp, fontWeight = FontWeight.Light)
    Text(if (m.secret.isEmpty()) tr("Noch nichts versteckt. Halte in der App-Übersicht eine App gedrückt und wähle „Verstecken“.", "Nothing hidden yet. Hold an app in the app overview and choose “Hide”.") else tr("Schließt sich, sobald du den Launcher verlässt.", "Closes as soon as you leave the launcher."), Modifier.padding(top = 6.dp, bottom = 24.dp), color = Color.White.copy(.8f))
    LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(m.secret, { it.key }) { app -> Box(contentAlignment = Alignment.TopCenter) { AppIcon(a, app) { m.launch(app) } } }
    }
    TextButton({ a.secretOpen = false }, Modifier.align(Alignment.CenterHorizontally)) { Text(tr("Schließen", "Close")) }
}

@Composable
fun Line(title: String, sub: String, onClick: () -> Unit, end: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, fontSize = 18.sp); Text(sub, fontSize = 14.sp, color = Color.White.copy(.7f)) }
    end()
}

@Composable
private fun PlaceDialog(m: Model, close: () -> Unit) {
    var text by remember { mutableStateOf(m.place ?: "") }
    AlertDialog(onDismissRequest = close, title = { Text(tr("Dein Ort", "Your location")) },
        text = { Column { Text(tr("Der Ort wird an den Wetterdienst Open-Meteo geschickt. Leer lassen schaltet das Wetter ab.", "The location is sent to the weather service Open-Meteo. Leave it empty to turn the weather off."), Modifier.padding(bottom = 12.dp)); OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(tr("Ort", "Location")) }) } },
        confirmButton = { TextButton({ m.changePlace(text); close() }) { Text(tr("Speichern", "Save")) } }, dismissButton = { TextButton(close) { Text(tr("Abbrechen", "Cancel")) } })
}

@Composable
fun Pill(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).card(24.dp).background(Color.White.copy(.06f)).clickable(onClick = onClick).padding(12.dp), Alignment.Center) { Text(text, fontSize = 15.sp) }
}

