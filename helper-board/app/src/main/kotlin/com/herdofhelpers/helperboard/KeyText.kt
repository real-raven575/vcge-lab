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
        var lx = w / 2 + face.lx * w; var ly = h / 2 + face.ly * h - (p.descent() + p.ascent()) / 2
        var cx = w / 2 + face.lx * w; var cy = h / 2 + face.ly * h
        // Where the letter's ink sits, so the hold mark can stay clear of it on narrow keys (cover screen, 12-07).
        val letter = if (label in ICONS) { val r = minOf(w, h) * 0.24f * 1.3f; RectF(cx - r, cy - r, cx + r, cy + r) }
        else { p.getTextBounds(label, 0, label.length, ink); val half = p.measureText(label) / 2
            RectF(lx - half + ink.left, ly + ink.top, lx - half + ink.right, ly + ink.bottom) }
        // The mark is placed by its own ink with left-aligned text, so its box is exactly where it is drawn.
        var mx = 0f; var my = 0f
        val mark = holdMark
        if (mark != null) {
            hintPaint.typeface = p.typeface
            hintPaint.textAlign = Paint.Align.LEFT
            hintPaint.textSize = p.textSize * 0.5f
            val gap = resources.displayMetrics.density * 7 // raven575 12-07: thin characters (1 ! , ;) still looked tight at 4 dp
            hintPaint.getTextBounds(mark, 0, mark.length, ink)
            // A long mark (".com") shrinks until it fits inside the key.
            val room = w - gap * 3
            if (ink.width() > room && ink.width() > 0) { hintPaint.textSize *= room / ink.width(); hintPaint.getTextBounds(mark, 0, mark.length, ink) }
            mx = face.hx * w - ink.exactCenterX()
            my = face.hy * h - ink.exactCenterY()
            fun box() = RectF(mx + ink.left - gap, my + ink.top - gap, mx + ink.right + gap, my + ink.bottom + gap)
            if (RectF.intersects(box(), letter)) {
                // Too close: the mark goes to the top right corner, kept inside the key.
                mx = (w - gap * 1.5f - ink.right).coerceAtLeast(gap - ink.left)
                my = gap * 1.5f - ink.top
                // Still touching (narrow cover-screen keys): the letter steps down and left, up to a fifth of the key.
                val b = box()
                if (RectF.intersects(b, letter)) {
                    val down = minOf(b.bottom - letter.top, h * 0.2f).coerceAtLeast(0f)
                    val left = minOf(letter.right - b.left, w * 0.12f).coerceAtLeast(0f)
                    ly += down; cy += down; lx -= left; cx -= left
                }
            }
        }
        if (label in ICONS) drawIcon(canvas, label, cx, cy, minOf(w, h) * 0.24f)
        else canvas.drawText(label, lx, ly, p)
        if (mark != null) {
            val x = mx; val y = my
            val darkKey = luminance(currentTextColor) > 0.5 // light writing = dark key
            val line = maxOf(1f, resources.displayMetrics.density * 0.75f)
            // The edge line first, nudged down (dark key) or up (light key), then the fill on top.
            hintPaint.color = if (darkKey) withAlpha(Color.WHITE, 0.22f) else withAlpha(Color.BLACK, 0.28f)
            canvas.drawText(mark, x, y + if (darkKey) line else -line, hintPaint)
            hintPaint.color = if (darkKey) mix(hintColor, Color.BLACK, 0.18f) else mix(hintColor, Color.WHITE, 0.18f)
            canvas.drawText(mark, x, y, hintPaint)
        }
    }

    // Bold drawn icons for ⇧ ↶ ⌫ ⏎ ⇥ (raven575, 12-07: the font's thin arrows were hard to read).
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val icon = Path()

    private fun drawIcon(canvas: Canvas, label: String, cx: Float, cy: Float, r: Float) {
        val ip = iconPaint
        ip.color = currentTextColor; ip.strokeWidth = r * 0.24f; ip.style = Paint.Style.STROKE
        val path = icon; path.reset()
        fun m(x: Float, y: Float) = path.moveTo(cx + x * r, cy + y * r)
        fun l(x: Float, y: Float) = path.lineTo(cx + x * r, cy + y * r)
        fun c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) =
            path.cubicTo(cx + x1 * r, cy + y1 * r, cx + x2 * r, cy + y2 * r, cx + x * r, cy + y * r)
        when (label) {
            "⇧", "⬆", "⇪" -> {
                val top = if (label == "⇪") -1.1f else -0.95f
                val foot = if (label == "⇪") 0.45f else 0.85f
                m(0f, top); l(0.95f, top + 1f); l(0.45f, top + 1f); l(0.45f, foot); l(-0.45f, foot); l(-0.45f, top + 1f); l(-0.95f, top + 1f); path.close()
                if (label != "⇧") { ip.style = Paint.Style.FILL_AND_STROKE }
                if (label == "⇪") { canvas.drawPath(path, ip); path.reset(); ip.style = Paint.Style.STROKE; m(-0.5f, 0.95f); l(0.5f, 0.95f) }
            }
            "↶", "↷" -> {
                val f = if (label == "↶") 1f else -1f
                m(-0.85f * f, -0.35f); l(0.15f * f, -0.35f); c(1f * f, -0.35f, 1f * f, 0.85f, 0.15f * f, 0.85f); l(-0.3f * f, 0.85f)
                m(-0.4f * f, -0.8f); l(-0.85f * f, -0.35f); l(-0.4f * f, 0.1f)
            }
            "⌫" -> {
                m(-1.1f, 0f); l(-0.5f, -0.75f); l(1.05f, -0.75f); l(1.05f, 0.75f); l(-0.5f, 0.75f); path.close()
                m(-0.05f, -0.3f); l(0.55f, 0.3f); m(-0.05f, 0.3f); l(0.55f, -0.3f)
            }
            "⏎" -> {
                m(0.85f, -0.8f); l(0.85f, 0.3f); l(-0.85f, 0.3f)
                m(-0.4f, -0.15f); l(-0.85f, 0.3f); l(-0.4f, 0.75f)
            }
            "🎙" -> {
                // A plain microphone: filled head, the cradle under it, a stand and a foot (raven575, 12-07).
                ip.style = Paint.Style.FILL
                canvas.drawRoundRect(cx - 0.38f * r, cy - 1.05f * r, cx + 0.38f * r, cy + 0.3f * r, 0.38f * r, 0.38f * r, ip)
                ip.style = Paint.Style.STROKE
                path.addArc(cx - 0.72f * r, cy - 0.75f * r, cx + 0.72f * r, cy + 0.65f * r, 0f, 180f)
                m(0f, 0.65f); l(0f, 1f); m(-0.42f, 1f); l(0.42f, 1f)
            }
            "⇥" -> {
                m(-0.95f, 0f); l(0.6f, 0f); m(0.15f, -0.45f); l(0.6f, 0f); l(0.15f, 0.45f)
                m(0.95f, -0.65f); l(0.95f, 0.65f)
            }
        }
        canvas.drawPath(path, ip)
    }

    private companion object { val ICONS = setOf("⇧", "⬆", "⇪", "↶", "↷", "⌫", "⏎", "⇥", "🎙") }

    private fun luminance(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
    private fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    private fun mix(a: Int, b: Int, t: Float) = Color.argb(
        Color.alpha(a),
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )
}
