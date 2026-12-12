package com.herdofhelpers.helperboard.core

/** The few words a 📋 Paste chip shows of the copied text: enough to recognise it, never the whole thing (raven575 12-12). */
object PastePreview {
    fun of(text: String, maxChars: Int = 18): String {
        val one = text.replace(Regex("\\s+"), " ").trim()
        if (one.length <= maxChars) return "“$one”"
        val cut = one.take(maxChars).let { c -> c.lastIndexOf(' ').takeIf { it >= maxChars / 2 }?.let { c.take(it) } ?: c }
        return "“${cut.trimEnd()}…”"
    }
}
