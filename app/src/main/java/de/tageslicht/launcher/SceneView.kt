package de.tageslicht.launcher

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.Random
import kotlin.math.*

/** Rechnet echte Uhrzeit in Szenenzeit um: Sonnenaufgang = 6, Sonnenuntergang = 20. */
object Sun {
    fun sceneHour(lat: Double?, lon: Double?, now: Calendar = Calendar.getInstance()): Float {
        val offset = now.timeZone.getOffset(now.timeInMillis) / 3600000.0
        val la = Math.toRadians(lat ?: 51.0)
        val lo = lon ?: (now.timeZone.rawOffset / 3600000.0 * 15 - 5)
        val n = now.get(Calendar.DAY_OF_YEAR)
        val decl = Math.toRadians(-23.44 * cos(2 * PI / 365 * (n + 10)))
        val c = (sin(Math.toRadians(-0.833)) - sin(la) * sin(decl)) / (cos(la) * cos(decl))
        val half = Math.toDegrees(acos(c.coerceIn(-1.0, 1.0))).coerceIn(15.0, 165.0) / 15
        val b = 2 * PI * (n - 81) / 364
        val noon = 12 - lo / 15 + offset - (9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b)) / 60
        val h = now.get(Calendar.HOUR_OF_DAY) + now.get(Calendar.MINUTE) / 60.0
        val sinceRise = ((h - (noon - half)) % 24 + 24) % 24
        val day = half * 2
        return (if (sinceRise < day) 6 + 14 * sinceRise / day else (20 + 10 * (sinceRise - day) / (24 - day)) % 24).toFloat()
    }
}

/** Die echte Mondphase, aus der mittleren Zeit zwischen zwei Neumonden. */
object Moon {
    /** 0 Neumond, .25 zunehmender Halbmond, .5 Vollmond, .75 abnehmender Halbmond. */
    fun phase(at: Long): Float { val d = (at - 947_182_440_000L) / 86_400_000.0 / 29.530588853; return (d - floor(d)).toFloat() }
    /** Die beleuchtete Fläche um den Nullpunkt, zunehmend gezeichnet: rechts hell. Abnehmend wird sie gespiegelt. */
    fun lit(path: Path, phase: Float, r: Float) {
        val k = cos(2 * PI.toFloat() * phase); val e = max(abs(k) * r, .01f)
        path.rewind(); path.addArc(-r, -r, r, r, -90f, 180f); path.arcTo(-e, -r, e, r, 90f, if (k > 0) -180f else 180f, false); path.close()
    }
}

/** Der lebende Hintergrund. Szenen sind in einem Raster von 390 Einheiten Breite gezeichnet. */
class SceneView(context: Context) : View(context) {
    private class Building(val x: Float, val w: Float, val h: Float, val top: Float, val windows: List<FloatArray>)

    var backdrop = Backdrop(org.json.JSONObject())
        set(v) { if (v.id != field.id) { field = v; loadPhoto(); placeChanged(); listen() } }
    /** Laufende Nummer, wählt bei Fotos das Bild. */
    var turn = 0
        set(v) { if (v != field) { field = v; loadPhoto() } }
    private val kind get() = backdrop.kind
    private var photo: Bitmap? = null
    private var oldPhoto: Bitmap? = null
    private var photoName: String? = null
    private var fadeStart = 0L

    var lat: Double? = null
    var lon: Double? = null
    var running = false
        set(v) { field = v; if (v) { refreshTime(); invalidate() }; listen() }
    var saving = false
        set(v) { field = v; invalidate(); listen() }
    /** Jahreszeit, Verkehr, Musik und Akku. */
    var life = Life()
        set(v) { if (v == field) return; val repaint = v.paintKey != field.paintKey; field = v; if (repaint) minute = -1; invalidate(); listen() }
    private val alive by lazy { LifePainter() }
    private var hearing = false
    /** Hört nur mit, solange die Fenster wirklich tanzen. */
    private fun listen() {
        val want = running && !calm && !saving && life.beat && kind == "stadt"
        if (want == hearing) return
        hearing = want
        if (want) AudioWave.start(context, this) else AudioWave.stop(this)
    }
    override fun onDetachedFromWindow() { if (hearing) { hearing = false; AudioWave.stop(this) }; super.onDetachedFromWindow() }
    var parallax = 0f
        set(v) { if (field != v) { field = v; invalidate() } }

    private var hour = 12f
    private var minute = -1L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val src = Rect()
    private val dst = RectF()
    private var start = SystemClock.uptimeMillis()
    private val mesh = FloatArray((ROWS + 1) * 4)
    private val rnd = Random(7)
    private val layers = List(3) { l ->
        buildList {
            var x = -10f
            while (x < 450) {
                val w = floatArrayOf(20f, 28f, 36f)[l] + rnd.nextFloat() * floatArrayOf(16f, 20f, 24f)[l]
                val h = floatArrayOf(95f, 65f, 28f)[l] + rnd.nextFloat() * floatArrayOf(85f, 75f, 48f)[l]
                val win = buildList {
                    var a = 5f
                    while (a < w - 6) {
                        var b = 8f
                        while (b < h - 5) { add(floatArrayOf(a, b, rnd.nextFloat(), rnd.nextFloat())); b += 11 }
                        a += 8
                    }
                }
                add(Building(x, w, h, rnd.nextFloat(), win))
                x += w + if (l == 2) rnd.nextFloat() * 5 else 0f
            }
        }
    }
    /** Tag, an dem die Baustelle eines Hauses aufmacht. 0 steht von Anfang an: nur zwei Häuser vorn. */
    private val born = layers.mapIndexed { l, list ->
        val first = if (l == 2) list.indices.filter { list[it].x > 60 && list[it].x < 300 }.sortedByDescending { list[it].h }.take(2) else emptyList()
        val rest = (list.indices - first.toSet()).shuffled(Random(31L + l)).sortedBy { !seen(list[it]) }
        val from = intArrayOf(70, 14, 1)[l]; val to = intArrayOf(Life.DONE - SPAN[0], 320, 250)[l]
        IntArray(list.size).also { b -> rest.forEachIndexed { k, i -> b[i] = from + (to - from) * k / (rest.size - 1).coerceAtLeast(1) } }
    }
    private fun seen(o: Building) = o.x + o.w > 4 && o.x < 384
    /** Baufortschritt: unter 0 noch nichts, ab 1 fertig. */
    private fun built(l: Int, i: Int, days: Float = life.age): Float { val b = born[l][i]; return if (b == 0) 1f else if (days < b) -1f else (days - b) / SPAN[l] }
    /** Wie hoch ein Haus schon ist. Erst die Grube, dann wächst der Rohbau langsam nach oben. */
    private fun tall(l: Int, i: Int): Float {
        val h = layers[l][i].h; val p = built(l, i)
        return if (p >= 1) h else if (p < PIT) 0f else min(h, h * (p - PIT) / (SHELL - PIT))
    }
    /** Fertige Häuser und offene Baustellen, so weit man sie sieht. */
    fun houses(days: Float) = layers.indices.sumOf { l -> layers[l].indices.count { seen(layers[l][it]) && built(l, it, days) >= 1 } }
    fun sites(days: Float) = layers.indices.sumOf { l -> layers[l].indices.count { seen(layers[l][it]) && built(l, it, days).let { p -> p >= 0 && p < 1 } } } + listOf(Life.TOWER to 40, Life.BRIDGE to 35, Life.WHEEL to 24).count { (d, n) -> days >= d - n && days < d }
    /** Wie weit ein großes Bauwerk ist, das am Tag [day] fertig wird. */
    private fun stage(day: Int, span: Int) = ((life.age - day + span) / span).coerceIn(0f, 1f)
    private val stars = List(90) { floatArrayOf(rnd.nextFloat() * 390, rnd.nextFloat(), rnd.nextFloat()) }
    private val clouds = List(5) { i -> floatArrayOf(rnd.nextFloat() * 500, .23f + i * .065f + rnd.nextFloat() * .03f, .6f + rnd.nextFloat() * .8f) }

    private var u = 1f
    private var vh = 844f
    private var water = 640f
    private var night = 0f
    private var sky = IntArray(3)
    private var layerBitmaps = arrayOfNulls<Bitmap>(3)
    private var reflection: Bitmap? = null
    private var skyShader: Shader? = null
    private var waterShader: Shader? = null
    private var glowShader: Shader? = null
    private var bodyX = 0f
    private var bodyY = 0f
    private var isDay = true
    private var bodyColor = 0

    /** Mittelpunkt von Sonne oder Mond in Pixeln. */
    fun bodyCenter() = PointF(bodyX * u, bodyY * u)

    fun refreshTime() {
        val m = System.currentTimeMillis() / 60000
        if (width == 0 || m == minute) return
        minute = m
        val fresh = !ready
        hour = if (backdrop.mood >= 0) backdrop.mood.toFloat() else Sun.sceneHour(lat, lon)
        // Nordlicht und Weltall sind immer Nacht, der Mond wandert trotzdem mit dem Tag.
        if (kind == "nordlicht" || kind == "weltall") hour = (21.5f + hour / 24 * 6) % 24
        // Feuerwerk gibt es nur im Dunkeln.
        if (life.fireworks && hour > 6 && hour < 21.5f) hour = 22.5f
        if (!backdrop.hasBody) return
        if (fresh) { order++; rebuild(); ready = true } else repaintLater()
    }

    /** Steht schon ein Bild, malt ein zweiter Maler das nächste im Hintergrund. So ruckelt es zur vollen Minute nicht. */
    private var ready = false
    private var order = 0
    private var painter: SceneView? = null
    private fun repaintLater() {
        val p = painter ?: SceneView(context).also { painter = it }
        val mine = ++order
        val h = hour; val now = minute; val b = backdrop; val scale = u; val high = vh; val shore = water
        val state = life; val place = lat
        loader.execute {
            p.life = state; p.lat = place; p.backdrop = b; p.u = scale; p.vh = high; p.water = shore; p.hour = h; p.minute = now
            p.canvases(); p.rebuild()
            for (x in p.layerBitmaps) x?.prepareToDraw()
            p.reflection?.prepareToDraw()
            val done = Runnable { if (mine == order) { take(p); invalidate() } }
            val gate = java.util.concurrent.CountDownLatch(1)
            main.post { try { done.run() } finally { gate.countDown() } }
            gate.await(2, java.util.concurrent.TimeUnit.SECONDS)
        }
    }
    private fun take(p: SceneView) {
        night = p.night; sky = p.sky; isDay = p.isDay; bodyX = p.bodyX; bodyY = p.bodyY; bodyColor = p.bodyColor
        skyShader = p.skyShader; glowShader = p.glowShader; waterShader = p.waterShader
        layerBitmaps = p.layerBitmaps; reflection = p.reflection
    }
    private fun canvases() {
        layerBitmaps = Array(3) { Bitmap.createBitmap((440 * u).toInt(), (LAYER_H * u).toInt(), Bitmap.Config.ARGB_8888) }
        reflection = Bitmap.createBitmap((440 * u / 2).toInt(), (((vh - water) * 1.25f + 4) * u / 2).toInt(), Bitmap.Config.ARGB_8888)
    }

    /** Echtes oder gewähltes Wetter, wird weich eingeblendet. Im Weltall gibt es keins. */
    var weather = Weather.NONE
        set(v) { if (v != field) { field = v; wetSince = SystemClock.uptimeMillis(); invalidate() } }
    private var wetSince = 0L
    private val painterOfSky by lazy { WeatherPainter() }
    private fun wet() = if (saving) 1f else ((SystemClock.uptimeMillis() - wetSince) / 1500f).coerceIn(0f, 1f)

    /** Hält die Szene an, solange etwas davor liegt. Das spart die meiste Rechenzeit. */
    var calm = false
        set(v) { if (v == field) return; val n = SystemClock.uptimeMillis(); if (v) frozen = n else start += n - frozen; field = v; if (!v) invalidate(); listen() }
    private var frozen = 0L

    fun placeChanged() { minute = -1; ready = false; refreshTime(); invalidate() }

    private fun loadPhoto() {
        val list = backdrop.photos
        val name = if (kind == "fotos" && list.isNotEmpty()) list[Math.floorMod(turn, list.size)] else null
        if (name == photoName) return
        photoName = name
        if (name == null) { photo = null; oldPhoto = null; invalidate(); return }
        loader.execute {
            val o = BitmapFactory.Options()
            if (width in 1..500) o.inSampleSize = 4
            val b = BitmapFactory.decodeFile(java.io.File(context.filesDir, "bg/" + name).path, o)
            main.post { if (photoName == name && b != null) { oldPhoto = photo; photo = b; fadeStart = SystemClock.uptimeMillis(); invalidate() } }
        }
    }

    /** Standbild, zum Beispiel als System-Hintergrund. */
    fun snapshot(): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { val r = running; running = false; draw(Canvas(it)); running = r }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        u = w / 390f; vh = h / u; water = vh * .758f
        canvases()
        minute = -1; ready = false
        refreshTime()
    }

    private fun rebuild() {
        if (!backdrop.hasBody) return
        val h = hour
        night = (if (h < 12) (7 - h) / 1.5f else (h - 18) / 2.5f).coerceIn(0f, 1f)
        var i = 0
        while (h > KEYS[i + 1].first) i++
        val p = (h - KEYS[i].first) / (KEYS[i + 1].first - KEYS[i].first)
        sky = IntArray(3) { mix(KEYS[i].second[it], KEYS[i + 1].second[it], p) }
        isDay = h >= 6 && h < 20
        val q = if (isDay) (h - 6) / 14 else ((h + 4) % 24) / 10
        bodyX = 45 + 300 * q
        bodyY = water - 50 - vh * .2725f * sin(PI.toFloat() * q)
        bodyColor = if (isDay) mix(0xFFFFAA64.toInt(), 0xFFFFF8DC.toInt(), ((water - 50 - bodyY) / 130).coerceIn(0f, 1f)) else 0xFFDEE2FF.toInt()
        skyShader = LinearGradient(0f, 0f, 0f, water, intArrayOf(sky[0], sky[1], sky[2]), floatArrayOf(0f, .55f, .95f), Shader.TileMode.CLAMP)
        glowShader = RadialGradient(bodyX, bodyY, if (isDay) 170f else 90f,
            intArrayOf(alpha(bodyColor, if (isDay) .75f else .35f), alpha(bodyColor, .2f), alpha(bodyColor, 0f)), floatArrayOf(0f, .3f, 1f), Shader.TileMode.CLAMP)
        waterShader = LinearGradient(0f, water, 0f, vh, alpha(mix(sky[0], 0xFF080E24.toInt(), .4f), .25f), alpha(mix(sky[0], 0xFF080C20.toInt(), .75f), .88f), Shader.TileMode.CLAMP)
        for (l in 0..2) drawLayer(l)
        val r = reflection ?: return
        r.eraseColor(0)
        val c = Canvas(r)
        c.scale(u / 2, -u / 2)
        c.translate(0f, -water)
        drawSky(c)
        drawBody(c)
        for (l in 0..2) drawLayerBitmap(c, l, 0f)
    }

    private fun drawLayer(l: Int) {
        val b = layerBitmaps[l] ?: return
        b.eraseColor(0)
        val c = Canvas(b)
        c.scale(u, u)
        when (kind) {
            "berge" -> { mountains(c, l); return }
            "nordlicht" -> { forest(c, l); return }
            "meer" -> { coast(c, l); return }
            "weltall" -> return
        }
        val wall = mix(sky[2], mix(0xFF203256.toInt(), 0xFF080B1E.toInt(), night), floatArrayOf(.42f, .7f, .94f)[l])
        val base = LAYER_H
        val snow = mix(sky[2], mix(0xFFF7FAFF.toInt(), 0xFF7F8DB8.toInt(), night), floatArrayOf(.6f, .8f, .95f)[l])
        paint.color = wall
        val tower = stage(Life.TOWER, 40)
        if (l == 1 && tower > 0) {
            c.save(); c.clipRect(0f, base - 250 * tower, 440f, base)
            path.rewind(); path.moveTo(261f, base); path.lineTo(265.5f, base - 210); path.lineTo(270.5f, base - 210); path.lineTo(275f, base); path.close()
            c.drawPath(path, paint)
            c.drawCircle(268f, base - 188, 12f, paint)
            c.drawRect(267f, base - 248, 269f, base - 206, paint)
            if (life.snowy) { paint.color = snow; c.drawArc(256f, base - 200, 280f, base - 176, 205f, 130f, false, paint) }
            if (tower == 1f) { paint.color = alpha(0xFFFFD68C.toInt(), night * .9f); c.drawRect(258f, base - 189, 278f, base - 187, paint) }
            c.restore()
        }
        for ((i, o) in layers[l].withIndex()) {
            val p = built(l, i); if (p < 0) continue
            val tall = tall(l, i)
            if (p < 1) { site(c, l, o, p, tall, wall); continue }
            val y = base - tall
            paint.color = wall
            c.drawRect(o.x, y, o.x + o.w + .6f, base, paint)
            if (o.top > .75f) c.drawRect(o.x + o.w / 2 - 1, y - 16, o.x + o.w / 2 + 1, y, paint)
            else if (o.top < .22f) { path.rewind(); path.moveTo(o.x, y); path.lineTo(o.x + o.w / 2, y - 13); path.lineTo(o.x + o.w, y); path.close(); c.drawPath(path, paint) }
            if (life.snowy) {
                paint.color = snow
                if (o.top < .22f) { paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND; path.rewind(); path.moveTo(o.x + .5f, y - .5f); path.lineTo(o.x + o.w / 2, y - 13.5f); path.lineTo(o.x + o.w - .5f, y - .5f); c.drawPath(path, paint); paint.style = Paint.Style.FILL }
                else c.drawRoundRect(o.x - 1, y - 2.8f, o.x + o.w + 1, y + 1.4f, 2f, 2f, paint)
            }
            for (w in o.windows) {
                if (w[1] > tall - 5) continue
                val on = w[2] < night * life.lit && sin(minute % 100000 * .12f + w[3] * 60) > -.85f
                paint.color = if (on) alpha(if (w[3] > .8f) 0xFFAAD2FF.toInt() else 0xFFFFCD7D.toInt(), floatArrayOf(.5f, .7f, .9f)[l])
                else alpha(Color.WHITE, .07f * (1 - night) + .015f)
                c.drawRect(o.x + w[0], y + w[1], o.x + w[0] + 3.5f, y + w[1] + 5, paint)
            }
        }
        if (l == 2) { stage(Life.BRIDGE, 35).let { if (it > 0) bridge(c, it) }; if (life.days >= Life.PARK) park(c) }
    }

    /** Eine Baustelle. Alles hängt fließend an [p]: das Loch, der Rohbau, die Fassade und zuletzt der Abbau des Gerüsts. */
    private fun site(c: Canvas, l: Int, o: Building, p: Float, tall: Float, wall: Int) {
        val base = LAYER_H; val far = floatArrayOf(.45f, .7f, 1f)[l]; val right = o.x + o.w
        fun tone(day: Long, dark: Long) = mix(wall, mix(day.toInt(), dark.toInt(), night), far)
        // Das Loch wird breiter und tiefer, daneben wächst der Erdhaufen. Steht das Haus darin, verschwindet beides wieder.
        val dug = (p / PIT).coerceIn(0f, 1f); val gone = ((p - PIT) / .14f).coerceIn(0f, 1f)
        if (gone < 1) {
            val g = EARTH * min(p / .012f, 1f) * (1 - gone); val heap = 15 * sqrt(dug) * (1 - gone)
            paint.color = tone(0xFFA9825A, 0xFF33291F)
            path.rewind(); path.moveTo(o.x - 1, base); path.lineTo(o.x, base - g); path.lineTo(right - 12, base - g); path.lineTo(right - 6, base - g - heap); path.lineTo(right - 2, base - g - heap * .8f); path.lineTo(right + 1, base); path.close(); c.drawPath(path, paint)
            val x = pit(o); val wide = (right - 10 - x) * (.12f + .88f * dug); val deep = (EARTH - 3) * dug * (1 - gone)
            paint.color = tone(0xFF5E4430, 0xFF17120F)
            path.rewind(); path.moveTo(x, base - g - .2f); path.lineTo(x + wide, base - g - .2f); path.lineTo(x + wide * .86f, base - g + deep); path.lineTo(x + wide * .14f, base - g + deep); path.close(); c.drawPath(path, paint)
        }
        if (p < PIT) return
        val y = base - tall; val end = ((p - SHELL) / (1 - SHELL)).coerceIn(0f, 1f)
        // Die obersten zwei Stockwerke sind noch offen, man sieht den Himmel durch. Am Ende schließen auch sie sich.
        val solid = min(base, y + 22 * (1 - (end / .25f).coerceIn(0f, 1f)))
        paint.color = tone(0xFF8D929C, 0xFF242838); c.drawRect(o.x, solid, right + .6f, base, paint)
        // Die Farbe kommt von unten nach oben auf den Beton.
        val done = base - o.h * ((end - .2f) / .45f).coerceIn(0f, 1f)
        if (done < base) { paint.color = wall; c.drawRect(o.x, max(done, solid), right + .6f, base, paint) }
        if (solid > y) {
            paint.color = tone(0xFF7B808B, 0xFF1D2130)
            var x = o.x; while (x < right - 1) { c.drawRect(x, y, x + 1.4f, solid, paint); x += 8 }; c.drawRect(right - 1.4f, y, right, solid, paint)
            // Decken liegen fest auf ihrer Höhe. Die oberste wird gerade von links nach rechts gegossen.
            var s = base - 11; while (s > y) { if (s < solid) c.drawRect(o.x, s, o.x + o.w * ((s - y) / 7).coerceIn(0f, 1f), s + 1.6f, paint); s -= 11 }
            if (end > 0) c.drawRect(o.x, y, right, y + 1.6f, paint)
        }
        val roof = ((end - .35f) / .3f).coerceIn(0f, 1f)
        if (roof > 0) { paint.color = wall
            if (o.top > .75f) c.drawRect(o.x + o.w / 2 - 1, y - 16 * roof, o.x + o.w / 2 + 1, y, paint)
            else if (o.top < .22f) { path.rewind(); path.moveTo(o.x, y); path.lineTo(o.x + o.w / 2, y - 13 * roof); path.lineTo(right, y); path.close(); c.drawPath(path, paint) } }
        // Die Fenster sitzen schon da, wo sie später sind. In den letzten Tagen zieht eine Wohnung nach der anderen ein.
        for (w in o.windows) { val wy = base - o.h + w[1]; if (wy <= solid || w[1] > o.h - 5) continue
            val home = w[3] < (end - .7f) / .3f && w[2] < night * life.lit
            paint.color = if (home) alpha(0xFFFFCD7D.toInt(), floatArrayOf(.5f, .7f, .9f)[l]) else if (wy > done) alpha(Color.WHITE, .07f * (1 - night) + .015f) else tone(0xFF5A5F6B, 0xFF10131F)
            c.drawRect(o.x + w[0], wy, o.x + w[0] + 3.5f, wy + 5, paint) }
        // Das Gerüst wächst mit und wird zum Schluss von oben abgebaut.
        val high = y - 3 + (o.h + 3) * ((end - .7f) / .3f).coerceIn(0f, 1f)
        paint.color = tone(0xFFD08A45, 0xFF5B4030)
        for (x in floatArrayOf(o.x - 1.5f, o.x + o.w / 2, right + .7f)) if (high < base) c.drawRect(x, high, x + .9f, base, paint)
        var s = base - 11; while (s > high + 1) { c.drawRect(o.x - 1.5f, s, right + 1.6f, s + .8f, paint); s -= 11 }
        // Gegen den Staub wird ein Netz heruntergelassen.
        val net = ((end - .1f) / .25f).coerceIn(0f, 1f)
        if (net > 0 && high < y + o.h * net) { paint.color = alpha(tone(0xFF6FB08A, 0xFF1F3A34), .4f); c.drawRect(o.x - 1, max(y - 1, high), o.x + o.w / 2, y + o.h * net, paint) }
    }
    /** Linker Rand der Grube, davor steht der Bagger. */
    private fun pit(o: Building) = o.x + o.w * .34f

    /** Der Bagger gräbt: Arm runter ins Loch, hoch, zur Seite, auskippen. */
    private fun digger(c: Canvas, l: Int, o: Building, p: Float, t: Float, dx: Float) {
        val far = floatArrayOf(.45f, .7f, 1f)[l]; val dug = (p / PIT).coerceIn(0f, 1f); val x = o.x + 2 + dx; val y = water - EARTH * min(p / .012f, 1f)
        fun tone(day: Long, dark: Long) = mix(sky[2], mix(day.toInt(), dark.toInt(), night), far)
        val beat = t * .9f + o.x; val dip = (1 + sin(beat)) / 2; val swing = (1 + cos(beat)) / 2
        paint.color = tone(0xFF2B2B30, 0xFF0C0D14); c.drawRoundRect(x, y - 4.5f, x + 15, y, 2.2f, 2.2f, paint)
        val body = tone(0xFFF2B233, 0xFF7A5A22)
        paint.color = body; c.drawRect(x + 1, y - 12, x + 14, y - 4.5f, paint); c.drawRect(x + 2, y - 19, x + 9, y - 12, paint)
        paint.color = tone(0xFFBFE3F2, 0xFF39455E); c.drawRect(x + 5, y - 17.5f, x + 8, y - 13, paint)
        val elbowX = x + 20 + 3 * swing; val elbowY = y - 23 + 4 * dip; val handX = x + 23 + 7 * swing; val handY = y - 13 + dip * (11 + 9 * dug)
        paint.color = body; paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.2f; paint.strokeJoin = Paint.Join.ROUND
        path.rewind(); path.moveTo(x + 12, y - 10); path.lineTo(elbowX, elbowY); path.lineTo(handX, handY); c.drawPath(path, paint); paint.style = Paint.Style.FILL
        c.drawRect(handX - 3.5f, handY - 1, handX + 2.5f, handY + 3.5f, paint)
        // Beim Hochziehen ist Erde in der Schaufel.
        if (cos(beat) < 0) { paint.color = tone(0xFF8A6543, 0xFF2A2119); c.drawCircle(handX - .5f, handY - 1, 2.2f, paint) }
        if (sin(t * 5 + o.x) > 0) { paint.color = alpha(0xFFFFA526.toInt(), .9f); c.drawCircle(x + 5.5f, y - 20, 1.5f, paint) }
    }

    /** Ein Kran, der sich langsam dreht: der Ausleger wird dabei kürzer und länger. */
    private fun crane(c: Canvas, l: Int, x: Float, foot: Float, top: Float, reach: Float, t: Float, seed: Int) {
        val far = floatArrayOf(.4f, .65f, .95f)[l]; val turn = cos(t * .13f + seed * 1.9f); val tip = x + turn * reach; val back = x - turn * reach * .35f
        val col = mix(sky[2], mix(0xFFF0A92E.toInt(), 0xFF5E4726.toInt(), night), far)
        paint.color = col; c.drawRect(x - .9f, top - 5, x + .9f, foot, paint); c.drawRect(min(tip, back), top, max(tip, back), top + 1.4f, paint)
        paint.strokeWidth = .5f; c.drawLine(x, top - 5, tip, top, paint); c.drawLine(x, top - 5, back, top, paint)
        paint.color = mix(col, Color.BLACK, .45f); c.drawRect(back - 2.2f, top, back + 2.2f, top + 4, paint)
        val hook = x + (tip - x) * (.62f + .25f * sin(t * .21f + seed)); val drop = top + 9 + 5 * sin(t * .17f + seed * 2)
        c.drawLine(hook, top + 1, hook, drop, paint); c.drawRect(hook - 2.6f, drop, hook + 2.6f, drop + 1.8f, paint)
        if (night > .3f && sin(t * 2.6f + seed) > 0) { paint.color = alpha(0xFFFF5A5A.toInt(), far); c.drawCircle(x, top - 6, 1.7f, paint) }
    }

    /** Was sich auf den Baustellen bewegt: Kräne, Warnlichter und das Blitzen beim Schweißen. */
    private fun works(c: Canvas, l: Int, t: Float, dx: Float) {
        if (life.days >= Life.DONE) return
        for ((i, o) in layers[l].withIndex()) {
            val p = built(l, i); if (p < 0 || p >= 1 || !seen(o)) continue
            if (p < PIT) { digger(c, l, o, p, t, dx); continue }
            val y = water - tall(l, i)
            // Der Kran wird auf- und abgebaut, statt einfach da zu sein.
            val up = min((p - PIT) / .05f, (SHELL + .12f - p) / .06f).coerceIn(0f, 1f)
            if (up > 0) { val full = water - o.h - 17; crane(c, l, o.x + o.w * .3f + dx, y, y + (full - y) * up, (o.w * .5f + 13) * up, t, i + l * 5) }
            if (l > 0 && p < SHELL && sin(t * .6f + i * 2) > .55f && sin(t * 31) > .1f) { val sx = o.x + o.w * .7f + dx; paint.color = alpha(0xFF9FD8FF.toInt(), .3f); c.drawCircle(sx, y + 10, 5f, paint); paint.color = Color.WHITE; c.drawCircle(sx, y + 10, 1.2f, paint) }
        }
        if (l == 1) stage(Life.TOWER, 40).let { s -> if (s > 0 && s < 1) crane(c, 1, 279f + dx, water, water - 250 * s - 16, 22f, t, 3) }
        if (l == 2) stage(Life.BRIDGE, 35).let { s -> if (s > 0 && s < 1) crane(c, 2, 342f + dx, water, water - 112, 40f, t, 7) }
    }

    /** Bäume in den Farben der Jahreszeit. Sie werden nacheinander gepflanzt und wachsen zwei Monate lang. */
    private fun park(c: Canvas) {
        val r = Random(8)
        for (i in 0 until 7) {
            val x = 58f + i * 15 + r.nextFloat() * 6; val size = 30 + r.nextFloat() * 13; val pick = r.nextFloat()
            val age = (life.age - Life.PARK - i * 4) / 60f; if (age < 0) continue
            val h = size * (.12f + .88f * sqrt(min(age, 1f)))
            val leaf = when (life.season) { "herbst" -> if (pick < .5f) 0xFFD07A2E else 0xFFB8492B; "fruehling" -> if (pick < .5f) 0xFFF0A8C4 else 0xFF7DB765; "winter", "silvester" -> 0xFFDCE6F5; else -> if (pick < .5f) 0xFF4C8A52 else 0xFF5F9E57 }.toInt()
            paint.color = mix(0xFF4A3428.toInt(), 0xFF120E16.toInt(), night); c.drawRect(x - 1.2f, LAYER_H - h * .6f, x + 1.2f, LAYER_H, paint)
            paint.color = mix(leaf, 0xFF0D1626.toInt(), night * .78f); c.drawCircle(x, LAYER_H - h * .75f, h * .25f, paint); c.drawCircle(x - h * .17f, LAYER_H - h * .57f, h * .21f, paint); c.drawCircle(x + h * .17f, LAYER_H - h * .57f, h * .21f, paint)
        }
    }

    /** Hängebrücke am rechten Ufer, nachts mit einer Lichterkette. */
    private fun bridge(c: Canvas, done: Float) {
        val col = mix(0xFFC2543F.toInt(), 0xFF3A2136.toInt(), night); val road = LAYER_H - 27; val top = LAYER_H - 92
        paint.color = col
        // Erst wachsen die Türme, dann kommt die Straße von beiden Seiten, zuletzt die Seile.
        if (done < 1) {
            val up = LAYER_H - 92 * min(done / .45f, 1f); val way = ((done - .45f) / .3f).coerceIn(0f, 1f)
            for (x in floatArrayOf(300f, 384f)) { c.drawRect(x - 4, up, x - 1.6f, LAYER_H, paint); c.drawRect(x + 1.6f, up, x + 4, LAYER_H, paint); for (k in 0..2) if (top + 8 + k * 18 > up) c.drawRect(x - 4, top + 8 + k * 18, x + 4, top + 10 + k * 18, paint) }
            if (way > 0) { c.drawRect(262f, road, 262 + 80 * way, road + 3, paint); c.drawRect(440 - 98 * way, road, 440f, road + 3, paint) }
            if (done < .75f) return
        } else c.drawRect(262f, road, 440f, road + 3, paint)
        c.save(); if (done < 1) c.clipRect(262f, 0f, 262 + 178 * (done - .75f) / .25f, LAYER_H)
        for (x in floatArrayOf(300f, 384f)) { c.drawRect(x - 4, top, x - 1.6f, LAYER_H, paint); c.drawRect(x + 1.6f, top, x + 4, LAYER_H, paint); for (k in 0..2) c.drawRect(x - 4, top + 8 + k * 18, x + 4, top + 10 + k * 18, paint) }
        // Das Seil hängt zwischen den Türmen durch und läuft außen zum Ufer aus.
        fun rope(x: Float): Float { val f = if (x < 300) (300 - x) / 38 else if (x > 384) (x - 384) / 56 else 1 - abs((x - 342) / 42).let { it * it }; return top + 2 + (road - top - 8) * f.coerceIn(0f, 1f) }
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; path.rewind(); path.moveTo(262f, rope(262f)); var x = 264f; while (x <= 440) { path.lineTo(x, rope(x)); x += 2 }; c.drawPath(path, paint)
        paint.strokeWidth = .6f; x = 266f; while (x < 440) { c.drawLine(x, rope(x), x, road, paint); x += 6 }
        paint.style = Paint.Style.FILL
        if (night > .2f && done == 1f) { paint.color = alpha(0xFFFFE2A0.toInt(), .9f * night); x = 266f; while (x < 440) { c.drawCircle(x, rope(x), 1.1f, paint); x += 12 } }
        c.restore()
    }

    private var spots: List<FloatArray> = emptyList()
    private var spotDays = -1
    /** Ungelesene Mitteilungen: je ein Fenster in der Farbe der App, in der vorderen Häuserreihe. */
    private fun lamps(c: Canvas, t: Float, dx: Float) {
        if (life.lights.isEmpty()) return
        if (spotDays != life.days) {
            spotDays = life.days
            // Bahn und Brücke verdecken den unteren Teil, dort wäre das Licht nicht zu sehen.
            spots = layers[2].flatMapIndexed { i, o -> val h = tall(2, i); if (built(2, i) < 1 || o.x < 34 || o.x > 372) emptyList() else o.windows.filter { h - it[1] > 27 && it[1] < h }.map { floatArrayOf(o.x + it[0] + 1.75f, h - it[1] - 2.5f, i.toFloat()) } }.shuffled(kotlin.random.Random(5)).let { all -> val used = HashSet<Float>(); all.sortedBy { if (used.add(it[2])) 0 else 1 } }
        }
        if (spots.isEmpty()) return
        for ((i, col) in life.lights.take(spots.size).withIndex()) {
            val s = spots[i]; val x = s[0] + dx; val y = water - s[1]; val glow = .75f + .25f * sin(t * 1.7f + i)
            for (k in 0..2) { paint.color = alpha(col, .17f * glow); c.drawCircle(x, y, 12f - k * 3.4f, paint) }
            paint.color = mix(col, Color.WHITE, .3f * glow); c.drawRect(x - 2.6f, y - 3.4f, x + 2.6f, y + 3.4f, paint)
        }
    }

    private fun tone(l: Int, day: Int, dark: Int) = mix(sky[2], mix(day, dark, night), floatArrayOf(.4f, .7f, .93f)[l])

    private fun ridge(c: Canvas, seed: Long, low: Float, high: Float, step: Float, color: Int, snow: Boolean) {
        val r = Random(seed)
        val pts = ArrayList<PointF>()
        var x = -20f; var up = true
        while (x < 480) { pts.add(PointF(x, LAYER_H - if (up) low + (high - low) * (.55f + r.nextFloat() * .45f) else low + (high - low) * r.nextFloat() * .35f)); x += step * (.7f + r.nextFloat() * .6f); up = !up }
        path.rewind(); path.moveTo(-20f, LAYER_H); pts.forEach { path.lineTo(it.x, it.y) }; path.lineTo(480f, LAYER_H); path.close()
        paint.color = color; c.drawPath(path, paint)
        // Schattenseite und Schnee geben den Gipfeln Form
        for (i in 1 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]; val z = pts[i - 1]
            if (a.y > z.y || a.y > b.y) continue
            paint.color = alpha(Color.BLACK, .1f)
            path.rewind(); path.moveTo(a.x, a.y); path.lineTo(b.x, b.y); path.lineTo(a.x + (b.x - a.x) * .25f, LAYER_H); path.close(); c.drawPath(path, paint)
            if (snow) {
                val t = .34f
                val lx = a.x + (z.x - a.x) * t; val ly = a.y + (z.y - a.y) * t; val rx = a.x + (b.x - a.x) * t; val ry = a.y + (b.y - a.y) * t
                paint.color = alpha(mix(Color.WHITE, sky[1], .25f + night * .4f), .9f)
                path.rewind(); path.moveTo(a.x, a.y); path.lineTo(rx, ry); path.lineTo(a.x + (rx - a.x) * .45f, ry - 5); path.lineTo(a.x + 1, max(ly, ry) + 3); path.lineTo(a.x + (lx - a.x) * .5f, ly - 5); path.lineTo(lx, ly); path.close(); c.drawPath(path, paint)
            }
        }
    }

    private fun pine(c: Canvas, x: Float, base: Float, h: Float, color: Int, snow: Boolean) {
        paint.color = color
        c.drawRect(x - h * .03f, base - h * .2f, x + h * .03f, base, paint)
        for (i in 0..3) {
            val top = base - h + i * h * .2f; val w = h * (.12f + i * .055f); val bottom = top + h * .32f
            paint.color = color
            path.rewind(); path.moveTo(x, top); path.lineTo(x + w, bottom); path.lineTo(x - w, bottom); path.close(); c.drawPath(path, paint)
            if (snow) { paint.color = alpha(0xFFDCE6FF.toInt(), .5f); path.rewind(); path.moveTo(x, top); path.lineTo(x - w, bottom); path.lineTo(x - w * .35f, bottom - h * .05f); path.close(); c.drawPath(path, paint) }
        }
    }

    private fun mountains(c: Canvas, l: Int) {
        val col = tone(l, 0xFF2D4A5E.toInt(), 0xFF070D1A.toInt())
        when (l) {
            0 -> ridge(c, 11, 90f, 225f, 52f, col, true)
            1 -> ridge(c, 5, 40f, 130f, 44f, col, life.snowy)
            else -> { val r = Random(3); var x = -8f; while (x < 450) { val tall = 26 + r.nextFloat() * 42; val shade = mix(col, Color.BLACK, r.nextFloat() * .18f); pine(c, x, LAYER_H, tall, if (life.season == "herbst" && (tall * 7).toInt() % 3 == 0) mix(shade, 0xFFD07A2E.toInt(), .55f - .35f * night) else shade, life.snowy); x += 7 + r.nextFloat() * 9 } }
        }
    }

    private fun forest(c: Canvas, l: Int) {
        val col = tone(l, 0xFF20344E.toInt(), 0xFF060B18.toInt())
        when (l) {
            0 -> ridge(c, 21, 50f, 150f, 70f, mix(col, 0xFF8FA6D8.toInt(), .22f), true)
            1 -> { val r = Random(9); var x = -8f; while (x < 450) { pine(c, x, LAYER_H, 50 + r.nextFloat() * 55, col, true); x += 13 + r.nextFloat() * 9 } }
            else -> {
                paint.color = mix(0xFFC9D6F5.toInt(), 0xFF26345C.toInt(), night * .75f); c.drawOval(-60f, LAYER_H - 24, 260f, LAYER_H + 40, paint); c.drawOval(170f, LAYER_H - 17, 520f, LAYER_H + 40, paint)
                pine(c, 30f, LAYER_H - 8, 118f, col, true); pine(c, 66f, LAYER_H - 10, 84f, col, true); pine(c, 372f, LAYER_H - 6, 128f, col, true); pine(c, 412f, LAYER_H - 6, 96f, col, true)
                // Hütte mit Licht
                paint.color = 0xFF2A1C1E.toInt(); c.drawRect(196f, LAYER_H - 42, 250f, LAYER_H - 12, paint)
                paint.color = 0xFFD5DFF8.toInt(); path.rewind(); path.moveTo(188f, LAYER_H - 40); path.lineTo(223f, LAYER_H - 68); path.lineTo(258f, LAYER_H - 40); path.close(); c.drawPath(path, paint)
                paint.color = 0xFFFFCB74.toInt(); c.drawRect(204f, LAYER_H - 35, 215f, LAYER_H - 24, paint); c.drawRect(230f, LAYER_H - 35, 241f, LAYER_H - 24, paint)
            }
        }
    }

    private fun coast(c: Canvas, l: Int) {
        val col = tone(l, 0xFF2B4B63.toInt(), 0xFF080E1C.toInt())
        when (l) {
            0 -> { paint.color = col; c.drawOval(-70f, LAYER_H - 26, 130f, LAYER_H + 30, paint); c.drawOval(70f, LAYER_H - 14, 230f, LAYER_H + 20, paint) }
            1 -> {
                paint.color = col; path.rewind(); path.moveTo(236f, LAYER_H); path.lineTo(256f, LAYER_H - 26); path.lineTo(290f, LAYER_H - 40); path.lineTo(340f, LAYER_H - 36); path.lineTo(450f, LAYER_H - 62); path.lineTo(450f, LAYER_H); path.close(); c.drawPath(path, paint)
                if (life.snowy) { paint.color = mix(0xFFF7FAFF.toInt(), 0xFF7F8DB8.toInt(), night); path.rewind(); path.moveTo(254f, LAYER_H - 24); path.lineTo(290f, LAYER_H - 41); path.lineTo(340f, LAYER_H - 37); path.lineTo(450f, LAYER_H - 63); path.lineTo(450f, LAYER_H - 54); path.lineTo(340f, LAYER_H - 31); path.lineTo(290f, LAYER_H - 34); path.close(); c.drawPath(path, paint) }
                val white = mix(0xFFF3EEE6.toInt(), 0xFF46506F.toInt(), night); val red = mix(0xFFC9493F.toInt(), 0xFF5A2536.toInt(), night)
                for (i in 0..5) { paint.color = if (i % 2 == 0) white else red; val a = 11 - i * .8f; val b = a - .8f; val y = LAYER_H - 38 - i * 17; path.rewind(); path.moveTo(304 - a, y); path.lineTo(304 - b, y - 17); path.lineTo(304 + b, y - 17); path.lineTo(304 + a, y); path.close(); c.drawPath(path, paint) }
                paint.color = mix(0xFF2D3448.toInt(), 0xFF10141F.toInt(), night); c.drawRect(295f, LAYER_H - 143, 313f, LAYER_H - 140, paint)
                paint.color = mix(0xFFBFD6E4.toInt(), 0xFFFFE7A8.toInt(), night); c.drawRect(298.5f, LAYER_H - 155, 309.5f, LAYER_H - 143, paint)
                paint.color = red; path.rewind(); path.moveTo(295f, LAYER_H - 155); path.lineTo(304f, LAYER_H - 166); path.lineTo(313f, LAYER_H - 155); path.close(); c.drawPath(path, paint)
            }
        }
    }

    private fun aurora(c: Canvas, t: Float) {
        for (b in 0..2) {
            val base = vh * (.34f + b * .07f)
            var x = -10f
            while (x < 400) {
                val y = base + sin(x * .013f + t * .13f + b * 2) * 38 + sin(x * .031f - t * .21f) * 14
                val h = 95 + 45 * sin(x * .05f + t * .5f + b)
                val a = (.10f + .07f * sin(x * .024f + t * .35f + b * 1.7f)).coerceAtLeast(.02f)
                paint.color = alpha(if (b == 1) 0xFF7FE0FF.toInt() else if (b == 2) 0xFFB58CFF.toInt() else 0xFF62F5B0.toInt(), a)
                for (k in 0..4) c.drawRect(x, y - h * (1 - k * .19f), x + 5.2f, y, paint)
                x += 5
            }
        }
    }

    private fun drawSpace(c: Canvas, t: Float) {
        shaderPaint.shader = LinearGradient(0f, 0f, 390f, vh, intArrayOf(0xFF05060F.toInt(), 0xFF141236.toInt(), 0xFF2A1440.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 390f, vh, shaderPaint)
        for (n in 0..2) {
            val x = 90 + n * 110 + sin(t * .04f + n) * 30; val y = vh * (.3f + n * .22f)
            shaderPaint.shader = RadialGradient(x, y, 190f, alpha(intArrayOf(0xFF5B4BD6.toInt(), 0xFFC24B8E.toInt(), 0xFF2D7DB8.toInt())[n], .3f), 0, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 390f, vh, shaderPaint)
        }
        for (k in 0..1) for (s in stars) {
            paint.color = alpha(Color.WHITE, .3f + .6f * abs(sin(t * .7f + s[2] * 20 + k)))
            c.drawCircle((s[0] + k * 173 + t * (.3f + s[2]) - parallax * 20 * (s[2] + .3f) + 780) % 390, (s[1] * vh + k * 311) % vh, .5f + s[2] * .8f, paint)
        }
        fun planet(x: Float, y: Float, r: Float, light: Int, dark: Int) {
            shaderPaint.shader = RadialGradient(x - r * .4f, y - r * .45f, r * 1.7f, light, dark, Shader.TileMode.CLAMP); c.drawCircle(x, y, r, shaderPaint)
        }
        val dx = parallax * -22
        planet(330 + dx * .6f, vh * .62f + sin(t * .2f) * 5, 17f, 0xFFFFC9A0.toInt(), 0xFF5B2333.toInt())
        planet(60 + dx * .4f, vh * .7f + sin(t * .17f + 2) * 5, 10f, 0xFFBFE8FF.toInt(), 0xFF1B3F66.toInt())
        ring.set(bodyX - 82, bodyY - 17, bodyX + 82, bodyY + 17)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 7f; paint.color = alpha(0xFFE9C9A6.toInt(), .55f)
        c.save(); c.rotate(-18f, bodyX, bodyY); c.drawArc(ring, 180f, 180f, false, paint); c.restore()
        paint.style = Paint.Style.FILL
        planet(bodyX, bodyY, 46f, 0xFFF4D7A8.toInt(), 0xFF6A3F63.toInt())
        paint.style = Paint.Style.STROKE
        paint.color = alpha(0xFFE9C9A6.toInt(), .8f)
        c.save(); c.rotate(-18f, bodyX, bodyY); c.drawArc(ring, 0f, 180f, false, paint); c.restore()
        paint.style = Paint.Style.FILL
    }
    private val ring = RectF()

    private fun drawGradient(c: Canvas, t: Float) {
        shaderPaint.shader = LinearGradient(0f, 0f, 120f, vh, backdrop.c1, backdrop.c2, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 390f, vh, shaderPaint)
        val blobs = intArrayOf(mix(backdrop.c1, Color.WHITE, .3f), backdrop.c2, mix(backdrop.c1, backdrop.c2, .5f), mix(backdrop.c2, Color.WHITE, .25f))
        for ((i, col) in blobs.withIndex()) {
            val x = 195 + sin(t * (.09f + i * .023f) + i * 1.9f) * 170 - parallax * 30; val y = vh * (.2f + i * .2f) + sin(t * (.07f + i * .017f) + i) * 90
            shaderPaint.shader = RadialGradient(x, y, 230f, alpha(col, .5f), alpha(col, 0f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 390f, vh, shaderPaint)
        }
    }

    private fun drawPhoto(c: Canvas, b: Bitmap, a: Float) {
        // Etwas breiter als der Schirm, damit das Bild beim Wischen mitwandert
        val s = max(width * 1.08f / b.width, height.toFloat() / b.height)
        val w = b.width * s; val h = b.height * s
        val x = (width - w) / 2 + (.5f - parallax) * width * .04f; val y = (height - h) / 2
        dst.set(x, y, x + w, y + h)
        bmpPaint.alpha = (a * 255).toInt(); c.drawBitmap(b, null, dst, bmpPaint); bmpPaint.alpha = 255
    }

    private fun drawLayerBitmap(c: Canvas, l: Int, dx: Float) {
        val b = layerBitmaps[l] ?: return
        dst.set(dx, water - LAYER_H, dx + 440, water)
        c.drawBitmap(b, null, dst, bmpPaint)
    }

    private fun drawSky(c: Canvas) {
        shaderPaint.shader = skyShader
        c.drawRect(0f, 0f, 440f, water, shaderPaint)
    }

    private val moon = Path()
    private fun drawBody(c: Canvas) {
        shaderPaint.shader = glowShader
        c.drawRect(0f, 0f, 440f, water, shaderPaint)
        if (isDay) { paint.color = bodyColor; c.drawCircle(bodyX, bodyY, 27f, paint) }
        else {
            // Die dunkle Seite schimmert ein wenig, so findet man auch den Neumond.
            paint.color = mix(sky[0], bodyColor, .16f); c.drawCircle(bodyX, bodyY, 21f, paint)
            val phase = Moon.phase(System.currentTimeMillis()); val turned = (phase > .5f) != ((lat ?: 51.0) < 0)
            Moon.lit(moon, phase, 21f)
            c.save(); c.translate(bodyX, bodyY); if (turned) c.scale(-1f, 1f)
            paint.color = bodyColor; c.drawPath(moon, paint); c.clipPath(moon); if (turned) c.scale(-1f, 1f); c.translate(-bodyX, -bodyY)
            paint.color = alpha(0xFFAAB0D7.toInt(), .5f)
            c.drawCircle(bodyX - 6, bodyY - 5, 5f, paint)
            c.drawCircle(bodyX + 7, bodyY + 4, 4f, paint)
            c.drawCircle(bodyX - 3, bodyY + 9, 3f, paint)
            c.restore()
        }
    }

    override fun onDraw(c: Canvas) {
        refreshTime()
        val t = ((if (calm) frozen else SystemClock.uptimeMillis()) - start) / 1000f
        if (kind == "fotos") {
            c.drawColor(0xFF141826.toInt())
            val f = ((SystemClock.uptimeMillis() - fadeStart) / 700f).coerceIn(0f, 1f)
            if (f < 1) { oldPhoto?.let { drawPhoto(c, it, 1f) }; postInvalidateOnAnimation() } else oldPhoto = null
            photo?.let { drawPhoto(c, it, f) }
            c.drawColor(alpha(Color.BLACK, backdrop.dim))
            if (!weather.calm) { c.save(); c.scale(u, u); painterOfSky.front(c, weather, wet(), t, .4f, vh, water, false); c.restore(); next() }
            if (life.season.isNotEmpty()) { c.save(); c.scale(u, u); plain(c, t); c.restore(); next() }
            return
        }
        c.save()
        c.scale(u, u)
        if (kind == "verlauf" || kind == "weltall") {
            if (kind == "verlauf") { drawGradient(c, t); if (!weather.calm) painterOfSky.front(c, weather, wet(), t, .4f, vh, water, false); plain(c, t) } else { drawSpace(c, t); if (life.fireworks) alive.fireworks(c, t, vh, water, false) }
            c.restore()
            next()
            return
        }
        drawSky(c)
        if (night > 0) for (s in stars) {
            paint.color = alpha(Color.WHITE, night * (.35f + .5f * abs(sin(t * .8f + s[2] * 20))))
            c.drawCircle(s[0], s[1] * water * .74f, .5f + s[2] * .6f, paint)
        }
        if (kind == "nordlicht") aurora(c, t)
        drawBody(c)
        if (!weather.calm) painterOfSky.back(c, weather, wet(), t, night, vh, water)
        paint.color = alpha(mix(Color.WHITE, sky[2], .4f), .3f - .2f * night)
        // Unter einer dichten Wolkendecke stören die weißen Schönwetterwolken.
        if (weather.cloud < .6f) for (k in clouds) {
            val x = (k[0] + t * 5 * k[2]) % 560 - 90
            val y = k[1] * vh
            oval(c, x, y, 46 * k[2], 8f); oval(c, x + 24 * k[2], y - 7, 30 * k[2], 10f); oval(c, x - 22 * k[2], y - 3, 28 * k[2], 7f)
        }
        val picked = life.moment == "regenbogen" && System.currentTimeMillis() - life.momentAt in 0..90_000
        if (picked || life.bow && night < .4f) alive.rainbow(c, water, if (picked) 1f else 1 - night / .4f)
        if (life.rare || life.moment.isNotEmpty()) alive.rare(c, life, night, vh, water, weather.cloud < .6f && weather.fog == 0f)
        if (life.alive) alive.sky(c, kind, t, night, vh, weather.storm || weather.rain > .6f || weather.fog > 0)
        if (life.fireworks) alive.fireworks(c, t, vh, water, false)
        if (hearing) AudioWave.read()
        for (l in 0..2) {
            val dx = parallax * floatArrayOf(-8f, -20f, -36f)[l]
            drawLayerBitmap(c, l, dx)
            if (kind == "stadt") works(c, l, t, dx)
            if (hearing && l > 0) dance(c, l, dx)
            if (kind == "stadt" && l == 1 && life.days >= Life.TOWER && night > .3f && sin(t * 3) > -.3f) { paint.color = 0xFFFF5A5A.toInt(); c.drawCircle(268 + dx, water - 249, 2.5f, paint) }
        }
        if (kind == "meer") {
            if (night > .3f) for (side in intArrayOf(-1, 1)) {
                val a = t * .5f + if (side == 1) PI.toFloat() else 0f; val dir = cos(a); val lx = 304 - parallax * 20; val ly = water - 149
                paint.color = alpha(0xFFFFEDB8.toInt(), .2f * night * abs(dir))
                path.rewind(); path.moveTo(lx, ly); path.lineTo(lx + dir * 330, ly - 34); path.lineTo(lx + dir * 330, ly + 34); path.close(); c.drawPath(path, paint)
            }
            val bx = (t * 3.2f + 60) % 470 - 40; val by = water + 5 + sin(t * 1.1f) * 1.6f
            c.save(); c.rotate(sin(t * .9f) * 2.5f, bx, by)
            paint.color = mix(0xFF3A2C35.toInt(), 0xFF0B0F1C.toInt(), night); path.rewind(); path.moveTo(bx - 17, by - 7); path.lineTo(bx + 18, by - 7); path.lineTo(bx + 11, by); path.lineTo(bx - 12, by); path.close(); c.drawPath(path, paint)
            c.drawRect(bx - .7f, by - 46, bx + .7f, by - 7, paint)
            paint.color = mix(0xFFFFF7EA.toInt(), 0xFF6F7CA3.toInt(), night); path.rewind(); path.moveTo(bx + 2, by - 45); path.lineTo(bx + 18, by - 10); path.lineTo(bx + 2, by - 10); path.close(); c.drawPath(path, paint)
            path.rewind(); path.moveTo(bx - 2, by - 40); path.lineTo(bx - 14, by - 10); path.lineTo(bx - 2, by - 10); path.close(); c.drawPath(path, paint)
            c.restore()
        }
        if (kind == "stadt") {
            paint.color = mix(0xFF1E2A46.toInt(), 0xFF060816.toInt(), night)
            c.drawRect(0f, water - 6, 390f, water, paint)
        }
        if (kind == "stadt") {
            stage(Life.WHEEL, 24).let { if (it > 0) alive.wheel(c, 205 + parallax * -36, t, night, water, it) }
            lamps(c, t, parallax * -36)
        }
        if (kind == "stadt" && life.alive) alive.train(c, t, night, water)
        if (kind == "stadt") for (i in 0 until 9) {
            val right = i % 2 == 1
            val x = if (right) (i * 57 + t * 26) % 430 - 20 else 410 - (i * 61 + t * 21) % 430
            paint.color = alpha(if (right) 0xFFFFF0C8.toInt() else 0xFFFF554B.toInt(), .35f + .6f * night)
            val y = water - if (right) 3 else 5
            c.drawRect(x, y, x + 6, y + 1.8f, paint)
        }
        reflection?.let { r ->
            // Ein Netz in einem Zug statt über hundert einzelner Streifen.
            val tall = r.height / (u / 2) / 1.25f
            for (j in 0..ROWS) {
                val i = tall * j / ROWS
                val o = sin(i * .33f + t * 2.2f) * (1 + i * .035f) - 9 - parallax * 20
                mesh[j * 4] = o; mesh[j * 4 + 1] = water + i; mesh[j * 4 + 2] = o + 450; mesh[j * 4 + 3] = water + i
            }
            c.drawBitmapMesh(r, 1, ROWS, mesh, 0, null, 0, bmpPaint)
        }
        shaderPaint.shader = waterShader
        c.drawRect(0f, water, 390f, vh, shaderPaint)
        for (i in 0 until 16) {
            val w = (9 + i * 2.1f) * (1 + .4f * sin(t * 2 + i * 1.7f))
            val x = bodyX + sin(t * 1.6f + i) * 4
            paint.color = alpha(bodyColor, .4f * (1 - i / 17f))
            c.drawRect(x - w / 2, water + 4 + i * 8, x + w / 2, water + 5.8f + i * 8, paint)
        }
        if (life.fireworks) alive.fireworks(c, t, vh, water, true)
        if (life.season.isNotEmpty()) alive.front(c, life.season, t, night, vh, water, true)
        if (!weather.calm) {
            // Bei grauem Himmel glänzt auch das Wasser weniger.
            paint.color = alpha(mix(0xFF4A566B.toInt(), 0xFF080B14.toInt(), night), .3f * weather.cloud * wet()); c.drawRect(0f, water, 390f, vh, paint)
            painterOfSky.front(c, weather, wet(), t, night, vh, water, true)
        }
        c.restore()
        next()
    }

    /** Foto und Verlauf haben keine Landschaft, da fliegt alles frei davor. */
    private fun plain(c: Canvas, t: Float) { if (life.fireworks) alive.fireworks(c, t, vh, water, false) else alive.front(c, life.season, t, .3f, vh, water, false) }

    private val glass = FloatArray(4800)
    private val pulse = Array(3) { FloatArray(40) }
    /** Jedes Haus ist ein Pegel: je lauter sein Teil des Tons, desto höher leuchten die Fenster. */
    private fun dance(c: Canvas, l: Int, dx: Float) {
        var n = 0
        for ((i, o) in layers[l].withIndex()) {
            val from = (i * 7 + l * 11) % (AudioWave.SIZE - 4); var loud = 0f
            for (k in 0..3) loud = max(loud, abs(AudioWave.wave[from + k]))
            val slot = i % 40; pulse[l][slot] += (loud - pulse[l][slot]) * if (loud > pulse[l][slot]) .45f else .1f
            if (built(l, i) < 1) continue
            val high = o.h
            val edge = high - high * (.06f + .98f * sqrt(pulse[l][slot]))
            for (w in o.windows) {
                if (w[1] < edge || w[1] > high - 5 || w[3] < .15f || n + 4 > glass.size) continue
                val x = o.x + w[0] + 1.75f + dx; val y = water - high + w[1]
                glass[n++] = x; glass[n++] = y; glass[n++] = x; glass[n++] = y + 5
            }
        }
        paint.strokeCap = Paint.Cap.BUTT; paint.strokeWidth = 3.5f; paint.color = alpha(if (l == 1) 0xFFFF7AC8.toInt() else 0xFF7CE6FF.toInt(), .92f)
        c.drawLines(glass, 0, n, paint)
    }

    private fun next() {
        // Ruhige 30 Bilder pro Sekunde reichen für die Szene, Wischen zeichnet zusätzlich sofort.
        if (running && !calm) postInvalidateDelayed(if (saving) 60_000L - System.currentTimeMillis() % 60_000 else 26L)
    }

    private fun oval(c: Canvas, x: Float, y: Float, rx: Float, ry: Float) = c.drawOval(x - rx, y - ry, x + rx, y + ry, paint)

    companion object {
        private val loader = Executors.newSingleThreadExecutor()
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        val KINDS get() = listOf("stadt" to tr("Stadt", "City"), "berge" to tr("Berge", "Mountains"), "meer" to tr("Meer", "Sea"), "nordlicht" to tr("Nordlicht", "Northern lights"), "weltall" to tr("Weltall", "Space"), "verlauf" to tr("Eigener Verlauf", "Custom gradient"), "fotos" to tr("Eigene Fotos", "Own photos"))
        const val LAYER_H = 270f
        /** Bauzeit in Tagen je Reihe. Bis PIT wird gegraben, bis SHELL wächst der Rohbau. */
        val SPAN = intArrayOf(26, 23, 24)
        const val PIT = .2f; const val SHELL = .78f
        /** So hoch liegt der Bauplatz, sonst verschwindet das Loch hinter der Bahn. */
        const val EARTH = 24f
        private const val ROWS = 80
        fun k(h: Float, a: Long, b: Long, c: Long) = h to intArrayOf(a.toInt(), b.toInt(), c.toInt())
        val KEYS = listOf(
            k(0f, 0xFF070A1C, 0xFF101735, 0xFF232A55), k(5f, 0xFF141A3C, 0xFF3A3A6B, 0xFF8A5A78),
            k(6.5f, 0xFF3B5C94, 0xFFC48A9A, 0xFFFFC08A), k(9f, 0xFF3F7FBD, 0xFF86BDE0, 0xFFF3DFC4),
            k(13f, 0xFF2F78C0, 0xFF74B6E6, 0xFFCFE8F2), k(17f, 0xFF3F75B0, 0xFF9BB8CF, 0xFFF6D9A8),
            k(19f, 0xFF3C3A78, 0xFFC4587A, 0xFFFFA25A), k(20.3f, 0xFF1D1F4D, 0xFF5B3A74, 0xFFC7607A),
            k(22f, 0xFF0A0E26, 0xFF161D42, 0xFF2F3365), k(24.01f, 0xFF070A1C, 0xFF101735, 0xFF232A55),
        )
        fun mix(a: Int, b: Int, p: Float) = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * p).roundToInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * p).roundToInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * p).roundToInt())
        fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255).roundToInt() shl 24)
    }
}
