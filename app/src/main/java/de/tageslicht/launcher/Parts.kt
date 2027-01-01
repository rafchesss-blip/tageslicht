@file:OptIn(ExperimentalLayoutApi::class)

package de.tageslicht.launcher

import android.graphics.Typeface
import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.util.Date

val LocalDesign = staticCompositionLocalOf { Design(org.json.JSONObject()) }
val Shade = Shadow(Color(0x990A1635), Offset(0f, 2f), 10f)
val Soft = Color.White.copy(.72f)
fun mixed(a: Int, b: Int, p: Float) = Color(SceneView.mix(a, b, p))

/** Die eine Fläche für alles: Widgets, Musik, Menü, Mitteilungen. Sie folgt dem gewählten Look. */
fun Modifier.card(radius: Dp = 26.dp, solid: Boolean = false): Modifier = composed {
    val d = LocalDesign.current
    val shape = RoundedCornerShape(if (d.shape == "eckig" || d.look == "pixel") radius * .4f else radius)
    val dark = 0xFF141A30.toInt()
    val a = if (solid) .9f else .5f
    when (d.look) {
        "gestrickt" -> {
            val w = with(LocalDensity.current) { 9.dp.roundToPx() }
            val brush = remember(d.tint, w) { ShaderBrush(ImageShader(IconStudio.knitTile(SceneView.mix(d.tint, 0xFF151827.toInt(), .74f), w).asImageBitmap(), TileMode.Repeated, TileMode.Repeated)) }
            clip(shape).background(brush).border(1.5.dp, mixed(d.tint, dark, .45f), shape)
        }
        "getoent", "farbe" -> clip(shape).background(Brush.linearGradient(listOf(mixed(d.tint, dark, if (d.look == "farbe") .55f else .72f).copy(a + .2f), mixed(d.tint, 0xFF0A0D18.toInt(), .86f).copy(a + .2f)))).border(1.dp, Color(d.tint).copy(.32f), shape)
        "dunkel" -> clip(shape).background(Color(0xFF12141C).copy(a + .3f)).border(1.dp, Color.White.copy(.1f), shape)
        "neon" -> clip(shape).background(Color(0xFF07070F).copy(a + .25f)).border(1.2.dp, Color(d.tint).copy(.85f), shape)
        "fluffig", "lava", "galaxie", "holo", "chrom", "gold", "eis", "zucker" -> {
            val soft = if (d.look == "fluffig") SceneView.mix(d.tint, 0xFF151827.toInt(), .6f) else d.tint
            val brush = remember(d.look, soft) { ShaderBrush(ImageShader(Materials.texture(d.look, soft).asImageBitmap(), TileMode.Repeated, TileMode.Repeated)) }
            clip(shape).background(brush).background(Color(0xFF0B0E1C).copy(if (d.look == "fluffig") .12f else if (d.look == "lava" || d.look == "galaxie") .42f else .66f)).border(1.2.dp, Color.White.copy(.28f), shape)
        }
        "knete" -> clip(shape).background(Brush.verticalGradient(listOf(mixed(d.tint, dark, .5f), mixed(d.tint, dark, .68f)))).border(2.dp, Brush.verticalGradient(listOf(Color.White.copy(.4f), Color.Transparent, Color.Black.copy(.35f))), shape)
        "minimal", "text" -> if (solid) clip(shape).background(Color(0xF2141828)) else clip(shape)
        else -> clip(shape).background(Brush.linearGradient(listOf(mixed(dark, 0xFFFFFFFF.toInt(), .28f).copy(if (solid) .92f else .38f), mixed(dark, 0xFFFFFFFF.toInt(), .05f).copy(if (solid) .94f else .34f))))
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.5f), Color.White.copy(.1f), Color.White.copy(.24f))), shape)
    }
}

/** Feine Liniensymbole, damit alles gleich aussieht. */
object Glyphs {
    private fun line(d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(d), stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    private fun solid(d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).addPath(addPathNodes(d), fill = SolidColor(Color.White)).build()
    val hide = line("M3 12c2.500-4 5.500-6 9-6s6.500 2 9 6c-2.500 4-5.500 6-9 6s-6.500-2-9-6zM4 20L20 4")
    val show = line("M3 12c2.500-4 5.500-6 9-6s6.500 2 9 6c-2.500 4-5.500 6-9 6s-6.500-2-9-6zM12 9.500a2.500 2.500 0 1 0 .01 0")
    val home = line("M4 11l8-7 8 7v9h-5v-6H9v6H4z")
    val swap = line("M4 8h14l-3.500-3.500M20 16H6l3.500 3.500")
    val minus = line("M12 3a9 9 0 1 0 .01 0M8 12h8")
    val info = line("M12 3a9 9 0 1 0 .01 0M12 11v5.500M12 7.500v.1")
    val trash = line("M5 7h14M9.500 7V4.500h5V7M7 7l1 13h8l1-13M10.500 10.500v6M13.500 10.500v6")
    val swapOut = line("M9 6h9v9M18 6L6.500 17.500")
    val plus = line("M12 5v14M5 12h14")
    val check = line("M5 12.500l4.500 4.500L19 7.500")
    val close = line("M6 6l12 12M18 6L6 18")
    val down = line("M6 9.500l6 6 6-6")
    val plane = line("M12 3c1 0 1.500 1.200 1.500 2.500V9l7 4.500v1.800l-7-2v4.200l2 1.500V20.500L12 19.500 8.500 20.500V19l2-1.500v-4.200l-7 2v-1.800L10.500 9V5.500C10.500 4.200 11 3 12 3z")
    val pin = line("M12 21c-4-4.500-6-7.800-6-11a6 6 0 0 1 12 0c0 3.200-2 6.500-6 11zM12 8a2 2 0 1 0 .01 0")
    val battery = line("M3 8h15v8H3zM21 11v2M11.500 9.500L9 12.300h3L9.500 14.800")
    val hotspot = line("M12 11a1.500 1.500 0 1 0 .01 0M8 16a5 5 0 1 1 8 0M5.500 18.500a9 9 0 1 1 13 0")
    val clock = line("M12 3.500a8.500 8.500 0 1 0 .01 0M12 7.500V12l3 2")
    val timer = line("M12 5.500a7.500 7.500 0 1 0 .01 0M9.500 2.500h5M12 13V9.500M18.200 6l1.300-1.300")
    val headphones = line("M4 17v-4a8 8 0 0 1 16 0v4M4 14.500h3v5H5.500A1.500 1.500 0 0 1 4 18zM20 14.500h-3v5h1.500A1.500 1.500 0 0 0 20 18z")
    val modes = line("M4 5h7v7H4zM16.500 5a3.500 3.500 0 1 0 .01 0M7.500 14.500L11 20.500H4zM13.500 15h7v5.500h-7z")
    val bolt = solid("M13 2.500L5 13.500h5.500L10 21.500l8.500-11.500h-6z")
    val calc = line("M6 3.500h12v17H6zM9 7h6M9 11.500v.1M12 11.500v.1M15 11.500v.1M9 15.500v.1M12 15.500v.1M15 15.500v.1")
    val power = line("M12 3.500v8M7 6.500a7.500 7.500 0 1 0 10 0")
    val recents = line("M7 7h13v13H7zM4 16V4h12")
    val auto = line("M12 3a9 9 0 1 0 .01 0M8.500 16L12 7.500 15.500 16M9.800 13h4.400")
    val torch = line("M7 3h10v4l-2.500 3.500V21h-5V10.500L7 7zM7 7h10M12 13v2")
    val camera = line("M3 8h4l2-3h6l2 3h4v11H3zM12 10a3.500 3.500 0 1 0 .01 0")
    val phone = solid("M6.600 10.800c1.400 2.800 3.800 5.100 6.600 6.600l2.200-2.200c.3-.3.7-.4 1-.2 1.100.4 2.300.6 3.600.6.600 0 1 .4 1 1V20c0 .6-.4 1-1 1C10.600 21 3 13.400 3 4c0-.6.4-1 1-1h3.500c.6 0 1 .4 1 1 0 1.300.2 2.500.6 3.600.1.300 0 .700-.2 1z")
    val note = solid("M9 4.500l10-2v13.200a3 3 0 1 1-2-2.800V7L11 8.200v9.500a3 3 0 1 1-2-2.800z")
    val bell = line("M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1.500h-15zM10 20.500c1.200.8 2.800.8 4 0")
    val wifi = line("M3 9.500c5.200-4.700 12.800-4.700 18 0M6 13c3.500-3 8.500-3 12 0M9 16.300c1.800-1.500 4.200-1.500 6 0M12 19.500v.1")
    val bluetooth = line("M7 7.500l10 9-5 4.500V3l5 4.500-10 9")
    val data = line("M7 20V5M3.500 8.500L7 5l3.500 3.500M17 4v15M13.500 15.500L17 19l3.500-3.500")
    val moon = line("M20 14.500A8.500 8.500 0 1 1 9.500 4a7 7 0 0 0 10.500 10.500z")
    val vibrate = line("M8 4h8v16H8zM4.500 8v8M19.500 8v8")
    val rotate = line("M4 12a8 8 0 0 1 14-5.300L20 9M20 4v5h-5M20 12a8 8 0 0 1-14 5.300L4 15M4 20v-5h5")
    val lock = line("M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 7 0v3")
    val shot = line("M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4M12 9.500a2.500 2.500 0 1 0 .01 0")
    val gear = line("M4 7h9M17 7h3M4 17h3M11 17h9M15 5a2 2 0 1 0 .01 0M9 15a2 2 0 1 0 .01 0")
    val sun = line("M12 8a4 4 0 1 0 .01 0M12 3v1.500M12 19.500V21M3 12h1.500M19.500 12H21M5.600 5.600l1.100 1.100M17.300 17.300l1.100 1.100M5.600 18.400l1.100-1.100M17.300 6.700l1.100-1.100")
    val speaker = line("M4 9.500v5h3.500L12 18.500v-13L7.500 9.500zM15.500 9a4 4 0 0 1 0 6M18 6.500a8 8 0 0 1 0 11")
    val link = line("M10 14a4 4 0 0 0 5.700 0l3-3a4 4 0 0 0-5.700-5.700l-1.200 1.200M14 10a4 4 0 0 0-5.700 0l-3 3a4 4 0 0 0 5.700 5.700l1.200-1.200")
    val reply = line("M9.500 6L4 11.500 9.500 17M4.500 11.500H14a6 6 0 0 1 6 6v1")
    val send = line("M12 19V5M6 11l6-6 6 6")
    val folder = line("M3.500 6.500h6l2 2.500h9v10h-17z")
    val school = line("M2.500 9.500L12 5l9.500 4.500L12 14zM6.500 11.700v5c3 2.400 8 2.400 11 0v-5")
    val play = solid("M8 5.500v13a.8.8 0 0 0 1.200.7l10.300-6.500a.8.8 0 0 0 0-1.400L9.200 4.800A.8.8 0 0 0 8 5.500z")
    val pause = solid("M7 5h3.500v14H7zM13.500 5H17v14h-3.500z")
    val next = solid("M5 6v12l9-6zM15.500 6H18v12h-2.500z")
    val previous = solid("M19 6v12l-9-6zM6 6h2.500v12H6z")
}

@Composable
fun GlyphButton(icon: ImageVector, label: String, size: Dp = 24.dp, modifier: Modifier = Modifier, turn: Float = 0f, onClick: () -> Unit) =
    Box(modifier.size(size + 20.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Image(icon, null, Modifier.size(size).graphicsLayer { rotationZ = turn }) }

val FONTS get() = listOf("duenn" to tr("Fein", "Thin"), "fett" to tr("Kräftig", "Bold"), "serif" to tr("Klassisch", "Classic"), "schmal" to tr("Schmal", "Narrow"), "mono" to tr("Technisch", "Technical"), "hand" to tr("Handschrift", "Handwriting"))
fun clockStyle(font: String): Pair<FontFamily, FontWeight> = when (font) {
    "fett" -> FontFamily.SansSerif to FontWeight.Black
    "serif" -> FontFamily.Serif to FontWeight.Normal
    "schmal" -> FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD)) to FontWeight.Bold
    "mono" -> FontFamily.Monospace to FontWeight.Light
    "hand" -> FontFamily.Cursive to FontWeight.Normal
    else -> FontFamily.SansSerif to FontWeight.Light
}

@Composable
fun ClockText(now: Long, font: String, size: Int, modifier: Modifier = Modifier) {
    val d = LocalDesign.current
    val (family, weight) = remember(font) { clockStyle(font) }
    val c = LocalContext.current
    Text(DateFormat.format(if (DateFormat.is24HourFormat(c)) "HH:mm" else "h:mm", Date(now)).toString(), modifier, color = if (d.clockTint) Color(d.tint) else Color.White, fontSize = size.sp, lineHeight = (size * 1.08f).sp,
        fontFamily = family, fontWeight = weight, letterSpacing = (if (font == "duenn") -3 else -1).sp, maxLines = 1, softWrap = false, style = TextStyle(shadow = Shade))
}

@Composable
fun MusicCard(media: Media, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val t = media.track ?: return
    Column(modifier.card().clickable(onClick = onOpen).padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) { MusicDeck(media, t) }
}

/** Der Plattenspieler: rechts dreht sich die Platte mit dem Titelbild, der Fortschritt schwingt zur Musik. */
@Composable
fun MusicDeck(media: Media, t: Track) {
    val d = LocalDesign.current
    val c = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val still = remember(t.playing) { (c.applicationContext as TagesApp).model.saving || c.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode }
    var angle by remember { mutableFloatStateOf(0f) }
    var frame by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(t.progress()) }
    var held by remember { mutableStateOf<Float?>(null) }
    val swing by androidx.compose.animation.core.animateFloatAsState(if (t.playing && !still) 1f else 0f, androidx.compose.animation.core.tween(500), label = "")
    // Läuft nur, solange man es sieht und Musik spielt.
    LaunchedEffect(t, still) {
        progress = t.progress()
        if (!t.playing) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            if (still) while (true) { progress = t.progress(); delay(1000) }
            val me = Any()
            AudioWave.start(c, me)
            try {
                var last = withFrameNanos { it }
                while (true) {
                    val now = withFrameNanos { it }
                    AudioWave.read()
                    angle = (angle + (now - last) / 1e9f * 58) % 360
                    last = now; progress = t.progress(); frame++
                    delay(20)
                }
            } finally { AudioWave.stop(me) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(t.title, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(t.artist, Modifier.padding(top = 2.dp), fontSize = 14.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Vinyl(t, { angle }, { frame; AudioWave.level * swing }, swing)
    }
    if (t.duration > 0) {
        val shown = held ?: progress
        Canvas(Modifier.padding(top = 4.dp).fillMaxWidth().height(34.dp).semantics { contentDescription = tr("Fortschritt", "Progress") }.then(if (!t.seekable) Modifier else Modifier.pointerInput(t.title) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                held = (down.position.x / size.width).coerceIn(0f, 1f)
                while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; held = (e.position.x / size.width).coerceIn(0f, 1f); e.consume(); if (!e.pressed) { held?.let { media.seek(it) }; break } }
                held = null
            }
        })) {
            frame
            val y = size.height / 2; val x = size.width * shown; val w = 4.dp.toPx()
            drawLine(Color.White.copy(.22f), Offset(x, y), Offset(size.width, y), w, StrokeCap.Round)
            val path = Path(); val step = 3.dp.toPx(); val time = angle * .12f
            path.moveTo(0f, y)
            var px = 0f
            while (px < x) {
                px = minOf(px + step, x)
                // An beiden Enden läuft die Welle aus, damit der Punkt ruhig sitzt.
                val ease = minOf(1f, px / 24.dp.toPx(), (x - px) / 18.dp.toPx()).coerceAtLeast(0f) * swing
                val at = px / size.width * 3 * AudioWave.SIZE
                val i = at.toInt(); val f = at - i
                val v = AudioWave.wave[i % AudioWave.SIZE] * (1 - f) + AudioWave.wave[(i + 1) % AudioWave.SIZE] * f
                path.lineTo(px, y + (v * 11.dp.toPx() + kotlin.math.sin(px / 13.dp.toPx() + time) * 2.6f.dp.toPx()) * ease)
            }
            drawPath(path, Color(d.tint), style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(Color.White, (if (held != null) 8.dp else 5.5.dp).toPx(), Offset(x, y))
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(clock((shown * t.duration).toLong()), fontSize = 11.sp, lineHeight = 13.sp, color = Soft); Text(clock(t.duration), fontSize = 11.sp, lineHeight = 13.sp, color = Soft) }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        t.extras.getOrNull(0)?.let { ExtraButton(media, it) }
        GlyphButton(Glyphs.previous, tr("Zurück", "Previous"), 25.dp) { media.previous() }
        GlyphButton(if (t.playing) Glyphs.pause else Glyphs.play, if (t.playing) "Pause" else tr("Abspielen", "Play"), 32.dp) { media.toggle() }
        GlyphButton(Glyphs.next, tr("Weiter", "Next"), 25.dp) { media.next() }
        t.extras.getOrNull(1)?.let { ExtraButton(media, it) }
    }
}

private fun clock(ms: Long): String { val s = ms / 1000; return "" + s / 60 + ":" + (s % 60).toString().padStart(2, '0') }

@Composable
private fun ExtraButton(media: Media, e: Track.Extra) =
    Box(Modifier.size(44.dp).clip(CircleShape).clickable { media.extra(e) }.semantics { contentDescription = e.name }, Alignment.Center) { if (e.icon != null) Image(e.icon, null, Modifier.size(23.dp)) else Text(e.name.take(1), fontSize = 16.sp) }

@Composable
private fun Vinyl(t: Track, angle: () -> Float, beat: () -> Float, arm: Float) = Box(Modifier.size(104.dp, 98.dp)) {
    val tint = Color(LocalDesign.current.tint)
    Box(Modifier.size(96.dp).align(Alignment.CenterStart).graphicsLayer { val s = 1 + beat() * .045f; scaleX = s; scaleY = s }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(Color(0xFF0B0B0E), r)
            for (i in 0..8) drawCircle(Color.White.copy(if (i % 3 == 0) .13f else .06f), r * (.97f - i * .05f), style = androidx.compose.ui.graphics.drawscope.Stroke(.8.dp.toPx()))
            // Der Glanz bleibt stehen, während sich die Platte darunter dreht.
            drawCircle(Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(.2f), Color.Transparent, Color.Transparent, Color.White.copy(.2f), Color.Transparent, Color.Transparent)), r)
        }
        Box(Modifier.size(52.dp).graphicsLayer { rotationZ = angle() }.clip(CircleShape).background(tint), Alignment.Center) {
            if (t.art != null) Image(t.art, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) else Image(Glyphs.note, null, Modifier.size(26.dp), colorFilter = ColorFilter.tint(Color(0xFF1B1E2B)))
        }
        Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF0B0B0E)))
    }
    // Tonarm: liegt auf, solange Musik läuft.
    Canvas(Modifier.fillMaxSize()) {
        val pivot = Offset(size.width - 5.dp.toPx(), 8.dp.toPx())
        rotate(-14f + 32f * arm, pivot) {
            val elbow = pivot + Offset(-1.dp.toPx(), 44.dp.toPx()); val tip = elbow + Offset(-9.dp.toPx(), 13.dp.toPx())
            drawLine(Color(0xFFD5DAE2), pivot, elbow, 2.2.dp.toPx(), StrokeCap.Round); drawLine(Color(0xFFD5DAE2), elbow, tip, 2.2.dp.toPx(), StrokeCap.Round); drawCircle(tint, 3.2.dp.toPx(), tip)
        }
        drawCircle(Color(0xFFD5DAE2), 4.5.dp.toPx(), pivot); drawCircle(Color(0xFF5B616C), 2.dp.toPx(), pivot)
    }
}
