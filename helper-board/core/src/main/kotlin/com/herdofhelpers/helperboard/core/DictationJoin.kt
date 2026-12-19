package com.herdofhelpers.helperboard.core

/**
 * Tidies each spoken part before it is typed (raven575, 11-23: dictation came out as "I put the The What's that gift
 * Coupon Whatever the free ... Being paced Uh one after another").
 *
 * Live voice sends one part per pause, and the phone's recognizer treats every part as a new sentence: it gives it a
 * capital letter. Parts also share a little padded sound at their edges, so a word can come out twice. This:
 *  - lower-cases a part's first letter unless the text before it ends a sentence (or is empty), keeping "I" and
 *    words the recognizer wrote in capitals all through (names like "NASA");
 *  - drops the part's first word when it repeats the word just typed ("the The" becomes "the");
 *  - drops filler sounds ("uh", "um", "er", "ah", "hmm") when [dropFillers] is on.
 * Nothing else is changed: dictated words are never autocorrected (tester T7).
 */
object DictationJoin {
    /**
     * Whisper sometimes loops and writes a long stretch twice in a row (raven575 12-13 take: about 30 words came out
     * twice, the cloud read had them once). Drops the second copy of any run of [minWords]+ words that repeats right
     * away, allowing up to 2 stray words between the copies. Short repeats ("let's do let's do") are left alone.
     */
    fun dropLoops(text: String, minWords: Int = 6): String {
        val toks = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        fun norm(t: String) = t.lowercase().trim { !it.isLetterOrDigit() && it != '\'' }
        var changed = true
        while (changed) {
            changed = false
            val n = toks.map(::norm)
            search@ for (len in (n.size / 2) downTo minWords) for (i in 0..n.size - 2 * len) for (gap in 0..2) {
                val j = i + len + gap
                if (j + len > n.size) continue
                if ((0 until len).all { n[i + it] == n[j + it] }) {
                    for (k in 0 until len + gap) toks.removeAt(i + len)
                    changed = true; break@search
                }
            }
        }
        return toks.joinToString(" ")
    }

    private val fillers = setOf("uh", "um", "umm", "uhm", "er", "erm", "ah", "hmm", "mm")

    fun clean(part: String, before: CharSequence, dropFillers: Boolean = true): String {
        var words = part.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (dropFillers) words = words.filter { it.lowercase().trimEnd(',', '.') !in fillers }
        if (words.isEmpty()) return ""

        val prev = before.trimEnd()
        val lastWord = prev.split(Regex("\\s+")).lastOrNull()?.trimEnd(',', '.', '!', '?').orEmpty()
        if (lastWord.isNotEmpty() && words[0].trimEnd(',', '.').equals(lastWord, ignoreCase = true)) words = words.drop(1)
        if (words.isEmpty()) return ""

        // "6 p.m." ends with a dot but not a sentence: the part after it stays lower-case.
        val sentenceStart = prev.isEmpty() || (prev.last() in ".!?\n" && !ABBREVIATION_END.containsMatchIn(prev))
        val first = words[0]
        val keepCap = sentenceStart || first == "I" || first.startsWith("I'") ||
            (first.length > 1 && first.all { !it.isLetter() || it.isUpperCase() })
        // The text already in the box decides: a new sentence starts with a capital, mid-sentence words don't.
        val fixed = if (sentenceStart) first.replaceFirstChar { it.uppercaseChar() }
            else if (keepCap) first else first.replaceFirstChar { it.lowercaseChar() }
        return times((listOf(fixed) + words.drop(1)).joinToString(" "))
    }

    /**
     * The engine ends every part with "." or "?" as if it were a whole sentence, so one sentence said with small
     * pauses came out "We are going to have time. From. About 6 p.m. Until." (raven575 test takes, 12-05). A part's
     * end mark is held back and only typed when the next pause is at least this long, or when talking stops.
     */
    const val SENTENCE_PAUSE_MS = 1200L

    /** Splits a trailing "." or "?" off a part (not "!", "…" or a closing "p.m."). Returns (text, mark or null). */
    fun holdEnd(part: String): Pair<String, Char?> {
        val t = part.trimEnd()
        if (t.isEmpty()) return t to null
        val last = t.last()
        if (last != '.' && last != '?') return t to null
        if (last == '.' && (t.endsWith("..") || ABBREVIATION_END.containsMatchIn(t))) return t to null
        return t.dropLast(1).trimEnd() to last
    }

    private val ABBREVIATION_END = Regex("""(?i)\b(?:[ap]\.m|mr|mrs|ms|dr|st|etc|vs|jr|sr)\.$""")

    /** "8, 15 p.m." and "8 15 pm" become "8:15 p.m." / "8:15 pm" (a spoken time the engine split). */
    fun times(text: String): String = TIME.replace(text) { m -> "${m.groupValues[1]}:${m.groupValues[2]} ${m.groupValues[3]}" }

    private val TIME = Regex("""\b(1[0-2]|0?[1-9]),? ([0-5]\d) ((?i:[ap]\.?m\.?))""")

    /**
     * The take's saved text from its parts, each with the pause before it in ms: same seams as live typing, so the
     * Take Vault reads like what was typed.
     */
    fun joinParts(parts: List<Pair<String, Long>>): String {
        val out = StringBuilder()
        var held: Char? = null
        for ((text, gapMs) in parts) {
            if (held != null && gapMs >= SENTENCE_PAUSE_MS) out.append(held)
            held = null
            val clean = clean(text, out)
            if (clean.isEmpty()) continue
            val (body, mark) = holdEnd(clean)
            if (out.isNotEmpty()) out.append(' ')
            out.append(body)
            held = mark
        }
        if (held != null) out.append(held)
        return out.toString().trim()
    }
}
