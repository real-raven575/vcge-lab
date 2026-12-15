package com.herdofhelpers.helperboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.herdofhelpers.helperboard.core.CompassRing
import com.herdofhelpers.helperboard.core.HerdPalette
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the hold list (core [CompassRing]) in Creative's "Z Light Trail" look (HQ-0509 v4.2, raven575's pick
 * 12-15): see-through glass slots so the keys stay readable underneath, and a point of light racing from the thumb
 * along each circuit line, drawing each slot's frame, then fading to a dim rest. The keyboard shows it in its own
 * window above the keys, so the ring can reach over the app instead of being squeezed into the keyboard; it goes
 * away the moment the finger lifts. Picking is done from the finger's slide by the keyboard, or by a tap here when
 * the list was opened by a tap (✦).
 */
class CompassView(context: Context) : View(context) {
    var options: List<String> = emptyList(); private set
    var lit: Int? = null
        set(v) { if (field != v) { field = v; litAt = SystemClock.uptimeMillis(); invalidate() } }
    /** Key height in px: one "key unit". */
    private var unit = 1f
    var scale = 1f; private set
    private var cx = 0f; private var cy = 0f
    /** Where the finger was when the ring opened (picks are measured from here). */
    var anchorX = 0f; private set
    var anchorY = 0f; private set
    private var palette: HerdPalette? = null
    /** Tap mode: a tap on a slice picks it (index), a tap anywhere else cancels (null). */
    var onTap: ((Int?) -> Unit)? = null
    /** The capital's slot sits this much further out, so the thumb doesn't cover it (Creative v4.2: 25 dp). */
    private var pushIndex = -1; private var pushPx = 0f
    private var shownAt = 0L; private var litAt = 0L
    private var glow = Color.WHITE

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val outerBox = RectF(); private val innerBox = RectF()
    private val seg = Path(); private val measure = PathMeasure(); private val pos = FloatArray(2)

    fun show(options: List<String>, keyHeightPx: Float, anchorX: Float, anchorY: Float, p: HerdPalette,
             pushIndex: Int = -1, pushPx: Float = 0f, fitH: Float = height.toFloat()) {
        this.options = options; unit = keyHeightPx; palette = p; lit = null
        this.anchorX = anchorX; this.anchorY = anchorY; this.pushIndex = pushIndex; this.pushPx = pushPx
        // Highlight = a light complement of the keyboard: warm amber on dark keyboards (Creative's default).
        glow = if (p.dark) 0xFFFFC85A.toInt() else p.accent
        val extra = if (pushIndex >= 0) pushPx / unit else 0f
        scale = CompassRing.scaleToFit(options.size, width / unit - extra, fitH / unit - extra)
        val (x, y) = CompassRing.centre(anchorX / unit, anchorY / unit, CompassRing.outer(options.size) * scale + extra + 0.08f, width / unit, fitH / unit)
        cx = x * unit; cy = y * unit
        shownAt = SystemClock.uptimeMillis()
        visibility = VISIBLE; invalidate()
    }

    fun hide() { options = emptyList(); onTap = null; visibility = INVISIBLE }

    /** Asks for no room of its own: whoever holds it gives it an exact size (build 130 fix). */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        fun size(spec: Int) = if (MeasureSpec.getMode(spec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(spec) else 0
        setMeasuredDimension(size(widthMeasureSpec), size(heightMeasureSpec))
    }

    /** The choice the finger points at, measured from where the ring opened. */
    fun pickAt(x: Float, y: Float): Int? = CompassRing.pick(options.size, (x - anchorX) / unit, (y - anchorY) / unit, scale)

    private class Slot(val index: Int, val ring: Int, val angle: Float, val r0: Float, val r1: Float)

    override fun onDraw(c: Canvas) {
        val p = palette ?: return
        if (options.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val rings = CompassRing.rings(options.size)
        val slots = CompassRing.slots(options.size).map { s ->
            val r = rings[s.ring]; val push = if (s.index == pushIndex) pushPx else 0f
            Slot(s.index, s.ring, s.angle.toFloat(), r.inner * scale * unit + push, r.outer * scale * unit + push)
        }
        var busy = lit != null  // the picked slot breathes for as long as it is picked
        val stroke = unit * 0.035f
        // Farthest lines first, so nearer slots are drawn over them.
        for (s in slots.sortedByDescending { it.ring }) {
            val on = s.index == lit
            // Biggest (first) choice first, ~40 ms apart, each line ~560 ms; then ~450 ms fade to a dim rest.
            val begin = shownAt + s.index * STAGGER
            val t = ((now - begin) / DRAW_MS.toFloat()).coerceIn(0f, 1f)
            val rest = ((now - begin - DRAW_MS) / FADE_MS.toFloat()).coerceIn(0f, 1f)
            if (t < 1f || rest < 1f) busy = true
            val bright = if (t < 1f) 1f else 1f - (1f - REST) * rest
            // Glass: 10% fill as the frame is drawn; the picked slot rises to ~28% over 260 ms.
            val litT = if (on) ((now - litAt) / 260f).coerceIn(0f, 1f) else 0f
            wedge(s, frame)
            fill.color = glow; fill.alpha = (255 * (0.10f * t + 0.18f * litT)).toInt()
            c.drawPath(frame, fill)
            // Lead line from the thumb: straight out for the first ring; for outer rings along the gap between the
            // inner slots, so no line ever runs under a letter (dimmer at rest).
            lead.reset()
            val leadAngle = if (s.ring == 0) s.angle else s.angle + 22.5f
            val start = CompassRing.DEAD_ZONE * scale * unit
            lead.moveTo(px(start, leadAngle), py(start, leadAngle)); lead.lineTo(px(s.r0, leadAngle), py(s.r0, leadAngle))
            if (s.ring > 0) lead.arcTo(innerBox.apply { set(cx - s.r0, cy - s.r0, cx + s.r0, cy + s.r0) }, -leadAngle, 22.5f)
            measure.setPath(lead, false); val leadLen = measure.length
            measure.setPath(frame, true); val frameLen = measure.length
            val done = t * (leadLen + frameLen)
            val breathe = if (on) 0.6f + 0.2f * (0.5f + 0.5f * sin(2 * Math.PI * (now - litAt) / 1200.0).toFloat()) else 0f
            val lineA = if (on) maxOf(bright, breathe * litT + bright * (1 - litT)) else bright
            line.color = glow; line.strokeWidth = if (on) stroke * 1.6f else stroke
            // Lead
            line.alpha = (255 * lineA * if (s.ring > 0 && t >= 1f) 0.4f else 1f).toInt()
            segment(c, lead, minOf(done, leadLen))
            // Frame, then solder dots on its corners once drawn.
            line.alpha = (255 * lineA).toInt()
            if (done > leadLen) segment(c, frame, done - leadLen, closed = true)
            if (t >= 1f) {
                dot.color = glow; dot.alpha = line.alpha
                for (a in listOf(s.angle - HALF, s.angle + HALF)) for (r in listOf(s.r0, s.r1)) c.drawCircle(px(r, a), py(r, a), stroke * 1.4f, dot)
            }
            // The racing point of light at the head of the line.
            if (t in 0.001f..0.999f) {
                val (path, at) = if (done <= leadLen) lead to done else frame to done - leadLen
                measure.setPath(path, path === frame); measure.getPosTan(at, pos, null)
                dot.color = Color.WHITE; dot.alpha = 255; c.drawCircle(pos[0], pos[1], stroke * 2.2f, dot)
                dot.color = glow; dot.alpha = 110; c.drawCircle(pos[0], pos[1], stroke * 4.5f, dot)
            }
            // Label: readable over the keys underneath (shadow), brightest when picked.
            val mid = (s.r0 + s.r1) / 2f
            val text = options[s.index]
            label.textSize = unit * 0.36f * scale * (if (text.length > 3) 0.72f else 1f)
            label.color = if (on) glow else p.text
            label.alpha = (255 * (0.35f + 0.65f * t)).toInt()
            label.setShadowLayer(unit * 0.09f, 0f, 0f, 0xE6000000.toInt())
            c.drawText(text, px(mid, s.angle), py(mid, s.angle) + label.textSize * 0.35f, label)
        }
        // The dead zone round the finger: lifting inside it cancels.
        line.color = glow; line.alpha = 90; line.strokeWidth = stroke
        c.drawCircle(anchorX, anchorY, CompassRing.DEAD_ZONE * scale * unit, line)
        if (busy) postInvalidateOnAnimation()
    }

    private val frame = Path(); private val lead = Path()
    private fun px(r: Float, deg: Float) = cx + r * cos(Math.toRadians(deg.toDouble())).toFloat()
    private fun py(r: Float, deg: Float) = cy - r * sin(Math.toRadians(deg.toDouble())).toFloat()

    /** A slot's outline, starting at the middle of its inner edge (where the lead line arrives). */
    private fun wedge(s: Slot, into: Path) {
        val a0 = -(s.angle - HALF); val a1 = -(s.angle + HALF)  // canvas angles run clockwise from 3 o'clock
        outerBox.set(cx - s.r1, cy - s.r1, cx + s.r1, cy + s.r1); innerBox.set(cx - s.r0, cy - s.r0, cx + s.r0, cy + s.r0)
        into.reset()
        into.moveTo(px(s.r0, s.angle), py(s.r0, s.angle))
        into.arcTo(innerBox, -s.angle, a1 + s.angle)
        into.lineTo(px(s.r1, s.angle + HALF), py(s.r1, s.angle + HALF))
        into.arcTo(outerBox, a1, a0 - a1)
        into.lineTo(px(s.r0, s.angle - HALF), py(s.r0, s.angle - HALF))
        into.arcTo(innerBox, a0, -s.angle - a0)
        into.close()
    }

    private fun segment(c: Canvas, path: Path, length: Float, closed: Boolean = false) {
        if (length <= 0f) return
        measure.setPath(path, closed); seg.reset()
        if (measure.getSegment(0f, length, seg, true)) c.drawPath(seg, line)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val tap = onTap ?: return false // hold mode: the key that opened the ring keeps the finger
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            // Tap picks by place: which slice the tap landed in, measured from the ring's own centre.
            val dx = (e.x - cx) / unit; val dy = (e.y - cy) / unit
            val far = kotlin.math.hypot(dx, dy) > CompassRing.outer(options.size) * scale + pushPx / unit
            tap(if (far) null else CompassRing.pick(options.size, dx, dy, scale, deadZone = CompassRing.INNER))
        }
        return true
    }

    companion object {
        const val HALF = 21f       // half a slot's width in degrees (a small gap between slots)
        const val STAGGER = 40L
        const val DRAW_MS = 560L
        const val FADE_MS = 450L
        const val REST = 0.28f
    }
}
