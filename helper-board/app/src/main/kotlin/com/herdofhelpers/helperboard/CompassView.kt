package com.herdofhelpers.helperboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.herdofhelpers.helperboard.core.CompassRing
import com.herdofhelpers.helperboard.core.HerdPalette
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the compass-ring hold list (core [CompassRing]) over the keyboard. Choices sit in the same 8 directions on
 * every key; the lit one grows a little. Picking is done from the finger's slide by the keyboard, or by a tap here
 * when the list was opened by a tap (✦).
 */
class CompassView(context: Context) : View(context) {
    var options: List<String> = emptyList(); private set
    var lit: Int? = null
        set(v) { if (field != v) { field = v; invalidate() } }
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

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val path = Path(); private val outerBox = RectF(); private val innerBox = RectF()

    fun show(options: List<String>, keyHeightPx: Float, anchorX: Float, anchorY: Float, p: HerdPalette) {
        this.options = options; unit = keyHeightPx; palette = p; lit = null
        this.anchorX = anchorX; this.anchorY = anchorY
        scale = CompassRing.scaleToFit(options.size, width / unit, height / unit)
        val (x, y) = CompassRing.centre(anchorX / unit, anchorY / unit, CompassRing.outer(options.size) * scale + 0.08f, width / unit, height / unit)
        cx = x * unit; cy = y * unit
        visibility = VISIBLE; invalidate()
    }

    /** INVISIBLE, not GONE, so it keeps the keyboard's size and show() can fit the ring inside it. */
    fun hide() { options = emptyList(); onTap = null; visibility = INVISIBLE }

    /**
     * Asks for no room of its own, like InkTrail: the frame is sized by the keys, then stretches the ring over them.
     * Asking for the full height pushed the keyboard to the top of the screen while a ring was open (raven575 12-14).
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        fun size(spec: Int) = if (MeasureSpec.getMode(spec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(spec) else 0
        setMeasuredDimension(size(widthMeasureSpec), size(heightMeasureSpec))
    }

    /** The choice the finger points at, measured from where the ring opened. */
    fun pickAt(x: Float, y: Float): Int? = CompassRing.pick(options.size, (x - anchorX) / unit, (y - anchorY) / unit, scale)

    override fun onDraw(c: Canvas) {
        val p = palette ?: return
        if (options.isEmpty()) return
        val rings = CompassRing.rings(options.size)
        edge.color = p.accent; edge.strokeWidth = unit * 0.04f
        for (s in CompassRing.slots(options.size)) {
            val r = rings[s.ring]
            val on = s.index == lit
            val r0 = r.inner * scale * unit
            val r1 = (r.outer + if (on) 0.14f else 0f) * scale * unit
            wedge(s.angle.toFloat(), 22.5f, r0, r1)
            fill.color = if (on) p.accent else p.surface
            c.drawPath(path, fill); c.drawPath(path, edge)
            val mid = (r0 + r1) / 2f
            val a = Math.toRadians(s.angle.toDouble())
            val text = options[s.index]
            label.textSize = unit * 0.32f * scale * (if (text.length > 3) 0.72f else 1f)
            label.color = if (on) p.onAccent else p.text
            c.drawText(text, cx + mid * cos(a).toFloat(), cy - mid * sin(a).toFloat() + label.textSize * 0.35f, label)
        }
        // The dead zone round the finger: lifting inside it cancels.
        edge.alpha = 140; c.drawCircle(anchorX, anchorY, CompassRing.DEAD_ZONE * scale * unit, edge); edge.alpha = 255
    }

    /** A slice of a ring centred on [angle] (degrees, 0 = right, 90 = up), [half] degrees each side. */
    private fun wedge(angle: Float, half: Float, r0: Float, r1: Float) {
        val gap = 1.6f
        // Canvas angles run clockwise from 3 o'clock, so "up" (90) is -90 there.
        val start = -(angle + half - gap); val sweep = 2 * (half - gap)
        outerBox.set(cx - r1, cy - r1, cx + r1, cy + r1); innerBox.set(cx - r0, cy - r0, cx + r0, cy + r0)
        path.reset(); path.arcTo(outerBox, start, sweep); path.arcTo(innerBox, start + sweep, -sweep); path.close()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val tap = onTap ?: return false // hold mode: the key that opened the ring keeps the finger
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            // Tap picks by place: which slice the tap landed in, measured from the ring's own centre.
            val dx = (e.x - cx) / unit; val dy = (e.y - cy) / unit
            val far = kotlin.math.hypot(dx, dy) > CompassRing.outer(options.size) * scale
            tap(if (far) null else CompassRing.pick(options.size, dx, dy, scale, deadZone = CompassRing.INNER))
        }
        return true
    }
}
