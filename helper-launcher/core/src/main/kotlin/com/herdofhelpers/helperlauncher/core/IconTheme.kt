package com.herdofhelpers.helperlauncher.core

/**
 * Pictures on the Easy buttons (raven575's round 6 pick, 12-15): the D/E mix is the default; the others ship as
 * themes the person can switch to in Settings. Art by Team vCGE: Creative (HQ-0512), drafts until the human
 * artist pass (step 6.3).
 */
enum class IconTheme(val id: String, val title: String) {
    COMBO("combo", "Crayon mix"),
    EVERYDAY("everyday", "Crayon everyday things"),
    KEYCAP("keycap", "Crayon keycaps"),
    PLAIN("plain", "Plain"),
    PLAIN_COLOUR("plaincolour", "Plain colour (teal + honey)");

    companion object {
        val DEFAULT = COMBO

        /** Unknown or empty saved value = the default, so an old or damaged setting never breaks the home screen. */
        fun decode(saved: String?): IconTheme = entries.firstOrNull { it.id == saved } ?: DEFAULT

        /** The art file's short name for a button. Two buttons are named differently in the art pack. */
        fun art(choice: EasyChoice): String = when (choice) {
            EasyChoice.CONTACTS -> "people"
            EasyChoice.CLOCK -> "alarm"
            else -> choice.name.lowercase()
        }

        /** Android drawable name, e.g. ic_easy_combo_phone. */
        fun drawableName(theme: IconTheme, choice: EasyChoice): String = "ic_easy_${theme.id}_${art(choice)}"
    }
}
