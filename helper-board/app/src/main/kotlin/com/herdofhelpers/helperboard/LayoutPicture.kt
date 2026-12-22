package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.herdofhelpers.helperboard.core.HerdPalette
import com.herdofhelpers.helperboard.core.Key
import com.herdofhelpers.helperboard.core.Layouts
import com.herdofhelpers.helperboard.core.LayoutStyle
import com.herdofhelpers.helperboard.core.Mode
import com.herdofhelpers.helperboard.core.ThumbFan
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin

/**
 * A drawn picture of a keyboard layout for Settings (raven575 02:35 UTC 12-16: every type of keyboard gets a picture,
 * per screen). Draws the real keys of the layout: plain rows, Arc's curve, Split's tilted halves, or the one-thumb fan
 * turned, sized and moved as set. [sideways] draws a screen on its side. Redraws when any value changes.
 */
class LayoutPicture(context: Context, private val pal: HerdPalette, private val prefs: Prefs) : View(context) {
    var style = LayoutStyle.COMPACT; set(v) { field = v; invalidate() }
    var sideways = false; set(v) { field = v; requestLayout(); invalidate() }
    var wide = false; set(v) { field = v; invalidate() }
    /** Small card pictures skip the letters' writing when keys get too small to read. */
    var picked = false; set(v) { field = v; invalidate() }
    /** Layer Wings preview: 0 = letters, 1 = ◆ held (number pad), 2 = ◇ held (arrows). */
    var wingShow = 0; set(v) { field = v; invalidate() }
    /** An own (Layout Lab) design's rows, drawn instead of the style's rows; gaps kept, tall keys drawn one row high. */
    var labRows: List<List<Key>>? = null; set(v) { field = v; invalidate() }
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * if (sideways) 0.5f else 0.62f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        edge.color = if (picked) pal.accent else pal.border; edge.strokeWidth = (if (picked) 3f else 1f) * d
        fill.color = pal.bg
        val frame = RectF(edge.strokeWidth, edge.strokeWidth, w - edge.strokeWidth, h - edge.strokeWidth)
        c.drawRoundRect(frame, 8 * d, 8 * d, fill)
        c.save(); c.clipRect(frame)
        when {
            style.isThumb && sideways -> fan(c, frame, style == LayoutStyle.THUMB_LEFT)
            style == LayoutStyle.SPLIT && wide -> split(c, frame)
            else -> rows(c, frame, style == LayoutStyle.ARC)
        }
        c.restore()
        c.drawRoundRect(frame, 8 * d, 8 * d, edge)
    }

    private fun keyBox(c: Canvas, k: Key?, cx: Float, cy: Float, kw: Float, kh: Float, turn: Float, upright: Boolean = true) {
        c.save(); c.rotate(turn, cx, cy)
        fill.color = if (k == null) pal.surface else if (k.kind == com.herdofhelpers.helperboard.core.KeyKind.CHAR) pal.surface else pal.soft
        c.drawRoundRect(RectF(cx - kw / 2 + 0.8f * d, cy - kh / 2 + 0.8f * d, cx + kw / 2 - 0.8f * d, cy + kh / 2 - 0.8f * d), 2.5f * d, 2.5f * d, fill)
        if (k != null && kh > 9 * d && kw > 7 * d) {
            if (upright) c.rotate(-turn, cx, cy)
            ink.color = pal.text; ink.textSize = minOf(kh * 0.55f, kw * 0.8f, 16 * d)
            val label = if (k.label == "space") "␣" else k.label.take(3)
            c.drawText(label, cx, cy + ink.textSize * 0.35f, ink)
        }
        c.restore()
    }

    private fun letterRows(st: LayoutStyle) = Layouts.forMode(Mode.ABC, prefs.numberStyle, myRow = prefs.myRow(), multi = prefs.multiKeyItems, style = st,
        spanish = prefs.language.startsWith("es"))

    private fun rows(c: Canvas, f: RectF, arc: Boolean) {
        val st = if (style.isThumb || style == LayoutStyle.SPLIT) LayoutStyle.COMPACT else style
        val rs = labRows ?: letterRows(st)
        // Sideways, the keyboard fills the lower part of a screen on its side; upright, the whole picture.
        val top = if (sideways) f.top + f.height() * 0.35f else f.top + 4 * d
        val rowH = (f.bottom - 4 * d - top) / rs.size
        val bend = if (arc) rowH * 0.5f else 0f
        rs.forEachIndexed { i, row ->
            val total = row.sumOf { (it.weight + it.gap).toDouble() }.toFloat().coerceAtLeast(1f)
            var x = f.left + 4 * d
            val unit = (f.width() - 8 * d) / total
            for (k in row) {
                x += unit * k.gap
                val kw = unit * k.weight; val cx = x + kw / 2
                val t = (cx - f.centerX()) / (f.width() / 2)
                val cy = top + rowH * (i + 0.5f) + bend * t * t
                val turn = if (arc) Math.toDegrees(atan((2.0 * bend * t) / (f.width() / 2))).toFloat() else 0f
                keyBox(c, k, cx, cy, kw, rowH, turn)
                x += kw
            }
        }
        if (style == LayoutStyle.WINGS && wingShow != 0) {
            // The wing over the letter rows (all rows but the bottom one), from its own side.
            val keys = if (wingShow == 1) Layouts.wingPad() else Layouts.wingNav()
            val areaW = (f.width() - 8 * d) * prefs.wingWidthPct / 100f
            val left = if (wingShow == 1) f.right - 4 * d - areaW else f.left + 4 * d
            val areaH = rowH * 3; val areaTop = top + rowH * (rs.size - 4)
            fill.color = pal.bg; fill.alpha = if (prefs.wingFade) 190 else 255
            c.drawRect(left, areaTop, left + areaW, areaTop + areaH, fill); fill.alpha = 255
            val h = areaH / keys.size
            keys.forEachIndexed { i, row ->
                val total = row.sumOf { (it.weight + it.gap).toDouble() }.toFloat()
                var x = left; val unit = areaW / total
                for (k in row) { x += unit * k.gap; keyBox(c, k, x + unit * k.weight / 2, areaTop + h * (i + 0.5f), unit * k.weight, h, 0f); x += unit * k.weight }
            }
        }
    }

    private fun split(c: Canvas, f: RectF) {
        val (l, r) = Layouts.split(prefs.numberStyle, prefs.multiKeyItems, prefs.language.startsWith("es"))
        val tilt = prefs.splitTiltDeg.toFloat()
        val halfW = f.width() * 0.42f
        val top = if (sideways) f.top + f.height() * 0.35f else f.top + 4 * d
        val base = f.bottom - 4 * d - halfW * sin(Math.toRadians(Math.abs(tilt).toDouble())).toFloat()
        val rowH = (base - top) / l.size
        fun half(rows: List<List<Key>>, x0: Float, turn: Float, px: Float) {
            c.save(); c.rotate(turn, px, base)
            rows.forEachIndexed { i, row ->
                val total = row.sumOf { it.weight.toDouble() }.toFloat()
                var x = x0; val unit = halfW / total
                for (k in row) { keyBox(c, k, x + unit * k.weight / 2, top + rowH * (i + 0.5f), unit * k.weight, rowH, 0f); x += unit * k.weight }
            }
            c.restore()
        }
        half(l, f.left + 4 * d, tilt, f.left + 4 * d)
        half(r, f.right - 4 * d - halfW, -tilt, f.right - 4 * d)
    }

    private fun fan(c: Canvas, f: RectF, left: Boolean) {
        val s = f.height() / ThumbFan.MODEL_HEIGHT
        val keys = ThumbFan.keys(ThumbFan.MODEL_HEIGHT, left, prefs.language.startsWith("es"), prefs.multiKeyItems,
            prefs.thumbTurnDeg.toFloat(), prefs.thumbSizePct / 100f)
        val side = (ThumbFan.PIVOT_SIDE + prefs.thumbMoveXDp) * s
        val px = if (left) f.left + side else f.right - side
        val py = f.bottom - (ThumbFan.PIVOT_BOTTOM + prefs.thumbMoveYDp) * s
        val upright = prefs.fanLettersUpright
        for (k in keys) {
            val r0 = k.r0 * s; val r1 = k.r1 * s
            // Angles go up from the open side: toward the middle of the screen, away from the thumb's edge.
            fun ang(a: Float) = if (left) -a else 180f + a
            val path = Path().apply {
                val a0 = ang(k.p0); val a1 = ang(k.p1)
                arcTo(RectF(px - r1, py - r1, px + r1, py + r1), a0, a1 - a0, true)
                arcTo(RectF(px - r0, py - r0, px + r0, py + r0), a1, a0 - a1)
                close()
            }
            fill.color = if (k.key == null) pal.soft else pal.surface
            c.drawPath(path, fill)
            edge.color = pal.bg; edge.strokeWidth = 1.2f * d; c.drawPath(path, edge)
            val key = k.key ?: continue
            val a = Math.toRadians(ang(k.pMid).toDouble())
            val cx = px + k.rMid * s * cos(a).toFloat(); val cy = py + k.rMid * s * sin(a).toFloat()
            ink.color = pal.text; ink.textSize = minOf((r1 - r0) * 0.5f, 15 * d)
            c.save()
            if (!upright) c.rotate(if (left) -k.pMid else k.pMid, cx, cy)
            c.drawText(if (key.label == "space") "␣" else key.label.take(3), cx, cy + ink.textSize * 0.35f, ink)
            c.restore()
        }
        edge.color = if (picked) pal.accent else pal.border; edge.strokeWidth = (if (picked) 3f else 1f) * d
    }
}
