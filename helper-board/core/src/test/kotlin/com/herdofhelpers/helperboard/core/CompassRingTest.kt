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
}
