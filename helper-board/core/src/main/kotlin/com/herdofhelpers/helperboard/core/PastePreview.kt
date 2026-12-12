package com.herdofhelpers.helperboard.core

/** The few words a 📋 Paste chip shows of the copied text: enough to recognise it, never the whole thing (raven575 12-12). */
object PastePreview {
    fun of(text: String, maxChars: Int = 18): String {
        val one = text.replace(Regex("\\s+"), " ").trim()
        if (one.length <= maxChars) return "“$one”"
        val cut = one.take(maxChars).let { c -> c.lastIndexOf(' ').takeIf { it >= maxChars / 2 }?.let { c.take(it) } ?: c }
        return "“${cut.trimEnd()}…”"
    }

    /** The first 2 or 3 words, for the chip once it has shrunk. */
    fun words(text: String, max: Int = 3): String {
        val w = text.replace(Regex("\\s+"), " ").trim().split(' ')
        val take = if (w.take(3).sumOf { it.length } > 16) 2 else max
        return "“" + w.take(take).joinToString(" ") + (if (w.size > take) "…" else "") + "”"
    }

    /** A short tag saying it's the whole copied item: "· 6 lines", "· number", or "· all". */
    fun tag(text: String): String {
        val lines = text.trim().lines().size
        return when {
            lines > 1 -> " · $lines lines"
            text.trim().matches(Regex("[+\\d\\s().,-]{3,}")) -> " · number"
            else -> " · all"
        }
    }
}
