package de.tageslicht.launcher

import android.graphics.*
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Was in der Szene los ist: Jahreszeit, Verkehr, Musik in den Fenstern und wie viel Akku noch Licht macht. */
data class Life(val season: String = "", val alive: Boolean = false, val beat: Boolean = false, val power: Float = -1f,
    /** Alter der Stadt in Tagen, mit Bruchteilen, damit die Baustellen fließend wachsen. Nach einem Jahr ist sie fertig. */
    val age: Float = 999f, val lights: List<Int> = emptyList(), val rare: Boolean = false, val bow: Boolean = false, val meteors: Boolean = false, val moment: String = "", val momentAt: Long = 0) {
    val days get() = age.toInt()
    val snowy get() = season == "winter" || season == "silvester"
    val fireworks get() = season == "silvester"
    /** Ändert sich das, muss die Stadt neu gemalt werden. */
    val paintKey get() = season + power + "/" + age.coerceAtMost(DONE.toFloat())
    /** Anteil der Fenster, die nachts leuchten. */
    val lit get() = if (power < 0) .55f else .03f + .67f * power

    companion object {
        /** Was dazukommt, wenn die Stadt älter wird. */
        const val PARK = 60; const val TOWER = 150; const val BRIDGE = 230; const val WHEEL = 300; const val DONE = 365
        val STEPS get() = listOf(PARK to tr("der erste Baum im Park", "the first tree in the park"), TOWER to tr("der Fernsehturm", "the TV tower"), BRIDGE to tr("eine Brücke", "a bridge"), WHEEL to tr("ein Riesenrad", "a Ferris wheel"), DONE to tr("das letzte Hochhaus", "the last skyscraper"))
        /** Nächte mit vielen Sternschnuppen: Quadrantiden, Lyriden, Aquariiden, Perseiden, Orioniden, Leoniden, Geminiden. */
        private val SHOWERS = listOf(102..104, 420..423, 504..507, 809..814, 1019..1023, 1116..1118, 1211..1215)
        fun meteors(now: Long): Boolean { val c = Calendar.getInstance().apply { timeInMillis = now }; val d = (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH); return SHOWERS.any { d in it } }
        val PICKS get() = listOf("echt" to tr("Echt", "Real"), "aus" to tr("Aus", "Off"), "fruehling" to tr("Frühling", "Spring"), "sommer" to tr("Sommer", "Summer"), "herbst" to tr("Herbst", "Autumn"), "winter" to "Winter", "silvester" to tr("Silvester", "New Year's Eve"))
        fun season(pick: String, now: Long): String {
            if (pick == "aus") return ""
            if (pick != "echt") return pick
            val c = Calendar.getInstance().apply { timeInMillis = now }
            val month = c.get(Calendar.MONTH); val day = c.get(Calendar.DAY_OF_MONTH); val hour = c.get(Calendar.HOUR_OF_DAY)
            // Feuerwerk von Mitternacht bis vier Uhr.
            if (month == Calendar.JANUARY && day == 1 && hour < 4) return "silvester"
            return when (month) { 11, 0, 1 -> "winter"; 2, 3, 4 -> "fruehling"; 5, 6, 7 -> "sommer"; else -> "herbst" }
        }
    }
}

/** Malt alles, was sich in der Szene bewegt, im Raster von 390 Einheiten Breite. Alles hängt nur von der Zeit ab. */
class LifePainter {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()
    private val sparks = FloatArray(SPARKS * 4)
    private fun hash(n: Float) = abs(sin(n * 127.1f + 3.7f) * 43758.547f) % 1f
    private fun mix(a: Int, b: Int, q: Float) = SceneView.mix(a, b, q)
    private fun alpha(c: Int, a: Float) = SceneView.alpha(c, a)

    /** Am Himmel, hinter der Landschaft: Flugzeug, Vögel und in den Bergen ein Ballon. */
    fun sky(c: Canvas, kind: String, t: Float, night: Float, high: Float, storm: Boolean) {
        if (storm) return
        val round = floor(t / 46f); val since = t - round * 46 - 6
        if (since in 0f..24f) {
            val dir = if (hash(round) > .5f) 1 else -1
            val x = if (dir > 0) -30 + since * 19 else 420 - since * 19; val y = high * (.33f + .09f * hash(round + 1)) - since * .9f
            if (night < .5f) {
                p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
                for (i in 0..3) { p.strokeWidth = 1.2f + i * .5f; p.color = alpha(Color.WHITE, .5f - i * .12f); val a = x - dir * (9 + i * 24); c.drawLine(a, y + 1 + i * 1.1f, a - dir * 24, y + 2.1f + i * 1.1f, p) }
                p.style = Paint.Style.FILL; p.color = 0xFFF4F6FA.toInt()
                c.drawOval(x - 9, y - 1.5f, x + 9, y + 1.5f, p)
                path.rewind(); path.moveTo(x + dir * 2, y); path.lineTo(x - dir * 5, y + 5); path.lineTo(x - dir * 2.5f, y); path.close()
                path.moveTo(x - dir * 6, y - .5f); path.lineTo(x - dir * 9.5f, y - 5); path.lineTo(x - dir * 8.5f, y); path.close(); c.drawPath(path, p)
            } else {
                p.style = Paint.Style.FILL; p.color = 0xD9FFFFFF.toInt(); c.drawCircle(x, y, 1.1f, p)
                if (sin(t * 6) > .55f) { p.color = 0xFFFF5A5A.toInt(); c.drawCircle(x - dir * 5, y, 1.5f, p) }
            }
        }
        if (night < .45f) {
            val r2 = floor(t / 33f); val s2 = t - r2 * 33 - 9
            if (s2 in 0f..22f) {
                val dir = if (hash(r2 + 9) > .5f) 1 else -1; val x0 = if (dir > 0) -40 + s2 * 22 else 430 - s2 * 22; val y0 = high * (.44f + .1f * hash(r2 + 5)) + sin(s2 * .5f) * 8
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f; p.strokeCap = Paint.Cap.ROUND
                p.color = if (kind == "meer") 0xE6FFFFFF.toInt() else 0xB32A3148.toInt()
                path.rewind()
                for (i in 0 until 7) {
                    val side = if (i % 2 == 0) 1 else -1; val row = (i + 1) / 2
                    val x = x0 - dir * row * 11 + sin(t * .7f + i) * 2; val y = y0 + side * row * 6 + cos(t * .9f + i * 2) * 2; val w = 4.6f - row * .3f; val up = sin(t * 7 + i * 1.3f) * 2.6f
                    path.moveTo(x - w, y - up); path.quadTo(x - w * .4f, y - up * .4f - 1, x, y); path.quadTo(x + w * .4f, y - up * .4f - 1, x + w, y - up)
                }
                c.drawPath(path, p); p.style = Paint.Style.FILL
            }
            if (kind == "berge") {
                val x = (t * 2.4f + 250) % 480 - 45; val y = high * .47f + sin(t * .3f) * 9
                p.style = Paint.Style.FILL
                p.color = 0xFFD9574A.toInt(); path.rewind(); path.addCircle(x, y, 13f, Path.Direction.CW); path.moveTo(x - 11, y + 7); path.lineTo(x - 3, y + 19); path.lineTo(x + 3, y + 19); path.lineTo(x + 11, y + 7); path.close(); c.drawPath(path, p)
                p.color = 0xFFFFE2A8.toInt(); c.drawOval(x - 5.5f, y - 13, x + 5.5f, y + 14, p)
                p.color = 0xFFD9574A.toInt(); c.drawOval(x - 1.8f, y - 13, x + 1.8f, y + 15, p)
                p.color = 0xFF5B3A2A.toInt(); c.drawRect(x - 3, y + 22, x + 3, y + 26.5f, p)
                p.strokeWidth = .6f; c.drawLine(x - 3, y + 19, x - 3, y + 22, p); c.drawLine(x + 3, y + 19, x + 3, y + 22, p)
            }
        }
    }

    /** Der Regenbogen nach dem Regen, hinter den Häusern. */
    fun rainbow(c: Canvas, shore: Float, strength: Float) {
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.BUTT; p.strokeWidth = 5.4f
        for ((i, col) in BOW.withIndex()) { val r = 236f - i * 5f; p.color = alpha(col, .34f * strength); box.set(215 - r, shore + 20 - r, 215 + r, shore + 20 + r); c.drawArc(box, 180f, 180f, false, p) }
        p.style = Paint.Style.FILL
    }

    /** Sternschnuppen und ganz selten ein Ufo. Es zählt die echte Uhrzeit, damit nicht jedes Öffnen gleich beginnt. */
    fun rare(c: Canvas, life: Life, night: Float, high: Float, shore: Float, clear: Boolean) {
        val wall = System.currentTimeMillis(); val since = wall - life.momentAt
        val show = if (since in 0..90_000) life.moment else ""
        val sec = (wall % 86_400_000) / 1000f
        if (show == "stern" || life.rare && clear && night > .6f) {
            val span = if (show == "stern") 2.6f else if (life.meteors) 7f else 240f
            val n = floor(sec / span); val s = (sec - n * span) / .9f
            if (s < 1) {
                val dir = if (hash(n + 3) > .5f) 1 else -1
                val x = (if (dir > 0) 30f else 210f) + 150 * hash(n) + dir * s * 130; val y = high * (.08f + .2f * hash(n + 1)) + s * 58
                val glow = sin(s * PI.toFloat())
                p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 8) { val a = i * 7f; p.strokeWidth = 2.1f - i * .2f; p.color = alpha(Color.WHITE, glow * (1 - i / 8f)); c.drawLine(x - dir * a, y - a * .446f, x - dir * (a + 7), y - (a + 7) * .446f, p) }
                p.style = Paint.Style.FILL; p.color = alpha(Color.WHITE, glow); c.drawCircle(x, y, 1.7f, p)
            }
        }
        val slot = floor(sec / 300)
        val u = if (show == "ufo") since % 13_000 / 1000f else if (life.rare && night > .5f && hash(slot + wall / 86_400_000 % 97 * 13) > .95f) sec - slot * 300 else 99f
        if (u < 11f) {
            val x = if (u < 3.5f) { val e = 1 - u / 3.5f; 195 - 240 * e * e } else if (u < 8) 195 + sin((u - 3.5f) * 1.4f) * 9 else 195 + sin(6.3f) * 9 + (u - 8) * (u - 8) * 70
            val y = high * .47f + sin(u * 2.1f) * 4 - if (u > 8) (u - 8) * (u - 8) * 34 else 0f
            val beam = (if (u < 4) 0f else if (u < 5) u - 4 else if (u < 7) 1f else 8 - u).coerceIn(0f, 1f)
            p.style = Paint.Style.FILL
            if (beam > 0) { p.color = alpha(0xFFB9FFD9.toInt(), .2f * beam); path.rewind(); path.moveTo(x - 7, y + 4); path.lineTo(x + 7, y + 4); path.lineTo(x + 32, shore - 40); path.lineTo(x - 32, shore - 40); path.close(); c.drawPath(path, p) }
            p.color = 0xFF9FE8F2.toInt(); box.set(x - 8, y - 10, x + 8, y + 6); c.drawArc(box, 180f, 180f, true, p)
            p.color = 0xFFB7BFCC.toInt(); box.set(x - 20, y - 4, x + 20, y + 5); c.drawOval(box, p)
            p.color = 0xFF6C7486.toInt(); box.set(x - 13, y + 1, x + 13, y + 6); c.drawOval(box, p)
            for (i in -2..2) { p.color = if ((floor(u * 5).toInt() + i).mod(3) == 0) 0xFFFFE27A.toInt() else 0xFFFF7A7A.toInt(); c.drawCircle(x + i * 7f, y + 1.2f, 1.4f, p) }
        }
    }

    /** Das Riesenrad. Im Bau steht erst der Fuß, dann schließt sich der Ring, die Gondeln kommen zuletzt. */
    fun wheel(c: Canvas, x: Float, t: Float, night: Float, shore: Float, done: Float = 1f) {
        val r = 27f; val y = shore - 52; val dark = mix(0xFF35456B.toInt(), 0xFF11162C.toInt(), night)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.color = dark
        p.strokeWidth = 2.2f; c.drawLine(x, y, x - 14, shore - 5, p); c.drawLine(x, y, x + 14, shore - 5, p)
        p.color = mix(0xFFE9EEF8.toInt(), 0xFF8FA0D8.toInt(), night); p.strokeWidth = 1.4f
        if (done < 1) { val ring = ((done - .15f) / .55f).coerceIn(0f, 1f); box.set(x - r, y - r, x + r, y + r); c.drawArc(box, 90f, 360 * ring, false, p); p.strokeWidth = .6f; for (i in 0 until (ring * 10).toInt()) { val a = PI.toFloat() * (.5f + i / 5f); c.drawLine(x, y, x + cos(a) * r, y + sin(a) * r, p) }; p.style = Paint.Style.FILL
            for (i in 0 until ((done - .7f) / .3f * 10).toInt()) { val a = PI.toFloat() * (.5f + i / 5f); p.color = COLORS[i % COLORS.size]; box.set(x + cos(a) * r - 2.6f, y + sin(a) * r, x + cos(a) * r + 2.6f, y + sin(a) * r + 4.6f); c.drawRoundRect(box, 1.4f, 1.4f, p) }; return }
        c.drawCircle(x, y, r, p); p.strokeWidth = .6f
        for (i in 0 until 10) { val a = t * .16f + i * PI.toFloat() / 5; c.drawLine(x, y, x + cos(a) * r, y + sin(a) * r, p) }
        p.style = Paint.Style.FILL
        for (i in 0 until 10) { val a = t * .16f + i * PI.toFloat() / 5; val gx = x + cos(a) * r; val gy = y + sin(a) * r; val col = COLORS[i % COLORS.size]
            if (night > .2f) { p.color = alpha(col, .28f * night); c.drawCircle(gx, gy + 2, 5.5f, p) }
            p.color = col; box.set(gx - 2.6f, gy, gx + 2.6f, gy + 4.6f); c.drawRoundRect(box, 1.4f, 1.4f, p) }
    }

    /** Die Hochbahn vor der Stadt. */
    fun train(c: Canvas, t: Float, night: Float, shore: Float) {
        val dark = mix(0xFF26324F.toInt(), 0xFF0A0D1E.toInt(), night); val y = shore - 15
        p.style = Paint.Style.FILL; p.color = dark
        c.drawRect(0f, y, 390f, y + 2.2f, p)
        var x = 14f; while (x < 390) { c.drawRect(x, y, x + 2.4f, shore - 5, p); x += 38 }
        val round = floor(t / 34f); val since = t - round * 34 - 3
        if (since !in 0f..14f) return
        val dir = if (round.toInt() % 2 == 0) 1 else -1; val head = if (dir > 0) -4 + since * 42 else 394 - since * 42
        for (i in 0 until 4) {
            val a = head - dir * (i * 35 + 33); val l = minOf(a, a + dir * 33)
            p.color = mix(0xFFD04A3C.toInt(), 0xFF6E2A33.toInt(), night); box.set(l, y - 9.5f, l + 33, y - .4f); c.drawRoundRect(box, 2.4f, 2.4f, p)
            p.color = mix(0xFFF6E3C0.toInt(), 0xFF8C7A62.toInt(), night); c.drawRect(l, y - 3.4f, l + 33, y - 2.3f, p)
            p.color = mix(0xFF3A4560.toInt(), 0xFFFFDC93.toInt(), .25f + .75f * night); for (k in 0 until 5) c.drawRect(l + 2.6f + k * 6, y - 7.9f, l + 6.8f + k * 6, y - 4.4f, p)
        }
        p.color = alpha(0xFFFFF3C9.toInt(), .3f + .6f * night); c.drawCircle(head, y - 3, 1.6f, p)
    }

    /** Raketen über der Stadt. mirror malt dasselbe als Spiegelung ins Wasser. */
    fun fireworks(c: Canvas, t: Float, high: Float, shore: Float, mirror: Boolean) {
        p.strokeCap = Paint.Cap.ROUND
        for (slot in 0 until 6) {
            val period = 3.2f + slot * .43f; val q = t / period + slot * .41f; val n = floor(q); val age = (q - n) * period
            val s = n * 7 + slot * 31
            val x = 40 + 310 * hash(s); val top = high * (.36f + .17f * hash(s + 1)); val from = shore - 24
            val color = COLORS[(hash(s + 2) * COLORS.size).toInt().coerceAtMost(COLORS.size - 1)]
            if (age < RISE) {
                if (mirror) continue
                fun at(a: Float): Float { val e = 1 - a / RISE; return from + (top - from) * (1 - e * e) }
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = alpha(0xFFFFE3B0.toInt(), .8f)
                c.drawLine(x, at(age), x, at((age - .1f).coerceAtLeast(0f)) + 3, p)
                continue
            }
            val a = age - RISE; if (a > BURN) continue
            val left = 1 - a / BURN; val shape = (hash(s + 3) * 3).toInt(); val size = 54 + 36 * hash(s + 4)
            for (i in 0 until SPARKS) {
                val turn = i * 2.39996f; val reach = when (shape) { 0 -> sqrt((i + .5f) / SPARKS); 1 -> if (i % 3 == 0) .5f else 1f; else -> .55f + .45f * hash(i + s) }
                for (e in 0..1) {
                    val b = (a - e * (if (shape == 2) .34f else .2f)).coerceAtLeast(0f); val r = size * reach * (1 - exp(-2.7f * b))
                    val px = x + cos(turn) * r; val py = top + sin(turn) * r + (if (shape == 2) 17 else 10) * b * b
                    sparks[i * 4 + e * 2] = if (mirror) px + sin(py * .4f + t * 3) * 2 else px
                    sparks[i * 4 + e * 2 + 1] = if (mirror) shore + (shore - py) * .42f else py
                }
            }
            if (!mirror) { glow.shader = GLOWS[COLORS.indexOf(color)]; glow.alpha = (255 * (.5f * left)).toInt(); c.save(); c.translate(x, top); c.scale(size * 2, size * 2); c.drawCircle(0f, 0f, 1f, glow); c.restore() }
            p.style = Paint.Style.STROKE
            val shine = (left * 1.5f).coerceAtMost(1f) * if (mirror) .4f else 1f
            p.strokeWidth = 4.6f; p.color = alpha(color, .3f * shine); c.drawLines(sparks, p)
            p.strokeWidth = 1.9f; p.color = alpha(mix(color, Color.WHITE, (.75f - a).coerceIn(.15f, .75f)), shine); c.drawLines(sparks, p)
        }
        p.style = Paint.Style.FILL
    }

    /** Vor allem anderen: Blätter, Blüten, Glühwürmchen und Glitzern auf dem Wasser. */
    fun front(c: Canvas, season: String, t: Float, night: Float, high: Float, shore: Float, lake: Boolean) {
        p.style = Paint.Style.FILL
        when (season) {
            "herbst", "fruehling" -> {
                val leaf = season == "herbst"; val n = if (leaf) 15 else 20; val span = high + 40
                for (i in 0 until n) {
                    val a = hash(i * 3f); val b = hash(i * 3f + 1); val d = hash(i * 3f + 2)
                    val y = (a * span + t * (if (leaf) 21f else 15f) * (.7f + .6f * d)) % span - 20
                    val x = (b * 450 + t * 7 + sin(t * .9f + d * 6) * 20 + 450) % 450 - 30
                    val s = if (leaf) 4.4f + 2.6f * d else 3.8f + 2f * d
                    p.color = alpha(mix(if (leaf) LEAVES[i % LEAVES.size] else PETALS[i % PETALS.size], 0xFF1A2140.toInt(), night * .4f), .9f)
                    c.save(); c.translate(x, y); c.rotate(t * (30 + 50 * d) + i * 40); c.scale(1f, .35f + .65f * abs(sin(t * 1.4f + i)))
                    path.rewind(); path.moveTo(-s, 0f); path.quadTo(0f, -s * .95f, s, 0f); path.quadTo(0f, s * .95f, -s, 0f); c.drawPath(path, p)
                    if (leaf) { p.color = alpha(0xFF5A2E14.toInt(), .5f); p.strokeWidth = .6f; c.drawLine(-s * 1.3f, 0f, s * .7f, 0f, p) }
                    c.restore()
                }
            }
            "sommer" -> if (night > .4f) for (i in 0 until 16) {
                val x = 195 + 200 * sin(t * (.05f + .04f * hash(i + 1f)) + i * 2.1f); val y = shore - 14 - 95 * hash(i + 2f) + 12 * sin(t * .4f + i)
                val glow = (sin(t * (.9f + hash(i + 3f)) + i * 3)).coerceAtLeast(0f) * night
                p.color = alpha(0xFFE6FF8A.toInt(), .2f * glow); c.drawCircle(x, y, 5f, p); p.color = alpha(0xFFF6FFC4.toInt(), .95f * glow); c.drawCircle(x, y, 1.4f, p)
            } else if (lake) for (i in 0 until 14) {
                val pace = t * .7f + hash(i + 4f); val turn = floor(pace); val glow = sin((pace - turn) * PI.toFloat())
                val x = 390 * hash(turn + i * 5); val y = shore + 8 + (high - shore - 20) * hash(turn * 3 + i); val s = 3.4f * glow
                p.color = alpha(Color.WHITE, .85f * glow); path.rewind(); path.moveTo(x - s, y); path.quadTo(x, y, x, y - s); path.quadTo(x, y, x + s, y); path.quadTo(x, y, x, y + s); path.quadTo(x, y, x - s, y); c.drawPath(path, p)
            }
        }
    }

    private companion object {
        const val SPARKS = 48; const val RISE = .95f; const val BURN = 2.1f
        val COLORS = longArrayOf(0xFFFFC95E, 0xFFFF6B7D, 0xFF6BD0FF, 0xFFB58CFF, 0xFF7DF0A8, 0xFFFF9AD5, 0xFFFFF1C9).map { it.toInt() }
        val GLOWS = COLORS.map { RadialGradient(0f, 0f, 1f, intArrayOf(SceneView.alpha(it, .6f), SceneView.alpha(it, .18f), SceneView.alpha(it, 0f)), floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP) }
        val BOW = longArrayOf(0xFFFF5B5B, 0xFFFFA14A, 0xFFFFE66B, 0xFF6BE08A, 0xFF5DB4FF, 0xFF9B7BFF).map { it.toInt() }
        val LEAVES = longArrayOf(0xFFD9782D, 0xFFC4472B, 0xFFE8B23A, 0xFF9C5A2A).map { it.toInt() }
        val PETALS = longArrayOf(0xFFFFC4DA, 0xFFFFE3EE, 0xFFFF9FC2).map { it.toInt() }
    }
}
