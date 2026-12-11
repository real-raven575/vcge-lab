package com.herdofhelpers.helperboard

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * A row of buttons that wraps onto the next line when the screen is too narrow (raven575 12-06: Settings broke on the
 * phone's cover screen). Each child keeps its own size and margins; a child wider than the row is shrunk to fit.
 */
class FlowRow(context: Context) : ViewGroup(context) {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val max = MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var line = 0; var widest = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i); if (c.visibility == View.GONE) continue
            val lp = c.layoutParams as MarginLayoutParams
            val room = (max - lp.leftMargin - lp.rightMargin).coerceAtLeast(0)
            // A child with a set size (a 36 dp colour swatch) gets exactly that; the rest are as wide as their words.
            c.measure(if (lp.width >= 0) MeasureSpec.makeMeasureSpec(minOf(lp.width, room), MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST),
                if (lp.height >= 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val w = c.measuredWidth + lp.leftMargin + lp.rightMargin; val h = c.measuredHeight + lp.topMargin + lp.bottomMargin
            if (x > 0 && x + w > max) { y += line; x = 0; line = 0 }
            x += w; line = maxOf(line, h); widest = maxOf(widest, x)
        }
        val wMode = MeasureSpec.getMode(widthSpec)
        val width = if (wMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthSpec) else widest + paddingLeft + paddingRight
        setMeasuredDimension(width, y + line + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val max = r - l - paddingLeft - paddingRight
        var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i); if (c.visibility == View.GONE) continue
            val lp = c.layoutParams as MarginLayoutParams
            val w = c.measuredWidth + lp.leftMargin + lp.rightMargin; val h = c.measuredHeight + lp.topMargin + lp.bottomMargin
            if (x > 0 && x + w > max) { y += line; x = 0; line = 0 }
            val cl = paddingLeft + x + lp.leftMargin; val ct = paddingTop + y + lp.topMargin
            c.layout(cl, ct, cl + c.measuredWidth, ct + c.measuredHeight)
            x += w; line = maxOf(line, h)
        }
    }

    override fun generateDefaultLayoutParams() = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?) = MarginLayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams?) = if (p is MarginLayoutParams) MarginLayoutParams(p) else MarginLayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
}
