@file:OptIn(ExperimentalLayoutApi::class)

package de.tageslicht.launcher

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt

private val TABS = listOf("Hintergrund", "App-Look", "Home", "Sperre", "Lautstärke", "Insel & Leiste", "Modi", "Allgemein")
private val COLORS = listOf(0xFFFFC27D, 0xFFFF8A7A, 0xFFFF6FA5, 0xFFC58BFF, 0xFF7C9BFF, 0xFF5CC8FF, 0xFF4FE0C0, 0xFF8ADB6E, 0xFFF2E27A, 0xFFF4F1EA).map { it.toInt() }

@Composable
fun ColumnScope.Customize(a: MainActivity, onPlace: () -> Unit, close: () -> Unit) {
    var tab by rememberSaveableInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Gestalten", Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Light)
        TextButton(close) { Text("Fertig") }
    }
    Preview(a, tab == 3)
    val tabs = rememberScrollState()
    LaunchedEffect(tab, tabs.maxValue) { if (tabs.maxValue in 1..99_999) tabs.animateScrollTo(tabs.maxValue * tab / (TABS.size - 1)) }
    Row(Modifier.padding(vertical = 14.dp).horizontalScroll(tabs), Arrangement.spacedBy(8.dp)) { TABS.forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
    key(tab) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (tab) { 0 -> Backgrounds(a); 1 -> Looks(a); 2 -> HomeTab(a, onPlace); 3 -> LockTab(a); 4 -> VolumeTab(a); 5 -> IslandTab(a); 6 -> ModeTab(a); else -> General(a, onPlace) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable private fun rememberSaveableInt() = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }

@Composable
private fun Preview(a: MainActivity, lock: Boolean) {
    val m = a.model; val d = m.design
    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(188.dp).clip(RoundedCornerShape(28.dp))) {
        Scene(a, if (lock) d.lock else d.home, Modifier.fillMaxSize())
        if (lock) Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ClockText(a.now, d.lockFont, (d.lockClockSize * .65f).toInt())
            LockCards(m, 80, false, a.now, Modifier.padding(top = 8.dp))
        } else Column(Modifier.fillMaxSize().padding(16.dp, 8.dp), Arrangement.SpaceBetween) {
            ClockText(a.now, d.font, (d.clockSize * .65f).toInt(), if (d.clockCenter) Modifier.align(Alignment.CenterHorizontally) else Modifier)
            Row(Modifier.fillMaxWidth().card(24.dp).padding(vertical = 10.dp)) { for (i in 4..7) Box(Modifier.weight(1f), Alignment.Center) { m.slotApp(i)?.let { AppFace(it) } } }
        }
    }
}

/** Kleine Szene für Vorschau und Auswahl. Steht still. */
@Composable
private fun Scene(a: MainActivity, b: Backdrop, modifier: Modifier) = AndroidView({ SceneView(it) }, modifier, update = { v -> v.lat = a.model.lat; v.lon = a.model.lon; v.turn = a.model.photoTurn(b); v.backdrop = b })

@Composable
private fun Backgrounds(a: MainActivity) {
    val m = a.model
    var lock by remember { mutableStateOf(false) }
    val b = m.backdrop(lock)
    fun set(k: String, v: Any) = m.changeBackdrop(lock, k, v)
    Choice(listOf("home" to "Homescreen", "lock" to "Sperrbildschirm"), if (lock) "lock" else "home") { lock = it == "lock" }
    FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), maxItemsInEachRow = 3) {
        for ((k, name) in SceneView.KINDS) {
            val on = b.kind == k
            Column(Modifier.weight(1f).semantics { selected = on }.clickable { if (k == "fotos" && b.photos.isEmpty()) a.choosePhotos(lock) else set("kind", k) }, horizontalAlignment = Alignment.CenterHorizontally) {
                val shape = RoundedCornerShape(18.dp)
                Box(Modifier.fillMaxWidth().height(150.dp).clip(shape).background(Color.White.copy(.08f)).border(if (on) 2.5.dp else 1.dp, if (on) Color(m.design.tint) else Color.White.copy(.2f), shape), Alignment.Center) {
                    if (k == "fotos" && b.photos.isEmpty()) Text("+", fontSize = 34.sp, fontWeight = FontWeight.Light) else Scene(a, b.with("kind", k), Modifier.fillMaxSize())
                }
                Text(name, Modifier.padding(top = 5.dp), fontSize = 13.sp, maxLines = 1)
            }
        }
        repeat((3 - SceneView.KINDS.size % 3) % 3) { Spacer(Modifier.weight(1f)) }
    }
    when (b.kind) {
        "verlauf" -> { Head("Erste Farbe"); ColorPick(b.c1) { set("c1", it) }; Head("Zweite Farbe"); ColorPick(b.c2) { set("c2", it) } }
        "fotos" -> {
            Head("Deine Fotos")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                for (p in b.photos) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Scene(a, Backdrop(org.json.JSONObject()).with("kind", "fotos").with("photos", listOf(p)).with("dim", 0.0), Modifier.size(72.dp, 110.dp).clip(RoundedCornerShape(14.dp)))
                    TextButton({ m.removePhoto(lock, p) }) { Text("Entfernen", fontSize = 12.sp) }
                }
            }
            Pill("Fotos hinzufügen", Modifier.fillMaxWidth()) { a.choosePhotos(lock) }
            Head("Foto wechseln")
            Choice(listOf("oeffnen" to "Bei jedem Sperren", "stunde" to "Jede Stunde", "tag" to "Jeden Tag"), b.every) { set("every", it) }
            Head("Abdunkeln")
            Slide(b.dim, 0f..0.7f) { set("dim", it.toDouble()) }
        }
        "nordlicht", "weltall" -> {}
        else -> { Head("Tageszeit"); Choice(listOf("-1" to "Echt", "7" to "Morgen", "13" to "Tag", "19" to "Abendrot", "23" to "Nacht"), b.mood.toString()) { set("mood", it.toInt()) } }
    }
    Spacer(Modifier.height(16.dp))
    Head("Wetter im Hintergrund")
    Choice(listOf("echt" to "Echt", "aus" to "Aus", "wolken" to "Wolken", "regen" to "Regen", "schnee" to "Schnee", "nebel" to "Nebel", "gewitter" to "Gewitter"), m.design.sky) { m.change("sky", it) }
    if (m.design.sky == "echt" && m.place == null) Text("Für das echte Wetter unter „Allgemein“ deinen Ort eintragen.", Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    Head("Jahreszeit")
    Choice(Life.PICKS, m.design.season) { m.change("season", it) }
    Text(if (m.design.season == "silvester") "Feuerwerk gibt es nur im Dunkeln, deshalb ist es jetzt immer Nacht." else "Schnee auf den Dächern, Blüten, Glühwürmchen oder Herbstblätter. Bei „Echt“ gibt es in der Silvesternacht von 0 bis 4 Uhr Feuerwerk.", Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    Head("Leben")
    Toggle("Züge, Flugzeuge und Vögel", null, m.design.alive) { m.change("alive", it) }
    Toggle("Fenster tanzen zur Musik", "In der Stadt, solange etwas läuft", m.design.cityBeat) { m.change("cityBeat", it) }
    if (m.design.cityBeat) SoundAccess(a)
    Toggle("Akku als Stadt", "Je leerer der Akku, desto mehr Fenster gehen nachts aus", m.design.cityPower) { m.change("cityPower", it) }
    Spacer(Modifier.height(16.dp))
    Pill(if (lock) "Auch für den Homescreen nehmen" else "Auch für den Sperrbildschirm nehmen", Modifier.fillMaxWidth()) { m.change(if (lock) "home" else "lock", b); m.toast("Übernommen") }
}

@Composable
private fun Looks(a: MainActivity) {
    val m = a.model; val d = m.design
    Text("Der Look gilt für Symbole, Widgets, Menüs, Sperrbildschirm und Lautstärke.", color = Soft, fontSize = 14.sp)
    val sample = remember(m.apps) { (4..7).firstNotNullOfOrNull { m.slotApp(it) } ?: m.apps.firstOrNull() }
    val drawable = remember(sample) { sample?.let { m.drawable(it) } }
    FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(12.dp), maxItemsInEachRow = 4) {
        for ((k, name) in IconStudio.LOOKS) {
            val on = d.look == k
            val pic = remember(drawable, d.tint, d.shape) { if (k == "text" || drawable == null) null else IconStudio.render(drawable, k, d.tint, d.shape, 150).asImageBitmap() }
            val shape = RoundedCornerShape(18.dp)
            Column(Modifier.weight(1f).semantics { selected = on }.clip(shape).border(if (on) 2.dp else 1.dp, if (on) Color(d.tint) else Color.White.copy(.12f), shape).background(Color.White.copy(.05f)).clickable { m.change("look", k) }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(52.dp), Alignment.Center) { if (pic != null) Image(pic, null, Modifier.fillMaxSize()) else Text("Aa", fontSize = 24.sp, fontWeight = FontWeight.Light) }
                Text(name, Modifier.padding(top = 5.dp), fontSize = 11.sp, maxLines = 1, softWrap = false)
            }
        }
        repeat((4 - IconStudio.LOOKS.size % 4) % 4) { Spacer(Modifier.weight(1f)) }
    }
    Head("Farbe"); ColorPick(d.tint) { m.change("tint", it) }
    Head("Form"); Choice(listOf("weich" to "Weich", "rund" to "Rund", "eckig" to "Eckig", "tropfen" to "Tropfen"), d.shape) { m.change("shape", it) }
    Head("Symbolgröße"); Slide(d.iconSize.toFloat(), 44f..68f) { m.change("iconSize", it.roundToInt()) }
    Toggle("App-Namen zeigen", null, d.labels) { m.change("labels", it) }
}

@Composable
private fun HomeTab(a: MainActivity, onPlace: () -> Unit) {
    val m = a.model; val d = m.design
    Head("Schrift der Uhr"); Choice(FONTS, d.font) { m.change("font", it) }
    Head("Größe der Uhr"); Slide(d.clockSize.toFloat(), 48f..110f) { m.change("clockSize", it.roundToInt()) }
    Toggle("Uhr einfärben", "Gilt auch für den Sperrbildschirm", d.clockTint) { m.change("clockTint", it) }
    Toggle("Uhr mittig", null, d.clockCenter) { m.change("clockCenter", it) }
    Head("App-Reihen über der Leiste"); Choice(listOf("1" to "Eine", "2" to "Zwei", "3" to "Drei"), d.rows.toString()) { m.change("rows", it.toInt()) }
    Head("Widgets")
    Toggle("Wetter", m.place ?: "Noch kein Ort eingetragen", d.weather) { m.change("weather", it); if (it && m.place == null) onPlace() }
    Toggle("Nächster Termin", null, d.event) { m.change("event", it) }
    Toggle("Musik immer zeigen", "Sonst nur, wenn die Insel aus ist", d.music) { m.change("music", it) }
    NoteAccess(a)
    Text("Weitere Widgets: Homescreen zur Seite wischen.", Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
}

@Composable
private fun LockTab(a: MainActivity) {
    val m = a.model; val d = m.design
    val overlay = remember(a.checks) { Settings.canDrawOverlays(a) }
    Toggle("Eigener Sperrbildschirm", "Liegt vor der Sperre von Android. PIN und Fingerabdruck bleiben wie gewohnt.", d.lockOn) {
        m.change("lockOn", it); a.syncLock()
        if (it && !overlay) a.askOverlay()
    }
    if (d.lockOn && !overlay) Allow("„Über anderen Apps einblenden“ erlauben, sonst kann er nicht erscheinen") { a.askOverlay() }
    Head("Schrift der Uhr"); Choice(FONTS, d.lockFont) { m.change("lockFont", it) }
    Head("Größe der Uhr"); Slide(d.lockClockSize.toFloat(), 60f..130f) { m.change("lockClockSize", it.roundToInt()) }
    Head("Anzeigen")
    Toggle("Akku", null, d.lockBattery) { m.change("lockBattery", it) }
    Toggle("Wetter", null, d.lockWeather) { m.change("lockWeather", it) }
    Toggle("Nächster Termin", "Ist auch gesperrt lesbar", d.lockEvent) { m.change("lockEvent", it) }
    Toggle("Musik", null, d.lockMusic) { m.change("lockMusic", it) }
    Toggle("Mitteilungen", null, d.lockNotes) { m.change("lockNotes", it) }
    if (d.lockNotes) Toggle("Inhalt der Mitteilungen", "Ist auch gesperrt lesbar", d.lockNoteText) { m.change("lockNoteText", it) }
    Toggle("Taschenlampe und Kamera", null, d.lockButtons) { m.change("lockButtons", it) }
    if (d.panel) Toggle("Zentrale", "Nach unten wischen öffnet Schalter und Regler", d.lockPanel) { m.change("lockPanel", it) }
    if (d.lockMusic || d.lockNotes) NoteAccess(a)
    Spacer(Modifier.height(12.dp))
    Pill("Sperrbildschirm ansehen", Modifier.fillMaxWidth()) { a.startActivity(Intent(a, LockActivity::class.java)) }
    Spacer(Modifier.height(10.dp))
    Pill("Bild auch in Androids Sperre setzen", Modifier.fillMaxWidth()) { a.setSystemLockImage() }
}

@Composable
private fun VolumeTab(a: MainActivity) {
    val m = a.model; val d = m.design
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((k, name) in listOf("pille" to "Pille", "welle" to "Welle", "linie" to "Linie", "punkte" to "Punkte")) {
            val on = d.volume == k
            val shape = RoundedCornerShape(18.dp)
            Column(Modifier.weight(1f).semantics { selected = on }.clip(shape).border(if (on) 2.dp else 1.dp, if (on) Color(d.tint) else Color.White.copy(.12f), shape).background(Color.White.copy(.05f)).clickable { m.change("volume", k); a.placeVolume() }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AndroidView({ VolumeView(it).apply { showPreview() } }, Modifier.size(60.dp, 170.dp), update = { it.design = d.with("volume", k) })
                Text(name, fontSize = 13.sp)
            }
        }
    }
    Head("Skin")
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), maxItemsInEachRow = 5) {
        for ((k, name) in Materials.SKINS) {
            val on = d.volumeSkin == k
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.weight(1f).semantics { selected = on }.clip(shape).border(if (on) 2.dp else 1.dp, if (on) Color(d.tint) else Color.White.copy(.12f), shape).background(Color.White.copy(.05f)).clickable { m.change("volumeSkin", k); a.placeVolume() }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AndroidView({ VolumeView(it).apply { still = true; showPreview() } }, Modifier.size(58.dp, 108.dp), update = { it.design = d.with("volumeSkin", k) })
                Text(name, fontSize = 10.sp, maxLines = 1, softWrap = false)
            }
        }
        repeat((5 - Materials.SKINS.size % 5) % 5) { Spacer(Modifier.weight(1f)) }
    }
    if (d.volume == "welle") {
        Toggle("Welle tanzt zur Musik", "Zeigt die Form des Tons, der gerade läuft", d.waveAudio) { m.change("waveAudio", it) }
        if (d.waveAudio) SoundAccess(a)
    }
    Head("Seite"); Choice(listOf("r" to "Rechts", "l" to "Links"), if (d.volumeLeft) "l" else "r") { m.change("volumeLeft", it == "l"); a.placeVolume() }
    Spacer(Modifier.height(12.dp))
    Pill("Ausprobieren", Modifier.fillMaxWidth()) { a.placeVolume(); a.volume.show() }
    val on = remember(a.checks) { VolumeKeys.allowed(a) }
    Head("In allen Apps")
    if (on) Text("Aktiv. Deine Leiste erscheint überall.", color = Soft)
    else HelpAccess(a, "Bisher erscheint die Leiste nur im Launcher und auf dem Sperrbildschirm.")
}

@Composable
private fun IslandTab(a: MainActivity) {
    val m = a.model; val d = m.design
    val on = remember(a.checks) { VolumeKeys.allowed(a) }
    if (!on) HelpAccess(a, "Die Insel schwebt über allen Apps.")
    Toggle("Insel an der Frontkamera", "Musik, Anrufe und neue Mitteilungen. Erscheint klein. Antippen klappt sie auf: ganze Nachricht, Anruf- oder Musikmenü. Zur Seite wischen versteckt sie, ein Tipp auf die Kamera holt sie zurück. Lange drücken öffnet die Musik-App. Ist die App selbst offen, etwa bei einem Video, bleibt die Insel weg.", d.island) { m.change("island", it) }
    if (d.island) {
        Toggle("Im App-Look", "Statt Schwarz, sobald sie groß ist", d.islandLook) { m.change("islandLook", it) }
        IsleShape(a, on)
        SoundAccess(a)
        if (on && !remember(a.checks) { Settings.canDrawOverlays(a) }) Allow("„Über anderen Apps einblenden“ erlauben, damit die Insel bei Videos und Spielen im Vollbild verschwindet") { a.askOverlay() }
    }
    Head("Zentrale beim Herunterwischen")
    Toggle("Eigene Zentrale", "Schalter, Regler, Musik und Mitteilungen im eigenen Design", d.panel) { m.change("panel", it) }
    if (d.panel) {
        Toggle("In allen Apps", "Vom oberen Rand herunterwischen, auch in Spielen und Videos im Vollbild. Androids Leiste erreichst du unten in der Zentrale.", d.panelAll) { m.change("panelAll", it) }
        Pill("Zentrale ansehen", Modifier.fillMaxWidth()) { PanelActivity.show(a) }
    }
    NoteAccess(a)
    Head("App-Liste"); Toggle("Vibration pro Buchstabe", null, d.buzz) { m.change("buzz", it); m.buzz() }
}

/** Sagt, was gerade frei ist oder als Nächstes kommt. */
private fun freeText(m: Model): String {
    if (m.design.land.isEmpty()) return "Wähle dein Bundesland"
    val today = Modes.day(java.util.Calendar.getInstance())
    fun nice(s: String) = s.substring(8).trimStart('0') + "." + s.substring(5, 7).trimStart('0') + "."
    // Von mehreren zählt das längste, sonst stünde Neujahr vor den Weihnachtsferien.
    val now = m.free.filter { today >= it.from && today <= it.to }.maxByOrNull { it.to }
    if (now != null) return "Gerade frei: " + now.name + (if (now.from == now.to) "" else " bis " + nice(now.to))
    val next = m.free.firstOrNull { it.from > today } ?: return "Termine werden geladen, dafür braucht es Internet"
    return "Als Nächstes: " + next.name + " ab " + nice(next.from)
}

@Composable
private fun ModeTab(a: MainActivity) {
    val m = a.model; val d = m.design
    Text("Jeder Modus hat eigene Apps auf dem Homescreen und eigene Hintergründe. Wähle einen aus und richte ihn dann ganz normal ein.", color = Soft, fontSize = 14.sp)
    Spacer(Modifier.height(12.dp))
    Choice(Modes.ALL, m.mode) { m.changeMode(it) }
    Text("Schneller geht es in der Zentrale mit dem Button „Modus“.", Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    val policy = remember(a.checks) { a.getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted }
    for ((k, name) in Modes.ALL.drop(1)) {
        Head(name)
        Toggle("Von selbst wechseln", if (k == "schule") "Montag bis Freitag" else "Jeden Tag", Modes.auto(d, k)) { m.changeModeTime("auto_" + k, it) }
        if (Modes.auto(d, k)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((word, key, at) in listOf(Triple("Von ", "von_", Modes.from(d, k)), Triple("Bis ", "bis_", Modes.to(d, k))))
                Chip(word + "%d:%02d".format(at / 60, at % 60), false) { android.app.TimePickerDialog(a, { _, h, min -> m.changeModeTime(key + k, h * 60 + min) }, at / 60, at % 60, true).show() }
        }
        if (k == "schule" && Modes.auto(d, k)) {
            Toggle("In den Ferien und an Feiertagen aus", if (d.schoolFree) freeText(m) else null, d.schoolFree) { m.changeModeTime("schoolFree", it) }
            if (d.schoolFree) Chip("Bundesland: " + (Modes.LANDS.find { it.first == d.land }?.second ?: "auswählen"), d.land.isEmpty()) {
                android.app.AlertDialog.Builder(a).setTitle("Bundesland").setItems(Modes.LANDS.map { it.second }.toTypedArray()) { _, i -> m.changeLand(Modes.LANDS[i].first) }.show()
            }
        }
        Toggle("Dabei „Nicht stören“", null, d.modeQuiet(k)) { m.change("still_" + k, it) }
        if (d.modeQuiet(k) && !policy) Allow("Zugriff auf „Nicht stören“ erlauben") { a.open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
    }
}

/** Position, Maße und Verhalten der Insel. Beim Schieben zeigt die echte Insel oben die gewählte Situation. */
@Composable
private fun IsleShape(a: MainActivity, live: Boolean) {
    val m = a.model; val d = m.design
    var s by remember { mutableStateOf("ruhe") }
    fun small() = when (s) { "musik" -> Isle.MUSIK; "anruf" -> Isle.ANRUF; "hinweis" -> Isle.HINWEIS_KLEIN; "timer" -> Isle.TIMER; "geraet" -> Isle.GERAET; else -> if (d.isle("ruhe") == "punkt") Isle.PUNKT else Isle.RUHE }
    fun large() = when (s) { "musik" -> Isle.MUSIK_GROSS; "anruf" -> Isle.ANRUF_GROSS; "timer" -> Isle.TIMER_GROSS; else -> Isle.HINWEIS }
    var stamp by remember { mutableIntStateOf(0) }
    fun show(i: Isle) { m.islePreview = i; stamp++ }
    // Die Vorschau verschwindet nach kurzer Zeit und beim Verlassen der Seite.
    LaunchedEffect(stamp) { if (stamp > 0) { kotlinx.coroutines.delay(5000); m.islePreview = null } }
    DisposableEffect(Unit) { onDispose { m.islePreview = null } }
    if (live) Text("Beim Einstellen siehst du oben sofort die echte Insel.", Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    Head("Position der Insel")
    Live("Links – rechts", d.isleX, -170f..170f) { m.change("isleX", it.roundToInt()); show(small()) }
    Live("Oben – unten", d.isleY, -20f..140f) { m.change("isleY", it.roundToInt()); show(small()) }
    Head("Verhalten und Größe je Situation")
    Choice(listOf("ruhe" to "Ruhe", "musik" to "Musik", "anruf" to "Anruf", "hinweis" to "Mitteilung", "timer" to "Timer", "geraet" to "Laden & Kopfhörer"), s) { s = it; show(small()) }
    Spacer(Modifier.height(12.dp))
    Choice(when (s) {
        "ruhe" -> listOf("klein" to "Zeigen", "punkt" to "Nur Punkt", "aus" to "Unsichtbar")
        "musik" -> listOf("klein" to "Klein", "gross" to "Neues Lied groß", "aus" to "Aus")
        "timer", "geraet" -> listOf("klein" to "Zeigen", "aus" to "Aus")
        else -> listOf("klein" to "Klein", "gross" to "Groß", "aus" to "Aus")
    }, d.isle(s)) { m.change("isle_" + s, it); show(if (it == "gross") large() else if (it == "punkt") Isle.PUNKT else if (it == "aus") Isle.WEG else if (s == "ruhe") Isle.RUHE else small()) }
    Spacer(Modifier.height(8.dp))
    if (s == "ruhe" && d.isle(s) == "aus") Text("Läuft nichts, siehst du keine Insel. Tippe auf die Kamera, um die Musik zurückzuholen.", color = Soft, fontSize = 14.sp)
    if (s != "ruhe" || d.isle(s) == "klein") Live("Breite", d.isleSize("W", s), .55f..2.1f) { m.change("isleW_" + s, it.toDouble()); show(small()) }
    if (s != "ruhe" || d.isle(s) != "aus") Live("Höhe", d.isleSize("H", s), .65f..1.6f) { m.change("isleH_" + s, it.toDouble()); show(small()) }
    if (s != "ruhe" && s != "geraet") Live("Breite, wenn groß", d.isleSize("B", s), .65f..1f) { m.change("isleB_" + s, it.toDouble()); show(large()) }
    if (s == "hinweis") { Toggle("Auch bei „Nicht stören“", "Lautlos, nur in der Insel zu sehen", d.popQuiet) { m.change("popQuiet", it) }; Head("So lange bleibt sie stehen"); Choice(listOf("3" to "3 Sekunden", "5" to "5 Sekunden", "8" to "8 Sekunden"), d.isleStay.toString()) { m.change("isleStay", it.toInt()) } }
    Spacer(Modifier.height(10.dp))
    Pill("Insel zurücksetzen", Modifier.fillMaxWidth()) { m.resetIsle(); show(Isle.RUHE) }
}

/** Regler, der schon beim Schieben wirkt. */
@Composable
private fun Live(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.width(112.dp), fontSize = 14.sp)
    Slider(value.coerceIn(range), set, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = range)
}

@Composable
private fun HelpAccess(a: MainActivity, why: String) {
    Text(why + " Für alle Apps braucht Tageslicht die Bedienungshilfe. Sie bekommt die Lautstärketasten und erfährt, welche App gerade vorn ist. Den Bildschirm liest sie nur, wenn du in der Zentrale WLAN, Daten, Bluetooth oder Ähnliches umschaltest, und dann nur die Einstellungen von Android.", color = Soft, fontSize = 14.sp)
    Allow("Bedienungshilfe einschalten") { a.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
}

@Composable
private fun SoundAccess(a: MainActivity) {
    val on = remember(a.checks) { AudioWave.allowed(a) }
    if (!on) Allow("Ton mitlesen, damit sich alles echt zur Musik bewegt. Android nennt das Mikrofon, aufgenommen wird nichts.") { a.askSound() }
}

@Composable
private fun General(a: MainActivity, onPlace: () -> Unit) {
    val m = a.model
    Line("Als Standard-Launcher festlegen", "Dann führt die Home-Taste hierher", { a.askDefault() })
    Line("Ort für Wetter und Sonnenstand", m.place ?: "Nicht eingetragen", onPlace)
    Toggle("Akku sparen", "Der Hintergrund steht still", m.saving) { m.changeSaving(it) }
    // Erscheint nur, wenn die Erlaubnis am Computer erteilt wurde.
    if (remember(a.checks) { Debugging.allowed(a) }) Toggle("Debugging über WLAN anlassen", "Schaltet es in diesem WLAN immer wieder ein, in anderen nie. Nur gekoppelte Computer kommen drauf.", m.design.adbHome.isNotEmpty()) { on ->
        val here = if (on) Debugging.home(a) else ""
        if (here == null) m.toast("Bitte zuerst mit dem WLAN zu Hause verbinden")
        else { m.change("adbHome", here); Debugging.set(a, on); if (on && VolumeKeys.live == null) m.toast("Dafür muss die Bedienungshilfe an sein") }
    }
    Text("Wenn sich ein Schalter in Android nicht einschalten lässt: App-Info von Tageslicht öffnen, oben rechts auf die drei Punkte tippen und „Eingeschränkte Einstellungen zulassen“ wählen.", Modifier.padding(vertical = 12.dp), color = Soft, fontSize = 14.sp)
    Pill("App-Info öffnen", Modifier.fillMaxWidth()) { a.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null))) }
    Text("Wetterdaten: Open-Meteo.com", Modifier.padding(top = 16.dp), color = Soft, fontSize = 13.sp)
}

@Composable
private fun NoteAccess(a: MainActivity) {
    val on = remember(a.checks) { NoteService.allowed(a) }
    if (!on) Allow("Mitteilungszugriff erlauben, damit Musik und Mitteilungen erscheinen") { a.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
}

@Composable private fun Allow(text: String, onClick: () -> Unit) = Row(Modifier.padding(vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(LocalDesign.current.tint).copy(.2f)).clickable(onClick = onClick).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), fontSize = 14.sp); Text("Öffnen", Modifier.padding(start = 12.dp), color = Color(LocalDesign.current.tint), fontWeight = FontWeight.Medium)
}

@Composable private fun Head(t: String) = Text(t, Modifier.padding(top = 20.dp, bottom = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium)

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val t = LocalDesign.current.tint
    Box(Modifier.semantics { selected = on }.heightIn(min = 40.dp).clip(CircleShape).background(if (on) Color(t) else Color.White.copy(.1f)).clickable(onClick = onClick).padding(horizontal = 16.dp), Alignment.Center) {
        Text(text, color = if (on && android.graphics.Color.luminance(t) > .3f) Color(0xFF1B1E2B) else Color.White, fontSize = 15.sp, maxLines = 1)
    }
}
@Composable private fun Choice(options: List<Pair<String, String>>, value: String, pick: (String) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, n) in options) Chip(n, k == value) { pick(k) } }

@Composable
private fun Toggle(title: String, sub: String?, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, fontSize = 17.sp); if (sub != null) Text(sub, fontSize = 13.sp, color = Soft) }
    Switch(on, set)
}

/** Speichert erst beim Loslassen, sonst würde bei jedem Pixel alles neu gezeichnet. */
@Composable
private fun Slide(value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Slider(v, { v = it }, valueRange = range, onValueChangeFinished = { set(v) })
}

@Composable
private fun ColorPick(value: Int, set: (Int) -> Unit) {
    val hsv = remember(value) { FloatArray(3).also { android.graphics.Color.colorToHSV(value, it) } }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (c in COLORS) Box(Modifier.size(40.dp).clip(CircleShape).background(Color(c)).border(if (c == value) 3.dp else 0.dp, if (c == value) Color.White else Color.Transparent, CircleShape).clickable { set(c) }.semantics { contentDescription = "Farbe " + String.format("#%06X", c and 0xFFFFFF); selected = c == value })
    }
    Track(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360, .7f, 1f) }), hsv[0] / 360f, "Farbton") { set(android.graphics.Color.HSVToColor(floatArrayOf(it * 359f, hsv[1].coerceAtLeast(.45f), hsv[2].coerceAtLeast(.35f)))) }
    Track(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hsv[0], 1f, 1f))), hsv[1], "Sättigung") { set(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], it, hsv[2]))) }
    Track(Brush.horizontalGradient(listOf(Color.Black, Color.hsv(hsv[0], hsv[1], 1f))), hsv[2], "Helligkeit") { set(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], it.coerceAtLeast(.06f)))) }
}

@Composable
private fun Track(brush: Brush, value: Float, label: String, set: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Box(Modifier.fillMaxWidth().height(44.dp), Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(12.dp).clip(CircleShape).background(brush))
        Slider(v, { v = it }, Modifier.semantics { contentDescription = label }, onValueChangeFinished = { set(v) }, colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
    }
}
