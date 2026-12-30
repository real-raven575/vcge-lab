package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThumbFanTest {
    private val fan = ThumbFan.keys()
    private fun label(k: FanKey?) = k?.key?.label ?: k?.slot?.let { "sug$it" }

    @Test fun everyLetterOnceInQwertyBands() {
        val letters = fan.mapNotNull { it.key?.label }.filter { it.length == 1 && it[0].isLetter() }
        assertEquals(26, letters.size); assertEquals(26, letters.toSet().size)
        assertEquals("qwertyuiop", fan.filter { it.ring == 3 }.joinToString("") { it.key!!.label })
        assertEquals("zxcvbnm", fan.filter { it.ring == 1 && it.key!!.kind == KeyKind.CHAR }.joinToString("") { it.key!!.label })
    }

    @Test fun lettersSitInTheEasyThumbReach() {
        // Creative's model: easy reach = key centre 25 to 65 mm from the pivot, 1 dp = 0.159 mm.
        for (k in fan.filter { it.key?.kind == KeyKind.CHAR && it.key.label[0].isLetter() })
            assertTrue(k.rMid * 0.159f in 25f..65f, "${k.key!!.label} at ${k.rMid * 0.159f} mm")
    }

    @Test fun keysFitUnderTheTopEdge() {
        for (k in fan) assertTrue(330f - ThumbFan.PIVOT_BOTTOM - k.r1 * Math.sin(Math.toRadians(k.p1.toDouble())) >= 3.9, "${label(k)}")
    }

    @Test fun hitFindsTheKeyAtItsCentre() {
        for (k in fan) {
            val t = Math.toRadians(k.pMid.toDouble())
            val r = k.rMid - ThumbFan.REACH_SHIFT
            assertEquals(label(k), label(ThumbFan.hit(fan, (r * Math.cos(t)).toFloat(), (r * Math.sin(t)).toFloat())))
        }
    }

    @Test fun gapsHaveNoDeadSpotsAndFarAwayIsNothing() {
        // On the line between bands (156..160) a touch still lands on a key.
        assertTrue(ThumbFan.hit(fan, 158f, 10f, shift = 0f) != null)
        assertNull(ThumbFan.hit(fan, 600f, 10f))
        assertNull(ThumbFan.hit(fan, -50f, 10f))
    }

    @Test fun leftHandKeepsQwertyLeftToRight() {
        val left = ThumbFan.keys(left = true)
        // Left hand: the pivot is at the lower LEFT, so higher angle = further left on screen. q must be leftmost: top.
        val top = left.filter { it.ring == 3 }.sortedByDescending { it.pMid }.joinToString("") { it.key!!.label }
        assertEquals("qwertyuiop", top)
        assertEquals(KeyKind.BACKSPACE, left.filter { it.ring == 2 }.maxByOrNull { it.pMid }!!.key!!.kind)
    }

    @Test fun smallerBoardScalesDown() {
        val small = ThumbFan.keys(heightDp = 260f)
        assertTrue(small.last().r1 < fan.last().r1)
        assertTrue(ThumbFan.stripWidth(260f) < ThumbFan.STRIP_WIDTH)
    }

    @Test fun turnRotatesWithoutShrinkingAndSizeGrows() {
        val up = ThumbFan.keys(turnDeg = 30f)
        for ((a, b) in fan.zip(up)) {
            assertTrue(Math.abs(b.p0 - a.p0 - 30f) < 0.01f && Math.abs((b.p1 - b.p0) - (a.p1 - a.p0)) < 0.01f)
            assertTrue(a.r1 == b.r1)
        }
        val big = ThumbFan.keys(size = 1.2f)
        assertTrue(Math.abs(big.last().r1 - fan.last().r1 * 1.2f) < 0.01f)
        // A turned fan still finds the key at its centre.
        val k = up.first { it.key?.label == "g" }
        val a = Math.toRadians(k.pMid.toDouble())
        assertTrue(ThumbFan.hit(up, (k.rMid * Math.cos(a)).toFloat(), (k.rMid * Math.sin(a)).toFloat(), 0f) == k)
    }

    @Test fun bigTurnedFanIsShrunkToFitUnderTheTop() {
        val h = 330f; val up = ThumbFan.PIVOT_BOTTOM
        for (turn in listOf(0f, 20f, 45f)) {
            val sz = ThumbFan.fitSize(h, up, turnDeg = turn, size = 1.4f)
            assertTrue(sz >= ThumbFan.SIZE_MIN && sz <= 1.4f)
            for (k in ThumbFan.keys(h, turnDeg = turn, size = sz).filter { it.key != null }) {
                val steep = if (k.p0 <= 90f && k.p1 >= 90f) 90.0 else minOf(maxOf(k.p0, k.p1), 180f - minOf(k.p0, k.p1)).toDouble()
                if (sz > ThumbFan.SIZE_MIN) assertTrue(k.r1 * Math.sin(Math.toRadians(steep)) <= h - up - 2f + 0.01, "turn $turn ${k.key?.label}")
            }
        }
        // The normal fan already fits, so it keeps its size.
        assertTrue(ThumbFan.fitSize(h, up) == 1f)
    }
}
