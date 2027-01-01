package de.tageslicht.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Ein Ordner auf dem Homescreen. apps sind die Schlüssel in ihrer Reihenfolge. */
data class Folder(val id: String, val name: String, val apps: List<String>)

/** Vier kleine Symbole auf einer Karte im gewählten Look. */
@Composable
fun FolderFace(m: Model, f: Folder, modifier: Modifier = Modifier) {
    val d = LocalDesign.current
    val apps = m.folderApps(f)
    if (d.look == "text") { Text(f.name, modifier, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(shadow = Shade)); return }
    val size = d.iconSize.dp
    Column(modifier.size(size).card(if (d.shape == "rund") size / 2 else size * .3f).background(Color.White.copy(.08f)).semantics { contentDescription = tr("Ordner ", "Folder ") + f.name }, Arrangement.Center, Alignment.CenterHorizontally) {
        for (row in apps.take(4).chunked(2)) Row { for (app in row) Image(app.icon, null, Modifier.padding(1.5.dp).size(size * .32f)) }
    }
}

/** Der offene Ordner über dem Homescreen. */
@Composable
fun FolderView(a: MainActivity, f: Folder, onAdd: () -> Unit, close: () -> Unit) {
    val m = a.model
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(.75f, 420f)) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = pop.value.coerceIn(0f, 1f) }.background(Color(0x66060A1A)).pointerInput(Unit) { detectTapGestures { close() } }.systemBarsPadding().imePadding(), Alignment.Center) {
        Column(Modifier.padding(22.dp).fillMaxWidth().graphicsLayer { val s = .7f + .3f * pop.value; scaleX = s; scaleY = s }.card(30.dp, solid = true).pointerInput(Unit) { detectTapGestures {} }.padding(horizontal = 14.dp, vertical = 18.dp)) {
            var name by remember(f.id) { mutableStateOf(f.name) }
            BasicTextField(name, { name = it.take(30); m.changeFolder(f.copy(name = name)) }, Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 14.dp).semantics { contentDescription = tr("Name des Ordners", "Folder name") }, singleLine = true, textStyle = TextStyle(Color.White, 24.sp, FontWeight.Light), cursorBrush = SolidColor(Color(m.design.tint)))
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
                for (row in (m.folderApps(f) + null).chunked(4)) Row(Modifier.fillMaxWidth()) {
                    for (app in row) Box(Modifier.weight(1f), Alignment.TopCenter) {
                        if (app != null) AppIcon(a, app, null, f.id) { close(); m.launch(app) }
                        else Box(Modifier.size(m.design.iconSize.dp).clip(RoundedCornerShape(19.dp)).background(Color.White.copy(.1f)).clickable(onClick = onAdd).semantics { contentDescription = tr("Apps hinzufügen", "Add apps") }, Alignment.Center) { Text("+", color = Color.White.copy(.7f), fontSize = 24.sp) }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Alle Apps zum Ankreuzen. */
@Composable
fun ColumnScope.FolderPicker(m: Model, f: Folder, close: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(f.name.ifBlank { tr("Ordner", "Folder") }, Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(close) { Text(tr("Fertig", "Done")) }
    }
    LazyColumn(Modifier.weight(1f)) {
        items(m.visible, { it.key }) { app ->
            val on = app.key in f.apps
            fun flip() = m.changeFolder(f.copy(apps = if (on) f.apps - app.key else f.apps + app.key))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { flip() }.padding(8.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(app.icon, null, Modifier.size(44.dp))
                Text(app.label, Modifier.weight(1f).padding(horizontal = 14.dp), fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Checkbox(on, { flip() })
            }
        }
    }
}
