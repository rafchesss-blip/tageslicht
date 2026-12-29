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

/** Der lebende Hintergrund. Szenen sind in einem Raster von 390 Einheiten Breite gezeichnet. */
class SceneView(context: Context) : View(context) {
    private class Building(val x: Float, val w: Float, val h: Float, val top: Float, val windows: List<FloatArray>)

    var backdrop = Backdrop(org.json.JSONObject())
        set(v) { if (v.id != field.id) { field = v; loadPhoto(); placeChanged() } }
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
        set(v) { field = v; if (v) { refreshTime(); invalidate() } }
    var saving = false
        set(v) { field = v; invalidate() }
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
    private val start = SystemClock.uptimeMillis()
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
        hour = if (backdrop.mood >= 0) backdrop.mood.toFloat() else Sun.sceneHour(lat, lon)
        // Nordlicht und Weltall sind immer Nacht, der Mond wandert trotzdem mit dem Tag.
        if (kind == "nordlicht" || kind == "weltall") hour = (21.5f + hour / 24 * 6) % 24
        rebuild()
    }

    fun placeChanged() { minute = -1; refreshTime(); invalidate() }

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
        layerBitmaps = Array(3) { Bitmap.createBitmap((440 * u).toInt(), (LAYER_H * u).toInt(), Bitmap.Config.ARGB_8888) }
        reflection = Bitmap.createBitmap((440 * u / 2).toInt(), (((vh - water) * 1.25f + 4) * u / 2).toInt(), Bitmap.Config.ARGB_8888)
        minute = -1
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
        paint.color = wall
        if (l == 1) {
            path.rewind(); path.moveTo(261f, base); path.lineTo(265.5f, base - 210); path.lineTo(270.5f, base - 210); path.lineTo(275f, base); path.close()
            c.drawPath(path, paint)
            c.drawCircle(268f, base - 188, 12f, paint)
            c.drawRect(267f, base - 248, 269f, base - 206, paint)
            paint.color = alpha(0xFFFFD68C.toInt(), night * .9f)
            c.drawRect(258f, base - 189, 278f, base - 187, paint)
        }
        for (o in layers[l]) {
            val y = base - o.h
            paint.color = wall
            c.drawRect(o.x, y, o.x + o.w + .6f, base, paint)
            if (o.top > .75f) c.drawRect(o.x + o.w / 2 - 1, y - 16, o.x + o.w / 2 + 1, y, paint)
            else if (o.top < .22f) { path.rewind(); path.moveTo(o.x, y); path.lineTo(o.x + o.w / 2, y - 13); path.lineTo(o.x + o.w, y); path.close(); c.drawPath(path, paint) }
            for (w in o.windows) {
                val on = w[2] < night * .55f && sin(minute % 100000 * .12f + w[3] * 60) > -.85f
                paint.color = if (on) alpha(if (w[3] > .8f) 0xFFAAD2FF.toInt() else 0xFFFFCD7D.toInt(), floatArrayOf(.5f, .7f, .9f)[l])
                else alpha(Color.WHITE, .07f * (1 - night) + .015f)
                c.drawRect(o.x + w[0], y + w[1], o.x + w[0] + 3.5f, y + w[1] + 5, paint)
            }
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
            1 -> ridge(c, 5, 40f, 130f, 44f, col, false)
            else -> { val r = Random(3); var x = -8f; while (x < 450) { pine(c, x, LAYER_H, 26 + r.nextFloat() * 42, mix(col, Color.BLACK, r.nextFloat() * .18f), false); x += 7 + r.nextFloat() * 9 } }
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

    private fun drawBody(c: Canvas) {
        shaderPaint.shader = glowShader
        c.drawRect(0f, 0f, 440f, water, shaderPaint)
        paint.color = bodyColor
        c.drawCircle(bodyX, bodyY, if (isDay) 27f else 21f, paint)
        if (!isDay) {
            paint.color = alpha(0xFFAAB0D7.toInt(), .5f)
            c.drawCircle(bodyX - 6, bodyY - 5, 5f, paint)
            c.drawCircle(bodyX + 7, bodyY + 4, 4f, paint)
            c.drawCircle(bodyX - 3, bodyY + 9, 3f, paint)
        }
    }

    override fun onDraw(c: Canvas) {
        refreshTime()
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        if (kind == "fotos") {
            c.drawColor(0xFF141826.toInt())
            val f = ((SystemClock.uptimeMillis() - fadeStart) / 700f).coerceIn(0f, 1f)
            if (f < 1) { oldPhoto?.let { drawPhoto(c, it, 1f) }; postInvalidateOnAnimation() } else oldPhoto = null
            photo?.let { drawPhoto(c, it, f) }
            c.drawColor(alpha(Color.BLACK, backdrop.dim))
            return
        }
        c.save()
        c.scale(u, u)
        if (kind == "verlauf" || kind == "weltall") {
            if (kind == "verlauf") drawGradient(c, t) else drawSpace(c, t)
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
        paint.color = alpha(mix(Color.WHITE, sky[2], .4f), .3f - .2f * night)
        for (k in clouds) {
            val x = (k[0] + t * 5 * k[2]) % 560 - 90
            val y = k[1] * vh
            oval(c, x, y, 46 * k[2], 8f); oval(c, x + 24 * k[2], y - 7, 30 * k[2], 10f); oval(c, x - 22 * k[2], y - 3, 28 * k[2], 7f)
        }
        for (l in 0..2) {
            val dx = parallax * floatArrayOf(-8f, -20f, -36f)[l]
            drawLayerBitmap(c, l, dx)
            if (kind == "stadt" && l == 1 && night > .3f && sin(t * 3) > -.3f) { paint.color = 0xFFFF5A5A.toInt(); c.drawCircle(268 + dx, water - 249, 2.5f, paint) }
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
        if (kind == "stadt") for (i in 0 until 9) {
            val right = i % 2 == 1
            val x = if (right) (i * 57 + t * 26) % 430 - 20 else 410 - (i * 61 + t * 21) % 430
            paint.color = alpha(if (right) 0xFFFFF0C8.toInt() else 0xFFFF554B.toInt(), .35f + .6f * night)
            val y = water - if (right) 3 else 5
            c.drawRect(x, y, x + 6, y + 1.8f, paint)
        }
        reflection?.let { r ->
            val k = u / 2
            var i = 0f
            while (i < vh - water) {
                val o = sin(i * .33f + t * 2.2f) * (1 + i * .035f) - 9 - parallax * 20
                val top = (i * 1.25f * k).toInt().coerceAtMost(r.height - 2)
                src.set(0, top, r.width, min(r.height, top + max(2, (1.5f * 1.25f * k).toInt() + 1)))
                dst.set(o, water + i, o + 450, water + i + 1.7f)
                c.drawBitmap(r, src, dst, bmpPaint)
                i += 1.5f
            }
        }
        shaderPaint.shader = waterShader
        c.drawRect(0f, water, 390f, vh, shaderPaint)
        for (i in 0 until 16) {
            val w = (9 + i * 2.1f) * (1 + .4f * sin(t * 2 + i * 1.7f))
            val x = bodyX + sin(t * 1.6f + i) * 4
            paint.color = alpha(bodyColor, .4f * (1 - i / 17f))
            c.drawRect(x - w / 2, water + 4 + i * 8, x + w / 2, water + 5.8f + i * 8, paint)
        }
        c.restore()
        next()
    }

    private fun next() {
        // Ruhige 30 Bilder pro Sekunde reichen für die Szene, Wischen zeichnet zusätzlich sofort.
        if (running) postInvalidateDelayed(if (saving) 60_000L - System.currentTimeMillis() % 60_000 else 26L)
    }

    private fun oval(c: Canvas, x: Float, y: Float, rx: Float, ry: Float) = c.drawOval(x - rx, y - ry, x + rx, y + ry, paint)

    companion object {
        private val loader = Executors.newSingleThreadExecutor()
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        val KINDS = listOf("stadt" to "Stadt", "berge" to "Berge", "meer" to "Meer", "nordlicht" to "Nordlicht", "weltall" to "Weltall", "verlauf" to "Eigener Verlauf", "fotos" to "Eigene Fotos")
        const val LAYER_H = 270f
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
