package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * The recording 🎙 key, floating over other apps while the keyboard is hidden (raven575 12-11: "you know you're
 * still recording"). Drag it anywhere (the spot is remembered); tap it to stop. Needs "Display over other apps";
 * without it the take still records, with the notification's Stop button.
 */
class FloatingRecorder(private val ctx: Context, private val prefs: Prefs, private val onStop: () -> Unit) {
    private var view: KeyText? = null
    private val wm get() = ctx.getSystemService(WindowManager::class.java)

    val showing get() = view != null

    fun show(recSince: Long, dark: Boolean, fill: Int, ink: Int) {
        if (view != null || !allowed(ctx)) return
        val size = SIZES[prefs.floatingRecorder.coerceIn(1, SIZES.size) - 1]
        val d = ctx.resources.displayMetrics.density
        val lp = WindowManager.LayoutParams(
            (size.first * d).toInt(), (size.second * d).toInt(),
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val dm = ctx.resources.displayMetrics
            x = if (prefs.floatX >= 0) prefs.floatX else (16 * d).toInt()
            y = if (prefs.floatY >= 0) prefs.floatY else dm.heightPixels - height - (120 * d).toInt()
        }
        val v = KeyText(ctx).apply {
            micKey = true; this.recSince = recSince; recDark = dark; readyFill = fill; readyInk = ink
            contentDescription = "Recording. Tap to stop."
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (moved || Math.hypot(dx.toDouble(), dy.toDouble()) > 10 * d) {
                        moved = true; lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(v, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> if (moved) { prefs.floatX = lp.x; prefs.floatY = lp.y } else onStop()
            }
            true
        }
        if (runCatching { wm.addView(v, lp) }.isSuccess) view = v
    }

    fun hide() {
        val v = view ?: return
        view = null
        runCatching { wm.removeView(v) }
    }

    companion object {
        /** Small square, the keyboard-size key, and the big one (dp). */
        val SIZES = listOf(56 to 56, 112 to 52, 176 to 80)

        fun allowed(c: Context) = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c)
    }
}
