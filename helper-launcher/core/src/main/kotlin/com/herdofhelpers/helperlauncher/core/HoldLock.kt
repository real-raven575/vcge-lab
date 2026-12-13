package com.herdofhelpers.helperlauncher.core

/**
 * The Herd hold-to-unlock, copied from Helper Board's Settings dial (raven575 12-13: "use the same system that we
 * use to unlock the dial changes in the helper board ... We should be using that for everything").
 *
 * - Starts LOCKED. Press and HOLD the lock [HOLD_MS] (0.25 s) to unlock; hold again to lock.
 * - It switches the moment the hold time is reached, while the finger is still down, not on release.
 * - The finger may wobble up to [WOBBLE_DP]; moving further cancels the hold.
 * - Letting go early, or moving off, does nothing except show a short tip.
 * Pure logic, no Android, so every Herd app can share it and it is tested here. The screen part (gold ring,
 * padlock, haptics) lives in each app's view.
 */
class HoldLock(val holdMs: Long = HOLD_MS, val wobbleDp: Float = WOBBLE_DP) {
    var open = false
        private set
    /** True while a finger is holding the lock and it has not switched yet. */
    var holding = false
        private set
    private var holdStart = 0L

    /** Finger down on the lock. The caller should call [due] (or schedule it) [holdMs] later. */
    fun down(now: Long) { holdStart = now; holding = true }

    /** Finger moved [movedDp] from where it went down. Returns a tip if this cancelled the hold. */
    fun move(movedDp: Float): String? {
        if (!holding || movedDp <= wobbleDp) return null
        holding = false
        return TIP_STILL
    }

    /** Hold timer check. Returns true if the lock just switched (open <-> locked). */
    fun due(now: Long): Boolean {
        if (!holding || now - holdStart < holdMs) return false
        holding = false
        open = !open
        return true
    }

    /** Finger up. Returns a tip if it let go before the hold was done. */
    fun up(): String? {
        if (!holding) return null
        holding = false
        return TIP_KEEP_HOLDING
    }

    /** Touch taken away by the system: just drop the hold. */
    fun cancel() { holding = false }

    /** How far the hold ring has filled, 0..1. */
    fun progress(now: Long): Float =
        if (!holding) 0f else ((now - holdStart).toFloat() / holdMs).coerceIn(0f, 1f)

    /** Leaving the screen always locks it again. */
    fun lock() { open = false; holding = false }

    companion object {
        const val HOLD_MS = 250L
        const val WOBBLE_DP = 14f
        const val TIP_STILL = "Keep your finger still and hold the lock"
        const val TIP_KEEP_HOLDING = "Keep holding until the gold ring fills"
        const val TIP_LOCKED = "Press and hold the lock to unlock"
    }
}
