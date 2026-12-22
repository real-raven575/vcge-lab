package com.herdofhelpers.helperlauncher.core

/**
 * "Connect a computer" guide (raven575 12-22): lets a helper's computer reach this phone for a speed-up or repair
 * tool. An ordinary app cannot switch developer mode or debugging on (or even read whether they are on), so this
 * is a guided list of steps; each step names the Android screen the app opens for the person.
 * Wireless debugging with a pairing code is Android 11 (API 30) and up; older phones need a USB cable.
 */
object DebugGuide {
    const val WIRELESS_FROM_SDK = 30

    enum class Opens { ABOUT_PHONE, DEVELOPER_OPTIONS, NONE }

    data class Step(val title: String, val text: String, val opens: Opens)

    fun wireless(sdk: Int): Boolean = sdk >= WIRELESS_FROM_SDK

    /** What a connected computer can do, said plainly before any step (worst case first). */
    const val WARNING = "A computer connected this way can do almost anything on this phone: add or remove apps, " +
        "change settings, see the screen and read app files. Only connect a computer you trust, with someone you " +
        "trust at it. Turn it off again when the work is done (steps at the bottom)."

    fun steps(sdk: Int): List<Step> {
        val first = Step("1. Turn on Developer options",
            "Tap the button to open About phone. Find Build number (on Samsung: Software information, then Build " +
                "number) and tap it 7 times. Enter your PIN if asked. You will see \"You are now a developer\".",
            Opens.ABOUT_PHONE)
        return if (wireless(sdk)) listOf(first,
            Step("2. Turn on Wireless debugging",
                "Tap the button to open Developer options. Make sure the phone and the computer are on the same " +
                    "Wi-Fi. Turn on Wireless debugging and tap Allow.", Opens.DEVELOPER_OPTIONS),
            Step("3. Pair with the computer (only once)",
                "Tap Wireless debugging, then Pair device with pairing code. The phone shows a 6-digit code, an IP " +
                    "address and a port. The helper types them on the computer (adb pair, then adb connect). The " +
                    "phone remembers that computer until you remove it.", Opens.NONE))
        else listOf(first,
            Step("2. Turn on USB debugging",
                "Tap the button to open Developer options and turn on USB debugging. This phone's Android is older " +
                    "than 11, so it needs a USB cable: wireless debugging is not available.", Opens.DEVELOPER_OPTIONS),
            Step("3. Plug in the cable",
                "Connect the phone to the computer with a USB cable. When the phone asks \"Allow USB debugging?\", " +
                    "check it is the right computer, then tap Allow.", Opens.NONE))
    }

    /** How to turn it all off again. Always shown. */
    fun offSteps(sdk: Int): List<Step> = listOfNotNull(
        if (wireless(sdk)) Step("Turn off Wireless debugging",
            "In Developer options, turn off Wireless debugging. To forget a paired computer, tap Wireless " +
                "debugging, tap the computer under Paired devices, then Forget.", Opens.DEVELOPER_OPTIONS) else null,
        Step("Turn off USB debugging and remove computers",
            "In Developer options, turn off USB debugging and tap Revoke USB debugging authorizations.",
            Opens.DEVELOPER_OPTIONS),
        Step("Turn off Developer options",
            "At the top of Developer options, switch Developer options off. This hides the menu again.",
            Opens.DEVELOPER_OPTIONS),
    )
}
