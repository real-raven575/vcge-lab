package com.herdofhelpers.helperlauncher.core

/**
 * Which note the top of Settings shows: touch or mouse (Herd dial standard, raven575 12-11). Phones can report a
 * mouse-capable device even with no mouse in use (a stylus or a built-in controller did on raven575's phone,
 * 12-12), so a touch screen means TOUCH until a real mouse pointer is actually used on the screen.
 */
enum class InputKind { TOUCH, MOUSE;
    companion object {
        fun choose(hasTouchscreen: Boolean, mouseUsed: Boolean): InputKind =
            if (mouseUsed || !hasTouchscreen) MOUSE else TOUCH
    }
}
