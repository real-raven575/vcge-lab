package com.herdofhelpers.helperboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View

/**
 * Settings' live preview of the 🎙 key (raven575 12-10: every look setting shows what it changes while you change it).
 * Plays ready → start → recording → stop on a loop, on a normal key and a wide key, from the numbers in [RecLook], so
 * every slider shows on the next frame. [speed] runs it faster (the minute change comes round sooner).
 */
class RecPreviewView(context: Context) : View(context) {
    var dark = true
    var speed = 1.0
    var readyFill = 0
    var readyInk = 0
    var bg = Color.BLACK
    var label = Color.WHITE
    /** Seconds of recording shown per loop: long enough to see the first minute turn over. */
    private val recordS = 66.0
    private var sim = 0.0
    private var last = 0L
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) {
        val d = resources.displayMetrics.density
        setMeasuredDimension(resolveSize((260 * d).toInt(), w), (92 * d).toInt())
    }

    override fun onDraw(cv: Canvas) {
        val d = resources.displayMetrics.density
        val now = SystemClock.uptimeMillis()
        if (last > 0) sim += (now - last) / 1000.0 * speed
        last = now
        val ready = 1.5; val start = RecKeyLook.startTotal().toDouble(); val stop = RecKeyLook.stopTotal().toDouble()
        val loop = ready + start + recordS + stop
        val u = sim % loop
        cv.drawColor(bg)
        val h = 42 * d; val top = 8 * d
        val phase: String
        fun key(x: Float, w: Float) {
            cv.save(); cv.translate(x, top)
            when {
                u < ready -> { RecKeyLook.drawReady(cv, w, h, d, readyFill, readyInk) }
                u < ready + start -> RecKeyLook.drawStart(cv, w, h, u - ready, dark, d, readyFill, readyInk)
                u < ready + start + recordS -> RecKeyLook.draw(cv, w, h, u - ready - start, dark, d, still = false)
                else -> RecKeyLook.drawStop(cv, w, h, recordS, u - ready - start - recordS, dark, d, readyFill, readyInk)
            }
            cv.restore()
        }
        key(8 * d, 48 * d)
        key(72 * d, 96 * d)
        phase = when {
            u < ready -> "Ready"
            u < ready + start -> "Start"
            u < ready + start + recordS -> {
                val t = (u - ready - start).toInt(); "Recording " + "%d:%02d".format(t / 60, t % 60)
            }
            else -> "Stop"
        }
        text.color = label; text.textSize = 13 * d
        cv.drawText(phase + if (speed != 1.0) "  (${fmt(speed)}× speed)" else "", 8 * d, top + h + 22 * d, text)
        postInvalidateOnAnimation()
    }

    private fun fmt(v: Double) = if (v < 1) "¼" else v.toInt().toString()
}
