package de.tageslicht.launcher

import android.graphics.*
import android.util.LruCache
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/** Berechnete, nahtlos kachelbare Oberflächen. Symbole, Karten, Insel und Lautstärke teilen sie sich. */
object Materials {
    val SKINS get() = listOf("look" to tr("App-Look", "App look"), "farbe" to tr("Farbverlauf", "Gradient"), "glas" to tr("Glas", "Glass"), "fluffig" to tr("Fluffig", "Fluffy"), "gestrickt" to tr("Gestrickt", "Knitted"), "neon" to "Neon", "lava" to "Lava", "galaxie" to tr("Galaxie", "Galaxy"),
        "holo" to tr("Hologramm", "Hologram"), "chrom" to tr("Chrom", "Chrome"), "gold" to "Gold", "eis" to tr("Eis", "Ice"), "zucker" to tr("Zuckerstange", "Candy cane"), "regenbogen" to tr("Regenbogen", "Rainbow"))
    val TEXTURED = setOf("fluffig", "gestrickt", "lava", "galaxie", "holo", "chrom", "gold", "eis", "zucker")
    /** Diese Skins fließen. */
    val MOVING = setOf("lava", "galaxie", "holo", "chrom", "gold", "zucker", "regenbogen")
    private const val N = 192
    private val cache = LruCache<String, Bitmap>(14)
    private fun mix(a: Int, b: Int, p: Float) = SceneView.mix(a, b, p.coerceIn(0f, 1f))

    private fun hash(x: Int, y: Int, s: Int): Float {
        var h = x * 374761393 + y * 668265263 + s * 1274126177
        h = (h xor (h ushr 13)) * 1103515245
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    /** Wolkiges Rauschen, das an den Rändern zusammenpasst. */
    private fun cloud(u: Float, v: Float, base: Int, s: Int): Float {
        var sum = 0f; var amp = .5f; var g = base
        repeat(4) { o ->
            val x = u * g; val y = v * g
            val xi = floor(x).toInt(); val yi = floor(y).toInt()
            val fx = (x - xi).let { it * it * (3 - 2 * it) }; val fy = (y - yi).let { it * it * (3 - 2 * it) }
            fun at(i: Int, j: Int) = hash(Math.floorMod(i, g), Math.floorMod(j, g), s + o)
            val a = at(xi, yi) + (at(xi + 1, yi) - at(xi, yi)) * fx
            val b = at(xi, yi + 1) + (at(xi + 1, yi + 1) - at(xi, yi + 1)) * fx
            sum += (a + (b - a) * fy) * amp
            amp /= 2; g *= 2
        }
        return (sum / .9375f).coerceIn(0f, 1f)
    }

    private fun ramp(t: Float, vararg c: Int): Int {
        val x = t.coerceIn(0f, .9999f) * (c.size - 1)
        return mix(c[x.toInt()], c[x.toInt() + 1], x - x.toInt())
    }

    @Synchronized
    fun texture(name: String, tint: Int): Bitmap {
        val key = name + if (name == "zucker" || name == "fluffig" || name == "gestrickt") tint else 0
        return cache.get(key) ?: make(name, tint).also { cache.put(key, it) }
    }

    private fun make(name: String, tint: Int): Bitmap {
        if (name == "gestrickt") return IconStudio.knitTile(tint, 26)
        if (name == "fluffig") return fur(tint)
        val px = IntArray(N * N)
        for (y in 0 until N) for (x in 0 until N) {
            val u = x / N.toFloat(); val v = y / N.toFloat()
            px[y * N + x] = when (name) {
                "lava" -> {
                    val n = cloud(u, v, 3, 11)
                    val vein = 1 - abs(2 * cloud(u + n * .12f, v, 4, 5) - 1)
                    val g = ((vein - .8f) / .2f).coerceIn(0f, 1f)
                    mix(ramp(n, 0xFF120606.toInt(), 0xFF3A120C.toInt(), 0xFF6B1D0E.toInt()), ramp(g, 0xFFB92500.toInt(), 0xFFFF6A00.toInt(), 0xFFFFE07A.toInt()), g * 1.5f)
                }
                "galaxie" -> {
                    val n = cloud(u, v, 3, 21); val k = cloud(u, v, 4, 33)
                    val c = mix(ramp(n, 0xFF070518.toInt(), 0xFF24105A.toInt(), 0xFF7A35D8.toInt(), 0xFF4FB4FF.toInt()), 0xFFFF5FB0.toInt(), ((k - .55f) * 2.4f))
                    val star = hash(x / 2, y / 2, 77)
                    if (star > .988f) mix(c, Color.WHITE, (star - .988f) * 90) else c
                }
                "holo" -> Color.HSVToColor(floatArrayOf(((u + v) * 360 + cloud(u, v, 3, 41) * 420) % 360, .42f, 1f))
                "chrom", "gold" -> {
                    val w = .5f + .5f * sin((v * 2 * PI * 2 + cloud(u, v, 3, 51) * 7 + sin(u * 2 * PI) * .6).toFloat())
                    if (name == "gold") ramp(w, 0xFF6B3F06.toInt(), 0xFFC98A1B.toInt(), 0xFFFFDF7E.toInt(), 0xFFFFF7D2.toInt()) else ramp(w, 0xFF3A4150.toInt(), 0xFF8792A3.toInt(), 0xFFD9E0E8.toInt(), 0xFFFFFFFF.toInt())
                }
                "eis" -> {
                    val n = cloud(u, v, 3, 61)
                    val crack = ((1 - abs(2 * cloud(u, v, 4, 71) - 1)) - .93f) / .07f
                    mix(ramp(n, 0xFF4FA9DC.toInt(), 0xFF9ADCF7.toInt(), 0xFFDDF6FF.toInt()), Color.WHITE, crack)
                }
                "zucker" -> { val q = ((u + v) * 4) % 1f; val edge = .5f + .5f * cos(q * 4 * PI).toFloat(); mix(if (q < .5f) tint else 0xFFFFF8F2.toInt(), Color.BLACK, edge * .14f) }
                else -> tint
            }
        }
        return Bitmap.createBitmap(px, N, N, Bitmap.Config.ARGB_8888)
    }

    private fun fur(tint: Int): Bitmap {
        val b = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(mix(tint, Color.BLACK, .3f))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 1.6f }
        val r = Random(3)
        for (pass in 0..2) repeat(3400) {
            val x = r.nextFloat() * N; val y = r.nextFloat() * N
            val a = PI / 2 + (cloud(x / N, y / N, 3, 9) - .5) * 5 + (r.nextFloat() - .5) * .7
            val l = 8 + r.nextFloat() * 10
            val dx = (cos(a) * l).toFloat(); val dy = (sin(a) * l).toFloat()
            p.color = when (pass) { 0 -> mix(tint, Color.BLACK, .12f + r.nextFloat() * .2f); 1 -> mix(tint, Color.WHITE, r.nextFloat() * .16f); else -> mix(tint, Color.WHITE, .2f + r.nextFloat() * .35f) }
            for (ox in -N..N step N) for (oy in -N..N step N) if (x + ox in -30f..N + 30f && y + oy in -30f..N + 30f) c.drawLine(x + ox, y + oy, x + ox + dx, y + oy + dy, p)
        }
        return b
    }

    /** Füllung einer Lautstärkeleiste. t in Sekunden lässt sie fließen. */
    fun shader(skin: String, tint: Int, d: Float, r: RectF, t: Float): Shader = when {
        skin in TEXTURED -> BitmapShader(texture(skin, tint), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            val k = (if (skin == "gestrickt") .42f else .5f) * d
            setLocalMatrix(Matrix().apply { setScale(k, k); if (skin in MOVING) postTranslate(0f, -t * 14 * d) })
        }
        skin == "regenbogen" -> LinearGradient(0f, r.bottom - t * 40 * d, 0f, r.bottom - t * 40 * d - 220 * d, IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f % 360, .62f, 1f)) }, null, Shader.TileMode.REPEAT)
        skin == "glas" -> LinearGradient(0f, r.top, 0f, r.bottom, 0xF2FFFFFF.toInt(), 0x80FFFFFF.toInt(), Shader.TileMode.CLAMP)
        skin == "neon" -> LinearGradient(0f, r.top, 0f, r.bottom, mix(tint, Color.WHITE, .7f), mix(tint, Color.WHITE, .25f), Shader.TileMode.CLAMP)
        else -> LinearGradient(0f, r.top, 0f, r.bottom, mix(tint, Color.WHITE, .35f), tint, Shader.TileMode.CLAMP)
    }

    /** Ob dunkle Zeichen auf diesem Skin besser lesbar sind. */
    fun bright(skin: String, tint: Int) = when (skin) { "lava", "galaxie" -> false; "farbe", "fluffig", "gestrickt", "zucker" -> Color.luminance(tint) > .35f; else -> true }
}
