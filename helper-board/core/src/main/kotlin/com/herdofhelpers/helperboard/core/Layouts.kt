package com.herdofhelpers.helperboard.core

enum class NumberStyle { ROW, GRID, OFF }

/** The number pad: a phone's 1-2-3 on top, or a calculator / 10-key's 7-8-9 on top (raven575, 11-21). */
enum class PadLayout(val label: String) { PHONE("Phone (1 2 3 on top)"), TEN_KEY("10-key (7 8 9 on top)") }

enum class Mode { ABC, NUMBERS, SYMBOLS, TAKES, EMOJI }

/**
 * Letter page layouts from Creative's v2.2 drafts (CRTV-0118, 12-04; raven575 asked 12-04 15:44 UTC to fold them in).
 * Compact is the default; More keys suits the wide inner screen; Classic is build 44's board.
 */
enum class LayoutStyle(val label: String) {
    COMPACT("Compact"), ARC("Arc"), SPLIT("Split"), MORE("More keys"), CLASSIC("Classic"),
    /** One-thumb Thumb Fan (CRTV-0119): only when the phone is sideways; upright it shows Compact. */
    THUMB_RIGHT("One thumb, right"), THUMB_LEFT("One thumb, left"),
    /** Layer Wings (Creative HQ-0513, raven575 12-16): hold ◆ for a number pad on the right, ◇ for arrows on the left. */
    WINGS("Layer Wings");
    /** Arc uses Compact's keys, drawn on a curve. Split has its own two halves; on a narrow screen it falls back to Compact. */
    val keys: LayoutStyle get() = if (this == ARC || this == SPLIT || isThumb) COMPACT else this
    val isThumb: Boolean get() = this == THUMB_RIGHT || this == THUMB_LEFT
}

enum class KeyKind {
    CHAR, MULTI, SHIFT, BACKSPACE, ENTER, SPACE, MIC, LEFT, RIGHT, UNDO, CAPS_LOCK,
    MODE_ABC, MODE_NUMBERS, MODE_SYMBOLS, MODE_TAKES, MODE_EMOJI, SETTINGS, SWITCH_KEYBOARD, HIDE,
    /** ⇥ Tab (Layout Lab, raven575 12-06): sends the Tab key, so the app moves to the next box or types a tab. */
    TAB,
    /** ▲ ▼ cursor up and down (the 123 page's arrow cross, raven575 12-07). */
    UP, DOWN,
    /** ↷ redo (the 123 page's undo section). */
    REDO,
    /** Layer Wings: ◆ held = number pad over the right side, ◇ held = arrows over the left. Tap = stays open. */
    WING_NUM, WING_NAV,
    /** The arrow wing's edit keys; SELECT turns arrows into "select as you move". */
    HOME, END, PAGE_UP, PAGE_DOWN, SELECT,
    /** Number pads v3 (Creative CRTV-0147): Copy, Paste, Cut, All (select all) and ⌦ (delete forward). */
    COPY, PASTE, CUT, SELECT_ALL, DELETE_FORWARD,
}

/** [rows] = 2 makes a tall key: it ends its row and also covers the end of the row below (the big ⏎). */
data class Key(
    val label: String, val output: String = label, val weight: Float = 1f, val kind: KeyKind = KeyKind.CHAR, val rows: Int = 1,
    /** Empty space before the key, in letter widths (Layout Lab). */
    val gap: Float = 0f,
    /** A ✦ multi-key's own items from the Layout Lab (tap = first, hold = all); null = the list set in Settings. */
    val items: List<String>? = null,
    /**
     * A side column (Compact, v2.2): with [rows] = 3 this key ends its row and the right edge of the next two rows is
     * one column, split between this key on top and [below] under it (tall ⌫ over tall ⏎, about 1.5 rows each).
     */
    val below: Key? = null,
    /** Layout Lab: how far the key is turned, in degrees (clockwise is +). */
    val turn: Float = 0f,
    /** Layout Lab: how many rows tall, in tenths (1.0 to 3.0). The key hangs into the rows below. */
    val tall: Float = 1f,
    /**
     * Layout Lab: an L shape (raven575 12-06, for ⌫ and ⏎). [notchAt] is the corner cut away ("bl", "br", "tl", "tr")
     * and [notchW] how wide the cut is, in letter widths. A bottom cut takes the rows below the first; a top cut takes
     * the first row.
     */
    val notchAt: String? = null, val notchW: Float = 0f,
    /** Layout Lab: a nudge off the key's place, in letter widths ([dx]) and row heights ([dy]). */
    val dx: Float = 0f, val dy: Float = 0f,
    /** Layout Lab: how deep an L cut goes, in rows, in 0.05 steps (0 = down to the row line, as before). */
    val notchH: Float = 0f,
    /** Layout Lab: what holding the key types first (its secondary); null = the built-in one, "" = none. */
    val hold: String? = null,
    /** Layout editor: held 2 s to lock it in place, so it can't be moved or changed until unlocked (raven575 17:34 UTC 12-18). */
    val locked: Boolean = false,
)

/**
 * Key layouts. Rules from testers: the space bar is the same width in every mode and every kind of text box (T1);
 * "?" and "!" never sit next to each other (T9); numbers can be a row, a phone keypad grid, or off (T6).
 */
object Layouts {
    const val SPACE_WEIGHT = 4f

    /** Every page, plus ⚙ 🌐 ⌄: once a strip above the keys, now the pop-up from holding 123 / ABC (raven575, 12-07). */
    val MODE_STRIP = listOf(
        Key("ABC", kind = KeyKind.MODE_ABC),
        Key("123", kind = KeyKind.MODE_NUMBERS),
        Key("#+=", kind = KeyKind.MODE_SYMBOLS),
        // Emoji one tap away (raven575, 11-20); the user can hide this tab in settings.
        Key("😀", kind = KeyKind.MODE_EMOJI, weight = 0.7f),
        Key("🗂 Takes", kind = KeyKind.MODE_TAKES),
        // One tap straight to Helper Board's own settings (first phone test: the phone's keyboard menu is a maze).
        Key("⚙", kind = KeyKind.SETTINGS, weight = 0.6f),
        // The phone's own switch and hide buttons, inside the keyboard, so the phone's bar under it can be turned off.
        Key("🌐", kind = KeyKind.SWITCH_KEYBOARD, weight = 0.6f),
        Key("⌄", kind = KeyKind.HIDE, weight = 0.6f),
    )

    /** Default "my row" (raven575, 2026-11-20): @ · .com · caps lock · keypad. */
    val DEFAULT_MY_ROW = listOf(
        Key("@"),
        Key(".com"),
        Key("⇪ caps", kind = KeyKind.CAPS_LOCK),
        Key("🔢 pad", kind = KeyKind.MODE_NUMBERS),
    )

    private fun chars(s: String) = s.map { Key(it.toString()) }

    /** The same bottom row in every mode, so the space bar never changes width (T1). ⏎ lives up in the keys. */
    private fun bottomRow(modeKey: Key) = listOf(
        modeKey,
        Key("↶", kind = KeyKind.UNDO),
        Key("◀", kind = KeyKind.LEFT),
        Key("space", " ", SPACE_WEIGHT, KeyKind.SPACE),
        Key("▶", kind = KeyKind.RIGHT),
        Key("🎙", kind = KeyKind.MIC, weight = 1.5f),
    )

    /** ⌫ sits at the top right of every page, wider than a letter so it's easy to find (raven575, 11-20 and 11-21). */
    const val BACKSPACE_WEIGHT = 1.6f
    private val backspace get() = Key("⌫", kind = KeyKind.BACKSPACE, weight = BACKSPACE_WEIGHT)
    /** ⏎ sits in the middle of the right side, like a computer keyboard, with a ⇧ under it (raven575, 11-21). */
    const val ENTER_WEIGHT = 2.6f
    private val enter get() = Key("⏎", kind = KeyKind.ENTER, weight = ENTER_WEIGHT)

    /** The programmable multi-key ✦ (raven575, 11-21): tap types its first item, hold shows all of them. */
    const val MULTI_WEIGHT = 1.6f
    fun multiKey(items: List<String>): Key {
        val first = items.firstOrNull() ?: "✦"
        return Key("✦$first", first, MULTI_WEIGHT, KeyKind.MULTI)
    }
    val DEFAULT_MULTI = listOf("(", ")", ":", ";", ":)", "#", "&", "*", "…", "~", "´", "`") // ~ and accents: raven575, 12-07

    /** Every letter row adds up to the same width, so letters are the same size in every row (raven575, 11-21). */
    const val LETTER_ROW_UNITS = 12.9f

    /** Coder keys, off unless turned on: the ones people need for SSH and PowerShell (raven575, 11-21). */
    val CODER_ROW = "`~\\|{}[]<>_=".map { Key(it.toString()) }

    /**
     * Laid out like a computer keyboard (raven575, 11-21): numbers with - and ⌫ at the top right; / beside p;
     * ' then a wide ⏎ in the middle of the right side; ⇧ on both ends of the bottom letter row.
     * , . ? are the most used marks, so they get their own keys; ( ) ! and the rest are a hold away on the numbers,
     * as on a computer (hold 9 for "(").
     */
    fun abc(
        numbers: NumberStyle, myRow: List<Key> = DEFAULT_MY_ROW, multi: List<String> = DEFAULT_MULTI, coder: Boolean = false,
    ): List<List<Key>> = buildList {
        if (myRow.isNotEmpty()) add(myRow)
        if (coder) add(CODER_ROW)
        if (numbers == NumberStyle.ROW) {
            add(chars("1234567890") + Key("-", weight = 1.3f) + backspace)
            // raven575 12-01: with every special key on the right, the letters sat hard against the left edge. Now the
            // ✦ key, a caps lock and a wider ⇧ start rows 2 to 4 on the left, so the letters sit nearer the middle.
            add(listOf(multiKey(multi).copy(weight = 1.4f)) + chars("qwertyuiop") + Key("/", weight = 1.5f))
        } else add(chars("qwertyuiop") + Key("/", weight = 1.3f) + backspace)
        add(listOf(Key("⇪", kind = KeyKind.CAPS_LOCK, weight = 1.4f)) + chars("asdfghjkl") + Key("'") +
            Key("⏎", kind = KeyKind.ENTER, weight = 1.5f))
        add(listOf(Key("⇧", kind = KeyKind.SHIFT, weight = 1.9f)) + chars("zxcvbnm") + listOf(Key(","), Key("."), Key("?")) +
            Key("⇧", kind = KeyKind.SHIFT, weight = 1.0f))
        add(bottomRow(Key("123", kind = KeyKind.MODE_NUMBERS, weight = 1.2f)))
    }

    /**
     * Compact (v2.2, the default): ✦ and / beside q and p; ⇪ beside a; one tall column on the right with ⌫ above ⏎;
     * a wide ⇧; ◀ ▶ hug the space bar, with , and . outside them. ↶ and 🎙 sit at the right end of the strip above.
     * Spanish adds ñ after l. Every row is 12.9 wide; the three rows beside the tall column are 11.4.
     */
    fun compact(numbers: NumberStyle, myRow: List<Key> = DEFAULT_MY_ROW, multi: List<String> = DEFAULT_MULTI,
                coder: Boolean = false, spanish: Boolean = false): List<List<Key>> = buildList {
        if (myRow.isNotEmpty()) add(myRow)
        if (coder) add(CODER_ROW)
        fun letters(s: String) = s.map { Key(it.toString(), weight = 1.1f) }
        if (numbers == NumberStyle.ROW) add(listOf(Key("@", weight = 0.95f)) + letters("1234567890") + Key("-", weight = 0.95f))
        add(listOf(multiKey(multi).copy(weight = 0.95f)) + letters("qwertyuiop") + Key("/", weight = 0.95f))
        val column = Key("⌫", kind = KeyKind.BACKSPACE, weight = 1.5f, rows = 3, below = Key("⏎", kind = KeyKind.ENTER, weight = 1.5f))
        add(if (spanish) letters("asdfghjklñ").let { listOf(it[0].copy(gap = 0.4f)) + it.drop(1) } + column
            else listOf(Key("⇪", kind = KeyKind.CAPS_LOCK, weight = 1.5f)) + letters("asdfghjkl") + column)
        add(listOf(Key("⇧", kind = KeyKind.SHIFT, weight = 2.6f)) + letters("zxcvbnm") + Key("'", weight = 1.1f))
        add(listOf(Key("123", kind = KeyKind.MODE_NUMBERS, weight = 1.6f), Key(",", weight = 1.1f), Key("◀", kind = KeyKind.LEFT, weight = 1.1f),
            Key("space", " ", 5.4f, KeyKind.SPACE), Key("▶", kind = KeyKind.RIGHT, weight = 1.1f), Key(".", weight = 1.1f)))
    }

    /**
     * Layer Wings (Creative LAYER-WINGS-v2, HQ-0513): no number row and few symbols, so the letters get more room. The
     * last 4 rows are always the 3 letter rows then the bottom row; the wings cover the letter rows while held.
     */
    fun wings(myRow: List<Key> = DEFAULT_MY_ROW, multi: List<String> = DEFAULT_MULTI, coder: Boolean = false,
              spanish: Boolean = false): List<List<Key>> = buildList {
        if (myRow.isNotEmpty()) add(myRow)
        if (coder) add(CODER_ROW)
        fun letters(s: String) = s.map { Key(it.toString()) }
        add(letters("qwertyuiop"))
        add(letters(if (spanish) "asdfghjklñ" else "asdfghjkl") + Key("⌫", kind = KeyKind.BACKSPACE, weight = if (spanish) 1f else 1.5f))
        add(listOf(Key("⇧", kind = KeyKind.SHIFT, weight = 1.5f)) + letters("zxcvbnm") + multiKey(multi).copy(weight = 1.5f))
        add(listOf(Key("🎙", kind = KeyKind.MIC, weight = 0.9f), Key("123", kind = KeyKind.MODE_NUMBERS, weight = 0.9f),
            Key("◆", kind = KeyKind.WING_NUM, weight = 1.4f), Key("◀", kind = KeyKind.LEFT, weight = 0.75f),
            Key("space", " ", 2.1f, KeyKind.SPACE), Key("▶", kind = KeyKind.RIGHT, weight = 0.75f),
            Key("◇", kind = KeyKind.WING_NAV, weight = 1.4f), Key(".", weight = 0.9f), Key("⏎", kind = KeyKind.ENTER, weight = 0.9f)))
    }

    /** ◆ held: the number pad (4 rows over the 3 letter rows). 0 is double width. */
    fun wingPad(): List<List<Key>> = listOf(
        listOf(Key("7"), Key("8"), Key("9"), Key("⌫", kind = KeyKind.BACKSPACE)),
        listOf(Key("4"), Key("5"), Key("6"), Key("+")),
        listOf(Key("1"), Key("2"), Key("3"), Key("−", "-")),
        listOf(Key("0", weight = 2f), Key("."), Key("=")),
    )

    /** ◇ held: arrows round a select key, Home End ↶ ↷ down the inside edge, Page up and down on the outside. */
    fun wingNav(): List<List<Key>> = listOf(
        listOf(Key("⇞", kind = KeyKind.PAGE_UP), Key("▲", kind = KeyKind.UP, gap = 1f), Key("⇱", kind = KeyKind.HOME, gap = 1f)),
        listOf(Key("◀", kind = KeyKind.LEFT, gap = 1f), Key("◎", kind = KeyKind.SELECT), Key("▶", kind = KeyKind.RIGHT), Key("⇲", kind = KeyKind.END)),
        listOf(Key("▼", kind = KeyKind.DOWN, gap = 2f), Key("↶", kind = KeyKind.UNDO, gap = 1f)),
        listOf(Key("⇟", kind = KeyKind.PAGE_DOWN), Key("↷", kind = KeyKind.REDO, gap = 3f)),
    )

    /** More keys (v2.2, for the wide inner screen): ⇥, ⇧ on both sides, a big ⏎, ? ! ; without holding. 14.9 wide. */
    fun more(numbers: NumberStyle, myRow: List<Key> = DEFAULT_MY_ROW, multi: List<String> = DEFAULT_MULTI,
             coder: Boolean = false, spanish: Boolean = false): List<List<Key>> = buildList {
        if (myRow.isNotEmpty()) add(myRow)
        if (coder) add(CODER_ROW)
        fun letters(s: String) = s.map { Key(it.toString(), weight = 1.1f) }
        if (numbers == NumberStyle.ROW)
            add(listOf(Key("#"), Key("@", weight = 0.95f)) + letters("1234567890") + Key("-", weight = 0.95f) + Key("/"))
        add(listOf(Key("⇥", "\t", 1.45f)) + letters("qwertyuiop") + Key("⌫", kind = KeyKind.BACKSPACE, weight = 2.45f))
        add(listOf(Key("⇪", kind = KeyKind.CAPS_LOCK, weight = 1.95f)) + letters(if (spanish) "asdfghjklñ" else "asdfghjkl") +
            Key("⏎", kind = KeyKind.ENTER, weight = if (spanish) 1.95f else 3.05f))
        add(listOf(Key("⇧", kind = KeyKind.SHIFT, weight = 2.5f)) + letters("zxcvbnm") + listOf(Key("'", weight = 1.1f), Key("?", weight = 1.1f)) +
            Key("⇧", kind = KeyKind.SHIFT, weight = 2.5f))
        add(listOf(Key("123", kind = KeyKind.MODE_NUMBERS, weight = 1.6f), multiKey(multi).copy(weight = 1.1f), Key(",", weight = 1.1f),
            Key("◀", kind = KeyKind.LEFT, weight = 1.1f), Key("space", " ", 5.2f, KeyKind.SPACE), Key("▶", kind = KeyKind.RIGHT, weight = 1.1f),
            Key(".", weight = 1.1f), Key("!", weight = 1.1f), Key(";", weight = 1.5f)))
    }

    /**
     * Split (v2.2, wide screens only): two halves, 6.8 wide each, that the keyboard tilts 8° with the inner ends lower.
     * The middle keys (5 6, t y, g h, b) are on both halves. ⏎ sits under ⌫ on the right; space is on both halves.
     */
    fun split(numbers: NumberStyle, multi: List<String> = DEFAULT_MULTI, spanish: Boolean = false): Pair<List<List<Key>>, List<List<Key>>> {
        fun c(s: String) = s.map { Key(it.toString()) }
        val left = buildList {
            if (numbers == NumberStyle.ROW) add(listOf(Key("@", weight = 0.8f)) + c("123456"))
            add(listOf(multiKey(multi).copy(weight = 0.8f)) + c("qwerty"))
            add(listOf(Key("⇪", kind = KeyKind.CAPS_LOCK, weight = 0.8f)) + c("asdfgh"))
            add(listOf(Key("⇧", kind = KeyKind.SHIFT, weight = 1.8f)) + c("zxcvb"))
            add(listOf(Key("123", kind = KeyKind.MODE_NUMBERS, weight = 1.3f), Key(","), Key("◀", kind = KeyKind.LEFT),
                Key("space", " ", 3.5f, KeyKind.SPACE)))
        }
        val right = buildList {
            if (numbers == NumberStyle.ROW) add(c("567890") + Key("-", weight = 0.8f))
            add(c("tyuiop") + Key("/", weight = 0.8f))
            add(c("ghjkl") + Key("⌫", kind = KeyKind.BACKSPACE, weight = 1.8f))
            add(c(if (spanish) "bnmñ'" else "bnm'?") + Key("⏎", kind = KeyKind.ENTER, weight = 1.8f))
            add(listOf(Key("space", " ", 4.8f, KeyKind.SPACE), Key("▶", kind = KeyKind.RIGHT), Key(".")))
        }
        return left to right
    }

    /** Phone-style keypad grid with the common number symbols beside it. */
    fun numbers(pad: PadLayout = PadLayout.PHONE): List<List<Key>> = listOf(
        chars(if (pad == PadLayout.PHONE) "123" else "789") + listOf(Key("+"), Key("%"), backspace),
        chars("456") + listOf(Key("-"), Key("$"), Key("⏎", kind = KeyKind.ENTER, weight = BACKSPACE_WEIGHT)),
        chars(if (pad == PadLayout.PHONE) "789" else "123") + listOf(Key("*"), Key("/"), Key("(", weight = BACKSPACE_WEIGHT)),
        listOf(Key(","), Key("0"), Key("."), Key("="), Key(":"), Key(")", weight = BACKSPACE_WEIGHT)),
        bottomRow(Key("ABC", kind = KeyKind.MODE_ABC, weight = 1.2f)),
    )

    /** Items on the 123 page's ⊕ key (raven575's drawing, 17:19 UTC 12-07): tap types +, hold lists the rest. */
    val CALC_ITEMS = listOf("+", "−", "×", "÷", "(", ")", "<", ">", "[", "]", "tan(", "sin(", "cos(")

    /**
     * The 123 page, four sections in straight rows and columns (raven575's drawing 17:19 UTC and words 17:25 UTC 12-07):
     * ⇥ over an arrow cross | the math key (two rows tall; hold for the grid) | the 10-key pad, 7 8 9 ⌫ on top and a
     * three-row ⏎, every other key one size | ↶ ↷ 🎙 ABC. Built with gaps and tall keys, drawn like a Layout Lab board.
     */
    fun calcPad(): List<List<Key>> {
        val p = 1.3f; val g = 0.4f
        fun n(c: String, gap: Float = 0f) = Key(c, weight = p, gap = gap)
        val math = Key("+−\n×÷", "+", kind = KeyKind.MULTI, weight = p, gap = 1f + g, items = CALC_ITEMS, tall = 2f)
        return listOf(
            listOf(Key("⇥", kind = KeyKind.TAB, weight = 3f), n("7", g + p + g), n("8"), n("9"), Key("⌫", kind = KeyKind.BACKSPACE, weight = p),
                Key("↶", kind = KeyKind.UNDO, weight = p, gap = g)),
            listOf(Key("▲", kind = KeyKind.UP, gap = 1f), math, n("4", g), n("5"), n("6"),
                Key("⏎", kind = KeyKind.ENTER, weight = p, tall = 3f), Key("↷", kind = KeyKind.REDO, weight = p, gap = g)),
            listOf(Key("◀", kind = KeyKind.LEFT), Key("▶", kind = KeyKind.RIGHT, gap = 1f), n("1", g), n("2"), n("3"),
                Key("🎙", kind = KeyKind.MIC, weight = p, gap = g)),
            // ABC sits bottom-left, where 123 is on the letters page, so the same thumb goes back (raven575 12-10).
            listOf(Key("ABC", kind = KeyKind.MODE_ABC), Key("▼", kind = KeyKind.DOWN), Key("␣", " ", kind = KeyKind.SPACE, weight = p, gap = 1f + g + p + g),
                n("0"), n(".")),
        )
    }

    fun symbols(): List<List<Key>> = listOf(
        chars("!@#$%^&*()") + backspace,
        chars("\"':;/\\|~_") + Key("⏎", kind = KeyKind.ENTER, weight = BACKSPACE_WEIGHT),
        chars("<>[]{}`+=") + Key("€", weight = BACKSPACE_WEIGHT),
        listOf(Key("¿"), Key("ñ"), Key("¡"), Key("£"), Key("¥"), Key("°"), Key("•"), Key("…"), Key("§"), Key("¶", weight = BACKSPACE_WEIGHT)),
        bottomRow(Key("ABC", kind = KeyKind.MODE_ABC, weight = 1.2f)),
    )

    /** The mode strip, with or without the emoji tab. */
    /**
     * The mode strip. The 🌐 switch and ⌄ hide keys are off by default because most phones already show them under
     * the keyboard (raven575, 11-21); phones without them can turn them on.
     */
    fun modeStrip(showEmoji: Boolean, showSystemKeys: Boolean = false): List<Key> = MODE_STRIP.filter {
        (showEmoji || it.kind != KeyKind.MODE_EMOJI) &&
            (showSystemKeys || (it.kind != KeyKind.SWITCH_KEYBOARD && it.kind != KeyKind.HIDE))
    }

    /**
     * Emoji page keys: only ⌫ and ⏎ under the emoji window, then the usual bottom row. The emoji themselves are a big
     * scrolling window with groups, recents and search (EmojiBook), drawn by the keyboard.
     */
    fun emoji(): List<List<Key>> = listOf(
        listOf(Key("⏎", kind = KeyKind.ENTER, weight = BACKSPACE_WEIGHT), Key("⌫", kind = KeyKind.BACKSPACE, weight = BACKSPACE_WEIGHT)),
        bottomRow(Key("ABC", kind = KeyKind.MODE_ABC, weight = 1.2f)),
    )

    /** Most recent first, no repeats, at most [max]. */
    fun rememberEmoji(recent: List<String>, used: String, max: Int = EmojiBook.DEFAULT_RECENT): List<String> =
        (listOf(used) + recent.filter { it != used }).take(max)

    fun forMode(
        mode: Mode, numbers: NumberStyle, myRow: List<Key> = DEFAULT_MY_ROW,
        pad: PadLayout = PadLayout.PHONE, multi: List<String> = DEFAULT_MULTI, coder: Boolean = false,
        style: LayoutStyle = LayoutStyle.CLASSIC, spanish: Boolean = false,
    ): List<List<Key>> = when (mode) {
        Mode.ABC, Mode.TAKES -> when (style.keys) {
            LayoutStyle.COMPACT -> compact(numbers, myRow, multi, coder, spanish)
            LayoutStyle.MORE -> more(numbers, myRow, multi, coder, spanish)
            LayoutStyle.CLASSIC -> abc(numbers, myRow, multi, coder)
            LayoutStyle.WINGS -> wings(myRow, multi, coder, spanish)
            else -> compact(numbers, myRow, multi, coder, spanish)
        }
        Mode.NUMBERS -> numbers(pad)
        Mode.SYMBOLS -> symbols()
        Mode.EMOJI -> emoji()
    }
}
