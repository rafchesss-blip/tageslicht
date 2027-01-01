package de.tageslicht.launcher

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Eine Erlaubnis in der Einrichtung. on ist null, wenn Android den Stand nicht verrät. */
private class Step(val title: String, val why: String, val on: Boolean?, val ask: () -> Unit)

private val xiaomi get() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

fun isHome(c: Context) = c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
private fun page(a: MainActivity, action: String) = a.open(Intent(action, Uri.fromParts("package", a.packageName, null)))

private fun mainSteps(a: MainActivity) = listOf(
    Step(tr("Bedienungshilfe", "Accessibility service"), tr("Für Insel, Zentrale und Lautstärkeleiste in allen Apps. Sie bekommt die Lautstärketasten und erfährt, welche App vorn ist. Den Bildschirm liest sie nur, wenn du in der Zentrale etwas wie WLAN umschaltest.", "For the island, control panel and volume bar in all apps. It receives the volume keys and learns which app is in front. It reads the screen only when you toggle something like Wi-Fi in the control panel."), VolumeKeys.allowed(a)) { a.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
    Step(tr("Mitteilungszugriff", "Notification access"), tr("Zeigt Nachrichten, Anrufe und Musik", "Shows messages, calls and music"), NoteService.allowed(a)) { a.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
    Step(tr("Über anderen Apps einblenden", "Display over other apps"), tr("Für den eigenen Sperrbildschirm, und damit die Insel im Vollbild verschwindet", "For the custom lock screen, and so the island disappears in full screen"), Settings.canDrawOverlays(a)) { a.askOverlay() },
)

private fun moreSteps(a: MainActivity) = listOf(
    Step(tr("Mikrofon", "Microphone"), tr("Damit sich alles zur Musik bewegt. Aufgenommen wird nichts.", "So everything moves to the music. Nothing is recorded."), AudioWave.allowed(a)) { a.askSound() },
    Step(tr("Systemeinstellungen ändern", "Modify system settings"), tr("Helligkeit, Drehen und Bildschirmzeit", "Brightness, rotation and screen timeout"), Settings.System.canWrite(a)) { page(a, Settings.ACTION_MANAGE_WRITE_SETTINGS) },
    Step(tr("„Nicht stören“", "“Do Not Disturb”"), tr("Für stille Modi wie Schule und Schlafen", "For quiet modes such as school and sleep"), a.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) { a.open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
    Step(tr("Geräte in der Nähe", "Nearby devices"), tr("Bluetooth umschalten und gekoppelte Geräte zeigen", "Toggle Bluetooth and show paired devices"), AskActivity.allowed(a)) { AskActivity.show(a) },
    Step(tr("Kalender", "Calendar"), tr("Zeigt deinen nächsten Termin", "Shows your next event"), a.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) { a.askCalendar() },
    Step(tr("Kontakte", "Contacts"), tr("Findet in der Suche auch Leute. Bleibt auf dem Handy.", "Finds people in the search too. Stays on the phone."), a.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) { a.askContacts() },
)

/** Xiaomi hat eigene Schalter, deren Stand eine App nicht abfragen kann. Fehlt die Seite, hilft die App-Info. */
private fun xiaomiSteps(a: MainActivity): List<Step> {
    fun go(i: Intent) { runCatching { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { page(a, Settings.ACTION_APPLICATION_DETAILS_SETTINGS) } }
    return listOf(
        Step(tr("Autostart", "Autostart"), tr("Sonst beendet Xiaomi die Insel im Hintergrund", "Otherwise Xiaomi stops the island in the background"), null) { go(Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")) },
        Step(tr("Weitere Berechtigungen", "Other permissions"), tr("Pop-ups im Hintergrund und Anzeigen auf dem Sperrbildschirm erlauben", "Allow background pop-ups and showing on the lock screen"), null) { go(Intent("miui.intent.action.APP_PERM_EDITOR").setPackage("com.miui.securitycenter").putExtra("extra_pkgname", a.packageName)) },
    )
}

/** Beim ersten Öffnen: erst die Berechtigungen, ganz am Ende der Standard-Launcher. */
@Composable
fun ColumnScope.Setup(a: MainActivity, done: () -> Unit) {
    var last by rememberSaveable { mutableStateOf(false) }
    val home = remember(a.checks) { isHome(a) }
    // Zurück führt zur Liste. Solange ein anderer Launcher da ist, verlässt es von dort die App.
    BackHandler { if (last) last = false else if (!home) a.moveTaskToBack(true) }
    LaunchedEffect(home, last) { if (!home) a.model.awaitHome = last }

    if (last) {
        Title(tr("Fast fertig", "Almost done"), tr("Als Letztes legst du Tageslicht als Launcher fest. Dann führt die Home-Taste hierher. In den Einstellungen von Android kannst du jederzeit zurückwechseln.", "Finally, set Tageslicht as your launcher. The home button then leads here. You can switch back at any time in Android's settings."))
        Spacer(Modifier.weight(1f))
        if (home) Main(tr("Los geht's", "Let's go"), done)
        else {
            Main(tr("Als Launcher festlegen", "Set as launcher")) { a.askDefault() }
            // Nach mehrfachem Ablehnen zeigt Android die Frage nicht mehr.
            TextButton({ a.open(Intent(Settings.ACTION_HOME_SETTINGS)) }, Modifier.fillMaxWidth()) { Text(tr("Es passiert nichts? In den Einstellungen wählen", "Nothing happens? Choose in settings")) }
            TextButton(done, Modifier.fillMaxWidth()) { Text(tr("Erst mal nur ausprobieren", "Just try it out first")) }
        }
        return
    }

    val main = remember(a.checks, Sprache.en) { mainSteps(a) }
    val more = remember(a.checks, Sprache.en) { moreSteps(a) }
    val open = (main + more).count { it.on == false }
    Title(tr("Tageslicht einrichten", "Set up Tageslicht"), tr("Tippe an, was du nutzen möchtest, und komm danach mit „Zurück“ wieder her. Alles ist freiwillig, ohne Erlaubnis fehlt nur die jeweilige Funktion.", "Tap what you want to use, then come back here with “Back”. Everything is optional; without permission only that feature is missing."))
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Group(tr("Am wichtigsten", "Most important"))
        main.forEach { StepRow(it) }
        // Ab Android 13 sperrt Android diese beiden bei Apps, die nicht aus einem Store kommen.
        if (Build.VERSION.SDK_INT >= 33 && main.take(2).any { it.on == false }) Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(LocalDesign.current.tint).copy(.2f)).clickable { page(a, Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }.padding(16.dp, 12.dp)) {
            Text(tr("Android meldet „Eingeschränkte Einstellung“?", "Android says “Restricted setting”?"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(tr("Hier tippen, dann oben rechts auf die drei Punkte und „Eingeschränkte Einstellungen zulassen“. Der Punkt erscheint erst, nachdem du den Schalter einmal versucht hast.", "Tap here, then the three dots at the top right and “Allow restricted settings”. The entry only appears after you have tried the switch once."), Modifier.padding(top = 2.dp), fontSize = 14.sp)
        }
        if (xiaomi) { Group(tr("Nur bei Xiaomi", "Xiaomi only")); remember(Sprache.en) { xiaomiSteps(a) }.forEach { StepRow(it) } }
        Group(tr("Für mehr Funktionen", "For more features"))
        more.forEach { StepRow(it) }
    }
    Spacer(Modifier.height(12.dp))
    Main(if (open == 0) tr("Weiter", "Next") else tr("Weiter, $open noch aus", "Next, $open still off")) { last = true }
}

@Composable
private fun Title(title: String, text: String) {
    Text(title, fontSize = 30.sp, fontWeight = FontWeight.Light)
    Text(text, Modifier.padding(top = 6.dp, bottom = 8.dp), color = Soft, fontSize = 15.sp)
}

@Composable private fun Group(t: String) = Text(t, Modifier.padding(top = 14.dp, bottom = 4.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium)

@Composable private fun Main(text: String, onClick: () -> Unit) = Button(onClick, Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(text, fontSize = 17.sp) }

@Composable
private fun StepRow(s: Step) = Row(Modifier.fillMaxWidth().clickable(enabled = s.on != true, onClick = s.ask).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(s.title, fontSize = 17.sp); Text(s.why, fontSize = 13.sp, color = Soft) }
    Text(when (s.on) { true -> tr("✓ An", "✓ On"); false -> tr("Erlauben", "Allow"); null -> tr("Öffnen", "Open") }, color = if (s.on == true) Color(0xFF8ADB6E) else Color(LocalDesign.current.tint), fontSize = 15.sp, fontWeight = FontWeight.Medium)
}
