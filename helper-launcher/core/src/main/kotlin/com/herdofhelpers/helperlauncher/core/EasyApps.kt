package com.herdofhelpers.helperlauncher.core

/**
 * Which app each Easy button opens, when the person picked one (raven575 12-16: Photos opened the phone's own
 * gallery, not the photos app they use). A button with no pick lets the phone choose, as before.
 * Saved as "PHOTOS=package/activity;CAMERA=package/activity".
 */
object EasyApps {
    fun decode(text: String?): Map<EasyChoice, String> =
        (text ?: "").split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) return@mapNotNull null
            val choice = EasyChoice.entries.firstOrNull { it.name == part.substring(0, i) } ?: return@mapNotNull null
            val key = part.substring(i + 1)
            if (key.count { it == '/' } != 1 || key.startsWith('/') || key.endsWith('/')) null else choice to key
        }.toMap()

    fun encode(picks: Map<EasyChoice, String>): String =
        EasyChoice.entries.mapNotNull { c -> picks[c]?.let { "${c.name}=$it" } }.joinToString(";")

    /** Sets one button's app, or clears it (null = let the phone pick). */
    fun with(picks: Map<EasyChoice, String>, choice: EasyChoice, key: String?): Map<EasyChoice, String> =
        if (key == null) picks - choice else picks + (choice to key)

    /** The app list for the chooser: apps that do the button's job first, then every other app, no repeats. */
    fun ordered(all: List<AppEntry>, fitsJob: Set<String>): List<AppEntry> =
        all.filter { it.packageName in fitsJob } + all.filter { it.packageName !in fitsJob }
}
