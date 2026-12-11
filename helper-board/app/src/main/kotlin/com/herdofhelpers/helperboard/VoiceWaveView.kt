package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.herdofhelpers.helperboard.core.VoiceWave

/**
 * The live voice meter above the keys while recording (raven575 12-11, replacing the flowing wave of 11-23: "it really
 * gives you an accurate live feedback ... not just theater"). One thin line per 30 ms of sound, newest at the right,
 * drifting left over about 4 seconds. Each line's height is the real loudness on a fixed scale (core VoiceWave.meter),
 * not stretched or smoothed, so a pause drops to the room's level and background noise shows. A faint dashed line
 * marks the room's quiet floor. It redraws every screen frame while it is on screen.
 */
class VoiceWaveView(context: Context, private val source: () -> VoiceWave?) : View(context) {
    var color: Int = 0xFF7FD4C8.toInt()
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val floorLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val density = context.resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val wave = source() ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val pitch = 3.5f * density                       // a line every 3.5 dp
        val n = maxOf(16, (w / pitch).toInt()).coerceAtMost(200)
        val m = wave.meter(n)
        val mid = h / 2
        val minHalf = 0.8f * density                     // silence is a dot, never nothing
        val maxHalf = h / 2 - 2 * density
        bar.strokeWidth = 2f * density; bar.color = color
        for (i in 0 until n) {
            val x = w - (n - 1 - i) * pitch - pitch / 2
            if (x < 0) continue
            val half = minHalf + m[i] * (maxHalf - minHalf)
            bar.alpha = (90 + 165 * i / (n - 1).coerceAtLeast(1))   // older sound a little fainter
            canvas.drawLine(x, mid - half, x, mid + half, bar)
        }
        // the room's quiet floor, so you can see how loud it is around you
        val f = minHalf + wave.floorHeight * (maxHalf - minHalf)
        floorLine.color = color; floorLine.alpha = 110; floorLine.strokeWidth = 1f * density
        floorLine.pathEffect = android.graphics.DashPathEffect(floatArrayOf(3 * density, 4 * density), 0f)
        canvas.drawLine(0f, mid - f, w, mid - f, floorLine); canvas.drawLine(0f, mid + f, w, mid + f, floorLine)
        postInvalidateOnAnimation()
    }
}
