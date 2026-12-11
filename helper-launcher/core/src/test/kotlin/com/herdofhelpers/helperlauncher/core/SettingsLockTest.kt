package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsLockTest {
    @Test fun startsLocked() = assertFalse(SettingsLock().isUnlocked(0))
    @Test fun shortTapDoesNotUnlock() {
        val s = SettingsLock()
        assertFalse(s.release(300, 1000))
        assertFalse(s.isUnlocked(1000))
    }
    @Test fun longHoldUnlocks() {
        val s = SettingsLock()
        assertTrue(s.release(SettingsLock.HOLD_MS, 1000))
        assertTrue(s.isUnlocked(1000 + 5_000))
    }
    @Test fun relocksWhenIdle() {
        val s = SettingsLock()
        s.release(2000, 0)
        assertFalse(s.isUnlocked(SettingsLock.IDLE_MS))
        assertFalse(s.isUnlocked(SettingsLock.IDLE_MS + 1))
    }
    @Test fun changesKeepItOpen() {
        val s = SettingsLock()
        s.release(2000, 0)
        s.touched(50_000)
        assertTrue(s.isUnlocked(100_000))
    }
    @Test fun lockNow() {
        val s = SettingsLock()
        s.release(2000, 0)
        s.lock()
        assertFalse(s.isUnlocked(1))
    }
}
