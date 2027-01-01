@file:OptIn(ExperimentalLayoutApi::class)

package de.tageslicht.launcher

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Was man selbst in die Insel legt. Ein Eintrag ist ein Text: der Name eines Schalters der Zentrale, app:Schlüssel,
 * kurz:{…} für den Kurzbefehl einer App oder link:{…} für eine Webseite.
 */
object Actions {
    const val MAX = 8
    private val SAFE = setOf("https", "http", "tel", "mailto", "geo")
    fun link(name: String, url: String): String? {
        val u = url.trim().let { if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:(?!\\d+(/|$))").containsMatchIn(it)) it else "https://$it" }
        val p = Uri.parse(u)
        if (p.scheme?.lowercase() !in SAFE || p.schemeSpecificPart.trim('/').isBlank() || u.any { it.isWhitespace() }) return null
        return "link:" + JSONObject().put("url", u).put("name", name.trim().ifEmpty { p.host?.removePrefix("www.") ?: u.substringAfter(':') }.take(24))
    }
    fun data(key: String) = runCatching { JSONObject(key.substringAfter(':')) }.getOrNull()

    fun tile(h: PanelHost, key: String): Tile? {
        val m = h.model
        return when {
            key == "zentrale" -> Tile(key, tr("Zentrale", "Panel"), Glyphs.gear) { PanelActivity.show(h.c) }
            key == "musik" -> Tile(key, tr("Musik-App", "Music app"), Glyphs.note) { h.openMusic() }
            key.startsWith("link:") -> data(key)?.let { j -> Uri.parse(j.optString("url")).takeIf { it.scheme?.lowercase() in SAFE }?.let { u -> Tile(key, j.optString("name"), Glyphs.link) { h.start(Intent(if (u.scheme == "tel") Intent.ACTION_DIAL else Intent.ACTION_VIEW, u)) } } }
            key.startsWith("kurz:") -> data(key)?.let { j ->
                val pkg = j.optString("pkg")
                if (m.hidden.any { it.startsWith("$pkg/") }) null
                else Tile(key, j.optString("name"), Glyphs.bolt) { m.startShortcut(j); h.closing = true }.also { it.pic = m.shortcutIcon(key, j) }
            }
            else -> h.tile(key, 0)
        }
    }

    /** Führt etwas aus der Insel aus. Manche Schalter arbeiten in der Zentrale, die sich dafür kurz öffnet. */
    fun run(i: Island, h: PanelHost, t: Tile) {
        when (t.key) {
            // Erst zuklappen, sonst ist die Insel mit auf dem Bild.
            "foto" -> { i.fold(); i.shoot() }
            "sperren" -> { i.fold(); i.lock() }
            "timer" -> { i.page = "timer"; i.open = true }
            "modus" -> { i.fold(); i.reopen { detail = "modus" } }
            "zentrale" -> i.panel()
            "licht", "vibration", "stoeren", "drehen", "auto", "wach" -> t.act()
            else -> { i.fold(); if (Switcher.can(t.key)) i.reopen { flip(t.key); closing = true } else t.act() }
        }
    }
}

/** Einstellungen dafür: Reihenfolge ändern, entfernen und Neues dazulegen. */
@Composable
fun ActionEditor(a: MainActivity) {
    val m = a.model; val d = m.design
    val host = remember { PanelHost(a, false) {} }
    DisposableEffect(Unit) { onDispose { host.end() } }
    val now = d.isleActions
    fun save(l: List<String>) { m.change("isleActions", org.json.JSONArray(l)); m.syncPins() }
    fun add(k: String) { m.buzz(); if (k in now) return; if (now.size >= Actions.MAX) m.toast(tr("Mehr als ${Actions.MAX} passen nicht. Entferne zuerst etwas.", "No more than ${Actions.MAX} fit. Remove something first.")) else save(now + k) }
    Text(tr("Bis zu acht Knöpfe. Antippen entfernt, gedrückt halten und ziehen verschiebt.", "Up to eight buttons. Tap to remove, hold and drag to move."), color = Soft, fontSize = 14.sp)
    val shown = remember(now, m.apps, m.hidden, a.checks, VolumeKeys.live, Sprache.en) { now.mapNotNull { Actions.tile(host, it) } }
    if (shown.isNotEmpty()) SortGrid(shown, { m.buzz() }, { t -> m.buzz(); save(now - t.key) }) { keys -> save(keys + now.filter { it !in keys }) }
    Text(tr("Hinzufügen", "Add"), Modifier.padding(top = 12.dp, bottom = 8.dp), fontSize = 16.sp)
    var what by remember { mutableStateOf("") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((k, n) in listOf("fn" to tr("Funktion", "Function"), "app" to "App", "kurz" to tr("Kurzbefehl", "Shortcut"), "link" to tr("Webseite", "Website"))) Chip(n, what == k) { what = if (what == k) "" else k }
    }
    when (what) {
        "fn" -> Grid((PanelHost.ALL + "zentrale").filter { it !in now }.mapNotNull { Actions.tile(host, it) }, Glyphs.plus) { add(it.key) }
        "app" -> Grid(m.visible.filter { "app:" + it.key !in now }.mapNotNull { host.tile("app:" + it.key, 0) }, Glyphs.plus) { add(it.key) }
        "kurz" -> {
            val all by produceState<List<Model.Found>?>(null, m.apps, m.hidden) { value = withContext(Dispatchers.IO) { m.allShortcuts() } }
            val list = all
            if (list == null) Text(tr("Wird geladen …", "Loading …"), Modifier.padding(top = 12.dp), color = Soft)
            else if (list.isEmpty()) Text(tr("Android gibt Kurzbefehle nur dem Standard-Launcher. Lege Tageslicht unter „Allgemein“ als Launcher fest.", "Android only gives shortcuts to the default launcher. Set Tageslicht as launcher under “General”."), Modifier.padding(top = 12.dp), color = Soft, fontSize = 14.sp)
            else Column(Modifier.padding(top = 8.dp)) { for (s in list) if (s.key !in now) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { add(s.key) }.padding(8.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (s.icon != null) Image(s.icon, null, Modifier.size(36.dp)) else Image(Glyphs.bolt, null, Modifier.size(36.dp).padding(6.dp))
                Column(Modifier.weight(1f).padding(start = 14.dp)) { Text(s.name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(s.app, fontSize = 13.sp, color = Soft, maxLines = 1) }
                Image(Glyphs.plus, tr("Hinzufügen", "Add"), Modifier.size(20.dp))
            } }
        }
        "link" -> {
            var url by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text(tr("Adresse, zum Beispiel wikipedia.org", "Address, for example wikipedia.org")) })
            OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), singleLine = true, label = { Text("Name") })
            Pill(tr("In die Insel legen", "Put into the island"), Modifier.fillMaxWidth()) { val k = Actions.link(name, url); if (k == null) m.toast(tr("Diese Adresse geht nicht", "This address does not work")) else { add(k); url = ""; name = "" } }
        }
    }
    Text(tr("Lange auf die Insel drücken", "Long press on the island"), Modifier.padding(top = 20.dp, bottom = 8.dp), fontSize = 16.sp)
    val holds = (listOf("musik") + now + listOf("licht", "foto", "sperren", "zentrale", "kamera")).distinct().mapNotNull { Actions.tile(host, it) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (t in holds) Chip(t.name, d.isleHold == t.key) { m.change("isleHold", t.key) } }
}
