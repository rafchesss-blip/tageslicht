package de.tageslicht.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Wo ein Symbol lange gedrückt wurde. slot ist gesetzt, wenn es auf dem Homescreen liegt. */
class MenuTarget(val app: App, val bounds: Rect, val slot: Int?, val folder: String? = null)

@Composable
fun AppMenu(a: MainActivity, t: MenuTarget, onSwap: (Int) -> Unit, close: () -> Unit) {
    val m = a.model
    val app = t.app
    val pop = remember { Animatable(0f) }
    val shortcuts = remember(t) { m.shortcuts(app) }
    LaunchedEffect(t) { pop.animateTo(1f, spring(.72f, Spring.StiffnessMediumLow)) }
    var above by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = pop.value.coerceIn(0f, 1f) }.background(Color(0x66060A1A)).pointerInput(Unit) { detectTapGestures { close() } })
    Layout({
        Image(app.icon, null, Modifier.graphicsLayer { val s = 1f + .14f * pop.value; scaleX = s; scaleY = s })
        Column(Modifier.width(292.dp).graphicsLayer { transformOrigin = TransformOrigin(((t.bounds.center.x) / a.window.decorView.width).coerceIn(.1f, .9f), if (above) 1f else 0f); val s = .55f + .45f * pop.value; scaleX = s; scaleY = s; alpha = pop.value.coerceIn(0f, 1f) }.card(24.dp, solid = true).padding(vertical = 8.dp)) {
            Text(app.label, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            for (s in shortcuts) Entry(s.label, { if (s.icon != null) Image(s.icon, null, Modifier.size(24.dp)) else Spacer(Modifier.size(24.dp)) }) { close(); s.start() }
            if (shortcuts.isNotEmpty()) Divide()
            if (t.slot != null) {
                Entry(tr("Andere App hier", "Other app here"), Glyphs.swap) { close(); onSwap(t.slot) }
                Entry(tr("Ordner daraus machen", "Turn into a folder"), Glyphs.folder) { close(); a.folder = m.makeFolder(t.slot, app).id; a.folderPick = true }
                Entry(tr("Vom Homescreen nehmen", "Remove from home screen"), Glyphs.minus) { close(); m.setSlot(t.slot, null) }
            } else if (t.folder != null) Entry(tr("Aus dem Ordner nehmen", "Remove from folder"), Glyphs.minus) { close(); m.folders.find { it.id == t.folder }?.let { m.changeFolder(it.copy(apps = it.apps - app.key)) } }
            else if (app.key !in m.slots && app.key !in m.hidden) Entry(tr("Auf den Homescreen", "Add to home screen"), Glyphs.home) { close(); m.addToHome(app) }
            if (app.key in m.hidden) Entry(tr("Wieder zeigen", "Show again"), Glyphs.show) { close(); m.setHidden(app, false) } else Entry(tr("Verstecken", "Hide"), Glyphs.hide) { close(); m.setHidden(app, true) }
            Divide()
            Entry(tr("App-Info", "App info"), Glyphs.info) { close(); m.info(app) }
            Entry(tr("Deinstallieren", "Uninstall"), Glyphs.trash, Color(0xFFFF9A8F)) { close(); a.uninstall(app) }
        }
    }, Modifier.fillMaxSize().systemBarsPadding()) { items, c ->
        // Die Systemleisten sind schon abgezogen, die Symbolposition bezieht sich auf den ganzen Schirm.
        val top = a.window.decorView.rootWindowInsets?.systemWindowInsetTop ?: 0
        val icon = items[0].measure(Constraints.fixed(t.bounds.width.toInt(), t.bounds.height.toInt()))
        val panel = items[1].measure(Constraints(maxWidth = c.maxWidth, maxHeight = c.maxHeight))
        val gap = 16.dp.roundToPx(); val edge = 14.dp.roundToPx()
        val iy = t.bounds.top.toInt() - top
        val under = iy + icon.height + gap
        val up = under + panel.height > c.maxHeight - edge
        above = up
        val y = (if (up) iy - gap - panel.height else under).coerceIn(0, maxOf(0, c.maxHeight - panel.height))
        val x = (t.bounds.center.x.toInt() - panel.width / 2).coerceIn(edge, maxOf(edge, c.maxWidth - panel.width - edge))
        layout(c.maxWidth, c.maxHeight) { panel.place(x, y); icon.place(t.bounds.left.toInt(), iy) }
    }
}

@Composable private fun Divide() = Box(Modifier.padding(horizontal = 18.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(.13f)))
@Composable private fun Entry(text: String, icon: ImageVector, color: Color = Color.White, onClick: () -> Unit) =
    Entry(text, { Image(icon, null, Modifier.size(22.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color)) }, color, onClick)
@Composable private fun Entry(text: String, icon: @Composable () -> Unit, color: Color = Color.White, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(36.dp)) { icon() }
        Text(text, color = color, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
