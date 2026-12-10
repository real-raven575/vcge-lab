package com.herdofhelpers.helperboard

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The 🎙 key while recording: Team Creative's look HQ-0478 FINAL v5 (Mailbox row 22926), approved by raven575
 * 04:34:30 UTC 12-10, breath 5.10 s; v6 digits (raven575 14:46 UTC 12-10: "The digits are difficult to read"):
 * bigger, in the small-tick colour on a dark window, with a gentle glow that drifts every 3.7 s. A port of Creative's src/keylook.js (the one drawing model) to Canvas.
 * Sunken key in a dark red that breathes; a groove with a time line that sweeps once a minute; N/E/S/W dots and
 * 5-second Nixie bars that each live 60 s (warm up, hold, slowly die); a raised red button whose colour steps each
 * minute; 2 LCD digits with the whole minutes. Sizes are dp at a 30 dp tall key, scaled by s = keyHeight / 30.
 */
object RecKeyLook {
    private class Rec(
        val keyDark: Int, val keyBright: Int, val sand: Int, val sandHi: Int, val tickLit: Int, val tickDimA: Float,
        val nixie: Int, val nixieGhostA: Float, val mic: Int, val micA: Float, val grooveA: Float, val embossHiA: Float,
        val keyShadowA: Float, val lipA: Float,
    )
    private fun c(hex: String) = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()
    private val DARK = Rec(c("#461a1f"), c("#5e1d1f"), c("#ff8a80"), c("#ffd2cc"), c("#ffdad6"), 0.30f, c("#ffb37a"), 0.16f,
        c("#ffb4ab"), 0.9f, 0.24f, 0.16f, 0.55f, 0.10f)
    private val LIGHT = Rec(c("#480f0c"), c("#5d1410"), c("#ffb4ab"), c("#fff0ee"), c("#ffe9e6"), 0.36f, c("#ffc08a"), 0.18f,
        c("#ffdad6"), 0.92f, 0.26f, 0.22f, 0.38f, 0.30f)
    private val GLOW = c("#ff5a4f"); private val NIX_GLOW = c("#ff7a3d"); private val RIM = c("#7a1712"); private val LCD_WINDOW = c("#1c0807")
    private val COUNTER = listOf("#e04c42", "#e8606e", "#ef7d8c", "#f39a9a", "#f5926a", "#f5a254", "#f4b54a", "#eec84e",
        "#e2d65e", "#c6db72", "#a8d88a").map { c(it) }

    const val BREATH_S = 5.10
    private const val RING_R = 10.4f; private const val GROOVE_W = 2.6f; private const val SAND_W = 1.9f
    private const val DOT_AT = 12.6f; private const val CARD_R = 1.2f; private const val HALO_REST = 2.2f; private const val HALO_PEAK = 2.9f
    private const val HALO_REST_A = 0.14f; private const val HALO_PEAK_A = 0.40f; private const val GLOW_ON_S = 1.0
    private const val NIX_FROM = 11.8f; private const val NIX_LEN = 2.0f; private const val NIX_T = 0.9f
    private const val IGNITE_S = 1.6; private const val HOLD_S = 15.0; private const val DEAD_S = 57.0
    private const val LINE_FADE_S = 0.9; private const val COUNTER_FADE_S = 1.5
    private const val DOT_R = 7.9f; private const val GLOW_R = 10f
    private const val DIGIT_W = 4.6f; private const val DIGIT_H = 8.4f; private const val SEG_T = 1.3f; private const val DIGIT_GAP = 1.1f
    private val DIG = mapOf('0' to "abcdef", '1' to "bc", '2' to "abged", '3' to "abgcd", '4' to "fgbc", '5' to "afgcd",
        '6' to "afgedc", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg")

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    private fun ease(x: Double) = 0.5 - 0.5 * cos(PI * x.coerceIn(0.0, 1.0))
    private fun mix(a: Int, b: Int, k: Float): Int {
        val t = k.coerceIn(0f, 1f)
        return Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
    }
    private fun alpha(col: Int, a: Float) = (col and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    /** One light's 60 s life: warm up, hold, slowly die, rest dark until the line returns. null age = not reached yet. */
    fun lifeLevel(age: Double?, still: Boolean): Float {
        if (age == null) return 0f
        return when {
            age < IGNITE_S -> if (still) 1f else ease(age / IGNITE_S).toFloat()
            age < HOLD_S -> 1f
            age < DEAD_S -> (1 - ease((age - HOLD_S) / (DEAD_S - HOLD_S))).toFloat()
            else -> 0f
        }
    }
    private fun markAge(t: Double, q: Int): Double? = if (t < q) null else (t - q) % 60.0

    private fun face(t: Double): Int {
        val n = COUNTER.size; val m = floor(t / 60).toInt(); val idx = m % n; val prev = (idx + n - 1) % n
        val k = if (m == 0) 1.0 else ease((t % 60) / COUNTER_FADE_S)
        return mix(COUNTER[prev], COUNTER[idx], k.toFloat())
    }

    /** [t] = seconds since recording started; [still] = the phone's animations are off (breath holds, no warm-up). */
    fun draw(cv: Canvas, w: Float, h: Float, t: Double, dark: Boolean, density: Float, still: Boolean) {
        val R = if (dark) DARK else LIGHT
        val s = h / 30f
        val b = if (still) 0.5f else (0.5 - 0.5 * cos(2 * PI * (t % BREATH_S) / BREATH_S)).toFloat()
        val fill = mix(R.keyDark, R.keyBright, b)
        val rr = min(9f * density, h / 2)
        p.reset(); p.isAntiAlias = true
        cv.save()
        path.reset(); rect.set(0f, 0f, w, h); path.addRoundRect(rect, rr, rr, Path.Direction.CW); cv.clipPath(path)
        // Sunken key: fill, an inner shadow from the top, a thin light lip at the bottom.
        p.color = fill; cv.drawRect(rect, p)
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.42f, alpha(Color.BLACK, R.keyShadowA), 0, Shader.TileMode.CLAMP); cv.drawRect(rect, p); p.shader = null
        p.color = alpha(Color.WHITE, R.lipA); cv.drawRect(0f, h - 2 * density, w, h - density, p)

        val wide = w >= 1.9f * h
        val cx = if (wide) w * 0.62f else w / 2; val cy = h / 2; val r = RING_R * s
        if (wide) micInset(cv, w * 0.22f, cy + density, s * 0.92f, R)
        val sec = t % 60.0

        // Groove: a dark channel, shaded at the top, with a faint lit lip at the bottom.
        p.style = Paint.Style.STROKE; p.strokeWidth = GROOVE_W * s
        p.color = alpha(Color.BLACK, R.grooveA); cv.drawCircle(cx, cy, r, p)
        p.shader = LinearGradient(0f, cy - r, 0f, cy + r, alpha(Color.BLACK, 0.18f), 0, Shader.TileMode.CLAMP); cv.drawCircle(cx, cy, r, p)
        val ro = r + GROOVE_W * s / 2
        p.shader = LinearGradient(0f, cy, 0f, cy + ro, 0, alpha(Color.WHITE, 0.16f), Shader.TileMode.CLAMP)
        p.strokeWidth = 0.45f * s; cv.drawCircle(cx, cy, ro, p); p.shader = null

        // Time line: from 12 o'clock clockwise; last minute's full ring fades out at the top of each minute.
        p.strokeCap = Paint.Cap.ROUND
        if (t >= 60 && sec < LINE_FADE_S) {
            p.strokeWidth = SAND_W * s; p.color = alpha(R.sand, (1 - ease(sec / LINE_FADE_S)).toFloat()); cv.drawCircle(cx, cy, r, p)
        }
        if (sec > 0.05) {
            val sweep = (sec / 60 * 360).toFloat()
            rect.set(cx - r, cy - r, cx + r, cy + r); p.strokeWidth = SAND_W * s; p.color = R.sand
            cv.drawArc(rect, -90f, sweep, false, p)
            val ri = r - SAND_W * s * 0.28f
            rect.set(cx - ri, cy - ri, cx + ri, cy + ri); p.strokeWidth = 0.4f * s; p.color = alpha(R.sandHi, 0.45f)
            cv.drawArc(rect, -90f, sweep, false, p)
        }
        p.strokeCap = Paint.Cap.BUTT; p.style = Paint.Style.FILL

        // 5-second Nixie bars (not on the cardinals), each with its own 60 s life.
        val blurNix = BlurMaskFilter(max(0.1f, 0.7f * s), BlurMaskFilter.Blur.NORMAL)
        for (q in 5 until 60 step 5) {
            if (q % 15 == 0) continue
            val lv = lifeLevel(markAge(t, q), still)
            val a = q / 60.0 * 2 * PI; val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            fun pt(al: Float, ac: Float, first: Boolean) { val r2 = (NIX_FROM + al) * s
                val x = cx + r2 * sa + ac * s * ca; val y = cy - r2 * ca + ac * s * sa
                if (first) path.moveTo(x, y) else path.lineTo(x, y) }
            val m = NIX_T / 2; path.reset()
            pt(0f, 0f, true); pt(m, -m, false); pt(NIX_LEN - m, -m, false); pt(NIX_LEN, 0f, false); pt(NIX_LEN - m, m, false); pt(m, m, false); path.close()
            if (lv > 0.01f) {
                p.maskFilter = blurNix
                p.style = Paint.Style.FILL; p.color = alpha(NIX_GLOW, 0.55f * lv); cv.drawPath(path, p)
                p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = 1.6f * s; p.color = alpha(NIX_GLOW, 0.55f * lv * 0.6f); cv.drawPath(path, p)
                p.maskFilter = null; p.style = Paint.Style.FILL
            }
            val core = if (lv > 0.01f) mix(Color.WHITE, R.nixie, min(1f, lv * 1.2f)) else Color.WHITE
            p.color = alpha(core, R.nixieGhostA + (1 - R.nixieGhostA) * lv); cv.drawPath(path, p)
        }

        // N E S W dots: the same 60 s life, with a soft glow-on swell when the line arrives.
        val blurDot = BlurMaskFilter(max(0.1f, 0.6f * s), BlurMaskFilter.Blur.NORMAL)
        for (q in intArrayOf(15, 30, 45, 60)) {
            val a = (q % 60) / 60.0 * 2 * PI
            val x = cx + DOT_AT * s * sin(a).toFloat(); val y = cy - DOT_AT * s * cos(a).toFloat()
            val age = markAge(t, q); val lv = lifeLevel(age, still)
            if (lv > 0.01f && age != null) {
                var hr = HALO_REST; var ha = HALO_REST_A * lv
                if (!still && age < GLOW_ON_S) {
                    val pk = 0.3
                    if (age < pk) { val k = ease(age / pk).toFloat(); hr = CARD_R + (HALO_PEAK - CARD_R) * k; ha = HALO_PEAK_A * k }
                    else { val k = ease((age - pk) / (GLOW_ON_S - pk)).toFloat(); hr = HALO_PEAK + (HALO_REST - HALO_PEAK) * k; ha = HALO_PEAK_A + (HALO_REST_A - HALO_PEAK_A) * k }
                }
                p.maskFilter = blurDot; p.color = alpha(GLOW, ha); cv.drawCircle(x, y, hr * s, p); p.maskFilter = null
            }
            p.color = alpha(mix(Color.WHITE, R.tickLit, lv), R.tickDimA + (1 - R.tickDimA) * lv); cv.drawCircle(x, y, CARD_R * s, p)
        }

        // Centre: breathing glow, then a raised button (drop shadow, shaded face, dark rim, top-left shine).
        val dot = face(t); val dotCore = mix(dot, Color.WHITE, 0.18f); val glow = mix(dot, Color.WHITE, 0.10f)
        val ga = 0.28f + (0.50f - 0.28f) * b
        p.shader = RadialGradient(cx, cy, GLOW_R * s, intArrayOf(alpha(glow, ga), alpha(glow, ga), alpha(glow, 0f)),
            floatArrayOf(0f, DOT_R / GLOW_R, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, GLOW_R * s, p); p.shader = null
        p.maskFilter = blurDot; p.color = alpha(Color.BLACK, 0.5f); cv.drawCircle(cx, cy + 0.6f * s, (DOT_R + 0.2f) * s, p); p.maskFilter = null
        val dr = DOT_R * s
        p.shader = RadialGradient(cx - 0.2f * 2 * dr * 0.5f, cy - 0.32f * dr, 1.5f * dr,
            intArrayOf(dotCore, dot, mix(dot, Color.BLACK, 0.22f)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, dr, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.5f * s; p.color = alpha(RIM, 0.85f); cv.drawCircle(cx, cy, dr, p); p.style = Paint.Style.FILL
        val sx = cx - 2.3f * s; val sy = cy - 3.6f * s
        cv.save(); cv.rotate(-28f, sx, sy); cv.scale(1f, 1.6f / 3.4f, sx, sy)
        p.shader = RadialGradient(sx, sy, 3.4f * s, alpha(Color.WHITE, 0.55f), 0, Shader.TileMode.CLAMP)
        cv.drawCircle(sx, sy, 3.4f * s, p); p.shader = null; cv.restore()

        // LCD (v6): a dark window; lit segments in the small-tick colour over a gently drifting glow; unlit "8" faint.
        val dw = DIGIT_W * s; val gap = DIGIT_GAP * s; val dh = DIGIT_H * s
        val x0 = cx - (2 * dw + gap) / 2; val y0 = cy - dh / 2; val pad = 0.7f * s
        rect.set(x0 - pad, y0 - pad, x0 + 2 * dw + gap + pad, y0 + dh + pad)
        p.color = alpha(LCD_WINDOW, 0.88f); cv.drawRoundRect(rect, 1.4f * s, 1.4f * s, p)
        val glowA = if (still) 0.50f else (0.50 + 0.12 * sin(2 * PI * t / 3.7)).toFloat()
        val digitBlur = BlurMaskFilter(max(0.1f, 0.7f * s), BlurMaskFilter.Blur.NORMAL)
        val txt = min(99, floor(t / 60).toInt()).toString().padStart(2, '0')
        for (pass in 0..2) txt.forEachIndexed { i, ch -> digit(cv, x0 + i * (dw + gap), y0, dw, dh, SEG_T * s, DIG[ch] ?: "", pass, R.nixie, glowA, s, digitBlur) }
        cv.restore()
    }

    /** pass 0 = unlit segments (13%), 1 = glow under the lit ones, 2 = the lit segments. */
    private fun digit(cv: Canvas, x: Float, y: Float, w: Float, h: Float, t: Float, lit: String, pass: Int, ink: Int, glowA: Float, s: Float, blur: BlurMaskFilter) {
        val m = t / 2; val gp = t * 0.18f; val hy = y + h / 2
        fun hor(yc: Float) { path.reset(); path.moveTo(x + m + gp, yc); path.lineTo(x + 2 * m + gp, yc - m); path.lineTo(x + w - 2 * m - gp, yc - m)
            path.lineTo(x + w - m - gp, yc); path.lineTo(x + w - 2 * m - gp, yc + m); path.lineTo(x + 2 * m + gp, yc + m); path.close() }
        fun ver(xc: Float, a: Float, b: Float) { val y0 = a + gp; val y1 = b - gp; path.reset(); path.moveTo(xc, y0); path.lineTo(xc + m, y0 + m)
            path.lineTo(xc + m, y1 - m); path.lineTo(xc, y1); path.lineTo(xc - m, y1 - m); path.lineTo(xc - m, y0 + m); path.close() }
        for (seg in "abcdefg") {
            when (seg) {
                'a' -> hor(y + m); 'g' -> hor(hy); 'd' -> hor(y + h - m)
                'f' -> ver(x + m, y + m, hy); 'b' -> ver(x + w - m, y + m, hy)
                'e' -> ver(x + m, hy, y + h - m); else -> ver(x + w - m, hy, y + h - m)
            }
            val on = seg in lit
            when {
                pass == 0 && !on -> { p.color = alpha(ink, 0.13f); cv.drawPath(path, p) }
                pass == 1 && on -> {
                    p.maskFilter = blur; p.color = alpha(NIX_GLOW, glowA); cv.drawPath(path, p)
                    p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = 0.8f * s
                    p.color = alpha(NIX_GLOW, glowA * 0.5f); cv.drawPath(path, p); p.style = Paint.Style.FILL; p.maskFilter = null
                }
                pass == 2 && on -> { p.color = ink; cv.drawPath(path, p) }
            }
        }
    }

    /** The mic pressed into the key: a dark copy nudged up, a light copy nudged down, then the glyph. */
    private fun micInset(cv: Canvas, cx: Float, cy: Float, s: Float, R: Rec) {
        val o = 0.6f * s
        mic(cv, cx, cy - o, s, alpha(Color.BLACK, 0.45f))
        mic(cv, cx, cy + o, s, alpha(Color.WHITE, R.embossHiA))
        mic(cv, cx, cy, s, alpha(R.mic, R.micA))
    }

    private fun mic(cv: Canvas, cx: Float, cy: Float, s: Float, col: Int) {
        val top = cy - 13f * s / 2; val cw = 4.6f * s; val ch = 8f * s; val r = 4f * s
        val cc = top + ch - cw / 2; val st = cc + r; val sb = st + 2.6f * s
        p.color = col; p.style = Paint.Style.FILL
        rect.set(cx - cw / 2, top, cx + cw / 2, top + ch); cv.drawRoundRect(rect, cw / 2, cw / 2, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.35f * s; p.strokeCap = Paint.Cap.ROUND
        // The cup: the lower half of a circle centred a little above the capsule's round bottom.
        val yc = cc - r * 0.25f
        rect.set(cx - r, yc - r, cx + r, yc + r); cv.drawArc(rect, 0f, 180f, false, p)
        cv.drawLine(cx, st, cx, sb, p); cv.drawLine(cx - 2.6f * s, sb, cx + 2.6f * s, sb, p)
        p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.BUTT
    }
}
