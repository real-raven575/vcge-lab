package com.herdofhelpers.helperlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.herdofhelpers.helperlauncher.core.HoldLock
import kotlin.math.hypot

/**
 * The settings lock bar: the same hold-to-unlock as Helper Board's dial (see [HoldLock]). Press and hold anywhere
 * on the bar; a gold ring fills round the padlock in 0.25 s and it switches while your finger is still down, with
 * a buzz at the same moments as the dial. It owns the touch from the first moment, so the page cannot scroll away a hold.
 * Look is a first pass (raven575: "the animation can still use some work"); the function matches the dial.
 */
class LockHoldView(context: Context, private val lock: HoldLock, private val onSwitch: (Boolean) -> Unit) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val ring = RectF()
    private var tip: String? = null
    private var tipUntil = 0L
    private var switchedAt = 0L
    private var downX = 0f
    private var downY = 0f
    private val holdRun = Runnable {
        if (lock.due(SystemClock.uptimeMillis())) {
            switchedAt = SystemClock.uptimeMillis()
            buzz(if (lock.open) UNLOCKED else LOCKED)
            describe(); invalidate(); onSwitch(lock.open)
        }
    }

    init {
        isClickable = true; isFocusable = true
        minimumHeight = (64 * d).toInt()
        describe()
    }

    private fun label(): String = when {
        tip != null && SystemClock.uptimeMillis() < tipUntil -> tip!!
        lock.open -> "Unlocked: hold the lock to lock again"
        else -> "Locked: hold here to unlock"
    }

    private fun describe() {
        contentDescription = (if (lock.open) "Settings unlocked. " else "Settings locked. ") +
            label() + ". Screen readers: double-tap and hold."
    }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, w), resolveSize((64 * d).toInt(), h))

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val holding = lock.holding
        // bar body: red locked, green open, softer while a hold runs (dial colours)
        p.style = Paint.Style.FILL
        p.color = when {
            holding && !lock.open -> HOLD_UNLOCK
            holding && lock.open -> HOLD_LOCK
            lock.open -> OPEN_GREEN
            else -> LOCKED_RED
        }
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(box, 14 * d, 14 * d, p)
        // padlock cap on the left
        val r = height * 0.36f; val cx = height * 0.5f + 4 * d; val cy = height / 2f
        p.color = Color.rgb(0x1B, 0x23, 0x45); c.drawCircle(cx, cy, r, p)
        p.textAlign = Paint.Align.CENTER; p.textSize = r * 1.05f; p.color = Color.WHITE
        c.drawText(if (lock.open) "🔓" else "🔒", cx, cy + r * 0.38f, p)
        // gold ring fills while holding
        if (holding) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.color = GOLD
            ring.set(cx - r - 4 * d, cy - r - 4 * d, cx + r + 4 * d, cy + r + 4 * d)
            c.drawArc(ring, -90f, 360f * lock.progress(now), false, p)
            postInvalidateOnAnimation()
        }
        // switch flash
        val fa = now - switchedAt
        if (switchedAt > 0 && fa < 400) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = Color.WHITE; p.alpha = (255 * (1 - fa / 400f)).toInt()
            c.drawCircle(cx, cy, r + 24 * d * fa / 400f, p); p.alpha = 255; postInvalidateOnAnimation()
        }
        // words
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.textAlign = Paint.Align.LEFT; p.textSize = 17 * resources.displayMetrics.scaledDensity
        c.drawText(label(), cx + r + 16 * d, cy + p.textSize * 0.35f, p)
        if (tip != null && now < tipUntil) postInvalidateDelayed(tipUntil - now)
    }

    private fun showTip(s: String) { tip = s; tipUntil = SystemClock.uptimeMillis() + 1600; describe(); invalidate() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true) // own the touch at once, like the dial
                downX = e.x; downY = e.y
                lock.down(SystemClock.uptimeMillis()); buzz(HOLD)
                postDelayed(holdRun, lock.holdMs); invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                lock.move(hypot(e.x - downX, e.y - downY) / d)?.let { removeCallbacks(holdRun); showTip(it) }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(holdRun)
                lock.up()?.let { showTip(it) }
                parent?.requestDisallowInterceptTouchEvent(false); performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdRun); lock.cancel(); invalidate(); parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    // Screen readers: their long-press switches the lock.
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,
            if (lock.open) "Lock settings" else "Unlock settings"))
    }

    override fun performLongClick(): Boolean {
        lock.down(0); lock.due(lock.holdMs); switchedAt = SystemClock.uptimeMillis()
        describe(); invalidate(); onSwitch(lock.open); return true
    }

    override fun onDetachedFromWindow() { removeCallbacks(holdRun); super.onDetachedFromWindow() }

    // Buzz through the view's own haptics, so Helper Launcher needs no vibrate permission (its "What this app can see"
    // page stays at "asks for nothing else"). Same three moments as the dial: hold starts, unlocked, locked.
    private fun buzz(kind: Int) {
        val k = when (kind) {
            HOLD -> HapticFeedbackConstants.VIRTUAL_KEY
            UNLOCKED -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            else -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        }
        performHapticFeedback(k)
    }

    companion object {
        private const val HOLD = 0
        private const val UNLOCKED = 1
        private const val LOCKED = 2
        val GOLD = Color.rgb(0xE0, 0xB4, 0x3A)
        val LOCKED_RED = Color.rgb(0x6E, 0x3B, 0x3B)
        val HOLD_UNLOCK = Color.rgb(0x6E, 0x8A, 0x62)
        val HOLD_LOCK = Color.rgb(0xB8, 0x44, 0x3B)
        val OPEN_GREEN = Color.rgb(0x3E, 0x9A, 0x5A)
    }
}
