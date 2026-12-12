package com.herdofhelpers.helperboard.core

/**
 * Turns spoken lists into written ones (raven575 12-09: other voice keyboards do lists; Whisper writes plain
 * sentences). Two ways in:
 *  - spoken cues: "number one … number two …" (or "1. … 2. …" as Whisper sometimes writes them) become a
 *    numbered list; "bullet … bullet …" / "next bullet …" become a "• " list. Needs at least two items.
 *  - a counted lead-in: "three things … X, Y, and Z" (two to nine items, the count must match) becomes a
 *    numbered list under the lead-in. Anything that doesn't add up is left exactly as it was.
 */
object DictationLists {
    private val numberWords = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
    private fun num(w: String): Int? = w.toIntOrNull() ?: numberWords.indexOf(w.lowercase()).takeIf { it >= 0 }?.plus(1)

    fun format(text: String): String = spokenNumbers(text) ?: spokenBullets(text) ?: countedList(text) ?: text

    private fun lines(lead: String, items: List<String>, mark: (Int) -> String): String {
        val head = lead.trim().trimEnd(',', ';')
        val body = items.mapIndexed { i, it -> mark(i) + tidy(it) }.joinToString("\n")
        return if (head.isEmpty()) body else (if (head.last() in ".:?!") head else "$head:") + "\n" + body
    }

    /** An item without its joining words and end marks, starting with a capital. */
    private fun tidy(item: String): String {
        var t = item.trim().trim(',', ';', '.', ':').trim()
        t = t.removePrefix("and ").removePrefix("And ").trim()
        return t.replaceFirstChar { it.uppercase() }
    }

    private val numberCue = Regex("(?i)(?:\\bnumber\\s+(one|two|three|four|five|six|seven|eight|nine|ten|\\d)\\b[,.:]?|(?<![\\w.])(\\d)\\.(?=\\s))\\s*")

    private fun spokenNumbers(text: String): String? {
        val cues = numberCue.findAll(text).toList()
        if (cues.size < 2) return null
        // Must count up from 1 with no gaps, or it's just a number in a sentence.
        val ns = cues.map { num(it.groupValues[1].ifEmpty { it.groupValues[2] }) }
        if (ns.withIndex().any { (i, n) -> n != i + 1 }) return null
        val items = cues.mapIndexed { i, m -> text.substring(m.range.last + 1, if (i + 1 < cues.size) cues[i + 1].range.first else text.length) }
        if (items.any { it.isBlank() }) return null
        return lines(text.substring(0, cues[0].range.first), items) { "${it + 1}. " }
    }

    private val bulletCue = Regex("(?i)\\b(?:next\\s+)?bullet(?:\\s+point)?\\b[,.:]?\\s*")

    private fun spokenBullets(text: String): String? {
        val cues = bulletCue.findAll(text).toList()
        if (cues.size < 2) return null
        val items = cues.mapIndexed { i, m -> text.substring(m.range.last + 1, if (i + 1 < cues.size) cues[i + 1].range.first else text.length) }
        if (items.any { it.isBlank() }) return null
        return lines(text.substring(0, cues[0].range.first), items) { "• " }
    }

    private val leadIn = Regex("(?i)\\b(two|three|four|five|six|seven|eight|nine|\\d) (things|items|steps|tasks|stops|errands)\\b[^.?!:]*[.?!:]\\s*")

    private fun countedList(text: String): String? {
        val m = leadIn.find(text) ?: return null
        val want = num(m.groupValues[1]) ?: return null
        if (want !in 2..9) return null
        val rest = text.substring(m.range.last + 1)
        // The list is the next sentence: "X, Y, and Z." Whatever follows stays as a sentence after it.
        val end = Regex("[.?!](\\s|$)").find(rest)?.range?.first ?: rest.length
        val sentence = rest.substring(0, end)
        val parts = sentence.split(Regex(",\\s*(?:and\\s+|or\\s+)?|\\s+and\\s+(?=[^,]*$)")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size != want) return null
        val after = rest.substring(minOf(rest.length, end + 1)).trim()
        val list = lines(text.substring(0, m.range.last + 1), parts) { "${it + 1}. " }
        return if (after.isEmpty()) list else "$list\n$after"
    }
}
