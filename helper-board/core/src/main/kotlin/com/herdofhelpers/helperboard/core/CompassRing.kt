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

    /**
     * One ring ("blade") of the fan, set in the layout editor (raven575 00:47 UTC 12-19): how many choices it holds,
     * how far out it starts (from the finger for the first ring, from the ring before for the others), how deep it
     * is, and its angles. [spacing] 0 = Auto: the choices spread over the top half, each slice at least [minWidth]
     * degrees wide. [centre] is the middle of the ring's spread; [first] is where the first (default) choice sits,
     * the rest go nearest to it first. Sizes in key units, angles in degrees (0 right, 90 up), for a left thumb.
     */
    data class FanRing(val count: Int = PER_RING, val gap: Float, val depth: Float, val spacing: Float = SPACING,
                       val centre: Float = 90f, val first: Float = 55f, val minWidth: Float = 24f) {
        /** Degrees between neighbouring choices in this ring. */
        fun step(): Float = min(360f / count.coerceAtLeast(1), if (spacing > 0f) spacing else
            if (count <= 1) 60f else min(60f, maxOf(minWidth, 140f / (count - 1))))  // never overlapping itself
        /** Angles of the choices in rank order (first choice first). */
        fun angles(): List<Float> {
            val sp = step()
            // Any angle, all the way round (raven575 05:52 UTC 12-19: turn a fan 360°).
            val spots = (0 until count).map { norm(centre + (it - (count - 1) / 2f) * sp) }
            return spots.sortedWith(compareBy({ angleDiff(it.toDouble(), first.toDouble()) }, { angleDiff(it.toDouble(), centre.toDouble()) }))
        }
    }

    /** The whole fan: its rings, nearest first. [DEFAULT] is the fan before 12-19 (5 + 5 + 5, 35° apart). */
    data class FanShape(val rings: List<FanRing>) {
        val total get() = rings.sumOf { it.count }
        fun encode(): String = rings.joinToString("|") { r ->
            listOf(r.count, r.gap, r.depth, r.spacing, r.centre, r.first, r.minWidth).joinToString(":")
        }
        companion object {
            val DEFAULT = FanShape(listOf(FanRing(gap = INNER, depth = RING1 - INNER),
                FanRing(gap = 0.06f, depth = RING_STEP - 0.06f), FanRing(gap = 0.06f, depth = RING_STEP - 0.06f)))
            /** Reads [encode]'s text; anything unreadable gives [DEFAULT]. Values are kept in sane ranges. */
            fun decode(text: String?): FanShape {
                if (text.isNullOrBlank()) return DEFAULT
                val rings = text.split("|").mapNotNull { part ->
                    val v = part.split(":").map { it.toFloatOrNull() ?: return@mapNotNull null }
                    if (v.size < 7) return@mapNotNull null
                    FanRing(v[0].toInt().coerceIn(1, MAX_PER_RING), v[1].coerceIn(0f, 3f), v[2].coerceIn(0.4f, 3f),
                        v[3].coerceIn(0f, 90f), norm(v[4]), norm(v[5]), v[6].coerceIn(8f, 60f))
                }.take(MAX_RINGS)
                return if (rings.isEmpty()) DEFAULT else FanShape(rings)
            }
        }
    }
    const val MAX_PER_RING = 9

    /** An angle in 0 until 360. */
    fun norm(a: Float): Float = ((a % 360f) + 360f) % 360f

    /**
     * Room the fan needs below the finger, in key units: a little ([INNER]) when every slice is in the top half,
     * else the whole reach (a fan turned down past the sides).
     */
    fun below(count: Int, shape: FanShape = FanShape.DEFAULT): Float =
        if (slots(count, false, shape).all { it.angle - it.half >= -1f && it.angle + it.half <= 181f }) INNER else outer(count, shape)

    data class Slot(val index: Int, val ring: Int, val angle: Int, val half: Float = SPACING / 2 - 1.5f)
    data class Ring(val inner: Float, val outer: Float)

    fun fits(count: Int, shape: FanShape = FanShape.DEFAULT) = count in 1..shape.total

    /** Which ring choice [i] goes in, and its rank inside that ring. */
    private fun place(i: Int, shape: FanShape): Pair<Int, Int> {
        var left = i
        shape.rings.forEachIndexed { r, ring -> if (left < ring.count) return r to left; left -= ring.count }
        return shape.rings.lastIndex to 0
    }

    fun slots(count: Int, rightThumb: Boolean = false, shape: FanShape = FanShape.DEFAULT): List<Slot> = (0 until count).map {
        val (r, k) = place(it, shape); val ring = shape.rings[r]
        val a = ring.angles()[k].toInt()
        Slot(it, r, if (rightThumb) norm(180f - a).toInt() else a, ring.step() / 2 - 1.5f)
    }

    fun rings(count: Int, shape: FanShape = FanShape.DEFAULT): List<Ring> {
        val used = if (count <= 0) 1 else place(count - 1, shape).first + 1
        var at = 0f
        return shape.rings.take(used).map { r -> val inner = at + r.gap; at = inner + r.depth; Ring(inner, at) }
    }

    /** Outer edge of the whole ring, in key units. */
    fun outer(count: Int, shape: FanShape = FanShape.DEFAULT) = rings(count, shape).last().outer

    /** How much to shrink the ring so it fits a frame of this size (key units), never more than 1. */
    fun scaleToFit(count: Int, frameW: Float, frameH: Float, shape: FanShape = FanShape.DEFAULT): Float {
        val r = outer(count, shape) + 0.1f
        return min(1f, min(frameW / 2f, frameH - INNER) / r)
    }

    /** Ring centre: the press point, slid inward just enough that the whole ring stays inside the frame. */
    fun centre(px: Float, py: Float, radius: Float, frameW: Float, frameH: Float, below: Float = INNER): Pair<Float, Float> {
        fun clamp(v: Float, lo: Float, hi: Float) = if (lo > hi) (lo + hi) / 2f else v.coerceIn(lo, hi)
        // Slots are all above the centre, so only a little room is needed below it.
        return clamp(px, radius, frameW - radius) to clamp(py, radius, frameH - below)
    }

    /** Which ring a point [dist] key units out (at [scale]) falls in, for picking a ring in the editor. */
    fun ringAt(count: Int, dist: Float, scale: Float = 1f, shape: FanShape = FanShape.DEFAULT): Int {
        val rs = rings(count, shape); var ring = 0
        for (r in 1 until rs.size) if (dist >= (rs[r].inner - 0.15f) * scale) ring = r
        return ring
    }

    /**
     * Which choice the finger points at: [dx], [dy] are how far it slid from where the ring opened, in key units at
     * the ring's [scale] (screen y down). Null inside the dead zone or when it points at an empty direction.
     */
    fun pick(count: Int, dx: Float, dy: Float, scale: Float = 1f, deadZone: Float = DEAD_ZONE, rightThumb: Boolean = false,
             shape: FanShape = FanShape.DEFAULT): Int? {
        if (count <= 0) return null
        val dist = hypot(dx, dy)
        if (dist < deadZone * scale) return null
        val ring = ringAt(count, dist, scale, shape)
        val angle = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
        val inRing = slots(count, rightThumb, shape).filter { it.ring == ring }
        val best = inRing.minByOrNull { angleDiff(angle, it.angle.toDouble()) } ?: return null
        // A slide well away from every filled direction (e.g. straight down when only 3 choices) picks nothing.
        return if (angleDiff(angle, best.angle.toDouble()) <= shape.rings[ring].step() / 2 + 25) best.index else null
    }

    fun angleDiff(a: Double, b: Double): Double {
        val d = abs(((a - b) % 360 + 360) % 360)
        return if (d > 180) 360 - d else d
    }
}
