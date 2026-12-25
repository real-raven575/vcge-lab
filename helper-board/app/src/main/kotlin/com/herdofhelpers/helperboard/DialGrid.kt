package com.herdofhelpers.helperboard

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * Lays dials out in equal columns that fill the width (raven575 20:43 UTC 12-12: on the cover screen one dial sat
 * alone with empty space beside it). As many across as the smallest dial allows.
 * Each cell gets the column's full width, and the dial inside it is sized to fit, so it grows to use the room.
 * As many columns as fit the smallest dial (v4.4).
 */
class DialGrid(context: Context) : ViewGroup(context) {
    private val d = resources.displayMetrics.density
    private val gap = (6 * d).toInt()

    /** v4.4: simple dials need 100 dp, advanced ones 160 dp, so 3 simple or 2 advanced fit across a 360 dp phone. */
    private fun minDial(): Float {
        for (i in 0 until childCount) { val g = getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until g.childCount) if ((g.getChildAt(j) as? DialView)?.simple == false) return 160f }
        return 100f
    }

    private fun cols(w: Int): Int {
        val wDp = w / d; val gDp = gap / d
        return max(1, ((wDp + gDp) / (minDial() + CELL_PAD_DP + gDp)).toInt())
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
        val n = cols(w); val cw = (w - gap * (n - 1)) / n
        var y = 0; var line = 0
        val shown = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        shown.forEachIndexed { i, c ->
            fitDial(c, cw)
            c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            line = max(line, c.measuredHeight)
            if (i % n == n - 1 || i == shown.size - 1) { y += line + gap; line = 0 }
        }
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), max(0, y - gap) + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l - paddingLeft - paddingRight
        val n = cols(w); val cw = (w - gap * (n - 1)) / n
        var y = paddingTop; var line = 0
        val shown = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        shown.forEachIndexed { i, c ->
            val x = paddingLeft + (i % n) * (cw + gap)
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            line = max(line, c.measuredHeight)
            if (i % n == n - 1) { y += line + gap; line = 0 }
        }
    }

    /** Sizes the dial inside a cell to the cell's width (less its padding), between 120 and 272 dp. */
    private fun fitDial(cell: View, cw: Int) {
        val g = cell as? ViewGroup ?: return
        val inner = (cw - g.paddingLeft - g.paddingRight) / d
        for (i in 0 until g.childCount) (g.getChildAt(i) as? DialView)?.let { dv ->
            val s = inner.coerceIn(if (dv.simple) 100f else 160f, maxDial(dv.simple))
            if (kotlin.math.abs(dv.sizeDp - s) > 0.5f) dv.sizeDp = s
        }
    }

    /** raven575 16:35 UTC 12-25: dials were still too big on the small screen. Cap each dial by the screen's
     *  short side (advanced 50 %, simple 40 %), never past 272 dp, never under the dial's own minimum. */
    private fun maxDial(simple: Boolean): Float {
        val m = resources.displayMetrics
        val shortDp = minOf(m.widthPixels, m.heightPixels) / d
        return (shortDp * if (simple) 0.40f else 0.50f).coerceIn(if (simple) 100f else 160f, 272f)
    }

    companion object {
        const val CELL_PAD_DP = 4f
    }
}
