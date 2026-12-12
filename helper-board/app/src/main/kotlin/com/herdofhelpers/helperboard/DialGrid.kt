package com.herdofhelpers.helperboard

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * Lays dials out in equal columns that fill the width (raven575 20:43 UTC 12-12: on the cover screen one dial sat
 * alone with empty space beside it). Two across on a phone, more on wider screens (one more per [TARGET_DP] dp).
 * Each cell gets the column's full width, and the dial inside it is sized to fit, so it grows to use the room.
 * Only one column when two would make a dial smaller than its smallest drawing (120 dp).
 */
class DialGrid(context: Context) : ViewGroup(context) {
    private val d = resources.displayMetrics.density
    private val gap = (6 * d).toInt()

    private fun cols(w: Int): Int {
        val wDp = w / d
        val n = max(2, (wDp / TARGET_DP).toInt())
        // a cell needs the smallest dial drawing (120 dp) plus its padding and margins
        return if ((wDp - gap / d * (n - 1)) / n < MIN_CELL_DP) 1 else n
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
            val s = inner.coerceIn(120f, 272f)
            if (kotlin.math.abs(dv.sizeDp - s) > 0.5f) dv.sizeDp = s
        }
    }

    companion object {
        const val TARGET_DP = 200f
        const val MIN_CELL_DP = 124f
    }
}
