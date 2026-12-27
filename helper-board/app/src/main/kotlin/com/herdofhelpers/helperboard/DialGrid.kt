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

    /** Smallest dial: 100 dp (simple and advanced alike, 12-27) so 3 fit across a 360 dp phone. */
    private fun minDial(): Float = MIN_DP

    /** raven575 19:14 UTC 12-27: dials fill the width on every screen. All in one row when they fit (3 dials = whole
     *  width, small or big screen); otherwise the fewest rows, with the dials shared out evenly (5 = 3 + 2). */
    private fun cols(w: Int): Int {
        val wDp = w / d; val gDp = gap / d
        val n = (0 until childCount).count { getChildAt(it).visibility != View.GONE }.coerceAtLeast(1)
        val fit = max(1, ((wDp + gDp) / (minDial() + CELL_PAD_DP + gDp)).toInt())
        if (n <= fit) return n
        val rows = (n + fit - 1) / fit
        return (n + rows - 1) / rows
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
            // a short last row (5 dials = 3 + 2) sits in the middle
            val inLast = shown.size - (shown.size - 1) / n * n
            val shift = if (i >= shown.size - inLast) (n - inLast) * (cw + gap) / 2 else 0
            val x = paddingLeft + shift + (i % n) * (cw + gap)
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            line = max(line, c.measuredHeight)
            if (i % n == n - 1) { y += line + gap; line = 0 }
        }
    }

    /** Sizes the dial to its cell's width, so a row of dials fills the screen. Never under 100 dp, and never taller
     *  than 60 % of the screen's height, half its narrow side, or 420 dp, so a lone dial stays a sensible size. */
    private fun fitDial(cell: View, cw: Int) {
        val g = cell as? ViewGroup ?: return
        val inner = (cw - g.paddingLeft - g.paddingRight) / d
        val m = resources.displayMetrics
        // one or two dials alone never grow past half the screen's narrow side (12-25: a lone dial filled the cover screen)
        val most = minOf(m.heightPixels / d * 0.6f, minOf(m.widthPixels, m.heightPixels) / d * 0.5f, 420f).coerceAtLeast(MIN_DP)
        for (i in 0 until g.childCount) (g.getChildAt(i) as? DialView)?.let { dv ->
            val s = inner.coerceIn(MIN_DP, most)
            if (kotlin.math.abs(dv.sizeDp - s) > 0.5f) dv.sizeDp = s
        }
    }

    companion object {
        const val CELL_PAD_DP = 4f
        const val MIN_DP = 100f
    }
}
