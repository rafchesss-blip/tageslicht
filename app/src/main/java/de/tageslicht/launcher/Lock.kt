package de.tageslicht.launcher

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Date

/** Hält die App wach, damit sie das Ausschalten des Displays mitbekommt. */
class LockService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("sperre", tr("Sperrbildschirm", "Lock screen"), NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "sperre").setSmallIcon(R.drawable.ic_mono).setContentTitle(tr("Sperrbildschirm ist aktiv", "Lock screen is active"))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        (application as TagesApp).model
        return START_STICKY
    }
}

/** Liegt über der Sperre von Android. Entsperrt wird immer über das System, also mit PIN oder Finger. */
class LockActivity : ComponentActivity() {
    val model get() = (application as TagesApp).model
    lateinit var scene: SceneView
    private lateinit var volume: VolumeView
    var now by mutableLongStateOf(System.currentTimeMillis()); private set
    var battery by mutableIntStateOf(0); private set
    var charging by mutableStateOf(false); private set
    var torch by mutableStateOf(false); private set
    var lift by mutableFloatStateOf(0f)
    /** Liegt gerade vorn, dann darf der Griff am oberen Rand die Zentrale öffnen. */
    var front = false; private set
    /** Die Zentrale ohne Bedienungshilfe, sonst schwebt sie als eigenes Fenster. */
    var panel by mutableStateOf<PanelHost?>(null); private set
    fun openPanel() {
        if (!model.design.panel || !model.design.lockPanel || panel != null) return
        model.buzz()
        if (VolumeKeys.live?.showPanel() != true) panel = PanelHost(this, false) { shutPanel() }
    }
    private fun shutPanel() { panel?.end(); panel = null }
    private val cameras by lazy { getSystemService(CameraManager::class.java) }
    private val torchWatcher = object : CameraManager.TorchCallback() { override fun onTorchModeChanged(id: String, on: Boolean) { torch = on } }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { when (i.action) {
            Intent.ACTION_USER_PRESENT -> finish()
            Intent.ACTION_BATTERY_CHANGED -> { battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1); charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 }
            else -> tick()
        } }
    }

    private fun tick() { now = System.currentTimeMillis(); scene.turn = model.photoTurn(model.design.lock); scene.refreshTime(); model.refreshInfo() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        live = this
        setShowWhenLocked(true)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.isNavigationBarContrastEnforced = false
        scene = SceneView(this)
        scene.lat = model.lat; scene.lon = model.lon
        scene.backdrop = model.design.lock
        setContent { CompositionLocalProvider(LocalDesign provides model.design, LocalContentColor provides Color.White) { LockUi(this) } }
        volume = VolumeView(this)
        volume.design = model.design
        val d = resources.displayMetrics.density
        addContentView(volume, FrameLayout.LayoutParams((66 * d).toInt(), (236 * d).toInt(), Gravity.CENTER_VERTICAL or if (model.design.volumeLeft) Gravity.START else Gravity.END))
        registerReceiver(events, IntentFilter(Intent.ACTION_USER_PRESENT).apply { addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED) })
        runCatching { cameras.registerTorchCallback(torchWatcher, null) }
    }

    override fun onStop() { shutPanel(); super.onStop() }
    override fun onDestroy() { if (live === this) live = null; unregisterReceiver(events); runCatching { cameras.unregisterTorchCallback(torchWatcher) }; super.onDestroy() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); lift = 0f }

    override fun onResume() {
        super.onResume()
        lift = 0f
        scene.backdrop = model.design.lock
        volume.design = model.design
        scene.saving = model.saving || getSystemService(android.os.PowerManager::class.java).isPowerSaveMode
        scene.running = true
        front = true; VolumeKeys.live?.recheck()
        tick()
    }
    override fun onPause() { scene.running = false; front = false; VolumeKeys.live?.recheck(); super.onPause() }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val dir = VolumeView.direction(e)
        if (dir != 0 && model.timers.ringing) { model.timers.stop(); return true }
        if (dir == 0 || !VolumeView.mayHandle(this)) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) volume.step(dir)
        return true
    }

    fun unlock(then: () -> Unit = {}) {
        val k = getSystemService(KeyguardManager::class.java)
        if (!k.isKeyguardLocked) { then(); finish(); return }
        k.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { then(); finish() }
            override fun onDismissCancelled() { lift = 0f }
            override fun onDismissError() { lift = 0f }
        })
    }

    fun open(n: Note) = unlock {
        n.intent?.go(this)
        if (n.autoCancel) NoteService.dismiss(n.key)
    }

    fun toggleTorch() { runCatching { cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }?.let { cameras.setTorchMode(it, !torch) } } }
    fun camera() { runCatching { startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE)) } }

    companion object { @android.annotation.SuppressLint("StaticFieldLeak") var live: LockActivity? = null; private set }
}

@Composable
private fun LockUi(a: LockActivity) {
    val m = a.model
    val d = m.design
    val reach = 420f
    LaunchedEffect(Unit) { snapshotFlow { m.sky }.collect { a.scene.weather = it } }
    LaunchedEffect(Unit) { snapshotFlow { m.life(a.now) }.collect { a.scene.life = it } }
    BackHandler { a.panel?.back() }
    LaunchedEffect(Unit) { snapshotFlow { VolumeKeys.panelOpen || a.panel != null }.collect { a.scene.calm = it } }
    Box(Modifier.fillMaxSize()) {
        AndroidView({ a.scene }, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            var v = 0f; var down = 0f
            detectVerticalDragGestures(onDragStart = { v = 0f; down = 0f }, onDragCancel = { a.lift = 0f }, onDragEnd = { if (a.lift > .35f || v < -18) { a.lift = 1f; a.unlock() } else a.lift = 0f }) { c, dy ->
                // Nach unten kommt die Zentrale, nach oben geht es zum Entsperren.
                down = if (a.lift > 0 || dy < 0) 0f else down + dy
                if (down > 36 * density) { down = Float.NEGATIVE_INFINITY; a.openPanel() }
                v = dy; a.lift = (a.lift - dy / (reach * density / 2)).coerceIn(0f, 1f); c.consume()
            }
        })
        val lift by animateFloatAsState(a.lift, spring(stiffness = Spring.StiffnessMedium), label = "")
        Column(Modifier.fillMaxSize().systemBarsPadding().graphicsLayer { translationY = -lift * reach; alpha = 1 - lift * .9f }.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(Sprache.ort, "EEEEdMMMM"), Sprache.ort).format(Date(a.now)), Modifier.padding(top = 44.dp), fontSize = 19.sp, style = TextStyle(shadow = Shade))
            ClockText(a.now, d.lockFont, d.lockClockSize)
            LockCards(m, a.battery, a.charging, a.now, Modifier.padding(top = 14.dp))
            m.timers.now?.let { t ->
                Row(Modifier.padding(top = 12.dp).fillMaxWidth().card(24.dp).padding(18.dp, 8.dp, 8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (m.timers.ringing) tr("Timer fertig", "Timer done") else remaining(t), Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Light, maxLines = 1)
                    Pill(tr("Stopp", "Stop"), Modifier) { m.timers.stop() }
                }
            }
            if (d.lockMusic) MusicCard(m.media, Modifier.padding(top = 12.dp).fillMaxWidth()) { a.unlock { runCatching { m.media.openApp()?.send() } } }
            if (d.lockNotes) Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                val list = m.lockNotes
                val room = if (d.lockMusic && m.media.track != null) 2 else 3
                for (n in list.take(room)) Column(Modifier.fillMaxWidth().card(20.dp).clickable { a.open(n) }.padding(16.dp, 10.dp)) {
                    Text(n.app, fontSize = 13.sp, color = Soft)
                    if (d.lockNoteText) {
                        Text(n.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (n.text.isNotBlank()) Text(n.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else Text(tr("Neue Mitteilung", "New notification"), fontSize = 16.sp)
                }
                if (list.size > room) Text(tr("und ", "and ") + (list.size - room) + tr(" weitere", " more"), Modifier.fillMaxWidth(), fontSize = 14.sp, textAlign = TextAlign.Center, style = TextStyle(shadow = Shade))
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                if (d.lockButtons) GlyphButton(Glyphs.torch, tr("Taschenlampe", "Flashlight"), 26.dp, Modifier.card(23.dp).background(if (a.torch) Color(d.tint) else Color.Transparent)) { a.toggleTorch() }
                Text(tr("Nach oben wischen", "Swipe up"), Modifier.weight(1f), fontSize = 14.sp, textAlign = TextAlign.Center, style = TextStyle(shadow = Shade))
                if (d.lockButtons) GlyphButton(Glyphs.camera, tr("Kamera", "Camera"), 26.dp, Modifier.card(23.dp)) { a.camera() }
            }
        }
        a.panel?.let { PanelUi(it) }
    }
}

/** Die Widget-Reihe des Sperrbildschirms, auch für die Vorschau. */
@Composable
fun LockCards(m: Model, battery: Int, charging: Boolean, now: Long, modifier: Modifier = Modifier) {
    val d = LocalDesign.current
    val c = androidx.compose.ui.platform.LocalContext.current
    val e = m.event
    Row(modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
        if (d.lockBattery) Box(Modifier.size(78.dp).card(39.dp), Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(7.dp)) {
                val s = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawArc(Color.White.copy(.2f), 0f, 360f, false, style = s)
                drawArc(if (battery <= 15) Color(0xFFFF7B6E) else Color(d.tint), -90f, 3.6f * battery, false, style = s)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(battery.toString(), fontSize = 20.sp, lineHeight = 22.sp); Text(if (charging) tr("lädt", "charging") else tr("Akku", "Battery"), fontSize = 11.sp, lineHeight = 12.sp, color = Soft) }
        }
        if (d.lockWeather && m.place != null) Column(Modifier.height(78.dp).widthIn(min = 92.dp).card(24.dp).padding(16.dp, 8.dp), Arrangement.Center) {
            Text(m.temperature?.let { "$it°" } ?: "–", fontSize = 25.sp, lineHeight = 29.sp, fontWeight = FontWeight.Light); Text(m.weatherText, fontSize = 13.sp, color = Soft, maxLines = 1)
        }
        if (d.lockEvent && e != null) Column(Modifier.height(78.dp).weight(1f, false).card(24.dp).padding(16.dp, 8.dp), Arrangement.Center) {
            Text(eventTime(c, e, now), fontSize = 18.sp, maxLines = 1); Text(e.title, fontSize = 13.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

fun eventTime(c: Context, e: Event, now: Long): String = (if (DateFormat.format("yyyyD", e.begin) == DateFormat.format("yyyyD", now)) "" else java.text.SimpleDateFormat("EE ", Sprache.ort).format(Date(e.begin))) + DateFormat.getTimeFormat(c).format(Date(e.begin))
