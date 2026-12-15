package com.herdofhelpers.helperboard.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min

/**
 * raven575 12-15: the open fan must never be hidden by the thumb, so every slot sits in the upper half (5 per ring,
 * 35° apart: up, up-right, up-left, right-ish, left-ish); sliding down picks nothing.
 *
 * Hold a key and its choices fan out as a compass ring (Creative's option B, HQ-0509; raven575 picked it 03:05 UTC
 * 12-14). Every key uses the same 8 directions in the same order, so a choice's rank always sits the same way:
 * 1st straight up, 2nd up-right, 3rd up-left, then right, left, down-right, down-left, down. Past 8, a second ring of
 * 8 sits further out. You pick by the direction you slide (like a game stick); lifting inside the dead zone cancels.
 *
 * Sizes are in "key units" (one key height). Angles are degrees, 0 = right, 90 = up (screen y grows down).
 */
object CompassRing {
    /** Rank order of the 8 compass directions. */
    /**
     * Rank order for a LEFT thumb: the default (first) choice opens up and to the right, toward the middle of the
     * keyboard, never on the thumb's own side (raven575 12-15). A right thumb gets the mirror image.
     */
    val SLOTS = intArrayOf(55, 90, 20, 125, 160)
    const val PER_RING = 5
    /** Degrees between neighbouring slots. */
    const val SPACING = 35f
    /** Most rings drawn; longer lists use the grid instead. */
    const val MAX_RINGS = 3

    const val DEAD_ZONE = 0.3f
    const val INNER = 0.42f
    const val RING1 = 1.8f
    const val RING_STEP = 1.05f

    data class Slot(val index: Int, val ring: Int, val angle: Int)
    data class Ring(val inner: Float, val outer: Float)

    fun fits(count: Int) = count in 1..PER_RING * MAX_RINGS

    fun slots(count: Int, rightThumb: Boolean = false): List<Slot> = (0 until count).map {
        val a = SLOTS[it % PER_RING]; Slot(it, it / PER_RING, if (rightThumb) 180 - a else a)
    }

    fun rings(count: Int): List<Ring> {
        val n = ceil(count / PER_RING.toDouble()).toInt().coerceAtLeast(1)
        return (0 until n).map { r -> if (r == 0) Ring(INNER, RING1) else Ring(RING1 + 0.06f + (r - 1) * RING_STEP, RING1 + r * RING_STEP) }
    }

    /** Outer edge of the whole ring, in key units. */
    fun outer(count: Int) = rings(count).last().outer

    /** How much to shrink the ring so it fits a frame of this size (key units), never more than 1. */
    fun scaleToFit(count: Int, frameW: Float, frameH: Float): Float {
        val r = outer(count) + 0.1f
        return min(1f, min(frameW / 2f, frameH - INNER) / r)
    }

    /** Ring centre: the press point, slid inward just enough that the whole ring stays inside the frame. */
    fun centre(px: Float, py: Float, radius: Float, frameW: Float, frameH: Float, below: Float = INNER): Pair<Float, Float> {
        fun clamp(v: Float, lo: Float, hi: Float) = if (lo > hi) (lo + hi) / 2f else v.coerceIn(lo, hi)
        // Slots are all above the centre, so only a little room is needed below it.
        return clamp(px, radius, frameW - radius) to clamp(py, radius, frameH - below)
    }

    /**
     * Which choice the finger points at: [dx], [dy] are how far it slid from where the ring opened, in key units at
     * the ring's [scale] (screen y down). Null inside the dead zone or when it points at an empty direction.
     */
    fun pick(count: Int, dx: Float, dy: Float, scale: Float = 1f, deadZone: Float = DEAD_ZONE, rightThumb: Boolean = false): Int? {
        if (count <= 0) return null
        val dist = hypot(dx, dy)
        if (dist < deadZone * scale) return null
        val rs = rings(count)
        var ring = 0
        for (r in 1 until rs.size) if (dist >= (rs[r].inner - 0.15f) * scale) ring = r
        val angle = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
        val inRing = slots(count, rightThumb).filter { it.ring == ring }
        val best = inRing.minByOrNull { angleDiff(angle, it.angle.toDouble()) } ?: return null
        // A slide well away from every filled direction (e.g. straight down when only 3 choices) picks nothing.
        return if (angleDiff(angle, best.angle.toDouble()) <= SPACING / 2 + 25) best.index else null
    }

    fun angleDiff(a: Double, b: Double): Double {
        val d = abs(((a - b) % 360 + 360) % 360)
        return if (d > 180) 360 - d else d
    }
}
