package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.herdofhelpers.helperboard.core.FanKey
import com.herdofhelpers.helperboard.core.ThumbFan

/**
 * The one-thumb fan's frame (CRTV-0119). Each key is a normal key view, turned to sit on its band and cut to its
 * wedge, so taps, holds, swipe and the hold list all work as on the normal board. Which key a touch belongs to is
 * worked out here from the angle and distance to the thumb's pivot (not from the turned boxes, which overlap), with
 * the touch first moved [reachDp] outward, because thumbs land a little short. The whole press then goes to that key.
 * Views in [plain] (the corner buttons) get their touches the normal way.
 */
class FanFrame(context: Context) : FrameLayout(context) {
    var keys: List<FanKey> = emptyList()
    val views = HashMap<FanKey, View>()
    val plain = ArrayList<View>()
    var thumbX = 0f
    var thumbY = 0f
    var leftHand = false
    var reachDp = ThumbFan.REACH_SHIFT
    private val density = resources.displayMetrics.density
    private var target: View? = null
    private var normal = false

    /** Places a key's view on its band: a box around the wedge, turned so its long side points at the thumb. */
    fun place(k: FanKey, v: View, gapDp: Float = ThumbFan.GAP) {
        val d = density
        val r0 = (k.r0 + gapDp / 2) * d
        val r1 = (k.r1 - gapDp / 2) * d
        val hs = Math.toRadians((k.p1 - k.p0) / 2.0) - (gapDp / 2 * d) / r0
        val cos = Math.cos(hs).toFloat()
        val w = r1 - r0 * cos
        val h = 2 * r1 * Math.sin(hs).toFloat()
        val rc = (r1 + r0 * cos) / 2
        val a = Math.toRadians(k.pMid.toDouble())
        val cx = if (leftHand) thumbX + rc * Math.cos(a).toFloat() else thumbX - rc * Math.cos(a).toFloat()
        val cy = thumbY - rc * Math.sin(a).toFloat()
        addView(v, LayoutParams(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)))
        v.x = cx - w.toInt() / 2f; v.y = cy - h.toInt() / 2f
        v.rotation = if (leftHand) 180f - k.pMid else k.pMid
        // The wedge in the key's own box: the pivot sits straight out along +x, the key spans ±hs around −x from it.
        val px = w.toInt() / 2f + rc; val py = h.toInt() / 2f
        val deg = Math.toDegrees(hs).toFloat()
        (v as? KeyText)?.wedge = Path().apply {
            arcTo(RectF(px - r1, py - r1, px + r1, py + r1), 180f - deg, 2 * deg, true)
            arcTo(RectF(px - r0, py - r0, px + r0, py + r0), 180f + deg, -2 * deg)
            close()
        }
        views[k] = v
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            target = null
            normal = plain.any { it.visibility == View.VISIBLE && e.x >= it.x && e.x < it.x + it.width && e.y >= it.y && e.y < it.y + it.height }
            if (!normal) {
                val out = (if (leftHand) e.x - thumbX else thumbX - e.x) / density
                val up = (thumbY - e.y) / density
                target = ThumbFan.hit(keys, out, up, reachDp)?.let { views[it] }
                if (target == null) normal = true
            }
        }
        if (normal) return super.dispatchTouchEvent(e)
        val t = target ?: return false
        val ev = MotionEvent.obtain(e)
        ev.offsetLocation(scrollX - t.left.toFloat(), scrollY - t.top.toFloat())
        val m = t.matrix
        if (!m.isIdentity) { val inv = Matrix(); m.invert(inv); ev.transform(inv) }
        t.dispatchTouchEvent(ev)
        ev.recycle()
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) target = null
        return true
    }
}
