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
data class Life(val season: String = "", val alive: Boolean = false, val beat: Boolean = false, val power: Float = -1f) {
    val snowy get() = season == "winter" || season == "silvester"
    val fireworks get() = season == "silvester"
    /** Ändert sich das, muss die Stadt neu gemalt werden. */
    val paintKey get() = season + power
    /** Anteil der Fenster, die nachts leuchten. */
    val lit get() = if (power < 0) .55f else .03f + .67f * power

    companion object {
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
        val LEAVES = longArrayOf(0xFFD9782D, 0xFFC4472B, 0xFFE8B23A, 0xFF9C5A2A).map { it.toInt() }
        val PETALS = longArrayOf(0xFFFFC4DA, 0xFFFFE3EE, 0xFFFF9FC2).map { it.toInt() }
    }
}
