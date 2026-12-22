package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.herdofhelpers.helperboard.core.HerdPalette
import com.herdofhelpers.helperboard.core.KeyKind
import com.herdofhelpers.helperboard.core.LabLayout
import com.herdofhelpers.helperboard.core.LayoutEdit
import kotlin.math.hypot

/**
 * The layout editor's canvas (raven575 17:34 UTC 12-18): a box the size the keyboard takes on this screen, with every
 * key drawn where it sits. Keys are drawn flat (Arc's bend shows on the real keyboard) so each one is easy to grab.
 *  - Tap a key to pick it; tap ≡ at a row's left to pick the whole row; tap empty space to pick nothing.
 *  - Hold a key 2 s to lock 🔒 or unlock it (a gold ring fills while you hold).
 *  - Press an unlocked key and move: it follows the finger, a bar shows where it will land, the others make room.
 */
class EditorBoard(context: Context, private val pal: HerdPalette, private val host: Host) : View(context) {
    interface Host {
        fun pickKey(r: Int, i: Int)
        fun pickRow(r: Int)
        fun pickNone()
        fun toggleLock(r: Int, i: Int)
        fun moveKey(fromRow: Int, fromIndex: Int, toRow: Int, toIndex: Int)
        fun lockedTouched()
    }

    var lay: LabLayout? = null; set(v) { field = v; requestLayout(); invalidate() }
    /** What is picked: a key (row, index), a row (row, -1), or null. */
    var picked: Pair<Int, Int>? = null; set(v) { field = v; invalidate() }
    /**
     * Arc's bend in dp, 0 = flat (raven575 21:42 UTC 12-18: see the keys turned in the editor). Drawn with the
     * keyboard's own sum: in every row without the space bar, a key's middle rises bend × n² (n = −1..1 across) and
     * the key turns to follow the curve; the board gets the bend as room on top.
     */
    var arcDp = 0; set(v) { field = v; requestLayout(); invalidate() }

    private val d = resources.displayMetrics.density
    private val gutter = 34 * d
    private val pad = 6 * d
    private val top0 get() = pad + arcDp * d
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    // Touch
    private var downX = 0f; private var downY = 0f
    private var downKey: LayoutEdit.Box? = null
    private var downAt = 0L
    private var holdDone = false
    private var dragging = false
    private var fingerX = 0f; private var fingerY = 0f
    private var dropRow = -1; private var dropIndex = -1
    private val slop = 10 * d
    private val holdRun = object : Runnable {
        override fun run() {
            val b = downKey ?: return
            if (dragging) return
            val left = HOLD_MS - (SystemClock.uptimeMillis() - downAt)
            if (left > 0) { invalidate(); postOnAnimation(this); return }
            holdDone = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.toggleLock(b.row, b.index)
            invalidate()
        }
    }

    private fun unit(l: LabLayout): Float {
        val widest = LayoutEdit.boxes(l).maxOfOrNull { it.x + it.w }?.coerceAtLeast(l.widest) ?: 1f
        return (width - gutter - pad) / widest.coerceAtLeast(1f)
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        val l = lay
        val rowsDp = l?.heightsDp?.sum() ?: 200
        // Room below for tall keys that hang lower than the last row, and for nudges.
        val reach = l?.let { LayoutEdit.boxes(it).maxOfOrNull { b -> b.y + b.h } } ?: rowsDp.toFloat()
        setMeasuredDimension(width, (maxOf(rowsDp.toFloat(), reach) * d + 2 * pad + arcDp * d).toInt())
    }

    /** Where key (r, i) sits on this view (its middle, Arc's rise counted) and its height in px, for the fan picture. */
    fun keySpot(r: Int, i: Int): Triple<Float, Float, Float>? {
        val l = lay ?: return null
        val b = LayoutEdit.boxes(l).firstOrNull { it.row == r && it.index == i } ?: return null
        val u = unit(l); val rc = rect(b, u)
        return Triple(rc.centerX(), rc.centerY() + arcOf(l, b, u).first, (l.heightsDp.getOrNull(r) ?: 48) * d)
    }

    private fun rect(b: LayoutEdit.Box, u: Float) =
        RectF(gutter + b.x * u, top0 + b.y * d, gutter + (b.x + b.w) * u, top0 + (b.y + b.h) * d)

    /** How far a key rises (px, up is −) and turns (degrees) on Arc. */
    private fun arcOf(l: LabLayout, b: LayoutEdit.Box, u: Float): Pair<Float, Float> {
        if (arcDp <= 0 || l.rows[b.row].any { it.kind == KeyKind.SPACE }) return 0f to 0f
        val half = (width - gutter - pad) / 2f
        val r = rect(b, u)
        val n = ((r.centerX() - gutter - half) / half).coerceIn(-1f, 1f)
        val k = arcDp * d
        return -k * n * n to Math.toDegrees(Math.atan((-2.0 * k * n) / half)).toFloat()
    }

    /** The key under a point, with Arc's rise counted (the small turn is left out, so the whole key stays easy to hit). */
    private fun hitAt(l: LabLayout, u: Float, x: Float, y: Float): LayoutEdit.Box? = LayoutEdit.boxes(l).lastOrNull { b ->
        val dy = arcOf(l, b, u).first
        val r = rect(b, u).apply { offset(0f, dy) }
        r.contains(x, y) && LayoutEdit.notch(l, b)?.let { n ->
            val nx = gutter + n[0] * u; val ny = top0 + n[1] * d + dy
            !(x >= nx && x <= nx + n[2] * u && y >= ny && y <= ny + n[3] * d)
        } != false
    }

    private fun shape(l: LabLayout, b: LayoutEdit.Box, u: Float, inset: Float): Path {
        val r = rect(b, u).apply { inset(inset, inset) }
        val p = Path().apply { addRoundRect(r, 5 * d, 5 * d, Path.Direction.CW) }
        LayoutEdit.notch(l, b)?.let { n ->
            val cut = Path().apply {
                addRect(gutter + n[0] * u - inset, top0 + n[1] * d - inset, gutter + (n[0] + n[2]) * u + inset, top0 + (n[1] + n[3]) * d + inset, Path.Direction.CW)
            }
            p.op(cut, Path.Op.DIFFERENCE)
        }
        return p
    }

    override fun onDraw(c: Canvas) {
        val l = lay ?: return
        c.drawColor(pal.sunk)
        val u = unit(l)
        val boxes = LayoutEdit.boxes(l)
        // Row handles: ≡ at the left of every row.
        var top = top0
        l.heightsDp.forEachIndexed { r, h ->
            val on = picked == (r to -1)
            val box = RectF(3 * d, top + 2 * d, gutter - 5 * d, top + h * d - 2 * d)
            fill.color = if (on) pal.accent else pal.surface
            c.drawRoundRect(box, 6 * d, 6 * d, fill)
            ink.color = if (on) pal.onAccent else pal.muted; ink.textSize = 16 * d
            c.drawText("≡", box.centerX(), box.centerY() + 6 * d, ink)
            top += h * d
        }
        val pickedRow = picked?.takeIf { it.second == -1 }?.first
        for (b in boxes) {
            val k = l.rows[b.row][b.index]
            val r = rect(b, u)
            val moving = dragging && downKey?.let { it.row == b.row && it.index == b.index } == true
            c.save()
            val (rise, bend) = arcOf(l, b, u)
            c.translate(0f, rise)
            c.rotate(k.turn + bend, r.centerX(), r.centerY())
            val path = shape(l, b, u, 1.5f * d)
            fill.color = if (k.kind == KeyKind.CHAR) pal.surface else pal.soft
            fill.alpha = if (moving) 90 else 255
            c.drawPath(path, fill); fill.alpha = 255
            val on = picked == (b.row to b.index) || pickedRow == b.row
            if (k.locked) { edge.color = GOLD; edge.strokeWidth = 2.5f * d; c.drawPath(path, edge) }
            if (on) { edge.color = pal.accent; edge.strokeWidth = 3f * d; c.drawPath(shape(l, b, u, 3.5f * d), edge) }
            ink.color = if (k.kind == KeyKind.CHAR) pal.text else pal.softInk
            val label = label(k.label)
            ink.textSize = minOf(r.height() * 0.42f, r.width() * 0.7f / label.length.coerceAtLeast(1) * 1.6f, 20 * d)
            c.drawText(label, r.centerX(), r.top + minOf(r.height(), l.heightsDp[b.row] * d) / 2 + ink.textSize * 0.35f, ink)
            if (k.locked) { ink.textSize = 10 * d; c.drawText("🔒", r.right - 8 * d, r.top + 12 * d, ink) }
            c.restore()
        }
        // The 2 s lock hold: a gold ring that fills around the key.
        val held = downKey
        if (held != null && !dragging && !holdDone && downAt > 0) {
            val t = ((SystemClock.uptimeMillis() - downAt).toFloat() / HOLD_MS).coerceIn(0f, 1f)
            if (t > 0.08f) {
                val r = rect(held, u).apply { offset(0f, arcOf(l, held, u).first) }
                val rad = minOf(r.width(), r.height()) * 0.55f + 6 * d
                edge.color = GOLD; edge.strokeWidth = 4 * d
                c.drawArc(RectF(r.centerX() - rad, r.centerY() - rad, r.centerX() + rad, r.centerY() + rad), -90f, 360f * t, false, edge)
            }
        }
        // A drag: where it lands, and the key under the finger.
        if (dragging) {
            val b = downKey ?: return
            if (dropRow >= 0) {
                val inRow = boxes.filter { it.row == dropRow }
                val x = when {
                    inRow.isEmpty() -> gutter
                    dropIndex < inRow.size -> gutter + inRow[dropIndex].x * u
                    else -> gutter + (inRow.last().x + inRow.last().w) * u
                }
                val rowTop = top0 + l.heightsDp.take(dropRow).sum() * d
                fill.color = pal.accent
                c.drawRoundRect(RectF(x - 2.5f * d, rowTop + 2 * d, x + 2.5f * d, rowTop + l.heightsDp[dropRow] * d - 2 * d), 2 * d, 2 * d, fill)
            }
            val r = rect(b, u)
            val w = r.width(); val h = minOf(r.height(), l.heightsDp[b.row] * d)
            val g = RectF(fingerX - w / 2, fingerY - h - 12 * d, fingerX + w / 2, fingerY - 12 * d)
            fill.color = pal.accent; fill.alpha = 220
            c.drawRoundRect(g, 6 * d, 6 * d, fill); fill.alpha = 255
            ink.color = pal.onAccent; ink.textSize = minOf(h * 0.45f, 20 * d)
            c.drawText(label(l.rows[b.row][b.index].label), g.centerX(), g.centerY() + ink.textSize * 0.35f, ink)
        }
    }

    private fun label(s: String) = when (s) { "space" -> "space"; else -> s.lineSequence().first().take(6) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val l = lay ?: return false
        val u = unit(l)
        fun lettersX(x: Float) = (x - gutter) / u
        fun dpY(y: Float) = (y - top0) / d
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.x; downY = e.y; fingerX = e.x; fingerY = e.y
                holdDone = false; dragging = false
                downKey = if (e.x < gutter) null else hitAt(l, u, e.x, e.y)
                downAt = SystemClock.uptimeMillis()
                if (downKey != null) postOnAnimation(holdRun)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                fingerX = e.x; fingerY = e.y
                val b = downKey ?: return true
                if (holdDone) return true
                if (!dragging && hypot(e.x - downX, e.y - downY) > slop) {
                    removeCallbacks(holdRun)
                    if (l.rows[b.row][b.index].locked) { downKey = null; host.lockedTouched(); invalidate(); return true }
                    dragging = true
                }
                if (dragging) {
                    dropRow = LayoutEdit.rowAt(l, dpY(e.y).coerceAtLeast(0f))
                    dropIndex = LayoutEdit.dropIndex(l, dropRow, lettersX(e.x))
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(holdRun)
                val b = downKey
                when {
                    holdDone -> {}
                    dragging && b != null -> host.moveKey(b.row, b.index, dropRow, dropIndex)
                    e.x < gutter -> host.pickRow(LayoutEdit.rowAt(l, dpY(e.y).coerceAtLeast(0f)))
                    b != null -> host.pickKey(b.row, b.index)
                    else -> host.pickNone()
                }
                reset(); performClick(); return true
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(holdRun); reset(); return true }
        }
        return super.onTouchEvent(e)
    }

    private fun reset() { downKey = null; downAt = 0; dragging = false; dropRow = -1; dropIndex = -1; invalidate() }

    override fun performClick(): Boolean { super.performClick(); return true }

    companion object {
        /** raven575 17:34 UTC 12-18: "press and hold for two seconds or so to lock a key in place". */
        const val HOLD_MS = 2000L
        const val GOLD = 0xFFD4A017.toInt()
    }
}
