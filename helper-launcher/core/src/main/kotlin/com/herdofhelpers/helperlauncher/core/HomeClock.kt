package com.herdofhelpers.helperlauncher.core

/** The big greeting at the top of the home screen, from the phone's own clock. */
object HomeClock {
    fun greeting(hour24: Int): String = when (hour24) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Good night"
    }
}
