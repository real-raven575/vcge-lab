package com.herdofhelpers.helperboard.core

/** The three number pads of Creative's spec v3 (CRTV-0147, sizes picked by raven575 12-28). */
enum class PadKind { NUMBER, ARROWS, COMBO }

/**
 * Which pad a screen gets and what each key of a pad does. The key boxes themselves (dp) come from the app's
 * assets/pads-v3.json, Creative's layouts.json copied as delivered (zip sha256 b7883468...3ee0).
 */
object NumberPads {
    /** Creative's screen classes: small < 600 dp wide, medium 600-839, large 840+, tv = a television. */
    fun sizeClass(widthDp: Int, tv: Boolean): String = when {
        tv -> "tv"
        widthDp < 600 -> "small"
        widthDp < 840 -> "medium"
        else -> "large"
    }

    /** raven575's picks: small = Number, medium and large = Combo, TV = Number. */
    fun defaultFor(sizeClass: String): PadKind = when (sizeClass) {
        "medium", "large" -> PadKind.COMBO
        else -> PadKind.NUMBER
    }

    /** Combo is not offered under 600 dp: its Copy and Paste labels don't fit at 360 dp. */
    fun offered(sizeClass: String): List<PadKind> =
        if (sizeClass == "small") listOf(PadKind.NUMBER, PadKind.ARROWS) else PadKind.values().toList()

    /** A pad that can't be shown here falls back to this screen's default. */
    fun pick(wanted: PadKind?, sizeClass: String): PadKind =
        wanted?.takeIf { it in offered(sizeClass) } ?: defaultFor(sizeClass)

    /** The layout's name in pads-v3.json. */
    fun layoutName(sizeClass: String, pad: PadKind): String = "$sizeClass/${pad.name.lowercase()}"

    /** What a key of the spec does, by its id in pads-v3.json. */
    fun key(id: String, label: String): Key = when (id) {
        "bs" -> Key("⌫", kind = KeyKind.BACKSPACE)
        "enter" -> Key("⏎", kind = KeyKind.ENTER)
        "abc" -> Key("ABC", kind = KeyKind.MODE_ABC)
        "mic" -> Key("🎙", kind = KeyKind.MIC)
        "space" -> Key("space", " ", kind = KeyKind.SPACE)
        "paren" -> Key("( )", "(", kind = KeyKind.MULTI, items = listOf("(", ")"))
        "math" -> Key("×÷", "×", kind = KeyKind.MULTI, items = listOf("×", "÷"))
        "minus" -> Key("−", "-")
        "up" -> Key("▲", kind = KeyKind.UP)
        "down" -> Key("▼", kind = KeyKind.DOWN)
        "left" -> Key("◀", kind = KeyKind.LEFT)
        "right" -> Key("▶", kind = KeyKind.RIGHT)
        "sel" -> Key("◎", kind = KeyKind.SELECT)
        "pgup" -> Key("⇞", kind = KeyKind.PAGE_UP)
        "pgdn" -> Key("⇟", kind = KeyKind.PAGE_DOWN)
        "home" -> Key("⇱", kind = KeyKind.HOME)
        "end" -> Key("⇲", kind = KeyKind.END)
        "undo" -> Key("↶", kind = KeyKind.UNDO)
        "redo" -> Key("↷", kind = KeyKind.REDO)
        "tab" -> Key("⇥", kind = KeyKind.TAB)
        "del" -> Key("⌦", kind = KeyKind.DELETE_FORWARD)
        "copy" -> Key("Copy", kind = KeyKind.COPY)
        "paste" -> Key("Paste", kind = KeyKind.PASTE)
        "cut" -> Key("Cut", kind = KeyKind.CUT)
        "all" -> Key("All", kind = KeyKind.SELECT_ALL)
        else -> Key(label)
    }

    /** Pad style "Phone (1 2 3 on top)": the 1 2 3 row and the 7 8 9 row trade places. */
    fun phoneRowSwap(id: String): String? = when (id) {
        "d7" -> "d1"; "d8" -> "d2"; "d9" -> "d3"; "d1" -> "d7"; "d2" -> "d8"; "d3" -> "d9"; else -> null
    }
}
