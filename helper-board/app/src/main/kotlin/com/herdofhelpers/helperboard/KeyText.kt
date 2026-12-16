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
    /** Fan keys: writing stays level on screen as the key turns (Settings, Fan letters). */
    var keepUpright = true

    /** Layout Lab L-shaped key: its outline, and the cut-away corner, where touches go to the key underneath. */
    var shape: Path? = null
    var notch: RectF? = null

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && notch?.contains(e.x, e.y) == true) return false
        return super.dispatchTouchEvent(e)
    }

    /** 🎙 while recording: when it began (uptime ms), 0 = not recording. The key then draws [RecKeyLook] instead. */
    var recSince = 0L
    var recDark = true
    /** 🎙 just stopped: when (uptime ms) and the time it showed, for the stop animation. */
    var recStopAt = 0L
    var recStopT = 0.0
    /** The 🎙 key draws Creative's mic instead of the 🎙 letter, in [readyInk] on [readyFill] (HQ-0478 v7). */
    var micKey = false
    var readyFill = 0
    var readyInk = 0
    /** Settings' live preview: draws as if recording for this many seconds (negative = not previewing). */
    var previewT = -1.0

    override fun draw(canvas: Canvas) {
        if (micKey && (recSince > 0L || previewT >= 0 || stopping())) { drawRecording(canvas); return }
        val w = wedge ?: shape ?: return super.draw(canvas)
        canvas.save(); canvas.clipPath(w); super.draw(canvas); canvas.restore()
    }

    private fun stopping() = recStopAt > 0L && recSince == 0L && android.animation.ValueAnimator.areAnimatorsEnabled() &&
        (android.os.SystemClock.uptimeMillis() - recStopAt) / 1000.0 < RecKeyLook.stopTotal()

    private fun drawRecording(canvas: Canvas) {
        val still = !android.animation.ValueAnimator.areAnimatorsEnabled()
        val clip = wedge ?: shape
        if (clip != null) { canvas.save(); canvas.clipPath(clip) }
        val now = android.os.SystemClock.uptimeMillis()
        val w = width.toFloat(); val h = height.toFloat(); val d = resources.displayMetrics.density
        when {
            previewT >= 0 -> RecKeyLook.draw(canvas, w, h, previewT, recDark, d, still)
            recSince > 0L -> {
                val t = (now - recSince).coerceAtLeast(0L) / 1000.0
                // Reduced motion: no start or stop animation (Creative's guide).
                if (!still && t < RecKeyLook.startTotal()) RecKeyLook.drawStart(canvas, w, h, t, recDark, d, readyFill, readyInk)
                else RecKeyLook.draw(canvas, w, h, t, recDark, d, still)
            }
            else -> if (!still) RecKeyLook.drawStop(canvas, w, h, recStopT, (now - recStopAt) / 1000.0, recDark, d, readyFill, readyInk)
        }
        if (clip != null) canvas.restore()
        // About 30 frames a second while it moves; once a second with animations off (the minutes still count).
        if (previewT < 0) postInvalidateDelayed(if (still) 1000L else 33L)
    }

    override fun onDraw(canvas: Canvas) {
        if (micKey) { RecKeyLook.drawReadyMic(canvas, width.toFloat(), height.toFloat(), readyInk); return }
        // A turned fan key keeps its writing upright on screen.
        if (wedge != null && rotation != 0f) {
            // Upright: level on screen. Else the writing turns with the key, but never past a quarter turn (never upside down).
            var turn = ((rotation % 360f) + 540f) % 360f - 180f
            if (turn > 90f) turn -= 180f else if (turn < -90f) turn += 180f
            canvas.save(); canvas.rotate(-rotation + (if (keepUpright) 0f else turn), width / 2f, height / 2f); drawFace(canvas); canvas.restore()
        }
        else drawFace(canvas)
    }

    private fun drawFace(canvas: Canvas) {
        val p = paint
        p.color = currentTextColor
        p.textAlign = Paint.Align.CENTER
        val w = width.toFloat(); val h = height.toFloat()
        val label = text.toString()
        // The letter always sits in the same spot on every key, never moved for its hold mark (raven575 16:22 UTC 12-07:
        // letters stepping aside looked off centre and uneven).
        val lx = w / 2 + face.lx * w; val ly = h / 2 + face.ly * h - (p.descent() + p.ascent()) / 2
        var cx = w / 2 + face.lx * w; var cy = h / 2 + face.ly * h
        // An L-shaped key (⏎) draws its icon in the corner of the L, where the upright meets the foot, not in the cut.
        // The arrow's down stroke runs down the middle of the upright and its foot along the middle of the foot, so
        // it sits in the bend (raven575 12-09: "more centered into the corner").
        val armR = notch?.let { minOf(w - it.width(), h - it.height()) * 0.24f } ?: 0f
        notch?.let { n ->
            if (label in ICONS) {
                cx = if (n.left <= 0.5f) (n.right + w) / 2 else n.left / 2
                cy = if (n.top <= 0.5f) (n.bottom + h) / 2 else n.top / 2
                if (label == "⏎" && n.left <= 0.5f && n.top <= 0.5f) {
                    // raven575 12-09 (build 94): arrow another 8-12 px up.
                    cx -= 0.85f * armR; cy -= 0.3f * armR + 4f * resources.displayMetrics.density
                }
            }
        }
        val letter = if (label in ICONS) { val r = minOf(w, h) * 0.24f * 1.3f; RectF(cx - r, cy - r, cx + r, cy + r) }
        else { p.getTextBounds(label, 0, label.length, ink); val half = p.measureText(label) / 2
            RectF(lx - half + ink.left, ly + ink.top, lx - half + ink.right, ly + ink.bottom) }
        // The hold mark always sits in the top right corner, the same on every key, placed by its own ink.
        var mx = 0f; var my = 0f
        val mark = holdMark
        if (mark != null) {
            hintPaint.typeface = p.typeface
            hintPaint.textAlign = Paint.Align.LEFT
            val d = resources.displayMetrics.density
            val inset = d * 5; val gap = d * 3
            var size = p.textSize * 0.5f
            val smallest = p.textSize * 0.3f
            while (true) {
                hintPaint.textSize = size
                hintPaint.getTextBounds(mark, 0, mark.length, ink)
                mx = (w - inset - ink.right).coerceAtLeast(inset - ink.left)
                my = inset - ink.top
                val box = RectF(mx + ink.left - gap, my + ink.top - gap, mx + ink.right + gap, my + ink.bottom + gap)
                // Too wide for the key, or touching the letter (narrow cover-screen keys): a smaller mark, not a moved letter.
                val fits = ink.width() <= w - inset * 2 && !RectF.intersects(box, letter)
                if (fits || size <= smallest) break
                size = maxOf(smallest, size * 0.9f)
            }
        }
        // An L key's icon is sized to the L's arms, not the whole box, so it fits in the corner.
        val iconR = notch?.let { minOf(w - it.width(), h - it.height()) * 0.24f } ?: (minOf(w, h) * 0.24f)
        // ⌫ a third smaller and a few shades softer (raven575 12-09: "really aggressive", "stark").
        if (label in ICONS) drawIcon(canvas, label, cx, cy, if (label == "⌫") iconR * 0.67f else iconR)
        else if ('\n' in label) {
            // A two-line label (the 123 page's math key): lines stacked round the key's middle.
            val lines = label.split('\n'); val step = p.fontSpacing
            lines.forEachIndexed { i, t -> canvas.drawText(t, lx, ly + (i - (lines.size - 1) / 2f) * step, p) }
        }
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
        ip.color = if (label == "⌫") (currentTextColor and 0x00FFFFFF) or (0xB8 shl 24) else currentTextColor; ip.strokeWidth = r * (if (label == "⏎") 0.3f else 0.24f); ip.style = Paint.Style.STROKE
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
