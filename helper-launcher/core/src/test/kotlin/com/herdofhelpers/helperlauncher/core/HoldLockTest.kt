package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HoldLockTest {
    @Test fun startsLocked() = assertFalse(HoldLock().open)

    @Test fun quarterSecondHoldUnlocksWhileFingerIsDown() {
        val l = HoldLock(); l.down(1000)
        assertFalse(l.due(1000 + 249)); assertFalse(l.open)
        assertTrue(l.due(1000 + 250)); assertTrue(l.open)
        assertNull(l.up()) // letting go after it switched: no tip, stays open
        assertTrue(l.open)
    }

    @Test fun holdAgainLocks() {
        val l = HoldLock(); l.down(0); l.due(250); l.up()
        l.down(5000); assertTrue(l.due(5250)); assertFalse(l.open)
    }

    @Test fun letGoEarlyGivesTipAndStaysLocked() {
        val l = HoldLock(); l.down(0)
        assertEquals(HoldLock.TIP_KEEP_HOLDING, l.up())
        assertFalse(l.due(1000)); assertFalse(l.open)
    }

    @Test fun smallWobbleIsFine() {
        val l = HoldLock(); l.down(0)
        assertNull(l.move(14f)); assertTrue(l.due(250))
    }

    @Test fun movingOffCancels() {
        val l = HoldLock(); l.down(0)
        assertEquals(HoldLock.TIP_STILL, l.move(15f))
        assertFalse(l.due(250)); assertFalse(l.open)
    }

    @Test fun progressFills() {
        val l = HoldLock(); assertEquals(0f, l.progress(10)); l.down(0)
        assertEquals(0.5f, l.progress(125)); assertEquals(1f, l.progress(999))
    }

    @Test fun leavingLocks() {
        val l = HoldLock(); l.down(0); l.due(250); l.lock(); assertFalse(l.open)
    }

    @Test fun cancelDropsHold() {
        val l = HoldLock(); l.down(0); l.cancel(); assertFalse(l.due(300)); assertNull(l.up())
    }
}
