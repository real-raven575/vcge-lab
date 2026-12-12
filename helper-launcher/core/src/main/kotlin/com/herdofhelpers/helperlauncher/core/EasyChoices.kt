package com.herdofhelpers.helperlauncher.core

/**
 * Easy mode asks "What do you want on your home screen?" (raven575 12-11: "I just want my email and a phone and
 * my calendar and my messages...") and shows only those, as big tiles. Each choice names a kind of app; the
 * Android side finds which app on this phone does that job.
 */
enum class EasyChoice(val emoji: String, val title: String) {
    PHONE("📞", "Phone"),
    MESSAGES("💬", "Messages"),
    CONTACTS("👥", "People"),
    EMAIL("✉️", "Email"),
    CALENDAR("📅", "Calendar"),
    CAMERA("📷", "Camera"),
    PHOTOS("🖼️", "Photos"),
    MAPS("🗺️", "Maps"),
    MUSIC("🎵", "Music"),
    WEB("🌐", "Web"),
    CLOCK("⏰", "Alarm"),
    SETTINGS("⚙️", "Phone settings");
}

object EasyChoices {
    /** Big tiles stay big: at most this many on the Easy home screen. */
    const val MAX = 8

    /** What a new Easy home screen starts with, before the person changes it. */
    val DEFAULT = listOf(EasyChoice.PHONE, EasyChoice.MESSAGES, EasyChoice.CONTACTS, EasyChoice.CAMERA)

    /** Turns a choice on or off. Turning on a ninth does nothing; the screen says the home screen is full. */
    fun toggle(current: List<EasyChoice>, choice: EasyChoice): List<EasyChoice> = when {
        choice in current -> current - choice
        current.size >= MAX -> current
        else -> current + choice
    }

    fun encode(choices: List<EasyChoice>): String = choices.joinToString(",") { it.name }

    /** Unknown names (from a newer or older build) are skipped; nothing saved yet means [DEFAULT]. */
    fun decode(text: String?): List<EasyChoice> {
        if (text == null) return DEFAULT
        return text.split(',').mapNotNull { n -> EasyChoice.entries.firstOrNull { it.name == n.trim() } }
            .distinct().take(MAX)
    }

    /** Two columns of big tiles; one column when there are only one or two, so they fill the screen. */
    fun columns(count: Int): Int = if (count <= 2) 1 else 2
}
