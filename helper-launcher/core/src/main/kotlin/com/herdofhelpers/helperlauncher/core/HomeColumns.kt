package com.herdofhelpers.helperlauncher.core

/** Full-mode grid width: 3 to 6 apps across, 4 to start (a common home screen width). */
object HomeColumns {
    const val MIN = 3
    const val MAX = 6
    const val DEFAULT = 4
    fun clamp(n: Int) = n.coerceIn(MIN, MAX)
    fun step(current: Int, by: Int) = clamp(current + by)
}
