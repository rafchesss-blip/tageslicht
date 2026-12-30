@file:OptIn(ExperimentalFoundationApi::class)

package de.tageslicht.launcher

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import java.text.Normalizer
import kotlin.math.exp

fun letterOf(label: String): String {
    val c = Normalizer.normalize(label.trim().take(1), Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: '#'
    return if (c.isLetter()) c.toString() else "#"
}

/**
 * Alle Apps untereinander, rechts die Buchstaben. Fährt der Finger darüber, wölben sie sich zu ihm hin,
 * die Liste springt mit und alles andere tritt zurück. Jeder Buchstabe gibt einen kleinen Tick.
 */
@Composable
fun AppList(a: MainActivity, apps: List<App>, searching: Boolean, onOpen: (App) -> Unit) {
    val m = a.model
    val groups = remember(apps) { apps.groupBy { letterOf(it.label) }.toList().sortedBy { if (it.first == "#") "" else it.first } }
    val letters = remember(groups) { groups.map { it.first } }
    val starts = remember(groups) { var n = 0; groups.map { g -> n.also { n += g.second.size + 1 } } }
    val list = rememberLazyListState()
    var touched by remember { mutableIntStateOf(-1) }
    var finger by remember { mutableFloatStateOf(0f) }
    val bend by animateFloatAsState(if (touched >= 0) 1f else 0f, spring(.62f, 420f), label = "")
    LaunchedEffect(searching) { list.scrollToItem(0) }
    // Auch beim normalen Scrollen tickt es, sobald ein neuer Buchstabe oben ankommt.
    LaunchedEffect(starts, searching) {
        if (!searching) snapshotFlow { starts.indexOfLast { it <= list.firstVisibleItemIndex } }.distinctUntilChanged().drop(1).collect { if (touched < 0 && list.isScrollInProgress) m.buzz() }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val high = constraints.maxHeight
        LaunchedEffect(touched) { if (touched in starts.indices) list.scrollToItem(starts[touched], -(high * .22f).toInt()) }
        LazyColumn(Modifier.fillMaxSize().padding(end = if (searching) 0.dp else 34.dp), list, contentPadding = PaddingValues(bottom = maxHeight * if (searching) .1f else .5f)) {
            if (searching) items(apps.size, { apps[it].key }) { Box(Modifier.animateItem()) { AppRow(a, apps[it], onOpen) } }
            else groups.forEachIndexed { g, (letter, some) ->
                item("kopf" + letter) { Text(letter, Modifier.dim(touched, g).padding(start = 12.dp, top = 14.dp, bottom = 4.dp), color = Color(LocalDesign.current.tint), fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                items(some.size, { some[it].key }) { Box(Modifier.dim(touched, g)) { AppRow(a, some[it], onOpen) } }
            }
        }
        if (!searching && letters.size > 1) {
            val measure = rememberTextMeasurer()
            val tint = Color(m.design.tint)
            val small = remember(letters) { letters.map { measure.measure(it, TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium)) } }
            val large = remember(letters) { letters.map { measure.measure(it, TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Light)) } }
            val slot = minOf(maxHeight * .86f / letters.size, 25.dp)
            val current by remember(starts) { derivedStateOf { starts.indexOfLast { it <= list.firstVisibleItemIndex } } }
            Canvas(Modifier.align(Alignment.CenterEnd).padding(bottom = 24.dp).width(40.dp).height(slot * letters.size).systemGestureExclusion().semantics { contentDescription = tr("Buchstaben", "Letters") }.pointerInput(letters) {
                awaitEachGesture {
                    val down = awaitFirstDown(); down.consume()
                    fun go(y: Float) {
                        finger = y.coerceIn(0f, size.height.toFloat())
                        val i = (y / size.height * letters.size).toInt().coerceIn(0, letters.size - 1)
                        if (i != touched) { touched = i; m.buzz() }
                    }
                    go(down.position.y)
                    try { while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; if (!c.pressed) break; go(c.position.y); c.consume() } } finally { touched = -1 }
                }
            }) {
                val h = size.height / letters.size
                val reach = 62.dp.toPx(); val span = 58.dp.toPx()
                for (i in letters.indices) {
                    val y = h * (i + .5f)
                    val near = exp(-((y - finger) / span).let { it * it }) * bend
                    val hot = touched == i
                    val x = size.width - 16.dp.toPx() - near * reach
                    val t = small[i]
                    val s = 1 + near * .55f
                    drawContext.canvas.save(); drawContext.canvas.translate(x, y); drawContext.canvas.scale(s, s)
                    drawText(t, if (hot || touched < 0 && i == current) tint else Color.White.copy(.62f + .38f * near), Offset(-t.size.width / 2f, -t.size.height / 2f))
                    drawContext.canvas.restore()
                }
                if (touched in large.indices) {
                    val t = large[touched]; val r = 34.dp.toPx(); val c = Offset(size.width - 16.dp.toPx() - reach - 74.dp.toPx() * bend, finger)
                    drawCircle(Color(0xF0141A34), r, c); drawCircle(tint, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                    drawText(t, Color.White, c - Offset(t.size.width / 2f, t.size.height / 2f))
                }
            }
        }
    }
}

private fun Modifier.dim(touched: Int, mine: Int) = graphicsLayer { alpha = if (touched < 0 || touched == mine) 1f else .2f }

@Composable
private fun AppRow(a: MainActivity, app: App, onOpen: (App) -> Unit) {
    val m = a.model
    val place = remember { arrayOf(Rect.Zero) }
    val text = LocalDesign.current.look == "text"
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).combinedClickable(onLongClick = { m.buzz(); a.menu = MenuTarget(app, place[0], null) }, onClick = { onOpen(app) }).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!text) Image(app.icon, null, Modifier.onGloballyPositioned { place[0] = it.boundsInRoot() }.size(48.dp))
        Text(app.label, Modifier.padding(start = if (text) 2.dp else 16.dp, top = 6.dp, bottom = 6.dp).then(if (text) Modifier.onGloballyPositioned { place[0] = it.boundsInRoot() } else Modifier), fontSize = 19.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
