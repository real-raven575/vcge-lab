package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.herdofhelpers.helperboard.core.HerdPalette
import com.herdofhelpers.helperboard.core.HerdTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The Settings dial, v3.3 (Creative CRTV-0131 spec, raven575's decisions 12-12). It starts LOCKED.
 *  - Press and HOLD the centre 0.25 s to unlock, and again to lock (a gold ring fills; the finger may wobble 14 dp).
 *  - Turn the OUTER ring for big moves, the INNER ring for fine ones (10× finer). Turning is read as an angle round
 *    the centre, so a circle moves the value smoothly (v1 read it as a straight line, which felt like a slider).
 *  - Open, hold 0.5 s on the outer scale to jump there.
 *  - Mouse: drag the rings the same way; the wheel steps (Shift = 10 steps).
 * The dial owns its touch from the first moment, so the page never steals a lock hold. Its touch box is its own size
 * and never reaches a neighbour. Haptics and click sounds follow the spec; sounds are a user setting.
 */
class DialView(
    context: Context,
    private val min: Float, private val max: Float, private val step: Float, private val def: Float,
    private val unit: String, private val pal: HerdPalette, start: Float,
    private val onValue: (Float) -> Unit,
) : View(context) {
    var value = start.coerceIn(min, max); private set
    var open = false; private set
    var onLock: ((Boolean) -> Unit)? = null
    /** The drawn size in dp (272 = Creative's reference). The touch box can be bigger (spec section 2). */
    var sizeDp = 120f; set(v) { field = v; requestLayout(); invalidate() }

    private val d = resources.displayMetrics.density
    private val span = max - min
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var raw = value          // float accumulator; only the shown/stored value is rounded
    private val style = DialStyle.load(context)
    private val colours = DialColours.of(style, pal)

    init { isClickable = true; isFocusable = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    // ---------- geometry (dp, from the centre) ----------
    private val k get() = sizeDp / 272f
    private val lockR get() = max((44 + 4) * k, 24f)
    private val fineR get() = max((64 + 12) * k, lockR + 22)
    private val coarseR get() = max((124 + 12) * k, fineR + 22)
    private val jumpR get() = max((90 + 12) * k, fineR + 0.35f * (coarseR - fineR))
    private val boxDp get() = max(sizeDp, 2 * coarseR)

    // A narrow cell can trim the touch box (never the drawing): the box stays square and inside the cell, so it
    // never reaches a neighbour (spec 2).
    override fun onMeasure(w: Int, h: Int) { val s = resolveSize((boxDp * d).roundToInt(), w); setMeasuredDimension(s, resolveSize(s, h)) }

    fun setOpen(o: Boolean) { if (o == open) return; open = o; lockAnimStart = SystemClock.uptimeMillis(); onLock?.invoke(o); announce(); invalidate() }
    fun setValueFromOutside(v: Float) { raw = v.coerceIn(min, max); put(raw, feel = false) }

    private val A0 = (0.75 * PI).toFloat()
    private val SW = (1.5 * PI).toFloat()
    private fun frac(v: Float) = ((v - min) / span).coerceIn(0f, 1f)
    private fun angOf(v: Float) = A0 + SW * frac(v)

    // ---------- drawing ----------
    private var lockAnimStart = 0L
    private var holdStart = 0L
    private var jumpStart = 0L; private var jumpTo = 0f
    private var tip: String? = null; private var tipUntil = 0L

    private fun reduced() = runCatching {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val u = k * d                                   // one spec unit in px
        val sat = if (open) 1f else 0.45f
        fun col(x: Int) = if (open) x else DialColours.desaturate(x, sat)
        p.pathEffect = null; p.shader = null; p.strokeCap = Paint.Cap.BUTT
        val m1 = col(colours.metalHi); val m2 = col(colours.plate); val m3 = col(colours.metalLo)
        val grey = Color.rgb(0x8C, 0x8F, 0x91)
        val acc = if (open) colours.pointer else grey; val fineC = if (open) colours.fine else grey
        // plate: domed metal (light from upper left) with a lit top rim and shaded bottom rim
        p.style = Paint.Style.FILL; p.shader = face(cx, cy, 134 * u, m1, m2, m3); c.drawCircle(cx, cy, 134 * u, p); p.shader = null
        rim(c, cx, cy, 133.5f * u, 2.5f * u)
        // Herd enamel: the scale filled in crayon colours (dim while locked)
        val inlayR = 113 * u
        oval.set(cx - inlayR, cy - inlayR, cx + inlayR, cy + inlayR)
        p.style = Paint.Style.STROKE; p.strokeWidth = 10 * u
        val n = colours.enamel.size; val gap = Math.toDegrees(0.01).toFloat()
        for (i in 0 until n) {
            p.color = col(colours.enamel[i]); if (!open) p.alpha = 115
            c.drawArc(oval, Math.toDegrees(A0.toDouble()).toFloat() + 270f * i / n + gap, 270f / n - 2 * gap, false, p)
        }
        p.alpha = 255
        // engraved ticks: a dark cut with a light lip just under it; big at each number, mid at halves
        p.strokeCap = Paint.Cap.ROUND
        for (i in 0..60) {
            val a = A0 + SW * i / 60f; val big = i % 10 == 0; val mid = i % 5 == 0
            val r0 = 108 * u; val r1 = (108 + if (big) 10 else if (mid) 7 else 4) * u
            p.strokeWidth = (if (big) 2.2f else 1.2f) * u
            p.color = Color.argb(89, 255, 255, 255)
            c.drawLine(cx + r0 * cos(a), cy + r0 * sin(a) + 0.8f * u, cx + r1 * cos(a), cy + r1 * sin(a) + 0.8f * u, p)
            p.color = col(colours.ink); p.alpha = if (big) 242 else 153
            c.drawLine(cx + r0 * cos(a), cy + r0 * sin(a), cx + r1 * cos(a), cy + r1 * sin(a), p)
        }
        p.alpha = 255
        // numbers (bold, engraved colour); fewer when small, text never below readable
        val big = max(1f, 0.75f / k)
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = 13 * u * big; p.color = col(colours.ink)
        for (i in if (sizeDp < 200) listOf(0, 3, 6) else (0..6).toList()) {
            val a = A0 + SW * i / 6f; val r = (124 - (big - 1) * 4) * u
            c.drawText(fmtShort(min + span * i / 6f), cx + r * cos(a), cy + r * sin(a) + 4.5f * u * big, p)
        }
        // value trail just inside the scale (dashed while locked) over a faint groove, + default ◆
        val trailR = 103 * u
        oval.set(cx - trailR, cy - trailR, cx + trailR, cy + trailR)
        p.style = Paint.Style.STROKE; p.strokeWidth = 5 * u
        p.color = Color.argb(46, 0, 0, 0); c.drawArc(oval, Math.toDegrees(A0.toDouble()).toFloat(), 270f, false, p)
        p.color = acc; p.pathEffect = if (open) null else DashPathEffect(floatArrayOf(3 * u, 5 * u), 0f)
        val sweep = 270f * frac(value)
        if (sweep > 0.5f) c.drawArc(oval, Math.toDegrees(A0.toDouble()).toFloat(), sweep, false, p)
        p.pathEffect = null
        val ad = angOf(def); val dx = cx + trailR * cos(ad); val dy = cy + trailR * sin(ad)
        c.save(); c.rotate(45f, dx, dy)
        p.style = Paint.Style.FILL; p.color = m1; c.drawRect(dx - 4 * u, dy - 4 * u, dx + 4 * u, dy + 4 * u, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * u; p.color = col(colours.ink); c.drawRect(dx - 4 * u, dy - 4 * u, dx + 4 * u, dy + 4 * u, p)
        c.restore()
        // outer knob (coarse): shadow, brushed metal, knurled grip that turns with the value, pointer notch
        val av = angOf(value)
        shadow(c, cx, cy, 101 * u, 2 * u, 71)
        p.style = Paint.Style.FILL; p.shader = brushed(cx, cy, 100 * u, m1, m2, m3); c.drawCircle(cx, cy, 100 * u, p); p.shader = null
        knurl(c, cx, cy, 92 * u, 100 * u, 72, av, m1, m3, u)
        rim(c, cx, cy, 100 * u, 1.5f * u)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = (if (open) 7 else 5) * u; p.color = acc
        c.drawLine(cx + 81 * u * cos(av), cy + 81 * u * sin(av), cx + 100 * u * cos(av), cy + 100 * u * sin(av), p)
        // inner knob (fine): smaller, finer knurl, turns 10× faster, marker dot in the complementary colour
        val ai = A0 + SW * frac(value) * 10f
        shadow(c, cx, cy, 75 * u, 2 * u, 77)
        p.style = Paint.Style.FILL; p.shader = face(cx, cy, 74 * u, m1, m2, m3); c.drawCircle(cx, cy, 74 * u, p); p.shader = null
        knurl(c, cx, cy, 67 * u, 74 * u, 60, ai, m1, m3, u)
        rim(c, cx, cy, 74 * u, 1.5f * u)
        val fr = (if (open) 6.5f else 5f) * u; val fx = cx + 61 * u * cos(ai); val fy = cy + 61 * u * sin(ai)
        p.style = Paint.Style.FILL; p.color = fineC; c.drawCircle(fx, fy, fr, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * u; p.color = m1; c.drawCircle(fx, fy, fr, p)
        // centre cap: shadow, domed cap, ring in the accent colour while open
        shadow(c, cx, cy, 45 * u, 2 * u, 77)
        p.style = Paint.Style.FILL; p.shader = capShader(cx, cy, 44 * u, m1, col(colours.cap), m3); c.drawCircle(cx, cy, 44 * u, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = (if (open) 3f else 1.5f) * u; p.color = if (open) colours.pointer else m3; c.drawCircle(cx, cy, 44 * u, p)
        p.strokeCap = Paint.Cap.BUTT
        val now = SystemClock.uptimeMillis()
        if (holdStart > 0) {   // gold ring fills while holding
            val t = ((now - holdStart) / HOLD_MS.toFloat()).coerceIn(0f, 1f)
            p.color = GOLD; p.strokeWidth = max(3f, 4 * u); oval.set(cx - 48 * u, cy - 48 * u, cx + 48 * u, cy + 48 * u)
            c.drawArc(oval, -90f, 360f * t, false, p); postInvalidateOnAnimation()
        }
        if (jumpStart > 0) {
            val t = ((now - jumpStart) / JUMP_MS.toFloat()).coerceIn(0f, 1f)
            val ja = angOf(jumpTo); p.color = GOLD; p.style = Paint.Style.STROKE; p.strokeWidth = 3 * u
            c.drawCircle(cx + 112 * u * cos(ja), cy + 112 * u * sin(ja), 8 * u * t, p); postInvalidateOnAnimation()
        }
        p.style = Paint.Style.FILL; p.color = colours.capInk; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = minOf(30f, 22 * max(1f, 0.7f / k)) * u
        c.drawText(fmtShort(value), cx, cy + (if (sizeDp < 160) 20 else 16) * u, p)
        p.typeface = Typeface.DEFAULT
        if (sizeDp >= 160 && unit.isNotEmpty()) { p.textSize = 9.5f * u; p.alpha = 204; c.drawText(unitWord(), cx, cy + 29 * u, p); p.alpha = 255 }
        padlock(c, cx, cy - 18 * u * max(1f, 0.75f / k), u * max(1f, 0.75f / k), now)
        // unlock flash
        val la = now - lockAnimStart
        if (open && la < 400 && !reduced()) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 3 * u; p.color = colours.pointer; p.alpha = (255 * (1 - la / 400f)).toInt()
            c.drawCircle(cx, cy, (44 + 60 * la / 400f) * u, p); p.alpha = 255; postInvalidateOnAnimation()
        }
        // tip
        if (tip != null && now < tipUntil) {
            p.style = Paint.Style.FILL; p.textSize = 11 * d; p.textAlign = Paint.Align.CENTER
            val tw = minOf(p.measureText(tip) + 12 * d, width.toFloat()); val ty = 12 * d
            p.color = pal.text; c.drawRoundRect(cx - tw / 2, ty - 10 * d, cx + tw / 2, ty + 6 * d, 6 * d, 6 * d, p)
            p.color = pal.bg; c.drawText(tip!!, cx, ty + 1.5f * d, p)
            postInvalidateDelayed(tipUntil - now + 20)
        }
    }

    // Shaders copied from Creative's v3.3 page: "face" (domed, lit upper left), "brush" (diagonal brushed bands),
    // "cap" (domed cap), and a rim that is lit on top and shaded underneath.
    private fun face(cx: Float, cy: Float, r: Float, m1: Int, m2: Int, m3: Int) =
        RadialGradient(cx - r + 0.76f * r, cy - r + 0.60f * r, 1.6f * r, intArrayOf(m1, m2, m3), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    private fun brushed(cx: Float, cy: Float, r: Float, m1: Int, m2: Int, m3: Int) =
        LinearGradient(cx - r, cy - r, cx + r, cy + r, intArrayOf(m1, m3, m1, m2, m3), floatArrayOf(0f, 0.28f, 0.5f, 0.72f, 1f), Shader.TileMode.CLAMP)
    private fun capShader(cx: Float, cy: Float, r: Float, m1: Int, cap: Int, m3: Int) =
        RadialGradient(cx - r + 0.8f * r, cy - r + 0.64f * r, 1.5f * r, intArrayOf(Color.argb(140, Color.red(m1), Color.green(m1), Color.blue(m1)), cap, m3), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    private fun rim(c: Canvas, cx: Float, cy: Float, r: Float, w: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = w
        p.shader = LinearGradient(cx, cy - r, cx, cy + r, intArrayOf(Color.argb(217, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(115, 0, 0, 0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p); p.shader = null
    }
    private fun shadow(c: Canvas, cx: Float, cy: Float, r: Float, dy: Float, alpha: Int) {
        p.style = Paint.Style.FILL; p.color = Color.argb(alpha, 0, 0, 0); c.drawCircle(cx, cy + dy, r, p)
    }
    /** Knurled grip: many short ridges, a light one then a dark one, that turn with the knob. */
    private fun knurl(c: Canvas, cx: Float, cy: Float, r0: Float, r1: Float, teeth: Int, turn: Float, lt: Int, dk: Int, u: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = max(0.6f, 1.6f * u); p.strokeCap = Paint.Cap.BUTT
        val half = (PI / teeth).toFloat()
        for (i in 0 until teeth) {
            val a = turn + (2 * PI * i / teeth).toFloat()
            p.color = lt; p.alpha = 179; c.drawLine(cx + r0 * cos(a), cy + r0 * sin(a), cx + r1 * cos(a), cy + r1 * sin(a), p)
            val b = a + half
            p.color = dk; p.alpha = 140; c.drawLine(cx + r0 * cos(b), cy + r0 * sin(b), cx + r1 * cos(b), cy + r1 * sin(b), p)
        }
        p.alpha = 255
    }

    /** The padlock (spec section 6): J-shaped shackle behind a body; open = swung round the long leg, slid 5 dp right. */
    private fun padlock(c: Canvas, x: Float, y: Float, u: Float, now: Long) {
        val dur = if (reduced()) 0L else if (open) 600L else 450L
        val t = if (dur == 0L) 1f else ((now - lockAnimStart) / dur.toFloat()).coerceIn(0f, 1f)
        if (t < 1f) postInvalidateOnAnimation()
        val o = if (open) t else 1f - t                 // 0 = locked shape, 1 = open shape
        val holding = holdStart > 0
        val press = if (holding) 2 * u * ((SystemClock.uptimeMillis() - holdStart) / HOLD_MS.toFloat()).coerceIn(0f, 1f) else 0f
        val lift = 7 * u * minOf(1f, o * 2f)
        val scaleX = if (o < 0.5f) 1f - 0.92f * (o * 2f) else 0.08f - 0.88f * ((o - 0.5f) * 2f)
        val slide = 5 * u * o
        val bw = 18 * u; val bh = 13 * u; val bx = x + slide; val by = y
        // shackle (behind)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f * u; p.strokeCap = Paint.Cap.ROUND
        p.color = Color.rgb(0xCF, 0xD3, 0xD6)
        val hingeX = bx - bw * 0.3f; val w = bw * 0.6f * scaleX; val top = by - bh * 0.15f - 9 * u - lift + press
        oval.set(minOf(hingeX, hingeX + w), top, max(hingeX, hingeX + w), top + 2 * 4.5f * u)
        c.drawArc(oval, 180f, 180f, false, p)
        c.drawLine(hingeX, top + 4.5f * u, hingeX, by, p)                                 // long leg (hinge)
        val shortEnd = if (o > 0.02f) top + 4.5f * u + 2 * u else by
        c.drawLine(hingeX + w, top + 4.5f * u, hingeX + w, shortEnd, p)                  // short leg
        // body
        val body = when {
            holding && !open -> HOLD_UNLOCK
            holding && open -> HOLD_LOCK
            open -> if (t < 0.4f) Color.rgb(0xA9, 0xD6, 0xB2) else OPEN_GREEN
            else -> if (t < 0.3f) Color.rgb(0xE8, 0x46, 0x3B) else if (t < 0.6f) Color.rgb(0xC2, 0x3A, 0x31) else LOCKED_RED
        }
        p.style = Paint.Style.FILL; p.color = Color.argb(70, 0, 0, 0)
        c.drawRoundRect(bx - bw / 2 + u, by + u + press, bx + bw / 2 + u, by + bh + u + press, 2.5f * u, 2.5f * u, p)
        p.color = body; c.drawRoundRect(bx - bw / 2, by + press, bx + bw / 2, by + bh + press, 2.5f * u, 2.5f * u, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = u; p.color = Color.argb(150, 255, 255, 255)
        c.drawRoundRect(bx - bw / 2, by + press, bx + bw / 2, by + bh + press, 2.5f * u, 2.5f * u, p)
    }

    private fun unitWord() = when (unit) { "s" -> "seconds"; "°" -> "degrees"; "%" -> "percent"; else -> unit }
    private fun fmtShort(v: Float) = if (step >= 1f) Math.round(v).toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')

    private fun put(v: Float, feel: Boolean = true) {
        val q = (min + ((v.coerceIn(min, max) - min) / step).roundToInt() * step).coerceIn(min, max)
        if (q == value) return
        val old = value; value = q; onValue(q); invalidate()
        if (feel) detents(old, q)
    }

    // ---------- feel + sound ----------
    private var lastDetent = 0L
    private var innerTouch = false

    /** One faint tick per detent passed (inner every span/100, outer every span/20), never faster than every 60 ms. */
    private fun detents(old: Float, now: Float) {
        val t = SystemClock.uptimeMillis()
        val hitDef = (old - def) * (now - def) <= 0f
        val hitEnd = now == min || now == max
        if ((hitDef && style.markDefault) || (hitEnd && style.markEnds)) { buzz(Feel.MARK); click(true); lastDetent = t; return }
        if (t - lastDetent < 60) return
        val hapEvery = span / (if (innerTouch) 100f else 20f)
        if (floor((old - min) / hapEvery) != floor((now - min) / hapEvery)) { buzz(Feel.DETENT); lastDetent = t }
        val soundEvery = when (style.clickWhen) { 1 -> span / (if (innerTouch) 200f else 40f); 2 -> span / (if (innerTouch) 100f else 20f)
            3 -> if (innerTouch) span / 100f else span / 10f; else -> 0f }
        if (soundEvery > 0f && floor((old - min) / soundEvery) != floor((now - min) / soundEvery)) click(false)
    }

    private enum class Feel { HOLD, UNLOCKED, LOCKED, DETENT, MARK }

    private fun buzz(f: Feel) {
        val v = (if (Build.VERSION.SDK_INT >= 31) context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)) ?: return
        if (!v.hasVibrator()) return
        val prim = Build.VERSION.SDK_INT >= 30
        val effect: VibrationEffect = if (prim) {
            val comp = VibrationEffect.startComposition()
            fun ok(id: Int) = v.areAllPrimitivesSupported(id)
            when (f) {
                Feel.HOLD -> if (ok(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE)) comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE) else return wave(v, longArrayOf(0, 3, 55, 5, 40, 8, 25, 12, 15, 16))
                Feel.UNLOCKED -> if (ok(VibrationEffect.Composition.PRIMITIVE_CLICK)) comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK).addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 55) else return wave(v, longArrayOf(0, 12, 55, 12))
                Feel.LOCKED -> if (ok(VibrationEffect.Composition.PRIMITIVE_THUD)) comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD)
                    else if (ok(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE) && ok(VibrationEffect.Composition.PRIMITIVE_CLICK)) comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE).addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                    else return wave(v, longArrayOf(0, 28))
                Feel.DETENT -> if (Build.VERSION.SDK_INT >= 31 && ok(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.2f) else return wave(v, longArrayOf(0, 2))
                Feel.MARK -> if (ok(VibrationEffect.Composition.PRIMITIVE_CLICK)) comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.5f) else return wave(v, longArrayOf(0, 6))
            }
            comp.compose()
        } else return wave(v, when (f) {
            Feel.HOLD -> longArrayOf(0, 3, 55, 5, 40, 8, 25, 12, 15, 16); Feel.UNLOCKED -> longArrayOf(0, 12, 55, 12)
            Feel.LOCKED -> longArrayOf(0, 28); Feel.DETENT -> longArrayOf(0, 2); Feel.MARK -> longArrayOf(0, 6) })
        runCatching { v.vibrate(effect) }
    }

    private fun wave(v: Vibrator, ms: LongArray) { runCatching { v.vibrate(VibrationEffect.createWaveform(ms, -1)) } }

    private fun click(deep: Boolean) {
        if (style.sound == 0) return
        val am = context.getSystemService(AudioManager::class.java)
        if (am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return   // silent/vibrate: haptics only
        DialSounds.play(style.sound, deep)
    }

    private fun announce() {
        if (open) { buzz(Feel.UNLOCKED); click(true); postDelayed({ click(true) }, 70) } else { buzz(Feel.LOCKED); click(true) }
    }

    private fun showTip(s: String) { tip = s; tipUntil = SystemClock.uptimeMillis() + 1600; invalidate() }

    // ---------- touch ----------
    private var downX = 0f; private var downY = 0f
    private var lastAng = 0f
    private var turning = false
    private var zone = 0               // 1 lock, 2 fine, 3 coarse
    private val holdRun = Runnable {
        holdStart = 0; setOpen(!open); jumpStart = 0
    }
    private val jumpRun = Runnable {
        if (!open) return@Runnable
        val target = jumpTo; jumpStart = 0
        if (reduced()) { raw = target; put(target) } else {
            val from = value; val t0 = SystemClock.uptimeMillis()
            val stepAnim = object : Runnable { override fun run() {
                val t = ((SystemClock.uptimeMillis() - t0) / 220f).coerceIn(0f, 1f); val e = 1 - (1 - t) * (1 - t)
                raw = from + (target - from) * e; put(raw); if (t < 1f && open) postOnAnimation(this)
            } }
            postOnAnimation(stepAnim)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cx = width / 2f; val cy = height / 2f
        val dist = hypot(e.x - cx, e.y - cy) / d
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (dist > coarseR) return false                      // outside our own band: not ours
                parent?.requestDisallowInterceptTouchEvent(true)      // own the touch at once (locked or open)
                downX = e.x; downY = e.y; turning = false
                lastAng = atan2(e.y - cy, e.x - cx)
                zone = when { dist <= lockR -> 1; dist <= fineR -> 2; else -> 3 }
                innerTouch = zone == 2
                if (zone == 1) { holdStart = SystemClock.uptimeMillis(); buzz(Feel.HOLD); postDelayed(holdRun, HOLD_MS); invalidate() }
                else if (zone == 3 && open && dist >= jumpR) {
                    val a = unwrapFromStart(atan2(e.y - cy, e.x - cx))
                    if (a in 0f..SW) { jumpTo = min + span * (a / SW); jumpStart = SystemClock.uptimeMillis(); postDelayed(jumpRun, JUMP_MS); invalidate() }
                }
                raw = value
            }
            MotionEvent.ACTION_MOVE -> {
                val moved = hypot(e.x - downX, e.y - downY) / d
                if (zone == 1) {
                    if (holdStart > 0 && moved > 14f) { cancelHold(); showTip("Keep your finger still and hold the middle") }
                } else {
                    if (!turning && moved > 8f) { turning = true; cancelJump(); lastAng = atan2(e.y - cy, e.x - cx) }
                    if (turning) {
                        if (!open) { showTip("Press and hold the middle to unlock") }
                        else {
                            val a = atan2(e.y - cy, e.x - cx)
                            var da = a - lastAng
                            if (da > PI) da -= (2 * PI).toFloat(); if (da < -PI) da += (2 * PI).toFloat()
                            lastAng = a
                            val gear = if (zone == 2) 0.1f else 1f
                            raw = (raw + da / SW * span * gear).coerceIn(min, max)
                            put(raw)
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (zone == 1 && holdStart > 0) { cancelHold(); showTip("Keep holding until the gold ring fills") }
                else if (zone != 1 && !turning && !open && jumpStart == 0L) showTip("Press and hold the middle to unlock")
                cancelJump()
                parent?.requestDisallowInterceptTouchEvent(false); performClick()
            }
            MotionEvent.ACTION_CANCEL -> { cancelHold(); cancelJump(); parent?.requestDisallowInterceptTouchEvent(false) }
        }
        return true
    }

    /** The touch angle as distance along the 270° scale from its start (7:30), in radians. */
    private fun unwrapFromStart(a: Float): Float { var x = a - A0; while (x < 0) x += (2 * PI).toFloat(); return x }

    private fun cancelHold() { if (holdStart > 0) { removeCallbacks(holdRun); holdStart = 0; invalidate() } }
    private fun cancelJump() { if (jumpStart > 0) { removeCallbacks(jumpRun); jumpStart = 0; invalidate() } }

    override fun performClick(): Boolean { super.performClick(); return true }

    /** Mouse wheel: one step a notch (Shift = 10), only when unlocked. */
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (!open || e.action != MotionEvent.ACTION_SCROLL || !e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return super.onGenericMotionEvent(e)
        val dir = Math.signum(e.getAxisValue(MotionEvent.AXIS_VSCROLL))
        val n = if (e.metaState and KeyEvent.META_SHIFT_ON != 0) 10 else 1
        raw = value + dir * n * step; put(raw); return true
    }

    override fun onKeyDown(keyCode: Int, e: KeyEvent): Boolean {
        val big = e.isShiftPressed
        when (keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> { setOpen(!open); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP -> if (open) { raw = value + step * (if (big) 10 else 1); put(raw); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN -> if (open) { raw = value - step * (if (big) 10 else 1); put(raw); return true }
            KeyEvent.KEYCODE_MOVE_HOME -> if (open) { raw = min; put(raw); return true }
            KeyEvent.KEYCODE_MOVE_END -> if (open) { raw = max; put(raw); return true }
        }
        return super.onKeyDown(keyCode, e)
    }

    // ---------- screen readers ----------
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, min, max, value)
        if (Build.VERSION.SDK_INT >= 30) info.stateDescription = "${fmtShort(value)} ${unitWord()}, " + (if (open) "unlocked" else "locked")
        if (open) { info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD) }
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean = when {
        action == AccessibilityNodeInfo.ACTION_CLICK -> { setOpen(!open); true }
        open && action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { raw = value + step; put(raw); true }
        open && action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { raw = value - step; put(raw); true }
        else -> super.performAccessibilityAction(action, args)
    }

    companion object {
        const val HOLD_MS = 250L
        const val JUMP_MS = 500L
        val GOLD = Color.rgb(0xE0, 0xB4, 0x3A)
        val LOCKED_RED = Color.rgb(0x6E, 0x3B, 0x3B)
        val HOLD_UNLOCK = Color.rgb(0x6E, 0x8A, 0x62)
        val HOLD_LOCK = Color.rgb(0xB8, 0x44, 0x3B)
        val OPEN_GREEN = Color.rgb(0x3E, 0x9A, 0x5A)
    }
}

/** The user's dial choices (spec sections 5 and 7). Defaults: Herd enamel, follow theme, Soft tock, Few, both marks on. */
data class DialStyle(val finish: String, val followTheme: Boolean, val sound: Int, val clickWhen: Int, val markDefault: Boolean, val markEnds: Boolean) {
    companion object {
        private fun sp(c: Context) = c.applicationContext.getSharedPreferences("helper_board", Context.MODE_PRIVATE)
        fun load(c: Context) = sp(c).let {
            DialStyle(it.getString("dialFinish", "ENAMEL")!!, it.getBoolean("dialFollowTheme", true), it.getInt("dialSound", 1),
                it.getInt("dialClickWhen", 3), it.getBoolean("dialMarkDefault", true), it.getBoolean("dialMarkEnds", true))
        }
        fun save(c: Context, s: DialStyle) = sp(c).edit().putString("dialFinish", s.finish).putBoolean("dialFollowTheme", s.followTheme)
            .putInt("dialSound", s.sound).putInt("dialClickWhen", s.clickWhen).putBoolean("dialMarkDefault", s.markDefault)
            .putBoolean("dialMarkEnds", s.markEnds).apply()
    }
}

/** Colours for a finish (spec section 7). Following the theme tints the metal in the theme's hue. */
class DialColours(val plate: Int, val rim: Int, val metalHi: Int, val metalLo: Int, val cap: Int, val capInk: Int,
                  val ink: Int, val pointer: Int, val fine: Int, val enamel: List<Int>) {
    companion object {
        private fun c(h: String) = Color.parseColor(h)
        private val HERD_ENAMEL = listOf("#26807A", "#3E6BAA", "#7A5BA6", "#C2477A", "#E0B43A", "#B85A12").map { c(it) }

        // Fields map to Creative's v3.3 page: metalHi = m1, plate = m2, metalLo = m3, rim = k, capInk = capT,
        // ink = engr (engraving), pointer = acc. Only Herd enamel has the crayon inlay on its scale.
        fun of(s: DialStyle, pal: HerdPalette): DialColours {
            if (!s.followTheme) return when (s.finish) {
                "STEEL" -> DialColours(c("#BCC4C9"), c("#8E989F"), c("#F6F8F9"), c("#6B767E"), c("#E9EDEF"), c("#22292E"), c("#2F383E"), c("#1F6F69"), c("#B85A12"), emptyList())
                "BRASS" -> DialColours(c("#DDB85E"), c("#B08B37"), c("#FFF3CC"), c("#8A671C"), c("#F3E2AE"), c("#3A2808"), c("#4A3410"), c("#155F59"), c("#A8361A"), emptyList())
                else -> DialColours(c("#4E575E"), c("#6A747B"), c("#9AA4AC"), c("#22282D"), c("#30373D"), c("#F6EFE2"), c("#EDE6D8"), c("#6CC9C1"), c("#F2A066"), HERD_ENAMEL)
            }
            val hsv = FloatArray(3); Color.colorToHSV(pal.accent, hsv); val h = hsv[0].toInt()
            val sat = hsv[1].toDouble().coerceIn(0.35, 0.75)
            fun hsl(hue: Int, sa: Int, l: Int) = HerdTheme.hsl(((hue % 360) + 360) % 360, sa / 100.0, l / 100.0)
            fun hslS(hue: Int, l: Int) = HerdTheme.hsl(((hue % 360) + 360) % 360, sat, l / 100.0)
            return when (s.finish) {
                "STEEL" -> DialColours(plate = hsl(h, 20, 74), rim = hsl(h, 18, 60), metalHi = hsl(h, 30, 95), metalLo = hsl(h, 24, 40),
                    cap = hsl(h, 30, 90), capInk = hsl(h, 45, 14), ink = hsl(h, 40, 18), pointer = hslS(h, 36), fine = hslS(h + 180, 42), enamel = emptyList())
                "BRASS" -> { val hb = (h + ((45 - h + 540) % 360 - 180) * 0.45).toInt()
                    DialColours(plate = hsl(hb, 45, 62), rim = hsl(hb, 40, 48), metalHi = hsl(hb, 62, 90), metalLo = hsl(hb, 45, 30),
                        cap = hsl(hb, 50, 82), capInk = hsl(hb, 55, 12), ink = hsl(hb, 55, 16), pointer = hslS(h, 32), fine = hslS(h + 180, 40), enamel = emptyList()) }
                else -> DialColours(plate = hsl(h, 24, 30), rim = hsl(h, 20, 45), metalHi = hsl(h, 18, 62), metalLo = hsl(h, 30, 13),
                    cap = hsl(h, 24, 20), capInk = hsl(h + 30, 40, 94), ink = hsl(h + 30, 45, 90), pointer = hsl(h + 25, 55, 70), fine = hsl(h + 180, 55, 70),
                    enamel = listOf(-35, -15, 0, 15, 35, 55).map { hsl(h + it, 52, 58) })
            }
        }

        fun desaturate(x: Int, s: Float): Int {
            val hsv = FloatArray(3); Color.colorToHSV(x, hsv); hsv[1] *= s; return Color.HSVToColor(Color.alpha(x), hsv)
        }
    }
}

/** The four click sounds (spec section 5), made once in memory (about 2-6 KB each) and played quietly. */
object DialSounds {
    private const val RATE = 44_100
    private val cache = HashMap<Int, ShortArray>()

    fun play(kind: Int, deep: Boolean) {
        val pcm = cache.getOrPut(kind * 2 + if (deep) 1 else 0) { make(kind, deep) }
        Thread {
            runCatching {
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                t.write(pcm, 0, pcm.size); t.play()
                Thread.sleep(pcm.size * 1000L / RATE + 40); t.release()
            }
        }.start()
    }

    private fun make(kind: Int, deep: Boolean): ShortArray {
        val ms = when (kind) { 2 -> if (deep) 30 else 18; 3 -> 30; 4 -> if (deep) 70 else 45; else -> if (deep) 60 else 35 }
        val n = RATE * ms / 1000
        val out = ShortArray(n)
        val rnd = java.util.Random(7)
        var lp = 0.0; var bp1 = 0.0; var bp2 = 0.0
        val vol = when (kind) { 3 -> 0.10; else -> 0.18 }
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val env = Math.exp(-t * 1000.0 / (ms * 0.35)) * minOf(1.0, i / (RATE * 0.002))
            val s = when (kind) {
                2 -> { // wood: band-passed noise
                    val f = if (deep) 520.0 else 850.0; val w = 2 * PI * f / RATE; val q = 5.0
                    val x = rnd.nextDouble() * 2 - 1
                    val y = (x + 2 * cos(w) * bp1 - bp2 * (1 - w / q)) * (w / q); bp2 = bp1; bp1 = y; y * 6
                }
                3 -> { val (a, b) = if (deep) 360.0 to 900.0 else 520.0 to 1250.0; 0.6 * sin(2 * PI * a * t) + 0.4 * sin(2 * PI * b * t) }
                4 -> { val (f0, f1) = if (deep) 110.0 to 70.0 else 150.0 to 100.0; val f = f0 + (f1 - f0) * (t * 1000 / ms); sin(2 * PI * f * t) }
                else -> { // soft tock: triangle, low-passed
                    val f = if (deep) 190.0 else 300.0; val ph = (t * f) % 1.0; val tri = 4 * abs(ph - 0.5) - 1
                    val a = 2 * PI * 900.0 / RATE / (1 + 2 * PI * 900.0 / RATE); lp += a * (tri - lp); lp
                }
            }
            out[i] = (s * env * vol * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }
}
