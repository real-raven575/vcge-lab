package com.herdofhelpers.helperboard.core

import kotlin.math.asin
import kotlin.math.sin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * The one-thumb sideways board, "Thumb Fan" (Creative CRTV-0119, 12-05; raven575 chose "Both now" 16:03 UTC 12-05).
 *
 * The keys wrap around the thumb in bands, like a quarter of a dartboard, and each QWERTY row is one band, so the
 * order is the same as always. All sizes are in dp, measured from the thumb's pivot (the board's lower outside corner):
 * a key spans radius [r0, r1) and angle [p0, p1) in degrees, 0 = flat toward the open side, 90 = straight up.
 *
 * Left hand: the letters still read q to p left to right (so each band's letters run the other way round the fan),
 * while ⌫ ⏎ ⇧ space stay where the thumb finds them. A [FanKey] with [FanKey.slot] >= 0 is a suggestion place.
 */
data class FanKey(val key: Key?, val ring: Int, val r0: Float, val r1: Float, val p0: Float, val p1: Float, val slot: Int = -1) {
    val rMid get() = (r0 + r1) / 2
    val pMid get() = (p0 + p1) / 2
}

object ThumbFan {
    /** Creative's model: a sideways cover screen 330 dp tall. Other heights scale every ring. */
    const val MODEL_HEIGHT = 330f
    const val PIVOT_SIDE = 4f
    const val PIVOT_BOTTOM = 18f
    const val STRIP_WIDTH = 456f
    const val GAP = 2.5f
    /** Thumbs land a little short and toward the palm: every touch is moved this far outward first (≈1.5 mm). */
    const val REACH_SHIFT = 9.5f
    private const val MAX_ANGLE = 88f
    /** How far the fan may turn up or down, in degrees, and how small or big it may be. */
    const val TURN_MAX = 45f
    const val SIZE_MIN = 0.7f
    const val SIZE_MAX = 1.4f
    private const val SUGGEST_ANGLE = 52f

    private class Ring(val r0: Float, val r1: Float, val keys: List<Pair<Key?, Float>>)

    private fun letters(s: String) = s.map { Key(it.toString()) to 1f }

    private fun rings(spanish: Boolean, multi: List<String>) = listOf(
        Ring(92f, 156f, listOf(
            Key("123", kind = KeyKind.MODE_NUMBERS) to 1.25f, Layouts.multiKey(multi) to 1f,
            Key("space", " ", kind = KeyKind.SPACE) to 3.4f, Key(",") to 0.9f, Key(".") to 0.9f)),
        Ring(160f, 222f, listOf(Key("⇧", kind = KeyKind.SHIFT) to 1.5f) + letters("zxcvbnm") +
            (Key("⏎", kind = KeyKind.ENTER) to 1.9f)),
        Ring(226f, 288f, letters(if (spanish) "asdfghjklñ" else "asdfghjkl") + (Key("⌫", kind = KeyKind.BACKSPACE) to 1.6f)),
        Ring(292f, 354f, letters("qwertyuiop")),
        Ring(358f, 404f, listOf(null to 1f, null to 1f, null to 1f)),
    )

    /** How much the rings grow or shrink for a board [heightDp] tall (Creative drew 330 dp). */
    fun scale(heightDp: Float): Float = ((heightDp - PIVOT_BOTTOM - 4f) / (MODEL_HEIGHT - PIVOT_BOTTOM - 4f)).coerceIn(0.6f, 1.4f)

    /** The strip's width for a board [heightDp] tall. */
    fun stripWidth(heightDp: Float): Float = STRIP_WIDTH * scale(heightDp)

    /**
     * Every key of the fan for a board [heightDp] tall. [left] = the left-hand board (letters keep reading q to p left
     * to right). Suggestion places come last, best one (slot 0) lowest, nearest the thumb's natural sweep.
     * [turnDeg] turns the whole fan round the thumb, keys keep their size (raven575 02:35 UTC 12-16: "without making it
     * smaller"); up is positive. [size] grows or shrinks every band (1 = Creative's size for this height).
     */
    fun keys(heightDp: Float = MODEL_HEIGHT, left: Boolean = false, spanish: Boolean = false,
             multi: List<String> = Layouts.DEFAULT_MULTI, turnDeg: Float = 0f, size: Float = 1f): List<FanKey> {
        val s = scale(heightDp) * size.coerceIn(SIZE_MIN, SIZE_MAX)
        val fit = scale(heightDp)
        val pivotY = heightDp - PIVOT_BOTTOM
        val out = ArrayList<FanKey>()
        rings(spanish, multi).forEachIndexed { ri, ring ->
            var ks = ring.keys
            if (left) {
                // Letters swap end for end; other keys keep their places.
                val idx = ks.indices.filter { ks[it].first?.let { k -> k.kind == KeyKind.CHAR && k.label[0].isLetter() } == true }
                val m = ks.toMutableList()
                idx.zip(idx.reversed()).forEach { (a, b) -> m[a] = ks[b] }
                ks = m
            }
            val r0 = ring.r0 * s; val r1 = ring.r1 * s
            // Each band's sweep is set at the normal size and turn, so turning or resizing never squeezes the keys.
            val sin = (pivotY - 4f) / (ring.r1 * fit)
            var top = if (sin >= 1f) MAX_ANGLE else min(MAX_ANGLE, Math.toDegrees(asin(sin.toDouble())).toFloat())
            if (ri == 4) top = min(top, SUGGEST_ANGLE)
            val start = turnDeg.coerceIn(-TURN_MAX, TURN_MAX)
            top += start
            val total = ks.sumOf { it.second.toDouble() }.toFloat()
            var a = start
            var slot = 0
            for ((k, w) in ks) {
                val span = (top - start) * w / total
                out += FanKey(k, ri, r0, r1, a, a + span, if (k == null) slot++ else -1)
                a += span
            }
        }
        return out
    }

    /**
     * The biggest size, no bigger than [size], at which no key pokes past the top of a board [heightDp] tall whose
     * thumb sits [pivotUpDp] above the bottom (raven575 12-30 shot: P, L and ⌫ ran off the top edge). A key's
     * highest point is its outer edge at the steepest angle it covers. Never below [SIZE_MIN].
     */
    fun fitSize(heightDp: Float, pivotUpDp: Float, left: Boolean = false, spanish: Boolean = false,
                multi: List<String> = Layouts.DEFAULT_MULTI, turnDeg: Float = 0f, size: Float = 1f): Float {
        val room = heightDp - pivotUpDp - 2f
        var sz = size.coerceIn(SIZE_MIN, SIZE_MAX)
        while (sz > SIZE_MIN) {
            val rise = keys(heightDp, left, spanish, multi, turnDeg, sz).filter { it.key != null }.maxOf { k ->
                val steep = if (k.p0 <= 90f && k.p1 >= 90f) 90f else maxOf(k.p0, k.p1).coerceAtMost(180f - minOf(k.p0, k.p1))
                k.r1 * sin(Math.toRadians(steep.toDouble())).toFloat()
            }
            if (rise <= room) return sz
            sz = (sz - 0.02f).coerceAtLeast(SIZE_MIN)
        }
        return SIZE_MIN
    }

    /**
     * Which key a touch is on. [outDp] and [upDp] are the touch's place from the pivot: outward toward the board's
     * open side, and up. The touch first moves [shift] dp further out along its own line (thumbs land short). Between
     * keys there are no dead spots: each key reaches the middle of the gap. Inside the first band, past the last key
     * of a band, or beyond the outer band, the nearest key of that band is taken; far outside the fan, nothing.
     */
    fun hit(keys: List<FanKey>, outDp: Float, upDp: Float, shift: Float = REACH_SHIFT): FanKey? {
        val r0 = hypot(outDp, upDp)
        if (r0 < 1f) return null
        val r = r0 + shift
        val a = Math.toDegrees(atan2(upDp.toDouble(), outDp.toDouble())).toFloat()
        val rings = keys.groupBy { it.ring }.toSortedMap().values.toList()
        val first = rings.first().first(); val last = rings.last().first()
        if (r < first.r0 * 0.6f || r > last.r1 + 40f || a < keys.minOf { it.p0 } - 20f || a > keys.maxOf { it.p1 } + 22f) return null
        // The band: the one this radius falls in, gaps split down the middle.
        val band = rings.minByOrNull { ks -> val k = ks.first(); if (r < k.r0) k.r0 - r else if (r >= k.r1) r - k.r1 else 0f }!!
        return band.firstOrNull { a >= it.p0 && a < it.p1 } ?: if (a < band.first().p0) band.first() else band.last()
    }
}
