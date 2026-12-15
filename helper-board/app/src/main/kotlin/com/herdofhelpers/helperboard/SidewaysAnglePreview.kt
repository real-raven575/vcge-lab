package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.herdofhelpers.helperboard.core.HerdPalette
import com.herdofhelpers.helperboard.core.ThumbFan

/**
 * Live preview for the sideways boards' angle in Settings (raven575 23:09 UTC 12-15): a sideways screen drawn small,
 * with the Split halves at their tilt on top and the one-thumb fan at its turn below. Redraws as the steppers move.
 */
class SidewaysAnglePreview(context: Context) : View(context) {
    var splitTilt = 8f; set(v) { field = v; invalidate() }
    var thumbTurn = 0f; set(v) { field = v; invalidate() }
    var pal: HerdPalette? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * 0.95f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val p = pal ?: return
        val w = width.toFloat(); val half = height / 2f
        line.color = p.muted; line.strokeWidth = d
        fill.color = p.accent; fill.alpha = 150
        label.color = p.text; label.textSize = 13 * d
        // Top: Split. Each half pinned at its outer bottom corner, inner ends lower, as on the phone.
        c.drawRoundRect(RectF(2f, 2f, w - 2f, half - 6f), 8 * d, 8 * d, line)
        c.drawText("Split  ${splitTilt.toInt()}°", 10 * d, 18 * d, label)
        val hw = w * 0.42f; val hh = half * 0.42f; val base = half - 14 * d
        c.save(); c.rotate(splitTilt, 6 * d, base); c.drawRoundRect(RectF(6 * d, base - hh, 6 * d + hw, base), 6 * d, 6 * d, fill); c.restore()
        c.save(); c.rotate(-splitTilt, w - 6 * d, base); c.drawRoundRect(RectF(w - 6 * d - hw, base - hh, w - 6 * d, base), 6 * d, 6 * d, fill); c.restore()
        // Bottom: one-thumb fan, right hand, its bands drawn round the thumb at the chosen turn.
        c.drawRoundRect(RectF(2f, half + 2f, w - 2f, height - 2f), 8 * d, 8 * d, line)
        c.drawText("One thumb  ${if (thumbTurn > 0) "+" else ""}${thumbTurn.toInt()}°", 10 * d, half + 18 * d, label)
        val boxH = half - 8f
        val s = boxH / ThumbFan.MODEL_HEIGHT
        val px = w - 4f - ThumbFan.PIVOT_SIDE * s; val py = height - 4f - ThumbFan.PIVOT_BOTTOM * s
        c.save(); c.clipRect(2f, half + 2f, w - 2f, height - 2f)
        val wedge = Paint(fill).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = p.bg }
        for (k in ThumbFan.keys(turnDeg = thumbTurn)) {
            val r0 = k.r0 * s; val r1 = k.r1 * s
            val path = android.graphics.Path().apply {
                arcTo(RectF(px - r1, py - r1, px + r1, py + r1), 180f + k.p0, k.p1 - k.p0, true)
                arcTo(RectF(px - r0, py - r0, px + r0, py + r0), 180f + k.p1, k.p0 - k.p1)
                close()
            }
            if (k.key != null) c.drawPath(path, fill)
            c.drawPath(path, if (k.key != null) wedge else line)
        }
        c.restore()
    }
}
