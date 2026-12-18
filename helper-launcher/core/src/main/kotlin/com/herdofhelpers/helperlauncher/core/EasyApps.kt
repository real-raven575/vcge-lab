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

    /** Name words that mark an app as fitting a button, for apps that do not tell Android their job. */
    fun words(choice: EasyChoice): List<String> = when (choice) {
        EasyChoice.PHONE -> listOf("phone", "dialer", "call")
        EasyChoice.MESSAGES -> listOf("message", "sms", "chat")
        EasyChoice.CONTACTS -> listOf("contact", "people")
        EasyChoice.EMAIL -> listOf("mail")
        EasyChoice.CALENDAR -> listOf("calendar")
        EasyChoice.CAMERA -> listOf("camera")
        EasyChoice.PHOTOS -> listOf("photo", "gallery")
        EasyChoice.MAPS -> listOf("map", "navigation")
        EasyChoice.MUSIC -> listOf("music", "radio", "player")
        EasyChoice.WEB -> listOf("browser", "web")
        EasyChoice.CLOCK -> listOf("clock", "alarm")
        EasyChoice.SETTINGS -> listOf("settings")
    }

    /**
     * The short list a button's chooser shows (raven575 12-17: "only list category appropriate apps, then an all
     * apps option"): apps that say they do the job, plus apps whose name has one of the button's words, A to Z.
     */
    fun shortList(all: List<AppEntry>, fitsJob: Set<String>, choice: EasyChoice): List<AppEntry> {
        val w = words(choice)
        return AppSearch.sorted(all.filter { app ->
            app.packageName in fitsJob || w.any { app.label.contains(it, ignoreCase = true) }
        })
    }
}
