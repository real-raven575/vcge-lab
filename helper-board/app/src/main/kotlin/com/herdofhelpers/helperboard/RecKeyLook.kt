package com.herdofhelpers.helperboard

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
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
 * The 🎙 key: Team Creative's look HQ-0478 v7 FINAL (Mailbox card "HQ-0478 v7 FINAL (Team vCGE: Creative)",
 * 21:43 UTC 12-10), a Canvas port of Creative's src/keylook.js (the one drawing model). Tunable numbers come from
 * [RecLook] on every frame (raven575's save 21:38:41 UTC 12-10 = defaults).
 *  - Ready: the key's own colour with a drawn mic (1.4×, 88%) and a light inner shadow.
 *  - Start (tap): the mic pushes in, the colour turns dark red, the timer parts pop in.
 *  - Recording: dark red that breathes, a pulsing red outline, a groove with a time line once a minute, 1-second ticks,
 *    5-second lights and N/E/S/W dots that each live 60 s, a raised button whose colour steps each minute, a grey LCD
 *    with grain whose digit lines fade out and in at each minute, and a slow red recording light above it.
 *  - Stop: freeze 1 s, the timer parts fade, red turns back to the ready colour, the mic pushes up.
 * Sizes are dp at a 30 dp tall key, scaled by s = keyHeight / 30.
 */
object RecKeyLook {
    private class Rec(
        val keyDark: Int, val sandHi: Int, val tickLit: Int, val tickDimA: Float, val nixieGhostA: Float,
        val mic: Int, val micA: Float, val grooveA: Float, val embossHiA: Float, val keyShadowA: Float, val lipA: Float,
    )
    private fun c(hex: String) = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()
    private val DARK = Rec(c("#461a1f"), c("#ffd2cc"), c("#ffdad6"), 0.30f, 0.16f, c("#ffb4ab"), 0.9f, 0.24f, 0.16f, 0.55f, 0.10f)
    private val LIGHT = Rec(c("#480f0c"), c("#fff0ee"), c("#ffe9e6"), 0.36f, 0.18f, c("#ffdad6"), 0.92f, 0.26f, 0.22f, 0.38f, 0.30f)
    private val GLOW = c("#ff5a4f"); private val NIX_GLOW = c("#ff7a3d"); private val RIM = c("#7a1712")
    private val LCD_BG = c("#44423f")
    private val COUNTER = listOf("#e04c42", "#e8606e", "#ef7d8c", "#f39a9a", "#f5926a", "#f5a254", "#f4b54a", "#eec84e",
        "#e2d65e", "#c6db72", "#a8d88a").map { c(it) }

    private const val RING_R = 10.4f; private const val GROOVE_W = 2.6f; private const val SAND_W = 1.9f
    private const val DOT_AT = 12.6f; private const val CARD_R = 1.2f; private const val HALO_REST = 2.2f; private const val HALO_PEAK = 2.9f
    private const val HALO_REST_A = 0.14f
    private const val NIX_FROM = 11.8f; private const val NIX_LEN = 2.0f; private const val NIX_T = 0.9f
    private const val DOT_R = 7.9f; private const val GLOW_R = 10f
    private const val DIGIT_W = 4.6f; private const val DIGIT_H = 8.4f; private const val SEG_T = 1.3f; private const val DIGIT_GAP = 1.1f
    private const val WINDOW_SHIFT = 0.6f; private const val WINDOW_PAD = 0.7f; private const val WINDOW_R = 1.4f; private const val GHOST_A = 0.13f
    private const val REC_DOT_R = 0.7f; private const val REC_BEZEL_R = 1.05f; private const val REC_GAP = 0.15f; private const val REC_GLOW_R = 2.0f
    private val DIG = mapOf('0' to "abcdef", '1' to "bc", '2' to "abged", '3' to "abgcd", '4' to "fgbc", '5' to "afgcd",
        '6' to "afgedc", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg")

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val clear = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)

    private fun ease(x: Double) = 0.5 - 0.5 * cos(PI * x.coerceIn(0.0, 1.0))
    private fun easeF(x: Float) = ease(x.toDouble()).toFloat()
    private fun mix(a: Int, b: Int, k: Float): Int {
        val t = k.coerceIn(0f, 1f)
        return Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
    }
    private fun alpha(col: Int, a: Float) = (col and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
    private fun g(k: String) = RecLook[k]

    /** How long the start and stop animations run (s). */
    fun startTotal() = g("stMicIn") + g("stCol") + g("stBits")
    fun stopTotal() = g("stHold") + g("stPlain") + g("stReady") + g("stMic")

    /** One light's 60 s life: warm up, hold, slowly die, rest dark until the line returns. null age = not reached yet. */
    fun lifeLevel(age: Double?, still: Boolean): Float {
        if (age == null) return 0f
        val ig = g("ignite").toDouble(); val hold = g("hold").toDouble(); val dead = max(hold + 0.01, g("dead").toDouble())
        return when {
            age < ig -> if (still) 1f else ease(age / ig).toFloat()
            age < hold -> 1f
            age < dead -> (1 - ease((age - hold) / (dead - hold))).toFloat()
            else -> 0f
        }
    }
    private fun markAge(t: Double, q: Int): Double? = if (t < q) null else (t - q) % 60.0

    private fun face(t: Double): Int {
        val n = COUNTER.size; val m = floor(t / 60).toInt(); val idx = m % n; val prev = (idx + n - 1) % n
        val k = if (m == 0) 1.0 else ease((t % 60) / g("counterFade"))
        return mix(COUNTER[prev], COUNTER[idx], k.toFloat())
    }

    /** The ready key's own drawing over its normal background: the mic with its light inner shadow. */
    fun drawReadyMic(cv: Canvas, w: Float, h: Float, ink: Int, micA: Float = g("rmA"), micK: Float = 1f) {
        if (micA <= 0.001f) return
        val s = h / 30f
        val mx = w / 2 + g("rmX") * s; val my = h / 2 + g("rmY") * s; val k = s * g("rmS") * micK
        cv.save(); cv.rotate(g("rmR"), mx, my)
        cv.saveLayerAlpha(0f, 0f, w, h, (micA.coerceIn(0f, 1f) * 255).toInt())
        mic(cv, mx, my, k, ink)
        // Inner shadow: the shade colour inside the mic, minus a soft copy shifted away from the light.
        val an = g("shAng") * PI / 180; val dx = (-cos(an) * g("shDist") * s).toFloat(); val dy = (sin(an) * g("shDist") * s).toFloat()
        if (g("shA") > 0.001f) {
            cv.saveLayer(0f, 0f, w, h, null)
            mic(cv, mx, my, k, alpha(mix(Color.BLACK, Color.WHITE, g("shTone")), g("shA")))
            val blur = g("shBlur") * s
            p.xfermode = clear; if (blur > 0.05f) p.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            mic(cv, mx + dx, my + dy, k, Color.BLACK, keep = true)
            p.xfermode = null; p.maskFilter = null
            cv.restore()
        }
        cv.restore(); cv.restore()
    }

    /** A plain ready key (for the start and stop animations): its colour, a soft top shine, a thin darker edge. */
    private fun readyKey(cv: Canvas, w: Float, h: Float, density: Float, fill: Int) {
        val rr = min(9f * density, h / 2)
        rect.set(0f, 0f, w, h); p.reset(); p.isAntiAlias = true
        p.color = fill; cv.drawRoundRect(rect, rr, rr, p)
        p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(alpha(Color.WHITE, 0.16f), alpha(Color.WHITE, 0f), alpha(Color.BLACK, 0.1f)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        cv.drawRoundRect(rect, rr, rr, p); p.shader = null
        edge(cv, w, h, rr, mix(fill, Color.BLACK, 0.35f), density)
    }

    /** The whole ready key (Settings' preview): its colour plus the mic. */
    fun drawReady(cv: Canvas, w: Float, h: Float, density: Float, fill: Int, ink: Int) {
        readyKey(cv, w, h, density, fill); drawReadyMic(cv, w, h, ink)
    }

    private fun layer(cv: Canvas, w: Float, h: Float, a: Float, scale: Float = 1f, body: () -> Unit) {
        if (a <= 0.001f) return
        cv.saveLayerAlpha(0f, 0f, w, h, (a.coerceIn(0f, 1f) * 255).toInt())
        if (scale != 1f) cv.scale(scale, scale, w / 2, h / 2)
        body(); cv.restore()
    }

    /**
     * Start animation, [e] = seconds since the tap. The ready mic pushes in, the ready colour turns dark red, then the
     * timer parts fade in, growing a little past full size and settling.
     */
    fun drawStart(cv: Canvas, w: Float, h: Float, e: Double, dark: Boolean, density: Float, readyFill: Int, readyInk: Int) {
        val mIn = g("stMicIn"); val col = g("stCol"); val bits = g("stBits")
        val m = (e / mIn).toFloat().coerceIn(0f, 1f); val a2 = ease((e - mIn) / col).toFloat(); val q = ((e - mIn - col) / bits).toFloat().coerceIn(0f, 1f)
        val pk = 0.4f; val restA = g("rmA"); val peakA = g("stMicPk"); val peakK = g("stMicPkK"); val fromK = g("stMicFrom")
        val ma = if (m < pk) restA + (peakA - restA) * easeF(m / pk) else peakA * (1 - easeF((m - pk) / (1 - pk)))
        val mk = if (m < pk) 1 + (peakK - 1) * easeF(m / pk) else peakK + (fromK - peakK) * easeF((m - pk) / (1 - pk))
        val bf = g("stBitsFrom"); val bp = g("stBitsPk")
        val bk = if (q < 0.6f) bf + (bp - bf) * easeF(q / 0.6f) else bp + (1 - bp) * easeF((q - 0.6f) / 0.4f)
        if (a2 < 1f) { readyKey(cv, w, h, density, readyFill); drawReadyMic(cv, w, h, readyInk, if (m >= 1f) 0f else ma, mk) }
        layer(cv, w, h, a2) { draw(cv, w, h, 0.0, dark, density, still = false, bare = true) }
        layer(cv, w, h, easeF(q), bk) { draw(cv, w, h, 0.0, dark, density, still = false) }
    }

    /**
     * Stop animation, [tRec] = the time shown when stop was pressed, [e] = seconds since. Freeze, the timer parts
     * fade to the plain red, the red turns to the ready colour, then the mic pushes up from underneath.
     */
    fun drawStop(cv: Canvas, w: Float, h: Float, tRec: Double, e: Double, dark: Boolean, density: Float, readyFill: Int, readyInk: Int) {
        val hold = g("stHold"); val b = g("stPlain"); val c = g("stReady")
        val a1 = ease((e - hold) / b).toFloat(); val a2 = ease((e - hold - b) / c).toFloat()
        val m = ((e - hold - b - c) / g("stMic")).toFloat().coerceIn(0f, 1f)
        val pk = 0.6f; val peakA = g("stMicPk"); val restA = g("rmA"); val fromK = g("stMicFrom"); val peakK = g("stMicPkK")
        val ma = if (m <= 0f) 0f else if (m < pk) peakA * easeF(m / pk) else peakA + (restA - peakA) * easeF((m - pk) / (1 - pk))
        val mk = if (m <= 0f) fromK else if (m < pk) fromK + (peakK - fromK) * easeF(m / pk) else peakK + (1 - peakK) * easeF((m - pk) / (1 - pk))
        if (a2 < 1f) draw(cv, w, h, tRec, dark, density, still = false, bare = true)
        layer(cv, w, h, 1 - a1) { draw(cv, w, h, tRec, dark, density, still = false) }
        if (m > 0f) { readyKey(cv, w, h, density, readyFill); drawReadyMic(cv, w, h, readyInk, ma, mk) }
        else layer(cv, w, h, a2) { readyKey(cv, w, h, density, readyFill) }
    }

    /**
     * The recording key. [t] = seconds since recording started; [still] = the phone's animations are off (breath,
     * light and outline hold still, digits change at once). [bare] = only the dark red key, no timer parts.
     */
    fun draw(cv: Canvas, w: Float, h: Float, t: Double, dark: Boolean, density: Float, still: Boolean, bare: Boolean = false) {
        val R = if (dark) DARK else LIGHT
        val keyBright = RecLook.colour("cKey", dark)
        val keyDark = if (RecLook.colourChanged("cKey", dark)) mix(keyBright, Color.BLACK, 0.25f) else R.keyDark
        val sand = RecLook.colour("cLine", dark); val nixie = RecLook.colour("cDigit", dark)
        val led = RecLook.colour("cLed", dark); val outline = RecLook.colour("cOut", dark)
        val ledGlow = if (RecLook.colourChanged("cLed", dark)) led else c("#ff4a3d")
        val s = h / 30f
        val period = g("breath").toDouble()
        val b = if (still) 0.5f else (0.5 - 0.5 * cos(2 * PI * (t % period) / period)).toFloat()
        val fill = mix(keyDark, keyBright, b)
        val rr = min(9f * density, h / 2)
        p.reset(); p.isAntiAlias = true
        cv.save()
        path.reset(); rect.set(0f, 0f, w, h); path.addRoundRect(rect, rr, rr, Path.Direction.CW); cv.clipPath(path)
        // Sunken key: fill, an inner shadow from the top, a thin light lip at the bottom.
        p.color = fill; cv.drawRect(rect, p)
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.42f, alpha(Color.BLACK, R.keyShadowA), 0, Shader.TileMode.CLAMP); cv.drawRect(rect, p); p.shader = null
        p.color = alpha(Color.WHITE, R.lipA); cv.drawRect(0f, h - 2 * density, w, h - density, p)
        if (bare) { cv.restore(); edge(cv, w, h, rr, mix(fill, Color.BLACK, 0.35f), density); return }

        val wide = w >= 1.9f * h
        val cx = if (wide) w * 0.62f else w / 2; val cy = h / 2; val r = RING_R * s
        if (wide) sideMic(cv, w * 0.22f, cy + density, s * 0.92f, R)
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
        val lineFade = g("lineFade").toDouble()
        if (t >= 60 && sec < lineFade) {
            p.strokeWidth = SAND_W * s; p.color = alpha(sand, (1 - ease(sec / lineFade)).toFloat()); cv.drawCircle(cx, cy, r, p)
        }
        if (sec > 0.05) {
            val sweep = (sec / 60 * 360).toFloat()
            rect.set(cx - r, cy - r, cx + r, cy + r); p.strokeWidth = SAND_W * s; p.color = sand
            cv.drawArc(rect, -90f, sweep, false, p)
            val ri = r - SAND_W * s * 0.28f
            rect.set(cx - ri, cy - ri, cx + ri, cy + ri); p.strokeWidth = 0.4f * s; p.color = alpha(R.sandHi, 0.45f)
            cv.drawArc(rect, -90f, sweep, false, p)
        }
        p.strokeCap = Paint.Cap.BUTT

        // One-second ticks between the 5 s marks: static, dark.
        p.strokeWidth = g("tickW") * s; p.color = alpha(Color.BLACK, g("tickA"))
        val r1 = NIX_FROM * s; val r2t = (NIX_FROM + g("tickL")) * s
        for (q in 1 until 60) {
            if (q % 5 == 0) continue
            val a = q / 60.0 * 2 * PI; val sa = sin(a).toFloat(); val ca = cos(a).toFloat()
            cv.drawLine(cx + r1 * sa, cy - r1 * ca, cx + r2t * sa, cy - r2t * ca, p)
        }
        p.style = Paint.Style.FILL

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
            val core = if (lv > 0.01f) mix(Color.WHITE, nixie, min(1f, lv * 1.2f)) else Color.WHITE
            p.color = alpha(core, R.nixieGhostA + (1 - R.nixieGhostA) * lv); cv.drawPath(path, p)
        }

        // N E S W dots: the same 60 s life, with a soft glow-on swell when the line arrives.
        val blurDot = BlurMaskFilter(max(0.1f, 0.6f * s), BlurMaskFilter.Blur.NORMAL)
        val glowOn = g("glowTime").toDouble(); val peakA = g("glowPeak")
        for (q in intArrayOf(15, 30, 45, 60)) {
            val a = (q % 60) / 60.0 * 2 * PI
            val x = cx + DOT_AT * s * sin(a).toFloat(); val y = cy - DOT_AT * s * cos(a).toFloat()
            val age = markAge(t, q); val lv = lifeLevel(age, still)
            if (lv > 0.01f && age != null) {
                var hr = HALO_REST; var ha = HALO_REST_A * lv
                if (!still && age < glowOn) {
                    val pk = min(0.3, glowOn * 0.9)
                    if (age < pk) { val k = ease(age / pk).toFloat(); hr = CARD_R + (HALO_PEAK - CARD_R) * k; ha = peakA * k }
                    else { val k = ease((age - pk) / (glowOn - pk)).toFloat(); hr = HALO_PEAK + (HALO_REST - HALO_PEAK) * k; ha = peakA + (HALO_REST_A - peakA) * k }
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
        p.shader = RadialGradient(cx - 0.2f * dr, cy - 0.32f * dr, 1.5f * dr,
            intArrayOf(dotCore, dot, mix(dot, Color.BLACK, 0.22f)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, dr, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.5f * s; p.color = alpha(RIM, 0.85f); cv.drawCircle(cx, cy, dr, p); p.style = Paint.Style.FILL
        val sx = cx - 2.3f * s; val sy = cy - 3.6f * s
        cv.save(); cv.rotate(-28f, sx, sy); cv.scale(1f, 1.6f / 3.4f, sx, sy)
        p.shader = RadialGradient(sx, sy, 3.4f * s, alpha(Color.WHITE, 0.55f), 0, Shader.TileMode.CLAMP)
        cv.drawCircle(sx, sy, 3.4f * s, p); p.shader = null; cv.restore()

        // LCD (v7): a grey screen with fine grain, raised a little to make room for the recording light. Lit segments in
        // the digit colour over a slowly drifting glow, unlit "8" segments faint; at each new minute the lines that go
        // off fade out, then the new ones fade in.
        val sl = s * g("lcdS"); val lx = cx + g("lcdX") * s
        val dw = DIGIT_W * sl; val gap = DIGIT_GAP * sl; val dh = DIGIT_H * sl
        val ly = cy + (g("lcdY") - WINDOW_SHIFT) * s; val x0 = lx - (2 * dw + gap) / 2; val y0 = ly - dh / 2; val pad = WINDOW_PAD * sl
        if (g("relief") > 0.001f) reliefMic(cv, lx, ly, s, dot)
        val wx = x0 - pad; val wy = y0 - pad; val ww = 2 * dw + gap + 2 * pad; val wh = dh + 2 * pad; val wr = WINDOW_R * sl
        rect.set(wx, wy, wx + ww, wy + wh)
        cv.save(); path.reset(); path.addRoundRect(rect, wr, wr, Path.Direction.CW); cv.clipPath(path)
        p.color = LCD_BG; cv.drawRect(rect, p)
        if (g("lcdNoise") > 0.001f) { p.shader = noise(); p.alpha = (min(1f, g("lcdNoise")) * 255).toInt(); cv.drawRect(rect, p); p.shader = null; p.alpha = 255 }
        p.shader = LinearGradient(0f, wy, 0f, wy + wh, intArrayOf(alpha(Color.BLACK, 0.35f), 0, alpha(Color.WHITE, 0.06f)),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(rect, p); p.shader = null
        cv.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.4f * s; p.color = alpha(c("#120807"), 0.7f); cv.drawRoundRect(rect, wr, wr, p); p.style = Paint.Style.FILL
        val glowA = if (still) g("digitGlow") else (g("digitGlow") + g("digitSwing") * sin(2 * PI * t / g("digitGlowTime"))).toFloat()
        val digitBlur = BlurMaskFilter(max(0.1f, 0.7f * s), BlurMaskFilter.Blur.NORMAL)
        val lv = segLevels(t, still)
        for (pass in 0..2) for (i in 0..1) digit(cv, x0 + i * (dw + gap), y0, dw, dh, SEG_T * sl, lv[i], pass, nixie, glowA, s, digitBlur)

        // Recording light: a small red LED in a dark socket above the screen, a slow soft pulse (never a hard blink).
        val rx = lx + g("recX") * s; val ry = wy - (REC_GAP + REC_BEZEL_R) * s + g("recY") * s
        val lo = g("recLow"); val hi = g("recHigh")
        val pl = if (still) (lo + hi) / 2 else (lo + (hi - lo) * (0.5 - 0.5 * cos(2 * PI * t / g("recDot")))).toFloat()
        p.color = alpha(c("#160605"), 0.85f); cv.drawCircle(rx, ry, REC_BEZEL_R * s, p)
        p.maskFilter = blurDot; p.color = alpha(ledGlow, 0.55f * pl); cv.drawCircle(rx, ry, REC_GLOW_R * s, p); p.maskFilter = null
        p.color = mix(c("#5a0f0a"), led, pl); cv.drawCircle(rx, ry, REC_DOT_R * s, p)
        p.color = alpha(Color.WHITE, 0.15f + 0.35f * pl); cv.drawCircle(rx - 0.22f * s, ry - 0.22f * s, 0.22f * s, p)
        cv.restore()

        // Red outline round the key, pulsing with the breath.
        val ow = g("outW") * s
        val oa = if (still) (g("outHi") + g("outLo")) / 2 else g("outLo") + (g("outHi") - g("outLo")) * b
        p.style = Paint.Style.STROKE; p.strokeWidth = ow; p.color = alpha(outline, oa)
        rect.set(ow / 2, ow / 2, w - ow / 2, h - ow / 2); cv.drawRoundRect(rect, rr - ow / 2, rr - ow / 2, p); p.style = Paint.Style.FILL
    }

    private fun edge(cv: Canvas, w: Float, h: Float, rr: Float, col: Int, density: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = density; p.color = col
        rect.set(0.5f * density, 0.5f * density, w - 0.5f * density, h - 0.5f * density); cv.drawRoundRect(rect, rr, rr, p); p.style = Paint.Style.FILL
    }

    /** Each segment's level (0..1) in each digit: at a new minute the lines that go off fade out, the new ones fade in. */
    private fun segLevels(t: Double, still: Boolean): List<FloatArray> {
        fun digits(m: Int) = min(99, m).toString().padStart(2, '0')
        val m = floor(t / 60).toInt(); val cur = digits(m); val prev = if (m > 0) digits(m - 1) else cur; val dt = t - 60 * m
        return (0..1).map { i ->
            FloatArray(7) { j -> val k = "abcdefg"[j]
                val on = k in DIG[cur[i]].orEmpty(); val was = k in DIG[prev[i]].orEmpty()
                when {
                    still || on == was -> if (on) 1f else 0f
                    was -> (1 - ease(dt / g("segOut"))).toFloat()
                    else -> ease((dt - g("segInDelay")) / g("segIn")).toFloat()
                }
            }
        }
    }

    /** pass 0 = unlit segments, 1 = glow under the lit ones, 2 = the lit segments; [lv] = each segment's level a..g. */
    private fun digit(cv: Canvas, x: Float, y: Float, w: Float, h: Float, t: Float, lv: FloatArray, pass: Int, ink: Int, glowA: Float, s: Float, blur: BlurMaskFilter) {
        val m = t / 2; val gp = t * 0.18f; val hy = y + h / 2
        fun hor(yc: Float) { path.reset(); path.moveTo(x + m + gp, yc); path.lineTo(x + 2 * m + gp, yc - m); path.lineTo(x + w - 2 * m - gp, yc - m)
            path.lineTo(x + w - m - gp, yc); path.lineTo(x + w - 2 * m - gp, yc + m); path.lineTo(x + 2 * m + gp, yc + m); path.close() }
        fun ver(xc: Float, a: Float, b: Float) { val y0 = a + gp; val y1 = b - gp; path.reset(); path.moveTo(xc, y0); path.lineTo(xc + m, y0 + m)
            path.lineTo(xc + m, y1 - m); path.lineTo(xc, y1); path.lineTo(xc - m, y1 - m); path.lineTo(xc - m, y0 + m); path.close() }
        for ((j, seg) in "abcdefg".withIndex()) {
            when (seg) {
                'a' -> hor(y + m); 'g' -> hor(hy); 'd' -> hor(y + h - m)
                'f' -> ver(x + m, y + m, hy); 'b' -> ver(x + w - m, y + m, hy)
                'e' -> ver(x + m, hy, y + h - m); else -> ver(x + w - m, hy, y + h - m)
            }
            val l = lv[j]
            when (pass) {
                0 -> { p.color = alpha(ink, GHOST_A); cv.drawPath(path, p) }
                1 -> if (l > 0.005f) {
                    p.maskFilter = blur; p.color = alpha(NIX_GLOW, glowA * l); cv.drawPath(path, p)
                    p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = 0.8f * s
                    p.color = alpha(NIX_GLOW, glowA * l * 0.5f); cv.drawPath(path, p); p.style = Paint.Style.FILL; p.maskFilter = null
                }
                else -> if (l > 0.005f) { p.color = alpha(ink, l); cv.drawPath(path, p) }
            }
        }
    }

    /** Fine LCD grain: a small tile of light and dark specks, made once. */
    private var noiseShader: BitmapShader? = null
    private fun noise(): BitmapShader = noiseShader ?: run {
        val n = 96; val rnd = java.util.Random(7)
        val px = IntArray(n * n) {
            val v = (rnd.nextGaussian() * 0.18).toFloat().coerceIn(-0.5f, 0.5f)
            if (v >= 0) alpha(Color.WHITE, v) else alpha(Color.BLACK, -v)
        }
        BitmapShader(Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also { noiseShader = it }
    }

    /** The mic pressed lightly into the button behind the screen: cup arc, stem and base round the LCD. */
    private fun reliefMic(cv: Canvas, cx: Float, ly: Float, s: Float, face: Int) {
        val a = g("relief"); val r = 6.2f * s; val sb = ly + r + 1.3f * s; val bw = 4.4f * s / 2; val o = 0.3f * s
        fun one(dy: Float, col: Int) {
            cv.save(); cv.translate(g("relX") * s, g("relY") * s + dy); cv.rotate(g("relR"), cx, ly); cv.scale(g("relS"), g("relS"), cx, ly)
            p.style = Paint.Style.STROKE; p.strokeWidth = 0.9f * s; p.strokeCap = Paint.Cap.ROUND; p.color = col
            rect.set(cx - r, ly - r, cx + r, ly + r); cv.drawArc(rect, 0f, 180f, false, p)
            cv.drawLine(cx, ly + r, cx, sb, p); cv.drawLine(cx - bw, sb, cx + bw, sb, p)
            p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.BUTT; cv.restore()
        }
        one(-o, alpha(Color.BLACK, a * 0.7f)); one(o, alpha(Color.WHITE, a * 0.45f)); one(0f, alpha(mix(face, Color.BLACK, 0.3f), a))
    }

    /** The mic on a wide key: pressed in, with its own place, size, turn, depth and an optional outline. */
    private fun sideMic(cv: Canvas, x: Float, y: Float, s: Float, R: Rec) {
        val k = s * g("sideS"); val X = x + g("sideX") * s; val Y = y + g("sideY") * s; val o = g("sideD") * s
        cv.save(); cv.rotate(g("sideR"), X, Y)
        if (g("sideOW") > 0f) mic(cv, X, Y, k, alpha(mix(Color.BLACK, Color.WHITE, g("sideOT")), g("sideOA")), grow = g("sideOW") * s)
        mic(cv, X, Y - o, k, alpha(Color.BLACK, g("sideSh")))
        mic(cv, X, Y + o, k, alpha(Color.WHITE, min(1f, R.embossHiA * g("sideHi"))))
        mic(cv, X, Y, k, alpha(R.mic, R.micA))
        cv.restore()
    }

    /** The mic glyph (13 units tall at scale [s]); [grow] widens every part (for an outline); [keep] keeps p's xfermode/mask. */
    private fun mic(cv: Canvas, cx: Float, cy: Float, s: Float, col: Int, grow: Float = 0f, keep: Boolean = false) {
        if (!keep) { p.xfermode = null; p.maskFilter = null }
        val top = cy - 13f * s / 2; val cw = 4.6f * s; val ch = 8f * s; val r = 4f * s
        val cc = top + ch - cw / 2; val st = cc + r; val sb = st + 2.6f * s
        p.color = col; p.style = Paint.Style.FILL
        rect.set(cx - cw / 2 - grow, top - grow, cx + cw / 2 + grow, top + ch + grow); cv.drawRoundRect(rect, cw / 2 + grow, cw / 2 + grow, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.35f * s + 2 * grow; p.strokeCap = Paint.Cap.ROUND
        // The cup: the lower half of a circle centred a little above the capsule's round bottom.
        val yc = cc - r * 0.25f
        rect.set(cx - r, yc - r, cx + r, yc + r); cv.drawArc(rect, 0f, 180f, false, p)
        cv.drawLine(cx, st, cx, sb, p); cv.drawLine(cx - 2.6f * s, sb, cx + 2.6f * s, sb, p)
        p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.BUTT
    }
}
