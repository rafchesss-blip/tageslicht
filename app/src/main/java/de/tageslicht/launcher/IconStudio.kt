package de.tageslicht.launcher

import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.max

/** Zeichnet App-Symbole im gewählten Look. */
object IconStudio {
    val LOOKS get() = listOf("glas" to tr("Durchsichtig", "Transparent"), "getoent" to tr("Getönt", "Tinted"), "farbe" to tr("Farbe", "Color"), "dunkel" to tr("Dunkel", "Dark"), "original" to "Original",
        "minimal" to tr("Minimalistisch", "Minimalist"), "gestrickt" to tr("Gestrickt", "Knitted"), "fluffig" to tr("Fluffig", "Fluffy"), "knete" to tr("Knete", "Clay"), "neon" to "Neon", "lava" to "Lava", "galaxie" to tr("Galaxie", "Galaxy"), "holo" to tr("Hologramm", "Hologram"),
        "chrom" to tr("Chrom", "Chrome"), "gold" to "Gold", "eis" to tr("Eis", "Ice"), "zucker" to tr("Zuckerstange", "Candy cane"), "pixel" to "Pixel", "text" to tr("Nur Text", "Text only"))

    fun mix(a: Int, b: Int, p: Float) = SceneView.mix(a, b, p)
    private fun alpha(c: Int, a: Float) = SceneView.alpha(c, a)
    private fun empty(s: Int) = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)

    fun shapePath(shape: String, s: Float): Path = Path().apply {
        val r = when (shape) { "rund" -> s / 2; "eckig" -> s * .14f; else -> s * .33f }
        if (shape == "tropfen") addRoundRect(0f, 0f, s, s, floatArrayOf(s / 2, s / 2, s / 2, s / 2, s * .12f, s * .12f, s / 2, s / 2), Path.Direction.CW)
        else addRoundRect(0f, 0f, s, s, r, r, Path.Direction.CW)
    }

    private fun Drawable.paintLayer(s: Int, c: Canvas) { setBounds(-s / 4, -s / 4, s + s / 4, s + s / 4); draw(c) }

    private fun full(d: Drawable, s: Int) = empty(s).also { b ->
        val c = Canvas(b)
        if (d is AdaptiveIconDrawable) { d.background?.paintLayer(s, c); d.foreground?.paintLayer(s, c) } else { d.setBounds(0, 0, s, s); d.draw(c) }
    }

    private fun mono(d: Drawable, s: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < 33 || d !is AdaptiveIconDrawable) return null
        val m = d.monochrome?.mutate() ?: return null
        m.setTint(Color.WHITE)
        return empty(s).also { m.paintLayer(s, Canvas(it)) }
    }

    /** Motiv ohne Grundfläche, in Farbe. */
    private fun art(d: Drawable, s: Int) = empty(s).also { b ->
        val c = Canvas(b)
        if (d is AdaptiveIconDrawable && d.foreground != null) d.foreground.paintLayer(s, c)
        else { val i = s / 6; d.setBounds(i, i, s - i, s - i); d.draw(c) }
    }

    private fun brightness(b: Bitmap): Float {
        val t = Bitmap.createScaledBitmap(b, 12, 12, true)
        var sum = 0f; var n = 0
        for (x in 0 until 12) for (y in 0 until 12) { val p = t.getPixel(x, y); if (Color.alpha(p) > 100) { sum += Color.luminance(p); n++ } }
        return if (n == 0) 0f else sum / n
    }

    /** Einfarbiges Motiv: das offizielle, sonst das Motiv in Graustufen, hell gezogen und eingefärbt. */
    private fun glyph(d: Drawable, s: Int, color: Int): Bitmap {
        val m = mono(d, s)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        val src = m ?: art(d, s)
        if (m != null) p.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        else {
            val lift = if (brightness(src) < .3f) 90f else 25f
            val r = Color.red(color) / 255f; val g = Color.green(color) / 255f; val b = Color.blue(color) / 255f
            fun row(k: Float) = floatArrayOf(.30f * k, .59f * k, .11f * k, 0f, lift * k)
            p.colorFilter = ColorMatrixColorFilter(ColorMatrix(row(r) + row(g) + row(b) + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
        }
        return empty(s).also { Canvas(it).drawBitmap(src, 0f, 0f, p) }
    }

    /** Die kräftigste Farbe eines Symbols. Graue Symbole ergeben warmes Licht. */
    fun mainColor(d: Drawable): Int {
        val b = Bitmap.createScaledBitmap(full(d, 96), 16, 16, true)
        val hsv = FloatArray(3); var x = 0f; var y = 0f; var sum = 0f
        for (i in 0 until 256) {
            val p = b.getPixel(i % 16, i / 16); if (Color.alpha(p) < 120) continue
            Color.colorToHSV(p, hsv); val w = hsv[1] * hsv[2]; if (w < .15f) continue
            val a = Math.toRadians(hsv[0].toDouble()); x += kotlin.math.cos(a).toFloat() * w; y += kotlin.math.sin(a).toFloat() * w; sum += w
        }
        if (sum < 6f) return 0xFFFFE2B0.toInt()
        return Color.HSVToColor(floatArrayOf(((Math.toDegrees(kotlin.math.atan2(y, x).toDouble()) + 360) % 360).toFloat(), .75f, 1f))
    }

    fun render(d: Drawable, look: String, tint: Int, shape: String, s: Int): Bitmap {
        val out = empty(s)
        val c = Canvas(out)
        val f = s.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun fill(a: Int, b: Int) { p.shader = LinearGradient(0f, 0f, f * .4f, f, a, b, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, f, f, p); p.shader = null }
        fun put(b: Bitmap) = c.drawBitmap(b, 0f, 0f, p)
        var rim = 0
        when (look) {
            "getoent" -> { fill(mix(tint, 0xFF10121C.toInt(), .62f), mix(tint, 0xFF07080E.toInt(), .84f)); put(glyph(d, s, mix(tint, Color.WHITE, .25f))); rim = alpha(tint, .45f) }
            "farbe" -> { fill(mix(tint, Color.WHITE, .18f), mix(tint, Color.BLACK, .22f)); put(glyph(d, s, if (Color.luminance(tint) > .55f) 0xFF20222E.toInt() else Color.WHITE)); rim = alpha(Color.WHITE, .3f) }
            "dunkel" -> { fill(0xFF2A2D3A.toInt(), 0xFF0C0D13.toInt()); val a = art(d, s); put(if (brightness(a) < .12f) glyph(d, s, Color.WHITE) else a); rim = alpha(Color.WHITE, .16f) }
            "minimal" -> { c.save(); c.scale(1.3f, 1.3f, f / 2, f / 2); put(glyph(d, s, Color.WHITE)); c.restore(); return out }
            "neon" -> {
                fill(0xD90A0B16.toInt(), 0xD9050510.toInt())
                val g = glyph(d, s, tint)
                val off = IntArray(2)
                val blur = Paint().apply { maskFilter = BlurMaskFilter(f * .09f, BlurMaskFilter.Blur.NORMAL) }
                val halo = g.extractAlpha(blur, off)
                p.color = tint; repeat(2) { c.drawBitmap(halo, off[0].toFloat(), off[1].toFloat(), p) }
                p.color = Color.BLACK
                put(glyph(d, s, mix(tint, Color.WHITE, .6f))); rim = alpha(tint, .9f)
            }
            "gestrickt" -> knit(full(d, s), c, s)
            "pixel" -> { p.isFilterBitmap = false; c.drawBitmap(Bitmap.createScaledBitmap(full(d, s), 16, 16, true), null, RectF(0f, 0f, f, f), p) }
            "original" -> put(full(d, s))
            "fluffig" -> { fur(full(d, s), c, shape, s); return out }
            "knete" -> {
                p.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.25f) }); put(full(d, s)); p.colorFilter = null
                clay(c, shape, f)
            }
            "lava", "galaxie", "holo", "chrom", "gold", "eis", "zucker" -> {
                p.shader = BitmapShader(Materials.texture(look, tint), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(Matrix().apply { val k = f / 150; setScale(k, k) }) }
                c.drawRect(0f, 0f, f, f, p); p.shader = null
                val (ink, edge) = when (look) {
                    "lava" -> 0xFFFFF1C9.toInt() to 0xE6200500.toInt()
                    "galaxie" -> Color.WHITE to 0xB3120636.toInt()
                    "holo" -> 0xFF2B2060.toInt() to 0xB3FFFFFF.toInt()
                    "chrom" -> 0xFF1D222C.toInt() to 0xE6FFFFFF.toInt()
                    "gold" -> 0xFF4B2902.toInt() to 0xD9FFF6D0.toInt()
                    "eis" -> 0xFF0F4C78.toInt() to 0xE6FFFFFF.toInt()
                    else -> 0xFF3A1626.toInt() to 0xF2FFFFFF.toInt()
                }
                // Weicher Rand hinter dem Motiv, damit es auf der Oberfläche lesbar bleibt.
                val g = glyph(d, s, ink)
                val off = IntArray(2)
                val soft = g.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(f * .045f, BlurMaskFilter.Blur.NORMAL) }, off)
                p.color = edge; repeat(2) { c.drawBitmap(soft, off[0].toFloat(), off[1].toFloat() + f * .012f, p) }
                p.color = Color.BLACK; put(g); rim = alpha(Color.WHITE, .4f)
            }
            else -> { fill(0x59FFFFFF, 0x1AFFFFFF); put(glyph(d, s, Color.WHITE)); rim = 0x66FFFFFF }
        }
        val path = shapePath(shape, f)
        val mask = empty(s)
        Canvas(mask).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
        c.drawBitmap(mask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        if (rim != 0) c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = f * .026f; color = rim })
        return out
    }

    /** Weiche Lichtkante oben, Schatten unten: wirkt wie geformt. */
    private fun clay(c: Canvas, shape: String, f: Float) {
        val path = shapePath(shape, f)
        c.save(); c.clipPath(path)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = f * .16f; maskFilter = BlurMaskFilter(f * .06f, BlurMaskFilter.Blur.NORMAL) }
        c.translate(-f * .05f, -f * .06f); p.color = 0x73000000; c.drawPath(path, p)
        c.translate(f * .1f, f * .12f); p.color = 0xA6FFFFFF.toInt(); c.drawPath(path, p)
        c.restore()
        p.style = Paint.Style.FILL; p.color = 0x8CFFFFFF.toInt(); p.maskFilter = BlurMaskFilter(f * .03f, BlurMaskFilter.Blur.NORMAL)
        c.drawOval(f * .17f, f * .1f, f * .42f, f * .2f, p)
    }

    /** Fell: viele kurze Haare in der Farbe des Symbols, die am Rand überstehen. */
    private fun fur(src: Bitmap, c: Canvas, shape: String, s: Int) {
        val inset = s * .085f; val inner = s - 2 * inset
        val mask = empty(s)
        Canvas(mask).apply { translate(inset, inset); drawPath(shapePath(shape, inner), Paint(Paint.ANTI_ALIAS_FLAG)) }
        val inside = IntArray(s * s).also { mask.getPixels(it, 0, s, 0, 0, s, s) }
        val colors = IntArray(s * s).also { src.getPixels(it, 0, s, 0, 0, s, s) }
        // Weicher Flaum unter den Haaren füllt die Lücken am Rand.
        val small = Bitmap.createScaledBitmap(src, s, s, true)
        val fluff = empty(s)
        Canvas(fluff).apply {
            drawPath(Path().apply { addPath(shapePath(shape, inner), inset, inset) }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4EEE4.toInt(); maskFilter = BlurMaskFilter(s * .035f, BlurMaskFilter.Blur.NORMAL) })
            drawBitmap(small, null, RectF(inset - s * .03f, inset - s * .03f, s - inset + s * .03f, s - inset + s * .03f), Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
        }
        c.drawBitmap(fluff, 0f, 0f, null)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = maxOf(1f, s * .0075f) }
        val r = kotlin.random.Random(5)
        for (pass in 0..2) repeat(s * s / 8) {
            val x = r.nextInt(s); val y = r.nextInt(s)
            if (Color.alpha(inside[y * s + x]) > 128) {
                val sx = ((x - inset) / inner * s).toInt().coerceIn(0, s - 1); val sy = ((y - inset) / inner * s).toInt().coerceIn(0, s - 1)
                val q = colors[sy * s + sx]
                val base = if (Color.alpha(q) < 90) 0xFFF4EEE4.toInt() else q or 0xFF000000.toInt()
                p.color = when (pass) { 0 -> mix(base, Color.BLACK, .08f + r.nextFloat() * .14f); 1 -> mix(base, Color.BLACK, r.nextFloat() * .06f); else -> mix(base, Color.WHITE, .04f + r.nextFloat() * .26f) }
                p.alpha = 205
                val a = kotlin.math.atan2(y - s / 2f, x - s / 2f) + (r.nextFloat() - .5f) * 1.1f
                val l = s * (.03f + r.nextFloat() * .04f)
                c.drawLine(x.toFloat(), y.toFloat(), x + kotlin.math.cos(a) * l, y + kotlin.math.sin(a) * l + l * .25f, p)
            }
        }
    }

    /** Eine Masche: zwei schräge Fäden, die ein V bilden. */
    private fun stitch(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, p: Paint) {
        for (side in intArrayOf(-1, 1)) {
            c.save()
            c.translate(x + w / 2 + side * w * .235f, y + h / 2)
            c.rotate(side * 27f)
            p.color = mix(color, Color.BLACK, .38f); c.drawOval(-w * .235f, -h * .74f, w * .235f, h * .8f, p)
            p.color = color; c.drawOval(-w * .2f, -h * .72f, w * .2f, h * .68f, p)
            p.color = mix(color, Color.WHITE, .3f); c.drawOval(-w * .1f, -h * .56f, w * .03f, h * .3f, p)
            c.restore()
        }
    }

    private fun knit(src: Bitmap, c: Canvas, s: Int) {
        val n = 17
        val w = s / n.toFloat()
        val h = w * .8f
        val rows = (s / h).toInt() + 2
        val small = Bitmap.createScaledBitmap(src, n, rows, true)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF1A1A20.toInt())
        for (r in 0 until rows) for (i in 0 until n) {
            val px = small.getPixel(i, r)
            stitch(c, i * w, (r - .5f) * h, w, h, if (Color.alpha(px) < 90) 0xFFE9E4DA.toInt() else px or 0xFF000000.toInt(), p)
        }
    }

    /** Kachel für gestrickte Flächen (Karten, Menü, Sperrbildschirm). */
    fun knitTile(color: Int, w: Int): Bitmap {
        val h = max(2, (w * .8f).toInt())
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(mix(color, Color.BLACK, .5f))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (r in -1..1) stitch(c, 0f, r * h.toFloat(), w.toFloat(), h.toFloat(), color, p)
        return b
    }
}
