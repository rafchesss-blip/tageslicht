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

private val TABS get() = listOf(tr("Hintergrund", "Background"), tr("App-Look", "App look"), "Home", tr("Sperre", "Lock"), tr("Lautstärke", "Volume"), tr("Insel & Leiste", "Island & panel"), tr("Modi", "Modes"), tr("Allgemein", "General"))
private val COLORS = listOf(0xFFFFC27D, 0xFFFF8A7A, 0xFFFF6FA5, 0xFFC58BFF, 0xFF7C9BFF, 0xFF5CC8FF, 0xFF4FE0C0, 0xFF8ADB6E, 0xFFF2E27A, 0xFFF4F1EA).map { it.toInt() }

@Composable
fun ColumnScope.Customize(a: MainActivity, onPlace: () -> Unit, close: () -> Unit) {
    var tab by rememberSaveableInt()
    LaunchedEffect(a.openTab) { a.openTab?.let { tab = it } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Gestalten", "Customize"), Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Light)
        TextButton(close) { Text(tr("Fertig", "Done")) }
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
            Row(Modifier.fillMaxWidth().card(24.dp).padding(vertical = 10.dp)) { for (i in 4..7) Box(Modifier.weight(1f), Alignment.Center) { m.slotApp(i)?.let { AppFace(it) } ?: m.slotFolder(i)?.let { FolderFace(m, it) } } }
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
    Choice(listOf("home" to tr("Homescreen", "Home screen"), "lock" to tr("Sperrbildschirm", "Lock screen")), if (lock) "lock" else "home") { lock = it == "lock" }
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
        "verlauf" -> { Head(tr("Erste Farbe", "First color")); ColorPick(b.c1) { set("c1", it) }; Head(tr("Zweite Farbe", "Second color")); ColorPick(b.c2) { set("c2", it) } }
        "fotos" -> {
            Head(tr("Deine Fotos", "Your photos"))
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                for (p in b.photos) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Scene(a, Backdrop(org.json.JSONObject()).with("kind", "fotos").with("photos", listOf(p)).with("dim", 0.0), Modifier.size(72.dp, 110.dp).clip(RoundedCornerShape(14.dp)))
                    TextButton({ m.removePhoto(lock, p) }) { Text(tr("Entfernen", "Remove"), fontSize = 12.sp) }
                }
            }
            Pill(tr("Fotos hinzufügen", "Add photos"), Modifier.fillMaxWidth()) { a.choosePhotos(lock) }
            Head(tr("Foto wechseln", "Change photo"))
            Choice(listOf("oeffnen" to tr("Bei jedem Sperren", "Every time you lock"), "stunde" to tr("Jede Stunde", "Every hour"), "tag" to tr("Jeden Tag", "Every day")), b.every) { set("every", it) }
            Head(tr("Abdunkeln", "Dim"))
            Slide(b.dim, 0f..0.7f) { set("dim", it.toDouble()) }
        }
        "nordlicht", "weltall" -> {}
        else -> { Head(tr("Tageszeit", "Time of day")); Choice(listOf("-1" to tr("Echt", "Real"), "7" to tr("Morgen", "Morning"), "13" to tr("Tag", "Day"), "19" to tr("Abendrot", "Sunset"), "23" to tr("Nacht", "Night")), b.mood.toString()) { set("mood", it.toInt()) } }
    }
    Spacer(Modifier.height(16.dp))
    Head(tr("Wetter im Hintergrund", "Weather in the background"))
    Choice(listOf("echt" to tr("Echt", "Real"), "aus" to tr("Aus", "Off"), "wolken" to tr("Wolken", "Clouds"), "regen" to tr("Regen", "Rain"), "schnee" to tr("Schnee", "Snow"), "nebel" to tr("Nebel", "Fog"), "gewitter" to tr("Gewitter", "Thunderstorm")), m.design.sky) { m.change("sky", it) }
    if (m.design.sky == "echt" && m.place == null) Text(tr("Für das echte Wetter unter „Allgemein“ deinen Ort eintragen.", "For the real weather, enter your location under “General”."), Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    Head(tr("Jahreszeit", "Season"))
    Choice(Life.PICKS, m.design.season) { m.change("season", it) }
    Text(if (m.design.season == "silvester") tr("Feuerwerk gibt es nur im Dunkeln, deshalb ist es jetzt immer Nacht.", "Fireworks only happen in the dark, so it is always night now.") else tr("Schnee auf den Dächern, Blüten, Glühwürmchen oder Herbstblätter. Bei „Echt“ gibt es in der Silvesternacht von 0 bis 4 Uhr Feuerwerk.", "Snow on the roofs, blossoms, fireflies or autumn leaves. With “Real” there are fireworks on New Year's night from midnight to 4 am."), Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    Head(tr("Leben", "Life"))
    Toggle(tr("Züge, Flugzeuge und Vögel", "Trains, planes and birds"), null, m.design.alive) { m.change("alive", it) }
    Toggle(tr("Fenster tanzen zur Musik", "Windows dance to the music"), tr("In der Stadt, solange etwas läuft", "In the city, while something is playing"), m.design.cityBeat) { m.change("cityBeat", it) }
    if (m.design.cityBeat) SoundAccess(a)
    Toggle(tr("Akku als Stadt", "Battery as a city"), tr("Je leerer der Akku, desto mehr Fenster gehen nachts aus", "The lower the battery, the more windows go dark at night"), m.design.cityPower) { m.change("cityPower", it) }
    Toggle(tr("Mitteilungen als Fenster", "Notifications as windows"), tr("Für jede ungelesene Nachricht leuchtet ein Fenster in der Farbe der App", "For every unread message a window glows in the color of the app"), m.design.cityNotes) { m.change("cityNotes", it) }
    if (m.design.cityNotes) NoteAccess(a)
    val age = m.cityDays(a.now)
    val coming = Life.STEPS.firstOrNull { it.first > age }
    Toggle(tr("Die Stadt wächst mit", "The city grows with you"), if (!m.design.cityGrow) tr("Aus: Sie ist sofort fertig", "Off: it is finished right away") else tr("Ein ganzes Jahr lang. Tag ${age + 1}, Häuser: ${a.city.houses(m.cityAge(a.now))}, Baustellen: ${a.city.sites(m.cityAge(a.now))}. ", "For a whole year. Day ${age + 1}, houses: ${a.city.houses(m.cityAge(a.now))}, building sites: ${a.city.sites(m.cityAge(a.now))}. ") + (coming?.let { (if (it.first - age == 1) tr("Morgen kommt ", "Tomorrow: ") else tr("In ${it.first - age} Tagen kommt ", "In ${it.first - age} days: ")) + it.second } ?: tr("Sie ist fertig.", "It is finished.")), m.design.cityGrow) { m.change("cityGrow", it) }
    Toggle(tr("Seltene Momente", "Rare moments"), tr("Sternschnuppen, besonders in den echten Nächten wie im August, ein Regenbogen nach dem Regen und ganz selten Besuch", "Shooting stars, especially on the real nights such as in August, a rainbow after rain and, very rarely, a visitor"), m.design.rare) { m.change("rare", it) }
    if (m.design.rare) {
        Text(tr("Gleich ansehen:", "See one now:"), Modifier.padding(bottom = 6.dp), color = Soft, fontSize = 14.sp)
        Choice(listOf("stern" to tr("Sternschnuppen", "Shooting stars"), "regenbogen" to tr("Regenbogen", "Rainbow"), "ufo" to tr("Besuch", "Visitor")), "") { m.showMoment(it); m.toast(tr("Geh jetzt zum Homescreen, es dauert anderthalb Minuten", "Go to the home screen now, it lasts a minute and a half")) }
    }
    Spacer(Modifier.height(16.dp))
    Pill(if (lock) tr("Auch für den Homescreen nehmen", "Use for the home screen too") else tr("Auch für den Sperrbildschirm nehmen", "Use for the lock screen too"), Modifier.fillMaxWidth()) { m.change(if (lock) "home" else "lock", b); m.toast(tr("Übernommen", "Applied")) }
}

@Composable
private fun Looks(a: MainActivity) {
    val m = a.model; val d = m.design
    Text(tr("Der Look gilt für Symbole, Widgets, Menüs, Sperrbildschirm und Lautstärke.", "The look applies to icons, widgets, menus, lock screen and volume."), color = Soft, fontSize = 14.sp)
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
    Head(tr("Farbe", "Color")); ColorPick(d.tint) { m.change("tint", it) }
    Head(tr("Form", "Shape")); Choice(listOf("weich" to tr("Weich", "Soft"), "rund" to tr("Rund", "Round"), "eckig" to tr("Eckig", "Square"), "tropfen" to tr("Tropfen", "Drop")), d.shape) { m.change("shape", it) }
    Head(tr("Symbolgröße", "Icon size")); Slide(d.iconSize.toFloat(), 44f..68f) { m.change("iconSize", it.roundToInt()) }
    Toggle(tr("App-Namen zeigen", "Show app names"), null, d.labels) { m.change("labels", it) }
}

@Composable
private fun HomeTab(a: MainActivity, onPlace: () -> Unit) {
    val m = a.model; val d = m.design
    Head(tr("Schrift der Uhr", "Clock font")); Choice(FONTS, d.font) { m.change("font", it) }
    Head(tr("Größe der Uhr", "Clock size")); Slide(d.clockSize.toFloat(), 48f..110f) { m.change("clockSize", it.roundToInt()) }
    Toggle(tr("Uhr einfärben", "Tint the clock"), tr("Gilt auch für den Sperrbildschirm", "Applies to the lock screen too"), d.clockTint) { m.change("clockTint", it) }
    Toggle(tr("Uhr mittig", "Center the clock"), null, d.clockCenter) { m.change("clockCenter", it) }
    Head(tr("App-Reihen über der Leiste", "App rows above the dock")); Choice(listOf("1" to tr("Eine", "One"), "2" to tr("Zwei", "Two"), "3" to tr("Drei", "Three")), d.rows.toString()) { m.change("rows", it.toInt()) }
    Head(tr("Gesten und Suche", "Gestures and search"))
    Toggle(tr("Doppelt tippen sperrt", "Double tap to lock"), tr("Auf eine freie Stelle, braucht die Bedienungshilfe", "On an empty spot, needs the accessibility service"), d.tapLock) { m.change("tapLock", it) }
    Toggle(tr("Kontakte in der Suche", "Contacts in search"), tr("Bleibt auf dem Handy", "Stays on the phone"), d.searchPeople) { m.change("searchPeople", it); if (it && a.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) a.askContacts() }
    Head("Widgets")
    Toggle(tr("Wetter", "Weather"), m.place ?: tr("Noch kein Ort eingetragen", "No location entered yet"), d.weather) { m.change("weather", it); if (it && m.place == null) onPlace() }
    Toggle(tr("Nächster Termin", "Next event"), null, d.event) { m.change("event", it) }
    Toggle(tr("Musik immer zeigen", "Always show music"), tr("Sonst nur, wenn die Insel aus ist", "Otherwise only when the island is off"), d.music) { m.change("music", it) }
    NoteAccess(a)
    Text(tr("Weitere Widgets: Homescreen zur Seite wischen.", "More widgets: swipe the home screen sideways."), Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
}

@Composable
private fun LockTab(a: MainActivity) {
    val m = a.model; val d = m.design
    val overlay = remember(a.checks) { Settings.canDrawOverlays(a) }
    Toggle(tr("Eigener Sperrbildschirm", "Custom lock screen"), tr("Liegt vor der Sperre von Android. PIN und Fingerabdruck bleiben wie gewohnt.", "Sits in front of Android's own lock. PIN and fingerprint keep working as usual."), d.lockOn) {
        m.change("lockOn", it); a.syncLock()
        if (it && !overlay) a.askOverlay()
    }
    if (d.lockOn && !overlay) Allow(tr("„Über anderen Apps einblenden“ erlauben, sonst kann er nicht erscheinen", "Allow “Display over other apps”, otherwise it cannot appear")) { a.askOverlay() }
    Head(tr("Schrift der Uhr", "Clock font")); Choice(FONTS, d.lockFont) { m.change("lockFont", it) }
    Head(tr("Größe der Uhr", "Clock size")); Slide(d.lockClockSize.toFloat(), 60f..130f) { m.change("lockClockSize", it.roundToInt()) }
    Head(tr("Anzeigen", "Show"))
    Toggle(tr("Akku", "Battery"), null, d.lockBattery) { m.change("lockBattery", it) }
    Toggle(tr("Wetter", "Weather"), null, d.lockWeather) { m.change("lockWeather", it) }
    Toggle(tr("Nächster Termin", "Next event"), tr("Ist auch gesperrt lesbar", "Readable while locked"), d.lockEvent) { m.change("lockEvent", it) }
    Toggle(tr("Musik", "Music"), null, d.lockMusic) { m.change("lockMusic", it) }
    Toggle(tr("Mitteilungen", "Notifications"), null, d.lockNotes) { m.change("lockNotes", it) }
    if (d.lockNotes) Toggle(tr("Inhalt der Mitteilungen", "Notification content"), tr("Ist auch gesperrt lesbar", "Readable while locked"), d.lockNoteText) { m.change("lockNoteText", it) }
    Toggle(tr("Taschenlampe und Kamera", "Flashlight and camera"), null, d.lockButtons) { m.change("lockButtons", it) }
    if (d.panel) Toggle(tr("Zentrale", "Control panel"), tr("Nach unten wischen öffnet Schalter und Regler", "Swiping down opens switches and sliders"), d.lockPanel) { m.change("lockPanel", it) }
    if (d.lockMusic || d.lockNotes) NoteAccess(a)
    Spacer(Modifier.height(12.dp))
    Pill(tr("Sperrbildschirm ansehen", "Preview lock screen"), Modifier.fillMaxWidth()) { a.startActivity(Intent(a, LockActivity::class.java)) }
    Spacer(Modifier.height(10.dp))
    Pill(tr("Bild auch in Androids Sperre setzen", "Set picture on Android's lock screen too"), Modifier.fillMaxWidth()) { a.setSystemLockImage() }
}

@Composable
private fun VolumeTab(a: MainActivity) {
    val m = a.model; val d = m.design
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((k, name) in listOf("pille" to tr("Pille", "Pill"), "welle" to tr("Welle", "Wave"), "linie" to tr("Linie", "Line"), "punkte" to tr("Punkte", "Dots"))) {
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
        Toggle(tr("Welle tanzt zur Musik", "Wave dances to the music"), tr("Zeigt die Form des Tons, der gerade läuft", "Shows the shape of the sound that is playing"), d.waveAudio) { m.change("waveAudio", it) }
        if (d.waveAudio) SoundAccess(a)
    }
    Head(tr("Seite", "Side")); Choice(listOf("r" to tr("Rechts", "Right"), "l" to tr("Links", "Left")), if (d.volumeLeft) "l" else "r") { m.change("volumeLeft", it == "l"); a.placeVolume() }
    Spacer(Modifier.height(12.dp))
    Pill(tr("Ausprobieren", "Try it"), Modifier.fillMaxWidth()) { a.placeVolume(); a.volume.show() }
    val on = remember(a.checks) { VolumeKeys.allowed(a) }
    Head(tr("In allen Apps", "In all apps"))
    if (on) Text(tr("Aktiv. Deine Leiste erscheint überall.", "Active. Your volume bar appears everywhere."), color = Soft)
    else HelpAccess(a, tr("Bisher erscheint die Leiste nur im Launcher und auf dem Sperrbildschirm.", "So far the bar only appears in the launcher and on the lock screen."))
}

@Composable
private fun IslandTab(a: MainActivity) {
    val m = a.model; val d = m.design
    val on = remember(a.checks) { VolumeKeys.allowed(a) }
    if (!on) HelpAccess(a, tr("Die Insel schwebt über allen Apps.", "The island floats above all apps."))
    Toggle(tr("Insel an der Frontkamera", "Island at the front camera"), tr("Musik, Anrufe und neue Mitteilungen. Erscheint klein. Antippen klappt sie auf: ganze Nachricht, Anruf- oder Musikmenü. Offen blätterst du zur Seite zwischen Musik, Timer, Heute und Schnellzugriff. Ist sie klein, versteckt der Wisch zur Seite sie, ein Tipp auf die Kamera holt sie zurück. Ist die App selbst offen, etwa bei einem Video, bleibt die Insel weg.", "Music, calls and new notifications. Appears small. Tapping expands it: full message, call or music menu. When open, swipe sideways to move between music, timer, today and quick actions. When small, swiping sideways hides it and a tap on the camera brings it back. If that app itself is open, for example with a video, the island stays away."), d.island) { m.change("island", it) }
    if (d.island) {
        Toggle(tr("Im App-Look", "In the app look"), tr("Statt Schwarz, sobald sie groß ist", "Instead of black, once it is large"), d.islandLook) { m.change("islandLook", it) }
        Head(tr("Schnellzugriff in der Insel", "Quick actions in the island"))
        ActionEditor(a)
        Head(tr("Silvester", "New Year's Eve"))
        Toggle(tr("Countdown zu Mitternacht", "Countdown to midnight"), tr("In der letzten Minute des Jahres zählt die Insel mit", "The island counts down the last minute of the year"), d.newYear) { m.change("newYear", it) }
        if (d.newYear && on) Pill(tr("Countdown ansehen", "Preview countdown"), Modifier.fillMaxWidth()) { NewYear.probe = System.currentTimeMillis() + 15_000 }
        IsleShape(a, on)
        SoundAccess(a)
        if (on && !remember(a.checks) { Settings.canDrawOverlays(a) }) Allow(tr("„Über anderen Apps einblenden“ erlauben, damit die Insel bei Videos und Spielen im Vollbild verschwindet", "Allow “Display over other apps” so the island disappears in full-screen videos and games")) { a.askOverlay() }
    }
    Head(tr("Zentrale beim Herunterwischen", "Control panel when swiping down"))
    Toggle(tr("Eigene Zentrale", "Custom control panel"), tr("Schalter, Regler, Musik und Mitteilungen im eigenen Design", "Switches, sliders, music and notifications in your own design"), d.panel) { m.change("panel", it) }
    if (d.panel) {
        Toggle(tr("In allen Apps", "In all apps"), tr("Vom oberen Rand herunterwischen, auch in Spielen und Videos im Vollbild. Androids Leiste erreichst du unten in der Zentrale.", "Swipe down from the top edge, also in full-screen games and videos. Android's own panel is available at the bottom of the control panel."), d.panelAll) { m.change("panelAll", it) }
        Pill(tr("Zentrale ansehen", "Preview control panel"), Modifier.fillMaxWidth()) { PanelActivity.show(a) }
    }
    NoteAccess(a)
    Head(tr("App-Liste", "App list")); Toggle(tr("Vibration pro Buchstabe", "Vibration per letter"), null, d.buzz) { m.change("buzz", it); m.buzz() }
}

/** Sagt, was gerade frei ist oder als Nächstes kommt. */
private fun freeText(m: Model): String {
    if (m.design.land.isEmpty()) return tr("Wähle dein Bundesland", "Choose your federal state")
    val today = Modes.day(java.util.Calendar.getInstance())
    fun nice(s: String) = if (Sprache.en) java.time.LocalDate.parse(s).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Sprache.ort)) else s.substring(8).trimStart('0') + "." + s.substring(5, 7).trimStart('0') + "."
    // Von mehreren zählt das längste, sonst stünde Neujahr vor den Weihnachtsferien.
    val now = m.free.filter { today >= it.from && today <= it.to }.maxByOrNull { it.to }
    if (now != null) return tr("Gerade frei: ", "Off right now: ") + now.name + (if (now.from == now.to) "" else tr(" bis ", " until ") + nice(now.to))
    val next = m.free.firstOrNull { it.from > today } ?: return tr("Termine werden geladen, dafür braucht es Internet", "Loading dates, this needs internet")
    return tr("Als Nächstes: ", "Next: ") + next.name + tr(" ab ", " from ") + nice(next.from)
}

@Composable
private fun ModeTab(a: MainActivity) {
    val m = a.model; val d = m.design
    Text(tr("Jeder Modus hat eigene Apps auf dem Homescreen und eigene Hintergründe. Wähle einen aus und richte ihn dann ganz normal ein.", "Each mode has its own home screen apps and its own backgrounds. Choose one and then set it up as usual."), color = Soft, fontSize = 14.sp)
    Spacer(Modifier.height(12.dp))
    Choice(Modes.ALL, m.mode) { m.changeMode(it) }
    Text(tr("Schneller geht es in der Zentrale mit dem Button „Modus“.", "It is quicker in the control panel with the “Mode” button."), Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    val policy = remember(a.checks) { a.getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted }
    for ((k, name) in Modes.ALL.drop(1)) {
        Head(name)
        Toggle(tr("Von selbst wechseln", "Switch automatically"), if (k == "schule") tr("Montag bis Freitag", "Monday to Friday") else tr("Jeden Tag", "Every day"), Modes.auto(d, k)) { m.changeModeTime("auto_" + k, it) }
        if (Modes.auto(d, k)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((word, key, at) in listOf(Triple(tr("Von ", "From "), "von_", Modes.from(d, k)), Triple(tr("Bis ", "To "), "bis_", Modes.to(d, k))))
                Chip(word + "%d:%02d".format(at / 60, at % 60), false) { android.app.TimePickerDialog(a, { _, h, min -> m.changeModeTime(key + k, h * 60 + min) }, at / 60, at % 60, true).show() }
        }
        if (k == "schule" && Modes.auto(d, k)) {
            Toggle(tr("In den Ferien und an Feiertagen aus", "Off during school and public holidays"), if (d.schoolFree) freeText(m) else null, d.schoolFree) { m.changeModeTime("schoolFree", it) }
            if (d.schoolFree) Chip(tr("Bundesland: ", "Federal state (Germany): ") + (Modes.LANDS.find { it.first == d.land }?.second ?: tr("auswählen", "choose")), d.land.isEmpty()) {
                android.app.AlertDialog.Builder(a).setTitle(tr("Bundesland", "Federal state (Germany)")).setItems(Modes.LANDS.map { it.second }.toTypedArray()) { _, i -> m.changeLand(Modes.LANDS[i].first) }.show()
            }
        }
        if (k == "schule") {
            var edit by remember { mutableStateOf(false) }
            Toggle(tr("Stundenplan in der Insel", "Timetable in the island"), m.lesson(a.now)?.let { it.title + ", ${it.left} min" } ?: tr("Zeigt im Modus Schule das Fach und wie lange es noch dauert", "In school mode, shows the subject and how long it still lasts"), d.planIsle) { m.change("planIsle", it) }
            if (d.planIsle) { Chip(if (edit) tr("Stundenplan zuklappen", "Close timetable") else tr("Stundenplan bearbeiten", "Edit timetable"), edit) { edit = !edit }; if (edit) { Spacer(Modifier.height(10.dp)); PlanEditor(a) } }
        }
        Toggle(tr("Dabei „Nicht stören“", "With “Do Not Disturb”"), null, d.modeQuiet(k)) { m.change("still_" + k, it) }
        if (d.modeQuiet(k) && !policy) Allow(tr("Zugriff auf „Nicht stören“ erlauben", "Allow “Do Not Disturb” access")) { a.open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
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
    if (live) Text(tr("Beim Einstellen siehst du oben sofort die echte Insel.", "While adjusting, you see the real island at the top right away."), Modifier.padding(top = 8.dp), color = Soft, fontSize = 14.sp)
    Head(tr("Position der Insel", "Island position"))
    Live(tr("Links – rechts", "Left – right"), d.isleX, -170f..170f) { m.change("isleX", it.roundToInt()); show(small()) }
    Live(tr("Oben – unten", "Up – down"), d.isleY, -20f..140f) { m.change("isleY", it.roundToInt()); show(small()) }
    Head(tr("Verhalten und Größe je Situation", "Behavior and size per situation"))
    Choice(listOf("ruhe" to tr("Ruhe", "Idle"), "musik" to tr("Musik", "Music"), "anruf" to tr("Anruf", "Call"), "hinweis" to tr("Mitteilung", "Notification"), "timer" to "Timer", "geraet" to tr("Laden & Kopfhörer", "Charging & headphones")), s) { s = it; show(small()) }
    Spacer(Modifier.height(12.dp))
    Choice(when (s) {
        "ruhe" -> listOf("klein" to tr("Zeigen", "Show"), "punkt" to tr("Nur Punkt", "Dot only"), "aus" to tr("Unsichtbar", "Invisible"))
        "musik" -> listOf("klein" to tr("Klein", "Small"), "gross" to tr("Neues Lied groß", "New song large"), "aus" to tr("Aus", "Off"))
        "timer", "geraet" -> listOf("klein" to tr("Zeigen", "Show"), "aus" to tr("Aus", "Off"))
        else -> listOf("klein" to tr("Klein", "Small"), "gross" to tr("Groß", "Large"), "aus" to tr("Aus", "Off"))
    }, d.isle(s)) { m.change("isle_" + s, it); show(if (it == "gross") large() else if (it == "punkt") Isle.PUNKT else if (it == "aus") Isle.WEG else if (s == "ruhe") Isle.RUHE else small()) }
    Spacer(Modifier.height(8.dp))
    if (s == "ruhe" && d.isle(s) == "aus") Text(tr("Läuft nichts, siehst du keine Insel. Tippe auf die Kamera, um sie zu öffnen.", "When nothing is playing, you see no island. Tap the camera to open it."), color = Soft, fontSize = 14.sp)
    if (s != "ruhe" || d.isle(s) == "klein") Live(tr("Breite", "Width"), d.isleSize("W", s), .55f..2.1f) { m.change("isleW_" + s, it.toDouble()); show(small()) }
    if (s != "ruhe" || d.isle(s) != "aus") Live(tr("Höhe", "Height"), d.isleSize("H", s), .65f..1.6f) { m.change("isleH_" + s, it.toDouble()); show(small()) }
    if (s != "ruhe" && s != "geraet") Live(tr("Breite, wenn groß", "Width when large"), d.isleSize("B", s), .65f..1f) { m.change("isleB_" + s, it.toDouble()); show(large()) }
    if (s == "hinweis") { Toggle(tr("Auch bei „Nicht stören“", "Also during “Do Not Disturb”"), tr("Lautlos, nur in der Insel zu sehen", "Silent, only visible in the island"), d.popQuiet) { m.change("popQuiet", it) }; Head(tr("So lange bleibt sie stehen", "How long it stays")); Choice(listOf("3" to tr("3 Sekunden", "3 seconds"), "5" to tr("5 Sekunden", "5 seconds"), "8" to tr("8 Sekunden", "8 seconds")), d.isleStay.toString()) { m.change("isleStay", it.toInt()) } }
    Spacer(Modifier.height(10.dp))
    Pill(tr("Insel zurücksetzen", "Reset island"), Modifier.fillMaxWidth()) { m.resetIsle(); show(Isle.RUHE) }
}

/** Regler, der schon beim Schieben wirkt. */
@Composable
private fun Live(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.width(112.dp), fontSize = 14.sp)
    Slider(value.coerceIn(range), set, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = range)
}

@Composable
private fun HelpAccess(a: MainActivity, why: String) {
    Text(why + tr(" Für alle Apps braucht Tageslicht die Bedienungshilfe. Sie bekommt die Lautstärketasten und erfährt, welche App gerade vorn ist. Den Bildschirm liest sie nur, wenn du in der Zentrale WLAN, Daten, Bluetooth oder Ähnliches umschaltest, und dann nur die Einstellungen von Android.", " For all apps, Tageslicht needs the accessibility service. It receives the volume keys and learns which app is in front. It reads the screen only when you toggle Wi-Fi, data, Bluetooth or similar in the control panel, and then only Android's settings."), color = Soft, fontSize = 14.sp)
    Allow(tr("Bedienungshilfe einschalten", "Turn on accessibility service")) { a.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
}

@Composable
private fun SoundAccess(a: MainActivity) {
    val on = remember(a.checks) { AudioWave.allowed(a) }
    if (!on) Allow(tr("Ton mitlesen, damit sich alles echt zur Musik bewegt. Android nennt das Mikrofon, aufgenommen wird nichts.", "Read the sound so everything really moves to the music. Android calls this microphone; nothing is recorded.")) { a.askSound() }
}

@Composable
private fun General(a: MainActivity, onPlace: () -> Unit) {
    val m = a.model
    Head("Sprache / Language"); Choice(listOf("auto" to tr("Wie das Handy", "Same as phone"), "de" to "Deutsch", "en" to "English"), Sprache.wahl) { m.changeLanguage(it); a.syncLock() }
    Line(tr("Als Standard-Launcher festlegen", "Set as default launcher"), tr("Dann führt die Home-Taste hierher", "Then the home button leads here"), { a.askDefault() })
    Line(tr("Einrichtung öffnen", "Open setup"), tr("Alle Berechtigungen auf einen Blick", "All permissions at a glance"), { m.changeSetup(false) })
    Line(tr("Ort für Wetter und Sonnenstand", "Location for weather and sun position"), m.place ?: tr("Nicht eingetragen", "Not entered"), onPlace)
    Head(tr("Sichern und teilen", "Back up and share"))
    Line(tr("Alles sichern", "Back up everything"), tr("Gestaltung, Apps, Ordner, Modi, Stundenplan und Fotos in einer Datei. Versteckte Apps und Widgets sind nicht dabei.", "Design, apps, folders, modes, timetable and photos in one file. Hidden apps and widgets are not included."), { a.saveAll() })
    Line(tr("Nur den Look teilen", "Share only the look"), tr("Farben, Symbole, Uhr und Hintergründe, ohne Apps und Fotos", "Colors, icons, clock and backgrounds, without apps or photos"), { a.shareLook() })
    Line(tr("Datei laden", "Load a file"), tr("Eine Sicherung oder ein Look von Freunden", "A backup or a look from friends"), { a.loadAll() })
    if (m.undoable) Line(tr("Letztes Laden rückgängig machen", "Undo last load"), tr("Zurück zu deiner Gestaltung von davor", "Back to your setup from before"), { m.undoRestore() })
    Spacer(Modifier.height(8.dp))
    Toggle(tr("Akku sparen", "Battery saver"), tr("Der Hintergrund steht still", "The background stands still"), m.saving) { m.changeSaving(it) }
    // Erscheint nur, wenn die Erlaubnis am Computer erteilt wurde.
    if (remember(a.checks) { Debugging.allowed(a) }) {
        fun keep(on: Boolean) {
            val here = if (on) Debugging.home(a) else ""
            if (here == null) m.toast(tr("Bitte zuerst mit deinem WLAN verbinden", "Please connect to your Wi-Fi first"))
            else { m.change("adbHome", here); Debugging.set(a, on); if (on) m.toast(if (VolumeKeys.live == null) tr("Dafür muss die Bedienungshilfe an sein", "This needs the accessibility service to be on") else tr("Dieses WLAN ist gemerkt", "This Wi-Fi is saved")) }
        }
        val saved = m.design.adbHome; val here = remember(a.checks, a.now, saved) { Debugging.home(a) }
        Toggle(tr("Debugging über WLAN anlassen", "Keep wireless debugging on"), tr("Schaltet es im gemerkten WLAN immer wieder ein, in anderen nicht. Nur gekoppelte Computer kommen drauf.", "Turns it back on in the saved Wi-Fi, not in others. Only paired computers can connect.") +
            if (saved.isEmpty()) "" else if (!Debugging.unique(saved)) tr(" Achtung: Dieses WLAN lässt sich nicht eindeutig erkennen, ein fremdes kann genauso aussehen.", " Careful: this Wi-Fi cannot be recognized for certain, another one may look the same.") else if (here == saved) tr(" Du bist gerade im gemerkten WLAN.", " You are in the saved Wi-Fi right now.") else "", saved.isNotEmpty()) { keep(it) }
        if (saved.isNotEmpty() && here != null && here != saved) Pill(tr("Auf dieses WLAN wechseln", "Switch to this Wi-Fi"), Modifier.fillMaxWidth()) { keep(true) }
    }
    Text(tr("Wenn sich ein Schalter in Android nicht einschalten lässt: App-Info von Tageslicht öffnen, oben rechts auf die drei Punkte tippen und „Eingeschränkte Einstellungen zulassen“ wählen.", "If a switch in Android cannot be turned on: open the app info of Tageslicht, tap the three dots at the top right and choose “Allow restricted settings”."), Modifier.padding(vertical = 12.dp), color = Soft, fontSize = 14.sp)
    Pill(tr("App-Info öffnen", "Open app info"), Modifier.fillMaxWidth()) { a.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null))) }
    Text(tr("Wetterdaten: Open-Meteo.com", "Weather data: Open-Meteo.com"), Modifier.padding(top = 16.dp), color = Soft, fontSize = 13.sp)
}

@Composable
private fun NoteAccess(a: MainActivity) {
    val on = remember(a.checks) { NoteService.allowed(a) }
    if (!on) Allow(tr("Mitteilungszugriff erlauben, damit Musik und Mitteilungen erscheinen", "Allow notification access so music and notifications appear")) { a.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
}

@Composable private fun Allow(text: String, onClick: () -> Unit) = Row(Modifier.padding(vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(LocalDesign.current.tint).copy(.2f)).clickable(onClick = onClick).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), fontSize = 14.sp); Text(tr("Öffnen", "Open"), Modifier.padding(start = 12.dp), color = Color(LocalDesign.current.tint), fontWeight = FontWeight.Medium)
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
        for (c in COLORS) Box(Modifier.size(40.dp).clip(CircleShape).background(Color(c)).border(if (c == value) 3.dp else 0.dp, if (c == value) Color.White else Color.Transparent, CircleShape).clickable { set(c) }.semantics { contentDescription = tr("Farbe ", "Color ") + String.format("#%06X", c and 0xFFFFFF); selected = c == value })
    }
    Track(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360, .7f, 1f) }), hsv[0] / 360f, tr("Farbton", "Hue")) { set(android.graphics.Color.HSVToColor(floatArrayOf(it * 359f, hsv[1].coerceAtLeast(.45f), hsv[2].coerceAtLeast(.35f)))) }
    Track(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hsv[0], 1f, 1f))), hsv[1], tr("Sättigung", "Saturation")) { set(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], it, hsv[2]))) }
    Track(Brush.horizontalGradient(listOf(Color.Black, Color.hsv(hsv[0], hsv[1], 1f))), hsv[2], tr("Helligkeit", "Brightness")) { set(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], it.coerceAtLeast(.06f)))) }
}

@Composable
private fun Track(brush: Brush, value: Float, label: String, set: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Box(Modifier.fillMaxWidth().height(44.dp), Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(12.dp).clip(CircleShape).background(brush))
        Slider(v, { v = it }, Modifier.semantics { contentDescription = label }, onValueChangeFinished = { set(v) }, colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
    }
}
