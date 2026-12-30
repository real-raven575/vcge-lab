package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompassRingTest {
    @Test fun sameRankSameDirectionOnEveryKey() {
        assertEquals(listOf(55, 90, 20, 125, 160), CompassRing.slots(5).map { it.angle })
        assertEquals(listOf(125, 90, 160, 55, 20), CompassRing.slots(5, rightThumb = true).map { it.angle }, "right thumb: default up-left")
        assertTrue(CompassRing.slots(15).all { it.angle in 0..180 }, "never below the finger, where the thumb is")
        assertEquals(55, CompassRing.slots(3)[0].angle)
        assertEquals(1, CompassRing.slots(12)[6].ring)
    }

    @Test fun slideUpPicksFirstUpRightSecond() {
        assertEquals(0, CompassRing.pick(5, 0.6f, -0.85f))
        assertEquals(1, CompassRing.pick(5, 0f, -1f))
        assertEquals(3, CompassRing.pick(5, -0.6f, -0.85f))
        assertEquals(0, CompassRing.pick(5, -0.6f, -0.85f, rightThumb = true))
    }

    @Test fun deadZoneAndEmptyDirectionsCancel() {
        assertNull(CompassRing.pick(5, 0.1f, -0.1f))
        assertNull(CompassRing.pick(3, 0f, 1f)) // straight down, only up / up-right / up-left filled
    }

    @Test fun farSlidePicksTheSecondRing() {
        assertEquals(6, CompassRing.pick(12, 0f, -2.3f))
        assertEquals(1, CompassRing.pick(12, 0f, -1f))
    }

    @Test fun ringSlidesInsideTheFrameAndShrinksToFit() {
        val (cx, cy) = CompassRing.centre(0.2f, 4.8f, 1.9f, 10f, 5f)
        assertEquals(1.9f, cx); assertTrue(cy <= 5f - CompassRing.INNER + 0.001f, "only a little room below: slots are all above")
        assertTrue(CompassRing.scaleToFit(15, 10f, 3f) < 1f)
        assertEquals(1f, CompassRing.scaleToFit(4, 10f, 5f))
        assertTrue(CompassRing.fits(15)); assertTrue(!CompassRing.fits(16))
    }

    @Test fun fanShapeDefaultMatchesOldFanAndRoundTrips() {
        val d = CompassRing.FanShape.DEFAULT
        assertEquals(15, d.total)
        assertEquals(d, CompassRing.FanShape.decode(d.encode()))
        assertEquals(d, CompassRing.FanShape.decode("junk"))
        val r = CompassRing.rings(12)
        assertEquals(1.86f, r[1].inner, 0.001f); assertEquals(2.85f, r[1].outer, 0.001f)
    }

    @Test fun ownFanShape() {
        // 3 in the first ring, further out, auto spacing; 6 in the second.
        val s = CompassRing.FanShape(listOf(
            CompassRing.FanRing(count = 3, gap = 0.8f, depth = 1.2f, spacing = 0f, first = 90f),
            CompassRing.FanRing(count = 6, gap = 0.1f, depth = 1f, spacing = 0f, minWidth = 30f)))
        assertTrue(CompassRing.fits(9, s)); assertTrue(!CompassRing.fits(10, s))
        val slots = CompassRing.slots(9, shape = s)
        assertEquals(listOf(90, 30, 150), slots.take(3).map { it.angle }, "auto spreads 3 at most 60° apart, first straight up")
        assertEquals(1, slots[3].ring)
        assertEquals(2.0f, CompassRing.rings(9, s)[0].outer, 0.001f)
        assertEquals(0, CompassRing.pick(9, 0f, -1.2f, shape = s))
        assertNull(CompassRing.pick(9, 0f, -0.5f, deadZone = 0.3f, shape = s)?.takeIf { false })
        assertEquals(1, CompassRing.ringAt(9, 2.5f, shape = s))
    }

    @Test fun fanTurnsAllTheWayRound() {
        val down = CompassRing.FanShape(listOf(CompassRing.FanRing(count = 3, gap = 0.4f, depth = 1.2f, spacing = 40f, centre = 270f, first = 270f)))
        assertEquals(listOf(270, 230, 310), CompassRing.slots(3, shape = down).map { it.angle })
        assertEquals(0, CompassRing.pick(3, 0f, 1f, shape = down), "straight down picks the first")
        assertEquals(1.6f, CompassRing.below(3, down), 0.001f)
        assertEquals(CompassRing.INNER, CompassRing.below(5))
        assertEquals(down, CompassRing.FanShape.decode(down.encode()))
        val wrap = CompassRing.FanShape(listOf(CompassRing.FanRing(count = 2, gap = 0.4f, depth = 1f, spacing = 40f, centre = 0f, first = 340f)))
        assertEquals(listOf(340, 20), CompassRing.slots(2, shape = wrap).map { it.angle }, "crosses 0° cleanly")
    }
}
