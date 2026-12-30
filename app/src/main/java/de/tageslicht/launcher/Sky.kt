package de.tageslicht.launcher

import android.graphics.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/** Wie stark es gerade regnet, schneit und so weiter, jeweils von 0 bis 1. */
data class Weather(val rain: Float = 0f, val snow: Float = 0f, val cloud: Float = 0f, val fog: Float = 0f, val storm: Boolean = false) {
    val calm get() = rain == 0f && snow == 0f && cloud == 0f && fog == 0f
    companion object {
        val NONE = Weather()
        /** Wetterschlüssel der WMO, wie ihn Open-Meteo liefert. */
        fun of(code: Int?): Weather = when (code) {
            null, 0, 1 -> NONE
            2 -> Weather(cloud = .35f); 3 -> Weather(cloud = .8f)
            45, 48 -> Weather(cloud = .5f, fog = 1f)
            in 51..57 -> Weather(rain = .3f, cloud = .65f)
            61 -> Weather(rain = .45f, cloud = .75f); 63, 66 -> Weather(rain = .7f, cloud = .85f); 65, 67 -> Weather(rain = 1f, cloud = 1f)
            71, 77 -> Weather(snow = .4f, cloud = .6f); 73 -> Weather(snow = .7f, cloud = .75f); 75 -> Weather(snow = 1f, cloud = .9f)
            80 -> Weather(rain = .5f, cloud = .6f); 81 -> Weather(rain = .75f, cloud = .8f); 82 -> Weather(rain = 1f, cloud = 1f)
            85 -> Weather(snow = .55f, cloud = .65f); 86 -> Weather(snow = 1f, cloud = .9f)
            in 95..99 -> Weather(rain = .9f, cloud = 1f, storm = true)
            else -> NONE
        }
        /** Von Hand gewählt oder das echte Wetter. */
        fun chosen(sky: String, code: Int?): Weather = when (sky) { "aus" -> NONE; "wolken" -> of(3); "regen" -> of(63); "schnee" -> of(73); "nebel" -> of(45); "gewitter" -> of(95); else -> of(code) }
    }
}

/** Malt das Wetter in die Szene, im selben Raster von 390 Einheiten Breite. Alles hängt nur von der Zeit ab, nichts wird gemerkt. */
class WeatherPainter {
    private val r = java.util.Random(4)
    private val drops = FloatArray(MAX * 3) { r.nextFloat() }
    private val puffs = List(11) { floatArrayOf(r.nextFloat() * 620, r.nextFloat(), .8f + r.nextFloat() * .9f) }
    private val lines = FloatArray(MAX * 4)
    private val dots = FloatArray(MAX * 2)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val mist = Paint().apply { shader = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(0x00E6ECF5, 0xFFE6ECF5.toInt(), 0x00E6ECF5), null, Shader.TileMode.CLAMP) }
    private val box = RectF()
    /** Eine weiche Wolke, einmal gemalt und dann nur noch eingefärbt. */
    private val puffy: Bitmap by lazy {
        Bitmap.createBitmap(260, 120, Bitmap.Config.ALPHA_8).also { b ->
            val c = Canvas(b); val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; maskFilter = BlurMaskFilter(13f, BlurMaskFilter.Blur.NORMAL) }
            val one = Path()
            for (o in arrayOf(floatArrayOf(28f, 56f, 232f, 92f), floatArrayOf(92f, 24f, 182f, 88f), floatArrayOf(52f, 40f, 126f, 90f), floatArrayOf(150f, 42f, 214f, 90f))) one.op(Path().apply { addOval(o[0], o[1], o[2], o[3], Path.Direction.CW) }, Path.Op.UNION)
            c.drawPath(one, q)
        }
    }
    private fun hash(n: Float) = abs(sin(n * 127.1f) * 43758.547f) % 1f

    /** Hinter der Stadt: Schleier, dichte Wolken und Blitze. */
    fun back(c: Canvas, w: Weather, k: Float, t: Float, night: Float, high: Float, shore: Float) {
        if (w.cloud > 0) {
            val gray = SceneView.mix(0xFF7F8CA0.toInt(), 0xFF10141F.toInt(), night)
            p.style = Paint.Style.FILL
            p.color = SceneView.alpha(gray, w.cloud * (if (w.rain + w.snow > 0) .84f else .66f) * k); c.drawRect(-10f, 0f, 460f, shore, p)
            val puff = SceneView.mix(if (w.rain + w.snow > 0) 0xFF66728A.toInt() else 0xFFA5B0C2.toInt(), 0xFF1D2333.toInt(), night)
            p.color = SceneView.alpha(puff, (.5f + .35f * w.cloud) * k)
            val n = (puffs.size * w.cloud).toInt()
            for (i in 0 until n) {
                val a = puffs[i]; val s = a[2]; val x = (a[0] + t * 6 * s) % 680 - 140; val y = high * (.02f + a[1] * .2f)
                box.set(x - 130 * s, y - 60 * s, x + 130 * s, y + 60 * s); c.drawBitmap(puffy, null, box, p)
            }
        }
        if (w.storm) {
            // Selten und weich, damit es nicht flackert.
            val turn = floor(t / 7f); val since = t - turn * 7 - 2 * hash(turn)
            if (since in 0f..0.7f) {
                val glow = (1 - since / .7f) * k
                p.color = SceneView.alpha(0xFFD9E2FF.toInt(), .32f * glow); c.drawRect(-10f, 0f, 460f, shore, p)
                var x = 60 + 270 * hash(turn + 3); var y = high * .12f
                path.rewind(); path.moveTo(x, y)
                for (i in 0 until 9) { x += (hash(turn * 9 + i) - .5f) * 46; y += (shore - high * .2f) / 9; path.lineTo(x, y) }
                p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND
                p.strokeWidth = 6f; p.color = SceneView.alpha(0xFFB9C8FF.toInt(), .28f * glow); c.drawPath(path, p)
                p.strokeWidth = 1.8f; p.color = SceneView.alpha(Color.WHITE, .95f * glow); c.drawPath(path, p)
                p.style = Paint.Style.FILL
            }
        }
    }

    /** Vor allem: Nebel, Regen, Schnee und Kreise auf dem Wasser. */
    fun front(c: Canvas, w: Weather, k: Float, t: Float, night: Float, high: Float, shore: Float, lake: Boolean) {
        if (w.fog > 0) for (i in 0..3) {
            val y = shore - 150 + i * 62 + sin(t * .13f + i * 2) * 14; val tall = 130f + i * 14
            mist.alpha = ((.62f - .3f * night) * w.fog * k * (.75f + .25f * sin(t * .21f + i * 1.7f)) * 255).toInt().coerceIn(0, 255)
            c.save(); c.translate(0f, y); c.scale(1f, tall); c.drawRect(-10f, 0f, 460f, 1f, mist); c.restore()
        }
        if (w.rain > 0) for (deep in 0..1) {
            // Hinten kurz und blass, vorn lang und schnell.
            val n = (w.rain * if (deep == 0) 80 else 70).toInt(); val from = deep * 80
            val len = if (deep == 0) 11f else 21f; val speed = if (deep == 0) 520f else 860f; val span = high + 60
            for (i in 0 until n) {
                val d = (from + i) * 3
                val y = (drops[d + 1] * span + t * speed * (.85f + .3f * drops[d + 2])) % span - 30
                val x = (drops[d] * 470 - y * .1f + 470) % 470 - 40
                lines[i * 4] = x; lines[i * 4 + 1] = y; lines[i * 4 + 2] = x - len * .1f; lines[i * 4 + 3] = y + len
            }
            p.strokeWidth = if (deep == 0) .9f else 1.5f; p.strokeCap = Paint.Cap.ROUND
            p.color = SceneView.alpha(0xFFDCE8FF.toInt(), (if (deep == 0) .5f else .72f) * k)
            c.drawLines(lines, 0, n * 4, p)
        }
        if (w.rain > 0 && lake) {
            p.style = Paint.Style.STROKE; p.strokeWidth = .9f
            for (i in 0 until (6 + 14 * w.rain).toInt()) {
                val pace = t * 1.3f + drops[i * 3]; val round = floor(pace); val age = pace - round
                val x = hash(round * 3 + i) * 390; val z = hash(round + i * 7); val y = shore + 8 + z * (high - shore - 12); val big = (3 + 11 * z) * age
                p.color = SceneView.alpha(0xFFDCE8FF.toInt(), .5f * (1 - age) * k)
                c.drawOval(x - big, y - big * .3f, x + big, y + big * .3f, p)
            }
            p.style = Paint.Style.FILL
        }
        if (w.snow > 0) for (deep in 0..2) {
            val n = (w.snow * intArrayOf(60, 58, 34)[deep]).toInt(); val from = deep * 60; val span = high + 20
            for (i in 0 until n) {
                val d = (from + i) * 3 % (drops.size - 2)
                val y = (drops[d + 1] * span + t * (26f + 20 * deep) * (.8f + .4f * drops[d + 2])) % span - 10
                dots[i * 2] = (drops[d] * 430 + sin(t * .8f + drops[d + 2] * 2 * PI.toFloat()) * (7 + 5 * deep) + t * 5 + 430) % 430 - 20; dots[i * 2 + 1] = y
            }
            p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = floatArrayOf(2f, 3.4f, 5.4f)[deep]
            p.color = SceneView.alpha(Color.WHITE, floatArrayOf(.55f, .75f, .85f)[deep] * k)
            c.drawPoints(dots, 0, n * 2, p)
        }
    }

    private companion object { const val MAX = 180 }
}
