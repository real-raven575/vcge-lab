package com.herdofhelpers.helperboard

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** A ring that fills while a key is held, so you can see a hold (caps lock) coming before it clicks on. */
class HoldRamp(colour: Int, private val strokePx: Float) : Drawable() {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidateSelf() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = colour; strokeWidth = strokePx; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    override fun draw(c: Canvas) {
        if (progress <= 0f) return
        val b = bounds
        val r = minOf(b.width(), b.height()) * 0.36f
        box.set(b.exactCenterX() - r, b.exactCenterY() - r, b.exactCenterX() + r, b.exactCenterY() + r)
        c.drawArc(box, -90f, 360f * progress, false, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
