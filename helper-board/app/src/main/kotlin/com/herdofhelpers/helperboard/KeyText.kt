package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.widget.TextView
import com.herdofhelpers.helperboard.core.KeyFace

/**
 * A key's writing, placed by [face] (set in the Layout Lab): the main label nudged from the middle, and the small
 * hold mark ([holdMark], at half size in [hintColor]) wherever the layout puts it. The background is drawn as usual.
 *
 * The hold mark looks pressed into the key (raven575, 12-05): a slightly dimmer fill with a thin highlight line on
 * its lower edge on dark keys, and the reverse (lighter fill, thin shadow line on its upper edge) on light keys.
 * Each mark is centred on its own ink, so "_", "-", "*" and "(" all sit at the same spot instead of drifting.
 */
class KeyText(context: Context) : TextView(context) {
    var face = KeyFace()
    var holdMark: String? = null
    var hintColor = 0
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val ink = Rect()
    /** One-thumb fan: the key's wedge shape. Background, press look and writing are all cut to it. */
    var wedge: Path? = null

    /** Layout Lab L-shaped key: its outline, and the cut-away corner, where touches go to the key underneath. */
    var shape: Path? = null
    var notch: RectF? = null

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && notch?.contains(e.x, e.y) == true) return false
        return super.dispatchTouchEvent(e)
    }

    override fun draw(canvas: Canvas) {
        val w = wedge ?: shape ?: return super.draw(canvas)
        canvas.save(); canvas.clipPath(w); super.draw(canvas); canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        // A turned fan key keeps its writing upright on screen.
        if (wedge != null && rotation != 0f) { canvas.save(); canvas.rotate(-rotation, width / 2f, height / 2f); drawFace(canvas); canvas.restore() }
        else drawFace(canvas)
    }

    private fun drawFace(canvas: Canvas) {
        val p = paint
        p.color = currentTextColor
        p.textAlign = Paint.Align.CENTER
        val w = width.toFloat(); val h = height.toFloat()
        val label = text.toString()
        canvas.drawText(label, w / 2 + face.lx * w, h / 2 + face.ly * h - (p.descent() + p.ascent()) / 2, p)
        holdMark?.let { mark ->
            hintPaint.typeface = p.typeface
            hintPaint.textSize = p.textSize * 0.5f
            hintPaint.getTextBounds(mark, 0, mark.length, ink)
            val x = face.hx * w - ink.exactCenterX()
            val y = face.hy * h - ink.exactCenterY()
            val darkKey = luminance(currentTextColor) > 0.5 // light writing = dark key
            val line = maxOf(1f, resources.displayMetrics.density * 0.75f)
            // The edge line first, nudged down (dark key) or up (light key), then the fill on top.
            hintPaint.color = if (darkKey) withAlpha(Color.WHITE, 0.22f) else withAlpha(Color.BLACK, 0.28f)
            canvas.drawText(mark, x, y + if (darkKey) line else -line, hintPaint)
            hintPaint.color = if (darkKey) mix(hintColor, Color.BLACK, 0.18f) else mix(hintColor, Color.WHITE, 0.18f)
            canvas.drawText(mark, x, y, hintPaint)
        }
    }

    private fun luminance(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
    private fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    private fun mix(a: Int, b: Int, t: Float) = Color.argb(
        Color.alpha(a),
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )
}
