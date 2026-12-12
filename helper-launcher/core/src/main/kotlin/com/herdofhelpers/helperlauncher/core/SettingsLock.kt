package com.herdofhelpers.helperlauncher.core

/**
 * Herd settings rule (raven575 12-10): settings stay locked until unlocked on purpose, so a stray scroll or a
 * grandchild's tap cannot change the home screen. Unlock = hold the lock for [HOLD_MS]. It locks again after
 * [IDLE_MS] with no changes, or when the settings screen closes.
 */
class SettingsLock(private val holdMs: Long = HOLD_MS, private val idleMs: Long = IDLE_MS) {
    private var unlockedAt: Long? = null
    private var lastTouch: Long = 0

    /** Returns true if this hold was long enough to unlock. */
    fun release(heldForMs: Long, now: Long): Boolean {
        if (heldForMs < holdMs) return false
        unlockedAt = now
        lastTouch = now
        return true
    }

    fun isUnlocked(now: Long): Boolean {
        if (unlockedAt == null) return false
        if (now - lastTouch >= idleMs) { lock(); return false }
        return true
    }

    /** Any change while unlocked keeps it unlocked a little longer. */
    fun touched(now: Long) { if (isUnlocked(now)) lastTouch = now }

    fun lock() { unlockedAt = null }

    companion object {
        const val HOLD_MS = 2000L
        const val IDLE_MS = 60_000L
    }
}
