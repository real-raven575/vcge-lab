package com.herdofhelpers.helperboard.core

/**
 * Hold a key for more choices (raven575, 11-21): the other case first, then accented letters, then symbols and
 * punctuation. The q row also offers its number, so digits are one hold away when the number row is off.
 */
object Alternates {
    private val extra = mapOf(
        "a" to "àáâäãåæª@", "b" to "", "c" to "ç©", "d" to "ð", "e" to "èéêëē€", "f" to "", "g" to "", "h" to "",
        "i" to "ìíîïī", "j" to "", "k" to "", "l" to "£", "m" to "µ", "n" to "ñ", "o" to "òóôöõøœº", "p" to "¶",
        "q" to "", "r" to "®", "s" to "ß$§", "t" to "™þ", "u" to "ùúûüū", "v" to "", "w" to "", "x" to "×",
        "y" to "ýÿ¥", "z" to "ž",
    )
    /**
     * What holding a letter types first, then its own accents (Creative v2.2, CRTV-0118, 12-04): q-p give 1-0,
     * a-l give @ # $ _ & - + ( ), z-m give * " ç : ; ! ?. The first one shows in the key's corner.
     */
    private val first = ("qwertyuiop".zip("1234567890") + "asdfghjkl".zip("@#\$_&-+()") + "zxcvbnm".zip("*\"ç:;!?"))
        .associate { (k, v) -> k.toString() to v.toString() }
    private val v22Accents = mapOf("e" to "éèêë", "y" to "ý", "u" to "úüù", "i" to "íïì", "o" to "óöò",
        "a" to "áàâä", "s" to "ß", "d" to "€£", "c" to "©", "n" to "ñ", "m" to "¿")
    private val rowNumbers = mapOf("q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5", "y" to "6",
        "u" to "7", "i" to "8", "o" to "9", "p" to "0")
    private val punctuation = mapOf(
        "," to listOf(";", ":", "„", "‚"),
        // ? and ! stay apart (tester T9): "." holds ? … ! in that order, never ! first.
        "." to listOf("?", "…", "!", "·", "•", ":"),
        "?" to listOf("¿", "¡", "‽"),
        "!" to listOf("¡", "‼"),
        ";" to listOf(":"), "#" to listOf("№"),
        "'" to listOf("\"", "`", "´", "‘", "’", "“", "”", "«", "»"),
        "(" to listOf("[", "{", "<"), ")" to listOf("]", "}", ">"),
        "-" to listOf("–", "—", "_", "=", "+", "~"),
        "@" to listOf(".com", ".org", ".net", "#", "&", "_"),
        ".com" to listOf(".net", ".org", ".edu", ".gov", ".co.uk", ".mx", ".es"),
        // The number row holds what a computer keyboard's Shift gives (raven575, 11-21): hold 9 for "(".
        "1" to listOf("!", "¹", "½", "¼"), "2" to listOf("@", "²", "⅔"), "3" to listOf("#", "³", "¾"),
        "4" to listOf("$", "€", "£", "¢"), "5" to listOf("%", "‰"), "6" to listOf("^"), "7" to listOf("&"),
        "8" to listOf("*", "•", "×"), "9" to listOf("(", "[", "{", "<"), "0" to listOf(")", "]", "}", ">", "°"),
        "$" to listOf("€", "£", "¥", "¢"), "%" to listOf("‰"),
        "*" to listOf("×", "•"), "/" to listOf("\\", "|", "÷"), "+" to listOf("±"), "=" to listOf("≠", "≈"),
    )

    /** The small mark shown in a key's corner: what holding it types first. Only for numbers and marks. */
    fun hint(label: String): String? =
        if (label.length == 1 && label[0].isLetter()) first[label.lowercase()] else punctuation[label]?.firstOrNull()

    /** The choices for a key whose label is [label]. [upper]: the keyboard is showing capitals right now. */
    fun forKey(label: String, upper: Boolean = false): List<String> {
        punctuation[label]?.let { return it }
        if (label.length != 1 || !label[0].isLetter()) return emptyList()
        val lower = label.lowercase()
        val other = if (upper) lower else lower.uppercase()
        val accents = (extra[lower] ?: "").map { it.toString() }
            .map { if (upper && it[0].isLetter()) it.uppercase() else it }
        val spec = (v22Accents[lower] ?: "").map { if (upper) it.uppercase() else it.toString() }
        return (listOfNotNull(first[lower]) + spec + listOf(other) + listOfNotNull(rowNumbers[lower]) + accents).distinct()
    }
}
