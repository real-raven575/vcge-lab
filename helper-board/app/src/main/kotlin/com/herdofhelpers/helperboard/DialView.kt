package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.herdofhelpers.helperboard.core.HerdPalette
import com.herdofhelpers.helperboard.core.HerdTheme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A settings dial (Creative HQ-0486 design, raven575 12-11). It starts LOCKED: touching or scrolling over it changes
 * nothing, so the page still scrolls. Tap the lock in the middle to unlock, tap it again to lock.
 *
 * How it moves (raven575 16:41 UTC 12-11, the standard for every settings page):
 *  - touch: one finger swipe = fine and slow (the whole range takes [FINE_DP] dp), two fingers = fast ([FAST_DP] dp);
 *  - mouse: drag = fine, Shift + drag = fast, wheel = one step (Shift = 10 steps);
 *  - right or up = more.
 * Angle settings (unit "°" over a full turn) draw a full circle with 0 at the top; everything else a 270° track.
 */
class DialView(
    context: Context,
    private val min: Float, private val max: Float, private val step: Float, private val def: Float,
    private val unit: String, private val pal: HerdPalette, start: Float,
    private val onValue: (Float) -> Unit,
) : View(context) {
    var value = start.coerceIn(min, max); private set
    var open = false; private set
    /** Called when the lock opens or closes (Settings uses it for "one dial at a time" if raven575 picks it). */
    var onLock: ((Boolean) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val full = unit == "°" && max - min >= 359f
    private val span = max - min
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var tipUntil = 0L

    init { isClickable = true; isFocusable = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    override fun onMeasure(w: Int, h: Int) { val s = (84 * d).roundToInt(); setMeasuredDimension(resolveSize(s, w), resolveSize(s, h)) }

    fun setOpen(o: Boolean) { if (o == open) return; open = o; onLock?.invoke(o); invalidate() }
    fun setValueFromOutside(v: Float) { put(v, buzz = false) }

    private fun angleOf(v: Float): Float = if (full) -90f + (v - min) / span * 360f else 135f + 270f * (v - min) / span

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val cx = w / 2; val cy = height / 2f; val r = minOf(w, height.toFloat()) / 2 - 8 * d
        val sw = 6 * d
        box.set(cx - r, cy - r, cx + r, cy + r)
        // 11 ticks round the outside
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.pathEffect = null
        p.color = pal.muted; p.strokeWidth = 1.4f * d
        for (i in 0..10) { if (full && i == 10) break
            val a = Math.toRadians((if (full) -90.0 + 36 * i else 135.0 + 27 * i))
            c.drawLine(cx + (r + 5 * d) * cos(a).toFloat(), cy + (r + 5 * d) * sin(a).toFloat(), cx + (r + 7.5f * d) * cos(a).toFloat(), cy + (r + 7.5f * d) * sin(a).toFloat(), p) }
        // track
        p.strokeWidth = sw; p.color = HerdTheme.blend(pal.surface, pal.muted, 0.35)
        if (full) c.drawCircle(cx, cy, r, p) else c.drawArc(box, 135f, 270f, false, p)
        // value arc: from the start (or from 0 at the top for turns) to the value. Locked = grey and dashed.
        val av = angleOf(value); val from = if (full) -90f else 135f
        p.color = if (open) pal.accent else pal.muted
        p.pathEffect = if (open) null else DashPathEffect(floatArrayOf(3 * d, 5 * d), 0f)
        if (abs(av - from) > 0.3f) c.drawArc(box, minOf(from, av), abs(av - from), false, p)
        p.pathEffect = null
        // the default: a small diamond on the track
        val ad = Math.toRadians(angleOf(def).toDouble()); val dx = cx + r * cos(ad).toFloat(); val dy = cy + r * sin(ad).toFloat()
        p.style = Paint.Style.FILL; p.color = pal.text; p.alpha = 140
        c.save(); c.rotate(45f, dx, dy); c.drawRect(dx - 3 * d, dy - 3 * d, dx + 3 * d, dy + 3 * d, p); c.restore(); p.alpha = 255
        // thumb
        val a = Math.toRadians(av.toDouble()); val tx = cx + r * cos(a).toFloat(); val ty = cy + r * sin(a).toFloat()
        p.color = if (open) pal.accent else pal.surface; c.drawCircle(tx, ty, 6 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = if (open) pal.accent else pal.muted; c.drawCircle(tx, ty, 6 * d, p)
        // knob face with a pointer line
        val kr = r * 0.72f
        p.style = Paint.Style.FILL; p.color = HerdTheme.blend(pal.surface, pal.text, 0.06); c.drawCircle(cx, cy, kr, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1 * d; p.color = pal.border; c.drawCircle(cx, cy, kr, p)
        p.strokeWidth = 2.4f * d; p.color = pal.text
        c.drawLine(cx + kr * 0.72f * cos(a).toFloat(), cy + kr * 0.72f * sin(a).toFloat(), cx + kr * 0.93f * cos(a).toFloat(), cy + kr * 0.93f * sin(a).toFloat(), p)
        // the lock button: closed padlock on a plain button, open padlock on a filled accent button (shape + fill, not colour alone)
        val lr = r * 0.38f
        p.style = Paint.Style.FILL; p.color = if (open) pal.accent else pal.surface; c.drawCircle(cx, cy, lr, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = if (open) pal.accent else pal.muted; c.drawCircle(cx, cy, lr, p)
        val ink = if (open) pal.onAccent else pal.muted
        val bw = lr * 0.95f; val bh = lr * 0.7f; val by = cy - bh * 0.1f
        p.color = ink; p.style = Paint.Style.FILL
        c.drawRoundRect(cx - bw / 2, by, cx + bw / 2, by + bh, 2.5f * d, 2.5f * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d
        val sr = bw * 0.32f; val sx = if (open) cx - bw * 0.62f + sr else cx   // open: the shackle swings left
        box.set(sx - sr, by - sr * 2.1f, sx + sr, by - sr * 0.1f)
        c.drawArc(box, 180f, 180f, false, p)
        c.drawLine(sx - sr, by - sr * 1.1f, sx - sr, by + (if (open) -sr * 0.2f else 0f), p)
        if (!open) c.drawLine(sx + sr, by - sr * 1.1f, sx + sr, by, p)
        // "Tap 🔒 to unlock" tip after touching a locked dial
        if (System.currentTimeMillis() < tipUntil) {
            p.style = Paint.Style.FILL; p.textSize = 11 * d; p.textAlign = Paint.Align.CENTER
            val label = "Tap 🔒 to unlock"; val tw = p.measureText(label) + 10 * d
            p.color = pal.text; c.drawRoundRect(cx - tw / 2, cy - r - 2 * d, cx + tw / 2, cy - r + 14 * d, 6 * d, 6 * d, p)
            p.color = pal.bg; c.drawText(label, cx, cy - r + 9.5f * d, p)
            postInvalidateDelayed(tipUntil - System.currentTimeMillis() + 20)
        }
    }

    private fun put(v: Float, buzz: Boolean = true) {
        val q = (min + ((v.coerceIn(min, max) - min) / step).roundToInt() * step).coerceIn(min, max)
        if (q == value) return
        // a light tick when crossing the default
        if (buzz && (value - def) * (q - def) <= 0f && q != def) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        value = q; onValue(q); invalidate()
    }

    // ---------- touch and mouse ----------
    private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f
    private var moved = false; private var downInCentre = false

    private fun centroid(e: MotionEvent): Pair<Float, Float> {
        var x = 0f; var y = 0f; var n = 0
        for (i in 0 until e.pointerCount) {
            if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && i == e.actionIndex) continue
            x += e.getX(i); y += e.getY(i); n++
        }
        return if (n == 0) e.x to e.y else x / n to y / n
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; moved = false
                downInCentre = hypot(e.x - width / 2f, e.y - height / 2f) < width * 0.26f
                // Unlocked: keep the page from scrolling while the dial turns. Locked: let the page have the swipe.
                if (open) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> { val (x, y) = centroid(e); lastX = x; lastY = y }
            MotionEvent.ACTION_MOVE -> {
                val (x, y) = centroid(e)
                if (!moved && hypot(e.x - downX, e.y - downY) > 6 * d) moved = true
                if (open && moved) {
                    val mouse = e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
                    val fast = if (mouse) e.metaState and KeyEvent.META_SHIFT_ON != 0 else e.pointerCount >= 2
                    val perPx = span / ((if (fast) FAST_DP else FINE_DP) * d)
                    put(value + ((x - lastX) - (y - lastY)) * perPx)
                }
                lastX = x; lastY = y
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    if (downInCentre) { setOpen(!open); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); performClick() }
                    else if (!open) { tipUntil = System.currentTimeMillis() + 1300; invalidate() }
                }
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    /** Mouse wheel: one step a notch (Shift = 10), only when unlocked. */
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (!open || e.action != MotionEvent.ACTION_SCROLL || !e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return super.onGenericMotionEvent(e)
        val dir = Math.signum(e.getAxisValue(MotionEvent.AXIS_VSCROLL))
        val n = if (e.metaState and KeyEvent.META_SHIFT_ON != 0) 10 else 1
        put(value + dir * n * step); return true
    }

    // ---------- screen readers: an adjustable control that says locked or unlocked ----------
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, min, max, value)
        if (android.os.Build.VERSION.SDK_INT >= 30) info.stateDescription = (if (open) "unlocked" else "locked")
        if (open) { info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD) }
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean = when {
        action == AccessibilityNodeInfo.ACTION_CLICK -> { setOpen(!open); true }
        open && action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { put(value + step); true }
        open && action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { put(value - step); true }
        else -> super.performAccessibilityAction(action, args)
    }

    companion object {
        /** One finger (or a mouse drag): the whole range takes this many dp of swipe. */
        const val FINE_DP = 600f
        /** Two fingers (or Shift + mouse drag): the whole range in this many dp, 6× faster. */
        const val FAST_DP = 100f
    }
}
