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

    @Test fun turnMovesTheFanAndKeepsEveryLetter() {
        val up = ThumbFan.keys(turnDeg = 15f); val down = ThumbFan.keys(turnDeg = -15f)
        assertTrue(up.minOf { it.p0 } >= 14.9f)
        assertTrue(down.minOf { it.p0 } < 0f)
        // Never below the board's bottom edge, never above its top.
        for (k in down) assertTrue(k.r1 * Math.sin(Math.toRadians(k.p0.toDouble())) > -ThumbFan.PIVOT_BOTTOM)
        for (k in up) assertTrue(k.p1 <= 88.01f)
        assertTrue(up.mapNotNull { it.key?.label }.containsAll(fan.mapNotNull { it.key?.label }))
    }
}
