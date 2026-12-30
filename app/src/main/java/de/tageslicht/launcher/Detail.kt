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
        GlyphButton(Glyphs.close, "Schließen", 22.dp) { a.detail = null }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp), Arrangement.spacedBy(14.dp)) {
        fun act() { m.buzz(); t.act() }
        when (key) {
            "wlan" -> {
                OnOff(t.on, a.busy == key, ::act)
                val w = remember(state) { @Suppress("DEPRECATION") runCatching { c.getSystemService(WifiManager::class.java).connectionInfo }.getOrNull() }
                if (t.on && w != null && w.linkSpeed > 0) {
                    Fact("Empfang", "" + ((w.rssi + 100) * 2).coerceIn(0, 100) + " %"); Fact("Tempo", "" + w.linkSpeed + " Mbit/s"); Fact("Band", if (w.frequency > 5900) "6 GHz" else if (w.frequency > 3000) "5 GHz" else "2,4 GHz")
                } else Info(if (t.on) "Mit keinem WLAN verbunden" else "WLAN ist aus")
                Wide("Netz auswählen") { a.page(key) }
                Wide("Alle WLAN-Einstellungen") { a.go(Settings.ACTION_WIFI_SETTINGS) }
            }
            "daten" -> {
                OnOff(t.on, a.busy == key, ::act)
                val name = remember { c.getSystemService(TelephonyManager::class.java).networkOperatorName }
                if (!name.isNullOrBlank()) Fact("Netz", name)
                Fact("Seit dem letzten Neustart", remember(state) { Formatter.formatShortFileSize(c, (TrafficStats.getMobileRxBytes() + TrafficStats.getMobileTxBytes()).coerceAtLeast(0)) })
                Wide("Datenverbrauch") { a.go(Settings.ACTION_DATA_USAGE_SETTINGS) }
                Wide("SIM und Mobilfunk") { a.go(Settings.ACTION_NETWORK_OPERATOR_SETTINGS) }
            }
            "bluetooth" -> {
                OnOff(t.on, a.busy == key, ::act)
                val on = remember(state) { a.audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26 || it.type == 27 }.map { it.productName.toString() }.distinct() }
                if (on.isEmpty()) Info(if (t.on) "Kein Kopfhörer oder Lautsprecher verbunden" else "Bluetooth ist aus") else for (n in on) Fact("Verbunden", n)
                if (AskActivity.allowed(c)) {
                    val known = remember(state) { paired(c) }
                    if (known.isNotEmpty()) { Label("Gekoppelt"); for (n in known) Text(n, Modifier.padding(horizontal = 4.dp), fontSize = 16.sp) }
                }
                Wide("Geräte verbinden") { a.page(key) }
            }
            "licht" -> {
                OnOff(t.on, false, ::act)
                if (a.torchMax > 1) { Label("Stärke"); var v by remember { mutableFloatStateOf(1f) }; SkinSlider(v, Glyphs.torch, "Stärke") { v = it; a.dimTorch(it) } }
                else Info("Die Stärke lässt sich auf diesem Handy nicht ändern.")
            }
            "vibration" -> {
                Pick(listOf("Ton" to AudioManager.RINGER_MODE_NORMAL, "Vibration" to AudioManager.RINGER_MODE_VIBRATE, "Lautlos" to AudioManager.RINGER_MODE_SILENT), a.audio.ringerMode) { a.changeRing(it) }
                Loud(a, "Klingelton", AudioManager.STREAM_RING); Loud(a, "Mitteilungen", AudioManager.STREAM_NOTIFICATION); Loud(a, "Wecker", AudioManager.STREAM_ALARM); Loud(a, "Musik", AudioManager.STREAM_MUSIC)
                Wide("Alle Töne") { a.page(key) }
            }
            "stoeren" -> {
                val now = c.getSystemService(NotificationManager::class.java).currentInterruptionFilter
                Pick(listOf("Aus" to NotificationManager.INTERRUPTION_FILTER_ALL, "Nur Wichtiges" to NotificationManager.INTERRUPTION_FILTER_PRIORITY, "Nur Wecker" to NotificationManager.INTERRUPTION_FILTER_ALARMS, "Totale Stille" to NotificationManager.INTERRUPTION_FILTER_NONE), now) { a.changeDnd(it) }
                Label("Nachrichten trotzdem in der Insel zeigen")
                Pick(listOf("Ja" to true, "Nein" to false), d.popQuiet) { m.change("popQuiet", it) }
                Wide("Wer darf stören?") { a.page(key) }
            }
            "auto" -> {
                OnOff(t.on, false, ::act)
                Label("Helligkeit")
                val may = Settings.System.canWrite(c)
                SkinSlider(remember(state) { a.light }, Glyphs.sun, "Helligkeit") { if (may) a.changeLight(it) else a.askLight() }
                Wide("Alle Anzeige-Einstellungen") { a.page(key) }
            }
            "drehen" -> { OnOff(t.on, false, ::act); Info(if (t.on) "Der Bildschirm dreht sich mit." else "Der Bildschirm bleibt, wie er ist."); Wide("Alle Anzeige-Einstellungen") { a.page(key) } }
            "wach" -> {
                Label("Bildschirm ausschalten nach")
                Pick(listOf("15 Sekunden" to 15_000, "30 Sekunden" to 30_000, "1 Minute" to 60_000, "2 Minuten" to 120_000, "5 Minuten" to 300_000, "10 Minuten" to 600_000, "30 Minuten" to 1_800_000), a.timeout) { a.changeTimeout(it) }
            }
            "wecker" -> {
                val next = remember(state) { c.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime }
                Fact("Nächster Wecker", if (next == null) "keiner" else java.text.SimpleDateFormat("EEE ", java.util.Locale.GERMANY).format(Date(next)) + DateFormat.getTimeFormat(c).format(Date(next)))
                TimerBox(a)
                Wide("Neuer Wecker") { a.start(Intent(AlarmClock.ACTION_SET_ALARM)) }
                Wide("Alle Wecker", ::act)
            }
            "timer" -> { TimerBox(a); Info("Er steht in der Insel. Klingelt er, stellst du ihn dort, mit einer Lautstärketaste oder mit der Einschalttaste ab.") }
            "modus" -> {
                Pick(Modes.ALL.map { it.second to it.first }, m.mode) { m.changeMode(it) }
                Info("Jeder Modus hat eigene Apps auf dem Homescreen und eigene Hintergründe. Wechsle hierher und richte ihn dann ganz normal ein. Uhrzeiten stellst du unter Gestalten → Modi ein.")
            }
            "kamera" -> { Wide("Foto") { act() }; Wide("Video") { a.start(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)) } }
            "sparen" -> {
                OnOff(t.on, a.busy == key, ::act)
                val b = remember(state) { c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
                val bm = c.getSystemService(BatteryManager::class.java)
                Fact("Akku", "" + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " %")
                if (b != null) Fact("Temperatur", "" + (b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f).roundToInt() + " °C")
                if (bm.isCharging) { val left = if (Build.VERSION.SDK_INT >= 28) bm.computeChargeTimeRemaining() else -1; Fact("Lädt", if (left > 0) "voll in " + left / 60_000 + " min" else "ja") }
                Wide("Was verbraucht Akku?") { a.page("akku") }
            }
            "flug", "standort", "hotspot" -> {
                if (key == "flug") Fact("Flugmodus", if (t.on) "An" else "Aus") else OnOff(t.on, a.busy == key, ::act)
                Info(when (key) { "flug" -> "Schaltet Mobilfunk aus, meist auch WLAN und Bluetooth."; "standort" -> "Aus heißt: Keine App erfährt, wo du bist."; else -> "Teilt deine mobilen Daten mit anderen Geräten." })
                Wide(if (key == "flug") "Bei Android umschalten" else "Alle Einstellungen") { a.page(key) }
            }
            else -> if (t.app != null) {
                Wide("Öffnen", ::act)
                Wide("App-Info") { a.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", t.app.component.packageName, null))) }
            } else { Info(HELP[key] ?: ""); Wide(if (key == "rechner" || key == "optionen") "Öffnen" else "Jetzt ausführen", ::act) }
        }
    }
}

@Composable
private fun TimerBox(a: PanelHost) {
    val t = a.model.timers
    val run = t.now
    if (run != null) {
        Text(if (t.ringing) "Timer fertig" else remaining(run), Modifier.fillMaxWidth(), fontSize = 54.sp, lineHeight = 60.sp, fontWeight = FontWeight.Light, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, softWrap = false)
        Wide("Eine Minute mehr") { t.add(60_000) }
        Wide("Timer stoppen") { t.stop() }
    }
    Label(if (run == null) "Timer starten" else "Neu starten")
    Pick(listOf("1 min" to 1, "3 min" to 3, "5 min" to 5, "10 min" to 10, "15 min" to 15, "20 min" to 20, "30 min" to 30, "45 min" to 45, "60 min" to 60, "90 min" to 90), 0) { a.model.buzz(); t.start(it * 60_000L) }
}
/** Restzeit, die jede Sekunde weiterzählt. */
@Composable
fun remaining(t: Countdown): String {
    var now by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(t) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(((t.end - now) % 1000).let { if (it <= 0) 1000 else it + 5 }) } }
    return Timers.text(t.end - now)
}

private val TITLES = mapOf("modus" to "Modus", "timer" to "Timer", "vibration" to "Ton und Vibration", "auto" to "Automatische Helligkeit", "wach" to "Bildschirmzeit", "licht" to "Taschenlampe", "wecker" to "Wecker und Timer", "drehen" to "Automatisch drehen")
private val HELP = mapOf("foto" to "Schließt die Zentrale und macht ein Bild vom Bildschirm.", "sperren" to "Sperrt das Handy sofort.", "apps" to "Zeigt die zuletzt benutzten Apps.", "aus" to "Öffnet das Menü zum Ausschalten und Neustarten.", "rechner" to "Öffnet den Taschenrechner.", "optionen" to "Öffnet die Einstellungen von Android.")

@Composable
private fun OnOff(on: Boolean, busy: Boolean, onClick: () -> Unit) {
    val d = LocalDesign.current
    val x by animateDpAsState(if (on) 36.dp else 4.dp, label = "")
    val back by animateColorAsState(if (on) Color(d.tint) else Color.White.copy(.2f), label = "")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(.09f)).clickable(enabled = !busy, onClick = onClick).padding(20.dp, 16.dp).semantics { contentDescription = "Umschalten" }, verticalAlignment = Alignment.CenterVertically) {
        Text(if (busy) "Moment …" else if (on) "An" else "Aus", Modifier.weight(1f), fontSize = 20.sp)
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
