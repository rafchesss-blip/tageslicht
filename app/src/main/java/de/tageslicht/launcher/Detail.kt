package de.tageslicht.launcher

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.TrafficStats
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date
import kotlin.math.roundToInt

/** Das große Menü zu einem Schalter, in der Mitte über drei Viertel des Bildschirms. */
@Composable
fun Detail(a: PanelHost) {
    // Beim Schließen bleibt der Inhalt stehen, bis die Karte ausgeblendet ist.
    var last by remember { mutableStateOf("wlan") }
    LaunchedEffect(a.detail) { a.detail?.let { last = it } }
    val open = a.detail != null && !a.closing
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxSize().background(Color.Black.copy(.45f)).pointerInput(Unit) { detectTapGestures { a.detail = null } }) }
    AnimatedVisibility(open, enter = fadeIn() + scaleIn(initialScale = .85f), exit = fadeOut() + scaleOut(targetScale = .9f)) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(Modifier.fillMaxWidth(.9f).fillMaxHeight(.75f).clip(RoundedCornerShape(34.dp)).background(Color(0xFF161B31)).card(34.dp, solid = true).pointerInput(Unit) { detectTapGestures {} }) { Body(a, a.detail ?: last) }
        }
    }
}

@Composable
private fun ColumnScope.Body(a: PanelHost, key: String) {
    val state = a.checks
    val t = a.tile(key, state) ?: return
    val c = a.c; val m = a.model; val d = m.design
    Row(Modifier.padding(start = 22.dp, end = 12.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(if (t.on) Color(d.tint) else Color.White.copy(.12f)), Alignment.Center) {
            if (t.app != null) Image(t.app.icon, null, Modifier.size(38.dp)) else Image(t.icon, null, Modifier.size(26.dp), colorFilter = ColorFilter.tint(if (t.on && android.graphics.Color.luminance(d.tint) > .3f) Color(0xFF1B1E2B) else Color.White))
        }
        Text(TITLES[key] ?: t.name, Modifier.weight(1f).padding(horizontal = 16.dp), fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
        GlyphButton(Glyphs.close, tr("Schließen", "Close"), 22.dp) { a.detail = null }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp), Arrangement.spacedBy(14.dp)) {
        fun act() { m.buzz(); t.act() }
        when (key) {
            "wlan" -> {
                OnOff(t.on, a.busy == key, ::act)
                val w = remember(state) { @Suppress("DEPRECATION") runCatching { c.getSystemService(WifiManager::class.java).connectionInfo }.getOrNull() }
                if (t.on && w != null && w.linkSpeed > 0) {
                    Fact(tr("Empfang", "Signal"), "" + ((w.rssi + 100) * 2).coerceIn(0, 100) + " %"); Fact(tr("Tempo", "Speed"), "" + w.linkSpeed + " Mbit/s"); Fact("Band", if (w.frequency > 5900) "6 GHz" else if (w.frequency > 3000) "5 GHz" else tr("2,4 GHz", "2.4 GHz"))
                } else Info(if (t.on) tr("Mit keinem WLAN verbunden", "Not connected to Wi-Fi") else tr("WLAN ist aus", "Wi-Fi is off"))
                Wide(tr("Netz auswählen", "Choose network")) { a.page(key) }
                Wide(tr("Alle WLAN-Einstellungen", "All Wi-Fi settings")) { a.go(Settings.ACTION_WIFI_SETTINGS) }
            }
            "daten" -> {
                OnOff(t.on, a.busy == key, ::act)
                val name = remember { c.getSystemService(TelephonyManager::class.java).networkOperatorName }
                if (!name.isNullOrBlank()) Fact(tr("Netz", "Network"), name)
                Fact(tr("Seit dem letzten Neustart", "Since last restart"), remember(state) { Formatter.formatShortFileSize(c, (TrafficStats.getMobileRxBytes() + TrafficStats.getMobileTxBytes()).coerceAtLeast(0)) })
                Wide(tr("Datenverbrauch", "Data usage")) { a.go(Settings.ACTION_DATA_USAGE_SETTINGS) }
                Wide(tr("SIM und Mobilfunk", "SIM and mobile network")) { a.go(Settings.ACTION_NETWORK_OPERATOR_SETTINGS) }
            }
            "bluetooth" -> {
                OnOff(t.on, a.busy == key, ::act)
                val on = remember(state) { a.audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26 || it.type == 27 }.map { it.productName.toString() }.distinct() }
                if (on.isEmpty()) Info(if (t.on) tr("Kein Kopfhörer oder Lautsprecher verbunden", "No headphones or speaker connected") else tr("Bluetooth ist aus", "Bluetooth is off")) else for (n in on) Fact(tr("Verbunden", "Connected"), n)
                if (AskActivity.allowed(c)) {
                    val known = remember(state) { paired(c) }
                    if (known.isNotEmpty()) { Label(tr("Gekoppelt", "Paired")); for (n in known) Text(n, Modifier.padding(horizontal = 4.dp), fontSize = 16.sp) }
                }
                Wide(tr("Geräte verbinden", "Connect devices")) { a.page(key) }
            }
            "licht" -> {
                OnOff(t.on, false, ::act)
                if (a.torchMax > 1) { Label(tr("Stärke", "Strength")); var v by remember { mutableFloatStateOf(1f) }; SkinSlider(v, Glyphs.torch, tr("Stärke", "Strength")) { v = it; a.dimTorch(it) } }
                else Info(tr("Die Stärke lässt sich auf diesem Handy nicht ändern.", "The strength cannot be changed on this phone."))
            }
            "vibration" -> {
                Pick(listOf(tr("Ton", "Sound") to AudioManager.RINGER_MODE_NORMAL, "Vibration" to AudioManager.RINGER_MODE_VIBRATE, tr("Lautlos", "Silent") to AudioManager.RINGER_MODE_SILENT), a.audio.ringerMode) { a.changeRing(it) }
                Loud(a, tr("Klingelton", "Ringtone"), AudioManager.STREAM_RING); Loud(a, tr("Mitteilungen", "Notifications"), AudioManager.STREAM_NOTIFICATION); Loud(a, tr("Wecker", "Alarm"), AudioManager.STREAM_ALARM); Loud(a, tr("Musik", "Music"), AudioManager.STREAM_MUSIC)
                Wide(tr("Alle Töne", "All sounds")) { a.page(key) }
            }
            "stoeren" -> {
                val now = c.getSystemService(NotificationManager::class.java).currentInterruptionFilter
                Pick(listOf(tr("Aus", "Off") to NotificationManager.INTERRUPTION_FILTER_ALL, tr("Nur Wichtiges", "Priority only") to NotificationManager.INTERRUPTION_FILTER_PRIORITY, tr("Nur Wecker", "Alarms only") to NotificationManager.INTERRUPTION_FILTER_ALARMS, tr("Totale Stille", "Total silence") to NotificationManager.INTERRUPTION_FILTER_NONE), now) { a.changeDnd(it) }
                Label(tr("Nachrichten trotzdem in der Insel zeigen", "Still show messages in the island"))
                Pick(listOf(tr("Ja", "Yes") to true, tr("Nein", "No") to false), d.popQuiet) { m.change("popQuiet", it) }
                Wide(tr("Wer darf stören?", "Who may interrupt?")) { a.page(key) }
            }
            "auto" -> {
                OnOff(t.on, false, ::act)
                Label(tr("Helligkeit", "Brightness"))
                val may = Settings.System.canWrite(c)
                SkinSlider(remember(state) { a.light }, Glyphs.sun, tr("Helligkeit", "Brightness")) { if (may) a.changeLight(it) else a.askLight() }
                Wide(tr("Alle Anzeige-Einstellungen", "All display settings")) { a.page(key) }
            }
            "drehen" -> { OnOff(t.on, false, ::act); Info(if (t.on) tr("Der Bildschirm dreht sich mit.", "The screen rotates with the phone.") else tr("Der Bildschirm bleibt, wie er ist.", "The screen stays as it is.")); Wide(tr("Alle Anzeige-Einstellungen", "All display settings")) { a.page(key) } }
            "wach" -> {
                Label(tr("Bildschirm ausschalten nach", "Turn screen off after"))
                Pick(listOf(tr("15 Sekunden", "15 seconds") to 15_000, tr("30 Sekunden", "30 seconds") to 30_000, tr("1 Minute", "1 minute") to 60_000, tr("2 Minuten", "2 minutes") to 120_000, tr("5 Minuten", "5 minutes") to 300_000, tr("10 Minuten", "10 minutes") to 600_000, tr("30 Minuten", "30 minutes") to 1_800_000), a.timeout) { a.changeTimeout(it) }
            }
            "wecker" -> {
                val next = remember(state) { c.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime }
                Fact(tr("Nächster Wecker", "Next alarm"), if (next == null) tr("keiner", "none") else java.text.SimpleDateFormat("EEE ", Sprache.ort).format(Date(next)) + DateFormat.getTimeFormat(c).format(Date(next)))
                TimerBox(a)
                Wide(tr("Neuer Wecker", "New alarm")) { a.start(Intent(AlarmClock.ACTION_SET_ALARM)) }
                Wide(tr("Alle Wecker", "All alarms"), ::act)
            }
            "timer" -> { TimerBox(a); Info(tr("Er steht in der Insel. Klingelt er, stellst du ihn dort, mit einer Lautstärketaste oder mit der Einschalttaste ab.", "It is shown in the island. When it rings, stop it there, with a volume key or with the power button.")) }
            "modus" -> {
                Pick(Modes.ALL.map { it.second to it.first }, m.mode) { m.changeMode(it) }
                Info(tr("Jeder Modus hat eigene Apps auf dem Homescreen und eigene Hintergründe. Wechsle hierher und richte ihn dann ganz normal ein. Uhrzeiten stellst du unter Gestalten → Modi ein.", "Each mode has its own home screen apps and its own backgrounds. Switch to it and then set it up as usual. Set the times under Customize → Modes."))
            }
            "kamera" -> { Wide(tr("Foto", "Photo")) { act() }; Wide("Video") { a.start(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)) } }
            "sparen" -> {
                OnOff(t.on, a.busy == key, ::act)
                val b = remember(state) { c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
                val bm = c.getSystemService(BatteryManager::class.java)
                Fact(tr("Akku", "Battery"), "" + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " %")
                if (b != null) Fact(tr("Temperatur", "Temperature"), "" + (b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f).roundToInt() + " °C")
                if (bm.isCharging) { val left = if (Build.VERSION.SDK_INT >= 28) bm.computeChargeTimeRemaining() else -1; Fact(tr("Lädt", "Charging"), if (left > 0) tr("voll in ", "full in ") + left / 60_000 + " min" else tr("ja", "yes")) }
                Wide(tr("Was verbraucht Akku?", "What uses the battery?")) { a.page("akku") }
            }
            "flug", "standort", "hotspot" -> {
                if (key == "flug") Fact(tr("Flugmodus", "Airplane mode"), if (t.on) tr("An", "On") else tr("Aus", "Off")) else OnOff(t.on, a.busy == key, ::act)
                Info(when (key) { "flug" -> tr("Schaltet Mobilfunk aus, meist auch WLAN und Bluetooth.", "Turns off the mobile network, usually Wi-Fi and Bluetooth too."); "standort" -> tr("Aus heißt: Keine App erfährt, wo du bist.", "Off means: no app learns where you are."); else -> tr("Teilt deine mobilen Daten mit anderen Geräten.", "Shares your mobile data with other devices.") })
                Wide(if (key == "flug") tr("Bei Android umschalten", "Toggle in Android") else tr("Alle Einstellungen", "All settings")) { a.page(key) }
            }
            else -> if (t.app != null) {
                Wide(tr("Öffnen", "Open"), ::act)
                Wide(tr("App-Info", "App info")) { a.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", t.app.component.packageName, null))) }
            } else { Info(HELP[key] ?: ""); Wide(if (key == "rechner" || key == "optionen") tr("Öffnen", "Open") else tr("Jetzt ausführen", "Run now"), ::act) }
        }
    }
}

@Composable
private fun TimerBox(a: PanelHost) {
    val t = a.model.timers
    val run = t.now
    if (run != null) {
        Text(if (t.ringing) tr("Timer fertig", "Timer done") else remaining(run), Modifier.fillMaxWidth(), fontSize = 54.sp, lineHeight = 60.sp, fontWeight = FontWeight.Light, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, softWrap = false)
        Wide(tr("Eine Minute mehr", "One more minute")) { t.add(60_000) }
        Wide(tr("Timer stoppen", "Stop timer")) { t.stop() }
    }
    Label(if (run == null) tr("Timer starten", "Start timer") else tr("Neu starten", "Restart"))
    Pick(listOf("1 min" to 1, "3 min" to 3, "5 min" to 5, "10 min" to 10, "15 min" to 15, "20 min" to 20, "30 min" to 30, "45 min" to 45, "60 min" to 60, "90 min" to 90), 0) { a.model.buzz(); t.start(it * 60_000L) }
}
/** Restzeit, die jede Sekunde weiterzählt. */
@Composable
fun remaining(t: Countdown): String {
    var now by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(t) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(((t.end - now) % 1000).let { if (it <= 0) 1000 else it + 5 }) } }
    return Timers.text(t.end - now)
}

private val TITLES get() = mapOf("modus" to tr("Modus", "Mode"), "timer" to "Timer", "vibration" to tr("Ton und Vibration", "Sound and vibration"), "auto" to tr("Automatische Helligkeit", "Automatic brightness"), "wach" to tr("Bildschirmzeit", "Screen timeout"), "licht" to tr("Taschenlampe", "Flashlight"), "wecker" to tr("Wecker und Timer", "Alarm and timer"), "drehen" to tr("Automatisch drehen", "Auto-rotate"))
private val HELP get() = mapOf("foto" to tr("Schließt die Zentrale und macht ein Bild vom Bildschirm.", "Closes the control panel and takes a picture of the screen."), "sperren" to tr("Sperrt das Handy sofort.", "Locks the phone immediately."), "apps" to tr("Zeigt die zuletzt benutzten Apps.", "Shows recently used apps."), "aus" to tr("Öffnet das Menü zum Ausschalten und Neustarten.", "Opens the menu for power off and restart."), "rechner" to tr("Öffnet den Taschenrechner.", "Opens the calculator."), "optionen" to tr("Öffnet die Einstellungen von Android.", "Opens Android's settings."))

@Composable
private fun OnOff(on: Boolean, busy: Boolean, onClick: () -> Unit) {
    val d = LocalDesign.current
    val x by animateDpAsState(if (on) 36.dp else 4.dp, label = "")
    val back by animateColorAsState(if (on) Color(d.tint) else Color.White.copy(.2f), label = "")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(.09f)).clickable(enabled = !busy, onClick = onClick).padding(20.dp, 16.dp).semantics { contentDescription = tr("Umschalten", "Toggle") }, verticalAlignment = Alignment.CenterVertically) {
        Text(if (busy) tr("Moment …", "One moment …") else if (on) tr("An", "On") else tr("Aus", "Off"), Modifier.weight(1f), fontSize = 20.sp)
        Box(Modifier.size(68.dp, 36.dp).clip(CircleShape).background(back)) { Box(Modifier.offset(x, 4.dp).size(28.dp).clip(CircleShape).background(Color.White)) }
    }
}
@Composable private fun Label(s: String) = Text(s, Modifier.padding(top = 6.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium)
@Composable private fun Info(s: String) = Text(s, fontSize = 15.sp, lineHeight = 21.sp, color = Soft)
@Composable private fun Fact(k: String, v: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) { Text(k, Modifier.weight(1f), fontSize = 16.sp, color = Soft); Text(v, fontSize = 16.sp) }
@Composable private fun Wide(s: String, onClick: () -> Unit) = Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(.12f)).clickable(onClick = onClick).padding(14.dp), Alignment.Center) { Text(s, fontSize = 16.sp) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Pick(l: List<Pair<String, T>>, value: T, set: (T) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val tint = LocalDesign.current.tint
    for ((n, v) in l) Box(Modifier.heightIn(min = 46.dp).clip(CircleShape).background(if (v == value) Color(tint) else Color.White.copy(.12f)).clickable { set(v) }.padding(horizontal = 18.dp, vertical = 12.dp), Alignment.Center) {
        Text(n, fontSize = 15.sp, color = if (v == value && android.graphics.Color.luminance(tint) > .3f) Color(0xFF1B1E2B) else Color.White)
    }
}

@Composable
private fun Loud(a: PanelHost, name: String, stream: Int) {
    val max = remember { a.audio.getStreamMaxVolume(stream).coerceAtLeast(1) }
    Label(name)
    SkinSlider(remember(a.checks) { a.audio.getStreamVolume(stream) / max.toFloat() }, Glyphs.speaker, name) { runCatching { a.audio.setStreamVolume(stream, (it * max).roundToInt().coerceAtLeast(a.audio.getStreamMinVolume(stream)), 0) } }
}

@android.annotation.SuppressLint("MissingPermission")
private fun paired(c: android.content.Context): List<String> = runCatching { c.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter.bondedDevices.mapNotNull { it.name }.sorted() }.getOrDefault(emptyList())
