package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompassRingTest {
    @Test fun sameRankSameDirectionOnEveryKey() {
        assertEquals(listOf(90, 45, 135, 0, 180, 315, 225, 270), CompassRing.slots(8).map { it.angle })
        assertEquals(90, CompassRing.slots(3)[0].angle)
        assertEquals(1, CompassRing.slots(12)[9].ring)
    }

    @Test fun slideUpPicksFirstUpRightSecond() {
        assertEquals(0, CompassRing.pick(5, 0f, -1f))
        assertEquals(1, CompassRing.pick(5, 0.7f, -0.7f))
        assertEquals(2, CompassRing.pick(5, -0.7f, -0.7f))
        assertEquals(3, CompassRing.pick(5, 1f, 0f))
    }

    @Test fun deadZoneAndEmptyDirectionsCancel() {
        assertNull(CompassRing.pick(5, 0.1f, -0.1f))
        assertNull(CompassRing.pick(3, 0f, 1f)) // straight down, only up / up-right / up-left filled
    }

    @Test fun farSlidePicksTheSecondRing() {
        assertEquals(8, CompassRing.pick(12, 0f, -2.3f))
        assertEquals(0, CompassRing.pick(12, 0f, -1f))
    }

    @Test fun ringSlidesInsideTheFrameAndShrinksToFit() {
        val (cx, cy) = CompassRing.centre(0.2f, 4.8f, 1.9f, 10f, 5f)
        assertEquals(1.9f, cx); assertTrue(cy <= 5f - 1.9f + 0.001f)
        assertTrue(CompassRing.scaleToFit(16, 10f, 5f) < 1f)
        assertEquals(1f, CompassRing.scaleToFit(4, 10f, 5f))
        assertTrue(CompassRing.fits(16)); assertTrue(!CompassRing.fits(17))
    }
}
