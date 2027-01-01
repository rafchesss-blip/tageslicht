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
import androidx.compose.animation.animateContentSize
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
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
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
    /** Schalter, dessen großes Menü offen ist, und ob gerade die Buttons bearbeitet werden. */
    var detail by mutableStateOf<String?>(null)
    var edit by mutableStateOf(false)
    fun back() { if (detail != null) detail = null else if (edit) edit = false else closing = true }

    /** Schalter, der gerade hinter der Zentrale umgelegt wird. */
    var busy by mutableStateOf<String?>(null); private set
    private val work = kotlinx.coroutines.MainScope()
    private val guard = c.getSystemService(android.app.KeyguardManager::class.java)
    val isLocked get() = guard.isKeyguardLocked
    /** Auf dem Sperrbildschirm erst entsperren, dann weiter. */
    private fun gate(then: () -> Unit) {
        if (!isLocked) { then(); return }
        closing = true
        LockActivity.live?.let { l -> main.postDelayed({ l.unlock(then) }, 260) }
    }
    /** Wie gate, danach öffnet sich die Zentrale wieder und macht dort weiter. */
    fun unlocked(then: PanelHost.() -> Unit) { if (!isLocked) then() else gate { if (VolumeKeys.live?.reopen(then) != true) then() } }
    fun open(n: Note) = gate { n.intent?.go(app); if (n.autoCancel) NoteService.dismiss(n.key); closing = true }
    fun openMusic() = gate { model.media.openApp()?.go(app); closing = true }
    private val app = c.applicationContext

    /** Mitteilungen, die gerade davonfliegen, mit ihrer Reihenfolge. Danach sind sie weg. */
    var flying by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    var gone by mutableStateOf<Set<String>>(emptySet()); private set
    var tidied by mutableStateOf(false); private set
    fun clear(list: List<Note>) {
        if (flying.isNotEmpty() || list.isEmpty()) return
        val keys = list.map { it.key }
        // Von unten nach oben, dort liegt der Finger.
        flying = keys.reversed().mapIndexed { i, k -> k to minOf(i, 8) }.toMap()
        main.postDelayed({ gone = keys.toSet(); flying = emptyMap(); tidied = true; NoteService.dismiss(keys) }, minOf(keys.size - 1, 8) * 60L + 300)
        // Was sich nicht löschen ließ, kommt ehrlich zurück.
        main.postDelayed({ gone = emptySet() }, 2500)
    }
    fun flip(key: String) {
        if (isLocked) { unlocked { flip(key) }; return }
        val s = VolumeKeys.live
        if (!floating || s == null || !Switcher.can(key)) { page(key); return }
        if (busy != null) return
        if (key == "bluetooth" && !AskActivity.allowed(c)) { model.toast(tr("Einmal erlauben, dann schaltet der Button direkt", "Allow once, then the button switches directly")); AskActivity.show(c); closing = true; return }
        val want = !isOn(key)
        busy = key
        work.launch {
            val ok = try { delay(60); Switcher.flip(s, key, want) } finally { busy = null; checks++ }
            if (!ok && isOn(key) != want) { model.toast(tr("Das hat nicht geklappt, hier ist die Seite von Android", "That did not work, here is Android's page")); page(key) }
            else for (i in 0..4) { delay(500); checks++ }
        }
    }
    fun isOn(key: String): Boolean = runCatching { when (key) {
        "wlan" -> flag("wifi_on")
        "daten" -> c.getSystemService(android.telephony.TelephonyManager::class.java).isDataEnabled
        "bluetooth" -> flag("bluetooth_on")
        "flug" -> flag(Settings.Global.AIRPLANE_MODE_ON)
        "standort" -> androidx.core.location.LocationManagerCompat.isLocationEnabled(c.getSystemService(android.location.LocationManager::class.java))
        "sparen" -> c.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode
        "hotspot" -> c.registerReceiver(null, android.content.IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED"))?.getIntExtra("wifi_state", 11) == 13
        else -> false
    } }.getOrDefault(false)
    /** Die passende Seite von Android. */
    fun page(key: String) { when (key) {
        "wlan" -> go(Settings.Panel.ACTION_WIFI)
        "daten" -> go(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        "bluetooth" -> go(Settings.ACTION_BLUETOOTH_SETTINGS)
        "flug" -> go(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
        "standort" -> go(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        "sparen" -> go(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        "hotspot" -> go("android.settings.TETHER_SETTINGS")
        "vibration" -> go(Settings.ACTION_SOUND_SETTINGS)
        "stoeren" -> go("android.settings.ZEN_MODE_SETTINGS")
        "drehen", "auto", "wach" -> go(Settings.ACTION_DISPLAY_SETTINGS)
        "akku" -> go(Intent.ACTION_POWER_USAGE_SUMMARY)
        else -> go(Settings.ACTION_SETTINGS)
    } }
    val torchMax = runCatching { if (Build.VERSION.SDK_INT < 33) 1 else cameras.getCameraCharacteristics(lamp()!!).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1 }.getOrDefault(1)
    private fun lamp() = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    fun dimTorch(v: Float) { if (Build.VERSION.SDK_INT >= 33) runCatching { cameras.turnOnTorchWithStrengthLevel(lamp()!!, (v * torchMax).roundToInt().coerceIn(1, torchMax)) } }
    fun changeDnd(filter: Int) { val n = c.getSystemService(NotificationManager::class.java); if (!n.isNotificationPolicyAccessGranted) toggleDnd() else { n.setInterruptionFilter(filter); main.postDelayed({ checks++ }, 250) } }
    fun changeRing(mode: Int) { runCatching { audio.ringerMode = mode }.onFailure { go(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }; checks++ }
    fun changeTimeout(ms: Int) { if (mayWrite()) { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms); checks++ } }
    fun end() { work.cancel(); runCatching { cameras.unregisterTorchCallback(torchWatcher) } }

    /** Öffnet eine Seite von Android und macht dafür Platz. */
    fun go(action: String, pkg: Boolean = false) {
        gate {
            runCatching { app.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (pkg) data = Uri.fromParts("package", app.packageName, null) }) }.onFailure { model.toast(tr("Das geht auf diesem Gerät nicht", "Not possible on this device")) }
            if (floating) closing = true
        }
    }
    fun flag(name: String) = Settings.Global.getInt(c.contentResolver, name, 0) != 0
    fun toggleTorch() { runCatching { cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }?.let { cameras.setTorchMode(it, !torch) } } }
    val quiet get() = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
    fun toggleQuiet() { runCatching { audio.ringerMode = if (quiet) AudioManager.RINGER_MODE_NORMAL else AudioManager.RINGER_MODE_VIBRATE }.onFailure { go(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }; checks++ }
    val dnd get() = c.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
    fun toggleDnd() {
        val n = c.getSystemService(NotificationManager::class.java)
        if (!n.isNotificationPolicyAccessGranted) { model.toast(tr("Bitte Tageslicht den Zugriff auf „Nicht stören“ erlauben", "Please allow Tageslicht access to “Do Not Disturb”")); go(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); return }
        n.setInterruptionFilter(if (dnd) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        main.postDelayed({ checks++ }, 250)
    }
    private fun mayWrite(): Boolean { if (Settings.System.canWrite(c)) return true; model.toast(tr("Bitte „Systemeinstellungen ändern“ erlauben", "Please allow “Modify system settings”")); go(Settings.ACTION_MANAGE_WRITE_SETTINGS, true); return false }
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
    private val open get() = if (floating && VolumeKeys.live != null) null else Glyphs.swapOut
    private val write get() = if (Settings.System.canWrite(c)) null else Glyphs.lock
    val autoLight get() = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    val timeout get() = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
    fun start(i: Intent) = gate { runCatching { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { model.toast(tr("Keine passende App gefunden", "No matching app found")) }; closing = true }

    /** WLAN, Daten, Bluetooth und Ähnliches schaltet der Switcher. Ohne Bedienungshilfe öffnet sich die Seite von Android. */
    @Suppress("UNUSED_PARAMETER")
    fun tile(key: String, state: Int): Tile? = when (key) {
        "wlan" -> Tile(key, tr("WLAN", "Wi-Fi"), Glyphs.wifi, isOn(key), open) { flip(key) }
        "daten" -> Tile(key, tr("Mobile Daten", "Mobile data"), Glyphs.data, isOn(key), open) { flip(key) }
        "bluetooth" -> Tile(key, "Bluetooth", Glyphs.bluetooth, isOn(key), if (AskActivity.allowed(c)) open else Glyphs.lock) { flip(key) }
        "licht" -> Tile(key, tr("Licht", "Light"), Glyphs.torch, torch) { toggleTorch() }
        "vibration" -> Tile(key, "Vibration", Glyphs.vibrate, quiet) { toggleQuiet() }
        "stoeren" -> Tile(key, tr("Nicht stören", "Do Not Disturb"), Glyphs.moon, dnd, if (c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) null else Glyphs.lock) { toggleDnd() }
        "drehen" -> Tile(key, tr("Drehen", "Rotate"), Glyphs.rotate, turns, write) { toggleTurns() }
        "foto" -> if (VolumeKeys.live == null) null else Tile(key, "Screenshot", Glyphs.shot) { system(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) }
        "sperren" -> if (VolumeKeys.live == null) null else Tile(key, tr("Sperren", "Lock"), Glyphs.lock) { system(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }
        "auto" -> Tile(key, tr("Auto-Hell", "Auto bright"), Glyphs.auto, autoLight, write) { if (mayWrite()) { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, if (autoLight) 0 else 1); checks++ } }
        "wach" -> Tile(key, timeout.let { if (it > 3_600_000) tr("Immer an", "Always on") else if (it < 60_000) tr("An: ", "On: ") + it / 1000 + tr(" Sek", " sec") else tr("An: ", "On: ") + it / 60_000 + tr(" Min", " min") }, Glyphs.sun, timeout >= 300_000, write) { if (isLocked) unlocked {} else if (mayWrite()) { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, if (timeout < 60_000) 60_000 else if (timeout < 300_000) 300_000 else 30_000); checks++ } }
        "wecker" -> Tile(key, tr("Wecker", "Alarm"), Glyphs.clock) { start(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }
        "timer" -> Tile(key, if (model.timers.now != null) tr("Timer läuft", "Timer running") else "Timer", Glyphs.timer, model.timers.now != null) { detail = "timer" }
        "modus" -> Tile(key, if (model.mode == "normal") tr("Modus", "Mode") else Modes.name(model.mode), Glyphs.modes, model.mode != "normal") { detail = "modus" }
        "kamera" -> Tile(key, tr("Kamera", "Camera"), Glyphs.camera) { if (isLocked) { LockActivity.live?.camera(); closing = true } else start(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
        "rechner" -> Tile(key, tr("Rechner", "Calculator"), Glyphs.calc) { start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)) }
        "apps" -> if (VolumeKeys.live == null) null else Tile(key, tr("Letzte Apps", "Recent apps"), Glyphs.recents) { gate { system(AccessibilityService.GLOBAL_ACTION_RECENTS) } }
        "aus" -> if (VolumeKeys.live == null) null else Tile(key, tr("Ausschalten", "Power off"), Glyphs.power) { system(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) }
        "standort" -> Tile(key, tr("Standort", "Location"), Glyphs.pin, isOn(key), open) { flip(key) }
        "flug" -> Tile(key, tr("Flugmodus", "Airplane mode"), Glyphs.plane, isOn(key), Glyphs.swapOut) { flip(key) }
        "sparen" -> Tile(key, tr("Akku sparen", "Battery saver"), Glyphs.battery, isOn(key), open) { flip(key) }
        "hotspot" -> Tile(key, "Hotspot", Glyphs.hotspot, isOn(key), open) { flip(key) }
        "optionen" -> Tile(key, tr("Optionen", "Settings"), Glyphs.gear) { go(Settings.ACTION_SETTINGS); closing = true }
        else -> model.visible.find { "app:" + it.key == key }?.let { app -> Tile(key, app.label, Glyphs.home, false, null, app) { gate { model.launch(app); closing = true } } }
    }

    companion object {
        /** Diese Menüs darf man auch gesperrt öffnen. */
        val FREE = setOf("licht", "vibration", "stoeren", "drehen", "auto", "timer")
        val ALL = listOf("wlan", "daten", "bluetooth", "licht", "vibration", "stoeren", "drehen", "foto", "sperren", "auto", "wach", "wecker", "kamera", "timer", "modus", "rechner", "standort", "flug", "sparen", "hotspot", "apps", "aus", "optionen")
    }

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
        setContent { BackHandler { host.back() }; CompositionLocalProvider(LocalDesign provides host.model.design, LocalContentColor provides Color.White) { PanelUi(host) } }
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
fun PanelUi(a: PanelHost) = Box(Modifier.fillMaxSize()) { PanelBody(a); Detail(a) }

@Composable
private fun PanelBody(a: PanelHost) {
    val m = a.model; val d = m.design
    val p = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(a.closing) { if (a.closing) { while (a.busy != null) delay(50); if (a.floating) VolumeKeys.live?.releasePanel(); p.animateTo(0f, tween(200)); a.quit() } else p.animateTo(1f, spring(.8f, 420f)) }
    val tall = a.c.resources.displayMetrics.heightPixels.coerceAtLeast(1)
    fun drag(dy: Float) { scope.launch { p.snapTo((p.value + dy / tall).coerceIn(0f, 1f)) } }
    // Android zieht bei einer Geste vom Rand immer auch seine eigene Leiste auf. Sie wird hier verdeckt und wieder geschlossen.
    LaunchedEffect(Unit) { if (a.floating) { for (t in longArrayOf(220, 300, 400, 500, 700)) { delay(t); if (a.busy == null) VolumeKeys.live?.closeShade(); if (t == 400L && a.isLocked) VolumeKeys.live?.backBehind() } } }
    // Seiten und Mitteilungen außerhalb des Bildes kommen erst nach dem Aufziehen dazu.
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(420); ready = true }
    val solid = a.floating || a.c is LockActivity
    fun drop(v: Float) { if (p.value < .86f || v < -900) a.closing = true else scope.launch { p.animateTo(1f) } }
    val scroll = rememberScrollState()
    // Am Ende der Liste noch einmal nach oben wischen schließt. Schwung aus dem Scrollen zählt nicht.
    val armed = remember { booleanArrayOf(false) }
    val nested = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (p.value < 1 && available.y > 0) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (armed[0] && source == NestedScrollSource.UserInput && available.y < 0) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity) = if (p.value < 1) { drop(available.y); available } else androidx.compose.ui.unit.Velocity.Zero
    } }
    val sky = remember(d.tint) { Brush.verticalGradient(listOf(Color(0xFF080C1E), mixed(0xFF141B3C.toInt(), d.tint, .14f), mixed(0xFF1A1436.toInt(), d.tint, .3f))) }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(sky, alpha = if (solid && !a.closing) (p.value * 4).coerceIn(0f, 1f) else (if (solid) 1f else .9f) * p.value.coerceIn(0f, 1f)) }.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(false, androidx.compose.ui.input.pointer.PointerEventPass.Initial); armed[0] = !scroll.canScrollForward } }.pointerInput(Unit) { detectTapGestures { if (!a.edit) a.closing = true } }.nestedScroll(nested)) {
        Column(Modifier.fillMaxSize().graphicsLayer { translationY = -(1 - p.value) * size.height * .35f; alpha = p.value.coerceIn(0f, 1f) }.verticalScroll(scroll).statusBarsPadding().navigationBarsPadding().padding(top = if (a.floating) 32.dp else 0.dp, bottom = if (a.floating) 20.dp else 0.dp).padding(horizontal = 22.dp)) {
            DayArc(a)
            val state = a.checks
            // Jeder Schalter fragt Android nach seinem Stand, das soll nur bei Änderungen passieren.
            val tiles = remember(state, m.design, a.torch, a.busy, m.apps, m.hidden, VolumeKeys.live) { m.design.tiles.mapNotNull { a.tile(it, state) } }
            val locked = remember(state) { a.isLocked }
            if (a.edit) TileEditor(a, tiles) { a.edit = false }
            else TilePages(tiles, { p.value }, ready, a.busy, { a.unlocked { edit = true } }, { t -> m.buzz(); if (t.key in PanelHost.FREE) a.detail = t.key else a.unlocked { detail = t.key } }) { m.buzz(); it.act() }
            if (a.edit) { Spacer(Modifier.height(40.dp)); return@Column }
            Column(Modifier.padding(top = 18.dp), Arrangement.spacedBy(12.dp)) {
                val may = remember(state) { Settings.System.canWrite(a.c) }
                SkinSlider(remember(state) { a.light }, Glyphs.sun, tr("Helligkeit", "Brightness")) { if (may) a.changeLight(it) else a.askLight() }
                val max = remember { a.audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
                SkinSlider(remember(state) { a.audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max }, Glyphs.speaker, tr("Lautstärke", "Volume")) { runCatching { a.audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0) } }
            }
            MusicCard(m.media, Modifier.padding(top = 14.dp).fillMaxWidth()) { a.openMusic() }
            val notes = if (locked && !m.design.lockNotes) emptyList() else m.lockNotes.filter { it.key !in a.gone }
            if (!remember(state) { NoteService.allowed(a.c) }) Pill(tr("Mitteilungen anzeigen: Zugriff erlauben", "Show notifications: allow access"), Modifier.padding(top = 14.dp).fillMaxWidth()) { a.go(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
            else if (notes.isEmpty() && a.tidied) Tidied()
            else if (notes.isEmpty() && !(locked && !m.design.lockNotes)) Text(tr("Keine Mitteilungen", "No notifications"), Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 8.dp), color = Soft, fontSize = 15.sp, textAlign = TextAlign.Center)
            Column(Modifier.padding(top = 14.dp).animateContentSize(spring(.85f, 380f)), Arrangement.spacedBy(9.dp)) { for (n in if (ready) notes else notes.take(3)) key(n.key) { NoteRow(m, n, a.flying[n.key], locked && !m.design.lockNoteText) { a.open(n) } } }
            Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
                if (notes.isNotEmpty()) Pill(tr("Alle löschen", "Clear all"), Modifier.weight(1f)) { a.clear(notes) }
                Pill(tr("Android-Leiste", "Android panel"), Modifier.weight(1f)) { a.androidPanel() }
            }
            Box(Modifier.fillMaxWidth().height(48.dp).pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { drop(0f) }) { c, y -> c.consume(); drag(y) } }.clickable(null, null) { a.closing = true }.semantics { contentDescription = tr("Schließen", "Close") }, Alignment.Center) { Box(Modifier.size(44.dp, 5.dp).clip(CircleShape).background(Color.White.copy(.5f))) }
        }
    }
}

/** Ein Schalter. mark zeigt vorher, was passiert: ein Pfeil öffnet Android, ein Schloss braucht einmal eine Erlaubnis. */
class Tile(val key: String, val name: String, val icon: ImageVector, val on: Boolean = false, val mark: ImageVector? = null, val app: App? = null, val act: () -> Unit) {
    /** Eigenes Bild, zum Beispiel eines Kurzbefehls. */
    var pic: androidx.compose.ui.graphics.ImageBitmap? = null
    val image get() = app?.icon ?: pic
    fun marked(m: ImageVector) = Tile(key, name, icon, false, m, app, act).also { it.pic = pic }
}

/** Acht Schalter je Seite, zur Seite wischen zeigt die nächsten. Gedrückt halten öffnet das große Menü. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TilePages(tiles: List<Tile>, grow: () -> Float, ready: Boolean, busy: String?, onEdit: () -> Unit, onLong: (Tile) -> Unit, onTile: (Tile) -> Unit) {
    val all = tiles + Tile("edit", tr("Hinzufügen", "Add"), Glyphs.plus) { onEdit() }
    val pages = all.chunked(8)
    val pager = androidx.compose.foundation.pager.rememberPagerState { pages.size }
    androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth(), beyondViewportPageCount = if (ready) 1 else 0, verticalAlignment = Alignment.Top) { i ->
        Column(Modifier.fillMaxWidth()) { for (row in pages[i].chunked(4)) Row(Modifier.fillMaxWidth().padding(top = 14.dp)) { for (t in row) TileView(t, Modifier.weight(1f), grow, busy == t.key, { if (t.key == "edit") onEdit() else onLong(t) }) { if (t.key == "edit") onEdit() else onTile(t) }; repeat(4 - row.size) { Spacer(Modifier.weight(1f)) } } }
    }
    if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) { repeat(pages.size) { Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White.copy(if (pager.currentPage == it) 1f else .35f))) } }
}

@Composable
private fun TileEditor(a: PanelHost, now: List<Tile>, done: () -> Unit) {
    val m = a.model
    fun save(l: List<String>) = m.change("tiles", l.joinToString(","))
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text(tr("Deine Schalter", "Your switches"), Modifier.weight(1f), fontSize = 20.sp); Pill(tr("Fertig", "Done"), Modifier.width(110.dp), done) }
    Text(tr("Antippen entfernt. Gedrückt halten und ziehen verschiebt.", "Tap to remove. Hold and drag to move."), fontSize = 13.sp, color = Soft)
    SortGrid(now, { m.buzz() }, { t -> m.buzz(); save(m.design.tiles - t.key) }) { keys -> save(keys + m.design.tiles.filter { it !in keys }) }
    val more = PanelHost.ALL.filter { it !in m.design.tiles }.mapNotNull { a.tile(it, a.checks) }
    Text(tr("Hinzufügen", "Add"), Modifier.padding(top = 26.dp), fontSize = 20.sp)
    if (more.isEmpty()) Text(tr("Alle Schalter sind schon drin", "All switches are already in"), fontSize = 13.sp, color = Soft)
    Grid(more, Glyphs.plus) { t -> m.buzz(); save(m.design.tiles + t.key) }
    Text("Apps", Modifier.padding(top = 26.dp), fontSize = 20.sp)
    Grid(m.visible.filter { "app:" + it.key !in m.design.tiles }.mapNotNull { a.tile("app:" + it.key, 0) }, Glyphs.plus) { t -> m.buzz(); save(m.design.tiles + t.key) }
}

@Composable
fun Grid(l: List<Tile>, mark: ImageVector, onTile: (Tile) -> Unit) {
    for (row in l.chunked(4)) Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        for (t in row) key(t.key) { TileView(t.marked(mark), Modifier.weight(1f), { 1f }, false, {}) { onTile(t) } }
        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Vier Spalten, in denen sich die Schalter mit dem Finger umsortieren lassen. */
@Composable
fun SortGrid(tiles: List<Tile>, buzz: () -> Unit, onRemove: (Tile) -> Unit, onOrder: (List<String>) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 14.dp)) {
    val high = 102.dp; val cell = maxWidth / 4
    val keys = tiles.map { it.key }
    val order = remember(keys) { mutableStateOf(keys) }
    var held by remember { mutableStateOf<String?>(null) }
    var at by remember { mutableStateOf(Offset.Zero) }
    val px = androidx.compose.ui.platform.LocalDensity.current
    val cw = with(px) { cell.toPx() }; val ch = with(px) { high.toPx() }
    fun slot(i: Int) = Offset(i % 4 * cw, i / 4 * ch)
    val act by rememberUpdatedState(onRemove); val sort by rememberUpdatedState(onOrder)
    Box(Modifier.fillMaxWidth().height(high * ((tiles.size + 3) / 4))) {
        for (t in tiles) key(t.key) {
            val mine = held == t.key
            val to by animateOffsetAsState(slot(order.value.indexOf(t.key).coerceAtLeast(0)), spring(.8f, 500f), label = "")
            Box(Modifier.offset { val o = if (mine) at else to; androidx.compose.ui.unit.IntOffset(o.x.roundToInt(), o.y.roundToInt()) }.then(if (mine) Modifier.zIndex(1f).graphicsLayer { scaleX = 1.14f; scaleY = 1.14f } else Modifier).size(cell, high)
                .pointerInput(t.key) { detectTapGestures(onLongPress = {}) { act(t) } }
                .pointerInput(t.key, order) {
                    fun stop() { if (held == t.key) { held = null; sort(order.value) } }
                    detectDragGesturesAfterLongPress({ at = slot(order.value.indexOf(t.key)); held = t.key; buzz() }, ::stop, ::stop) { c, d ->
                        c.consume(); at += d
                        val col = ((at.x + cw / 2) / cw).toInt().coerceIn(0, 3); val row = ((at.y + ch / 2) / ch).toInt().coerceAtLeast(0)
                        val next = (row * 4 + col).coerceAtMost(order.value.size - 1)
                        if (next != order.value.indexOf(t.key)) { order.value = order.value.toMutableList().apply { remove(t.key); add(next, t.key) }; buzz() }
                    }
                }) { TileView(t.marked(Glyphs.minus), Modifier.fillMaxWidth(), { 1f }, false, {}, false) {} }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TileView(t: Tile, modifier: Modifier, grow: () -> Float, busy: Boolean, onLong: () -> Unit, touch: Boolean = true, onClick: () -> Unit) {
    // Ein Ring läuft um den Schalter, solange Android noch arbeitet.
    val turn = if (busy) rememberInfiniteTransition(label = "").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "") else null
    val d = LocalDesign.current
    val lit by animateFloatAsState(if (t.on) 1f else 0f, spring(.6f, 500f), label = "")
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) .86f else 1f, spring(.45f, 700f), label = "")
    Column(modifier.graphicsLayer { val k = s * (.7f + .3f * grow()); scaleX = k; scaleY = k }.semantics(true) { selected = t.on }.then(if (touch) Modifier.combinedClickable(press, null, onLongClick = onLong, onClick = onClick) else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
        // Eingeschaltet geht hinter dem Zeichen die Sonne auf.
        Box { Box(Modifier.size(62.dp).card(31.dp).drawBehind { if (lit > .01f) drawCircle(Brush.radialGradient(listOf(mixed(d.tint, -1, .35f), Color(d.tint)), Offset(size.width / 2, size.height * .4f)), size.width / 2 * lit.coerceIn(0f, 1.1f), Offset(size.width / 2, size.height * (1.3f - .8f * lit))) }, Alignment.Center) {
            val image = t.image; if (image != null) Image(image, null, Modifier.size(40.dp)) else Image(t.icon, null, Modifier.size(25.dp), colorFilter = ColorFilter.tint(if (t.on && android.graphics.Color.luminance(d.tint) > .3f) Color(0xFF1B1E2B) else Color.White))
        }
            if (turn != null) Canvas(Modifier.matchParentSize()) { drawArc(Color.White, turn.value, 100f, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)) }
            if (t.mark != null) Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(Color(0xFF2A3154)).border(1.dp, Color.White.copy(.35f), CircleShape), Alignment.Center) { Image(t.mark, null, Modifier.size(12.dp)) }
        }
        Text(t.name, Modifier.padding(top = 6.dp), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Der Tag als Bogen: links Aufgang, rechts Untergang. Nachts wandert der Mond. */
@Composable
private fun DayArc(a: PanelHost) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 20); now = System.currentTimeMillis() } }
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
            Text(java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(Sprache.ort, "EEEEdMMMM"), Sprache.ort).format(Date(now)), fontSize = 15.sp)
            Text(tr("Akku ", "Battery ") + battery + " %" + (m.temperature?.let { "  ·  " + it + "°" } ?: ""), fontSize = 13.sp, color = Soft)
        }
    }
}

/** Liegender Regler im Skin der Lautstärkeleiste. */
@Composable
fun SkinSlider(value: Float, icon: ImageVector, label: String, set: (Float) -> Unit) {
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

/** Nach dem Aufräumen: ein Kreis schließt sich, dann kommt der Haken. */
@Composable
private fun Tidied() {
    val tint = Color(LocalDesign.current.tint)
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(120); t.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
    Column(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 8.dp).graphicsLayer { alpha = (t.value * 3).coerceIn(0f, 1f); val k = .8f + .2f * t.value; scaleX = k; scaleY = k }, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(46.dp)) {
            val s = Stroke(3.dp.toPx(), cap = StrokeCap.Round); val ring = (t.value / .6f).coerceIn(0f, 1f); val tick = ((t.value - .55f) / .45f).coerceIn(0f, 1f)
            val q = 2.dp.toPx()
            drawArc(tint, -90f, 360 * ring, false, Offset(q, q), Size(size.width - 2 * q, size.height - 2 * q), style = s)
            val from = Offset(size.width * .3f, size.height * .52f); val mid = Offset(size.width * .44f, size.height * .66f); val end = Offset(size.width * .71f, size.height * .36f)
            if (tick > 0) drawLine(tint, from, from + (mid - from) * (tick / .35f).coerceAtMost(1f), s.width, StrokeCap.Round)
            if (tick > .35f) drawLine(tint, mid, mid + (end - mid) * ((tick - .35f) / .65f), s.width, StrokeCap.Round)
        }
        Text(tr("Alles aufgeräumt", "All cleared"), Modifier.padding(top = 10.dp), color = Soft, fontSize = 15.sp)
    }
}

/** Eine Mitteilung, die sich zur Seite wegwischen lässt. */
@Composable
private fun NoteRow(m: Model, n: Note, fly: Int?, secret: Boolean, onOpen: () -> Unit) {
    val x = remember { Animatable(0f) }
    val far = androidx.compose.ui.platform.LocalResources.current.displayMetrics.widthPixels.toFloat()
    // „Alle löschen“: eine nach der anderen kippt leicht und fliegt nach rechts davon.
    LaunchedEffect(fly) { if (fly != null) { delay(fly * 60L); m.buzz(); x.animateTo(far, tween(280, easing = FastOutLinearInEasing)) } }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().graphicsLayer { val k = (x.value / size.width).coerceIn(-1f, 1f); translationX = x.value; alpha = 1 - abs(k); if (fly != null) { rotationZ = 7 * k; scaleX = 1 - .12f * k; scaleY = scaleX } }.pointerInput(n.key) {
        detectHorizontalDragGestures(onDragEnd = { scope.launch { if (abs(x.value) > size.width * .3f) { x.animateTo(if (x.value > 0) size.width.toFloat() else -size.width.toFloat(), tween(160)); NoteService.dismiss(n.key) } else x.animateTo(0f) } }, onDragCancel = { scope.launch { x.animateTo(0f) } }) { c, dx -> c.consume(); scope.launch { x.snapTo(x.value + dx) } }
    }.card(24.dp).clickable(onClick = onOpen).padding(14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val app = m.appOf(n.pkg)
        if (app != null) Image(app.icon, null, Modifier.size(38.dp)) else Image(Glyphs.bell, null, Modifier.padding(6.dp).size(26.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(n.app, fontSize = 12.sp, lineHeight = 15.sp, color = Soft, maxLines = 1)
            if (secret) Text(tr("Neue Mitteilung", "New notification"), fontSize = 15.sp, lineHeight = 19.sp)
            else if (n.title.isNotBlank()) Text(n.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!secret && n.text.isNotBlank()) Text(n.text, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
