package de.tageslicht.launcher

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Schalter und Regler der Zentrale. Sie läuft als Fenster über allem oder, ohne Bedienungshilfe, als Activity. */
class PanelHost(val c: Context, val floating: Boolean, val quit: () -> Unit) {
    val model = (c.applicationContext as TagesApp).model
    val audio = c.getSystemService(AudioManager::class.java)
    private val cameras = c.getSystemService(CameraManager::class.java)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    var torch by mutableStateOf(false); private set
    var closing by mutableStateOf(false)
    /** Zählt hoch, wenn sich Schalter geändert haben könnten. */
    var checks by mutableIntStateOf(0)
    private val torchWatcher = object : CameraManager.TorchCallback() { override fun onTorchModeChanged(id: String, on: Boolean) { torch = on } }
    init { runCatching { cameras.registerTorchCallback(torchWatcher, main) }; model.media.start(); model.refreshInfo() }
    fun end() { runCatching { cameras.unregisterTorchCallback(torchWatcher) } }

    /** Öffnet eine Seite von Android und macht dafür Platz. */
    fun go(action: String, pkg: Boolean = false) {
        runCatching { c.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (pkg) data = Uri.fromParts("package", c.packageName, null) }) }.onFailure { model.toast("Das geht auf diesem Gerät nicht") }
        if (floating) closing = true
    }
    fun flag(name: String) = Settings.Global.getInt(c.contentResolver, name, 0) != 0
    fun toggleTorch() { runCatching { cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }?.let { cameras.setTorchMode(it, !torch) } } }
    val quiet get() = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
    fun toggleQuiet() { runCatching { audio.ringerMode = if (quiet) AudioManager.RINGER_MODE_NORMAL else AudioManager.RINGER_MODE_VIBRATE }.onFailure { go(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }; checks++ }
    val dnd get() = c.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
    fun toggleDnd() {
        val n = c.getSystemService(NotificationManager::class.java)
        if (!n.isNotificationPolicyAccessGranted) { model.toast("Bitte Tageslicht den Zugriff auf „Nicht stören“ erlauben"); go(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); return }
        n.setInterruptionFilter(if (dnd) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        main.postDelayed({ checks++ }, 250)
    }
    private fun mayWrite(): Boolean { if (Settings.System.canWrite(c)) return true; model.toast("Bitte „Systemeinstellungen ändern“ erlauben"); go(Settings.ACTION_MANAGE_WRITE_SETTINGS, true); return false }
    val turns get() = Settings.System.getInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) != 0
    fun toggleTurns() { if (mayWrite()) { Settings.System.putInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (turns) 0 else 1); checks++ } }
    /** Die Wurzel verteilt den Regler so, dass sich dunkle Stufen fein einstellen lassen. */
    val light get() = sqrt(Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f)
    fun changeLight(v: Float) {
        if (!Settings.System.canWrite(c)) return
        Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * v * 255).roundToInt().coerceIn(1, 255))
    }
    fun askLight() { mayWrite() }
    fun system(action: Int): Boolean { val s = VolumeKeys.live ?: return false; closing = true; main.postDelayed({ s.performGlobalAction(action) }, 450); return true }
    private val open = Glyphs.swapOut
    private val write get() = if (Settings.System.canWrite(c)) null else Glyphs.lock
    private val autoLight get() = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    private val timeout get() = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
    private fun start(i: Intent) { runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { model.toast("Keine passende App gefunden") }; closing = true }

    /** WLAN, Daten, Bluetooth und Flugmodus darf nur Android selbst schalten, dort öffnet sich die passende Seite. */
    @Suppress("UNUSED_PARAMETER")
    fun tile(key: String, state: Int): Tile? = when (key) {
        "wlan" -> Tile(key, "WLAN", Glyphs.wifi, flag("wifi_on"), open) { go(Settings.Panel.ACTION_WIFI) }
        "daten" -> Tile(key, "Mobile Daten", Glyphs.data, runCatching { c.getSystemService(android.telephony.TelephonyManager::class.java).isDataEnabled }.getOrDefault(false), open) { model.toast("Hier „Mobile Daten“ umschalten"); go(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) }
        "bluetooth" -> Tile(key, "Bluetooth", Glyphs.bluetooth, flag("bluetooth_on"), open) { go(Settings.ACTION_BLUETOOTH_SETTINGS) }
        "licht" -> Tile(key, "Licht", Glyphs.torch, torch) { toggleTorch() }
        "vibration" -> Tile(key, "Vibration", Glyphs.vibrate, quiet) { toggleQuiet() }
        "stoeren" -> Tile(key, "Nicht stören", Glyphs.moon, dnd, if (c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) null else Glyphs.lock) { toggleDnd() }
        "drehen" -> Tile(key, "Drehen", Glyphs.rotate, turns, write) { toggleTurns() }
        "foto" -> if (VolumeKeys.live == null) null else Tile(key, "Screenshot", Glyphs.shot) { system(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) }
        "sperren" -> if (VolumeKeys.live == null) null else Tile(key, "Sperren", Glyphs.lock) { system(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }
        "auto" -> Tile(key, "Auto-Hell", Glyphs.auto, autoLight, write) { if (mayWrite()) { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, if (autoLight) 0 else 1); checks++ } }
        "wach" -> Tile(key, timeout.let { if (it > 3_600_000) "Immer an" else if (it < 60_000) "An: " + it / 1000 + " Sek" else "An: " + it / 60_000 + " Min" }, Glyphs.sun, timeout >= 300_000, write) { if (mayWrite()) { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, if (timeout < 60_000) 60_000 else if (timeout < 300_000) 300_000 else 30_000); checks++ } }
        "wecker" -> Tile(key, "Wecker", Glyphs.clock) { start(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }
        "kamera" -> Tile(key, "Kamera", Glyphs.camera) { start(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
        "rechner" -> Tile(key, "Rechner", Glyphs.calc) { start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)) }
        "apps" -> if (VolumeKeys.live == null) null else Tile(key, "Letzte Apps", Glyphs.recents) { system(AccessibilityService.GLOBAL_ACTION_RECENTS) }
        "aus" -> if (VolumeKeys.live == null) null else Tile(key, "Ausschalten", Glyphs.power) { system(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) }
        "standort" -> Tile(key, "Standort", Glyphs.pin, runCatching { androidx.core.location.LocationManagerCompat.isLocationEnabled(c.getSystemService(android.location.LocationManager::class.java)) }.getOrDefault(false), open) { go(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
        "flug" -> Tile(key, "Flugmodus", Glyphs.plane, flag(Settings.Global.AIRPLANE_MODE_ON), open) { go(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }
        "sparen" -> Tile(key, "Akku sparen", Glyphs.battery, c.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode, open) { go(Settings.ACTION_BATTERY_SAVER_SETTINGS) }
        "hotspot" -> Tile(key, "Hotspot", Glyphs.hotspot, false, open) { runCatching { c.startActivity(Intent("android.settings.TETHER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); closing = true }.onFailure { go(Settings.ACTION_WIRELESS_SETTINGS) } }
        "optionen" -> Tile(key, "Optionen", Glyphs.gear) { go(Settings.ACTION_SETTINGS); closing = true }
        else -> model.visible.find { "app:" + it.key == key }?.let { app -> Tile(key, app.label, Glyphs.home, false, null, app) { model.launch(app); closing = true } }
    }

    companion object { val ALL = listOf("wlan", "daten", "bluetooth", "licht", "vibration", "stoeren", "drehen", "foto", "sperren", "auto", "wach", "wecker", "kamera", "rechner", "standort", "flug", "sparen", "hotspot", "apps", "aus", "optionen") }

    /** Die Leiste von Android bleibt immer erreichbar. */
    fun androidPanel() { if (!system(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) { closing = true; main.postDelayed({ runCatching { Class.forName("android.app.StatusBarManager").getMethod("expandSettingsPanel").invoke(c.getSystemService("statusbar")) } }, 450) } }

}

/** Die eigene Zentrale: Tageslauf, Schalter, Regler, Musik und Mitteilungen. */
class PanelActivity : ComponentActivity() {
    private lateinit var host: PanelHost
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 31) { window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND); window.attributes = window.attributes.apply { blurBehindRadius = 60 } }
        host = PanelHost(this, false) { quit() }
        setContent { BackHandler { host.closing = true }; CompositionLocalProvider(LocalDesign provides host.model.design, LocalContentColor provides Color.White) { PanelUi(host) } }
    }
    override fun onResume() { super.onResume(); host.checks++ }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) quit() }
    override fun onDestroy() { host.end(); super.onDestroy() }
    private fun quit() { finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val dir = VolumeView.direction(e)
        if (dir == 0 || !VolumeView.mayHandle(this)) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) { runCatching { host.audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (dir > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }; host.checks++ }
        return true
    }

    companion object {
        fun show(c: Context) { if (VolumeKeys.live?.showPanel() != true) runCatching { c.startActivity(Intent(c, PanelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } }
    }
}

@Composable
fun PanelUi(a: PanelHost) {
    val m = a.model; val d = m.design
    val p = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(a.closing) { if (a.closing) { p.animateTo(0f, tween(200)); a.quit() } else p.animateTo(1f, spring(.8f, 420f)) }
    val tall = a.c.resources.displayMetrics.heightPixels.coerceAtLeast(1)
    fun drag(dy: Float) { scope.launch { p.snapTo((p.value + dy / tall).coerceIn(0f, 1f)) } }
    // Android zieht bei einer Geste vom Rand immer auch seine eigene Leiste auf. Sie wird hier verdeckt und wieder geschlossen.
    val cover = remember { Animatable(if (a.floating) 1f else .9f) }
    LaunchedEffect(Unit) { if (a.floating) { for (t in longArrayOf(220, 300, 400, 500, 700)) { delay(t); VolumeKeys.live?.closeShade() }; cover.animateTo(.9f, tween(400)) } }
    fun drop(v: Float) { if (p.value < .86f || v < -900) a.closing = true else scope.launch { p.animateTo(1f) } }
    val scroll = rememberScrollState()
    var edit by remember { mutableStateOf(false) }
    // Am Ende der Liste weiter nach oben wischen schließt.
    val nested = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (p.value < 1 && available.y > 0) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (source == NestedScrollSource.UserInput && available.y < 0) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity) = if (p.value < 1) { drop(available.y); available } else androidx.compose.ui.unit.Velocity.Zero
    } }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val sky = remember(d.tint) { Brush.verticalGradient(listOf(Color(0xFF080C1E), mixed(0xFF141B3C.toInt(), d.tint, .14f), mixed(0xFF1A1436.toInt(), d.tint, .3f))) }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(sky, alpha = if (a.floating && !a.closing) maxOf(cover.value * (p.value * 4).coerceIn(0f, 1f), 0f) else .9f * p.value.coerceIn(0f, 1f)) }.pointerInput(Unit) { detectTapGestures { if (!edit) a.closing = true } }.nestedScroll(nested)) {
        Column(Modifier.fillMaxSize().graphicsLayer { translationY = -(1 - p.value) * size.height * .35f; alpha = p.value.coerceIn(0f, 1f) }.verticalScroll(scroll).statusBarsPadding().navigationBarsPadding().padding(top = if (a.floating) 32.dp else 0.dp, bottom = if (a.floating) 20.dp else 0.dp).padding(horizontal = 22.dp)) {
            DayArc(a, now)
            val state = a.checks
            val tiles = m.design.tiles.mapNotNull { a.tile(it, state) }
            if (edit) TileEditor(a, tiles) { edit = false }
            else TilePages(tiles, p.value, { edit = true }) { m.buzz(); it.act() }
            if (edit) { Spacer(Modifier.height(40.dp)); return@Column }
            Column(Modifier.padding(top = 18.dp), Arrangement.spacedBy(12.dp)) {
                val may = remember(state) { Settings.System.canWrite(a.c) }
                SkinSlider(remember(state) { a.light }, Glyphs.sun, "Helligkeit") { if (may) a.changeLight(it) else a.askLight() }
                val max = remember { a.audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
                SkinSlider(remember(state) { a.audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max }, Glyphs.speaker, "Lautstärke") { runCatching { a.audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0) } }
            }
            MusicCard(m.media, Modifier.padding(top = 14.dp).fillMaxWidth()) { m.media.openApp()?.go(a.c); a.closing = true }
            val notes = m.lockNotes
            if (!remember(state) { NoteService.allowed(a.c) }) Pill("Mitteilungen anzeigen: Zugriff erlauben", Modifier.padding(top = 14.dp).fillMaxWidth()) { a.go(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
            else if (notes.isEmpty()) Text("Keine Mitteilungen", Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 8.dp), color = Soft, fontSize = 15.sp, textAlign = TextAlign.Center)
            Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(9.dp)) { for (n in notes) key(n.key) { NoteRow(m, n) { n.intent?.go(a.c); if (n.autoCancel) NoteService.dismiss(n.key); a.closing = true } } }
            Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
                if (notes.isNotEmpty()) Pill("Alle löschen", Modifier.weight(1f)) { notes.forEach { NoteService.dismiss(it.key) } }
                Pill("Android-Leiste", Modifier.weight(1f)) { a.androidPanel() }
            }
            Box(Modifier.fillMaxWidth().height(48.dp).pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { drop(0f) }) { c, y -> c.consume(); drag(y) } }.clickable(null, null) { a.closing = true }.semantics { contentDescription = "Schließen" }, Alignment.Center) { Box(Modifier.size(44.dp, 5.dp).clip(CircleShape).background(Color.White.copy(.5f))) }
        }
    }
}

/** Ein Schalter. mark zeigt vorher, was passiert: ein Pfeil öffnet Android, ein Schloss braucht einmal eine Erlaubnis. */
class Tile(val key: String, val name: String, val icon: ImageVector, val on: Boolean = false, val mark: ImageVector? = null, val app: App? = null, val act: () -> Unit)

/** Acht Schalter je Seite, zur Seite wischen zeigt die nächsten. Gedrückt halten öffnet das Bearbeiten. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TilePages(tiles: List<Tile>, grow: Float, onEdit: () -> Unit, onTile: (Tile) -> Unit) {
    val all = tiles + Tile("edit", "Hinzufügen", Glyphs.plus) { onEdit() }
    val pages = all.chunked(8)
    val pager = androidx.compose.foundation.pager.rememberPagerState { pages.size }
    androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth(), beyondViewportPageCount = 1, verticalAlignment = Alignment.Top) { i ->
        Column(Modifier.fillMaxWidth()) { for (row in pages[i].chunked(4)) Row(Modifier.fillMaxWidth().padding(top = 14.dp)) { for (t in row) TileView(t, Modifier.weight(1f), grow, onEdit) { onTile(t) }; repeat(4 - row.size) { Spacer(Modifier.weight(1f)) } } }
    }
    if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) { repeat(pages.size) { Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White.copy(if (pager.currentPage == it) 1f else .35f))) } }
}

@Composable
private fun TileEditor(a: PanelHost, now: List<Tile>, done: () -> Unit) {
    val m = a.model
    fun save(l: List<String>) = m.change("tiles", l.joinToString(","))
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text("Deine Schalter", Modifier.weight(1f), fontSize = 20.sp); Pill("Fertig", Modifier.width(110.dp), done) }
    Text("Antippen entfernt", fontSize = 13.sp, color = Soft)
    Grid(now, Glyphs.minus) { t -> m.buzz(); save(m.design.tiles - t.key) }
    val more = PanelHost.ALL.filter { it !in m.design.tiles }.mapNotNull { a.tile(it, a.checks) }
    Text("Hinzufügen", Modifier.padding(top = 26.dp), fontSize = 20.sp)
    if (more.isEmpty()) Text("Alle Schalter sind schon drin", fontSize = 13.sp, color = Soft)
    Grid(more, Glyphs.plus) { t -> m.buzz(); save(m.design.tiles + t.key) }
    Text("Apps", Modifier.padding(top = 26.dp), fontSize = 20.sp)
    Grid(m.visible.filter { "app:" + it.key !in m.design.tiles }.mapNotNull { a.tile("app:" + it.key, 0) }, Glyphs.plus) { t -> m.buzz(); save(m.design.tiles + t.key) }
}

@Composable
private fun Grid(l: List<Tile>, mark: ImageVector, onTile: (Tile) -> Unit) {
    for (row in l.chunked(4)) Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        for (t in row) key(t.key) { TileView(Tile(t.key, t.name, t.icon, false, mark, t.app, t.act), Modifier.weight(1f), 1f, {}) { onTile(t) } }
        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TileView(t: Tile, modifier: Modifier, grow: Float, onLong: () -> Unit, onClick: () -> Unit) {
    val d = LocalDesign.current
    val lit by animateFloatAsState(if (t.on) 1f else 0f, spring(.6f, 500f), label = "")
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) .86f else 1f, spring(.45f, 700f), label = "")
    Column(modifier.graphicsLayer { val k = s * (.7f + .3f * grow); scaleX = k; scaleY = k }.semantics(true) { selected = t.on }.combinedClickable(press, null, onLongClick = onLong, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        // Eingeschaltet geht hinter dem Zeichen die Sonne auf.
        Box { Box(Modifier.size(62.dp).card(31.dp).drawBehind { if (lit > .01f) drawCircle(Brush.radialGradient(listOf(mixed(d.tint, -1, .35f), Color(d.tint)), Offset(size.width / 2, size.height * .4f)), size.width / 2 * lit.coerceIn(0f, 1.1f), Offset(size.width / 2, size.height * (1.3f - .8f * lit))) }, Alignment.Center) {
            if (t.app != null) Image(t.app.icon, null, Modifier.size(40.dp)) else Image(t.icon, null, Modifier.size(25.dp), colorFilter = ColorFilter.tint(if (t.on && android.graphics.Color.luminance(d.tint) > .3f) Color(0xFF1B1E2B) else Color.White))
        }
            if (t.mark != null) Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(Color(0xFF2A3154)).border(1.dp, Color.White.copy(.35f), CircleShape), Alignment.Center) { Image(t.mark, null, Modifier.size(12.dp)) }
        }
        Text(t.name, Modifier.padding(top = 6.dp), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Der Tag als Bogen: links Aufgang, rechts Untergang. Nachts wandert der Mond. */
@Composable
private fun DayArc(a: PanelHost, now: Long) {
    val m = a.model; val d = m.design
    val hour = remember(now / 60_000) { Sun.sceneHour(m.lat, m.lon) }
    val day = hour in 6f..20f
    val pos = if (day) (hour - 6) / 14 else (hour - 20 + 24) % 24 / 10
    val battery = remember(now / 30_000) { a.c.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
    Box(Modifier.fillMaxWidth().padding(top = 26.dp).height(158.dp), Alignment.BottomCenter) {
        Canvas(Modifier.fillMaxSize()) {
            val rx = size.width / 2 - 14.dp.toPx(); val ry = size.height - 26.dp.toPx()
            val c = Offset(size.width / 2, size.height - 8.dp.toPx())
            fun at(t: Float) = Offset(c.x - cos(t * PI).toFloat() * rx, c.y - sin(t * PI).toFloat() * ry)
            val n = 40
            for (i in 0..n) { val t = i / n.toFloat(); val past = t <= pos; drawCircle(if (past) Color(d.tint) else Color.White.copy(.25f), (if (past) 2.1.dp else 1.5.dp).toPx(), at(t)) }
            val o = at(pos.coerceIn(0f, 1f)); val body = if (day) Color(0xFFFFE3A8) else Color(0xFFDDE2FF)
            drawCircle(Brush.radialGradient(listOf(body.copy(.55f), Color.Transparent), o, 34.dp.toPx()), 34.dp.toPx(), o)
            drawCircle(body, 11.dp.toPx(), o)
            if (!day) drawCircle(Color(0xFF1A2044), 9.dp.toPx(), o + Offset(5.dp.toPx(), -3.dp.toPx()))
            drawLine(Color.White.copy(.22f), Offset(0f, c.y), Offset(size.width, c.y), 1.dp.toPx())
        }
        Column(Modifier.padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ClockText(now, d.font, 54)
            Text(java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.GERMANY, "EEEEdMMMM"), Locale.GERMANY).format(Date(now)), fontSize = 15.sp)
            Text("Akku " + battery + " %" + (m.temperature?.let { "  ·  " + it + "°" } ?: ""), fontSize = 13.sp, color = Soft)
        }
    }
}

/** Liegender Regler im Skin der Lautstärkeleiste. */
@Composable
private fun SkinSlider(value: Float, icon: ImageVector, label: String, set: (Float) -> Unit) {
    val d = LocalDesign.current
    var v by remember(value) { mutableFloatStateOf(value) }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Box(Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(Color(0x8C141828)).border(1.dp, Color.White.copy(.2f), CircleShape)
        .pointerInput(set) { awaitEachGesture {
            val down = awaitFirstDown()
            var mine = false
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!mine && c.isConsumed) break
                val dx = abs(c.position.x - down.position.x)
                if (!mine && dx > viewConfiguration.touchSlop && dx > abs(c.position.y - down.position.y)) mine = true
                val tap = !c.pressed && !mine && (c.position - down.position).getDistance() < viewConfiguration.touchSlop
                if (mine || tap) { v = (c.position.x / size.width).coerceIn(0f, 1f); set(v); c.consume() }
                if (!c.pressed) break
            }
        } }.semantics { contentDescription = label }, Alignment.CenterStart) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { c ->
                paint.shader = Materials.shader(d.skin, d.tint, density, RectF(0f, 0f, size.width, size.height), 0f)
                c.nativeCanvas.drawRoundRect(0f, 0f, maxOf(size.height, size.width * v), size.height, size.height / 2, size.height / 2, paint)
            }
        }
        Image(icon, null, Modifier.padding(start = 14.dp).size(22.dp), colorFilter = ColorFilter.tint(if (Materials.bright(d.skin, d.tint)) Color(0xFF1B1E2B) else Color.White))
    }
}

/** Eine Mitteilung, die sich zur Seite wegwischen lässt. */
@Composable
private fun NoteRow(m: Model, n: Note, onOpen: () -> Unit) {
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().graphicsLayer { translationX = x.value; alpha = 1 - (abs(x.value) / size.width).coerceIn(0f, 1f) }.pointerInput(n.key) {
        detectHorizontalDragGestures(onDragEnd = { scope.launch { if (abs(x.value) > size.width * .3f) { x.animateTo(if (x.value > 0) size.width.toFloat() else -size.width.toFloat(), tween(160)); NoteService.dismiss(n.key) } else x.animateTo(0f) } }, onDragCancel = { scope.launch { x.animateTo(0f) } }) { c, dx -> c.consume(); scope.launch { x.snapTo(x.value + dx) } }
    }.card(24.dp).clickable(onClick = onOpen).padding(14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val app = m.appOf(n.pkg)
        if (app != null) Image(app.icon, null, Modifier.size(38.dp)) else Image(Glyphs.bell, null, Modifier.padding(6.dp).size(26.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(n.app, fontSize = 12.sp, lineHeight = 15.sp, color = Soft, maxLines = 1)
            if (n.title.isNotBlank()) Text(n.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.text.isNotBlank()) Text(n.text, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
