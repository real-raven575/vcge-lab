package com.herdofhelpers.helperlauncher.core

import java.text.Normalizer

/**
 * App drawer order and search. Search is forgiving on purpose (older eyes, shaky thumbs): case and accents are
 * ignored, and an app whose name starts with the words typed ranks above one that only contains them.
 */
object AppSearch {
    private val marks = Regex("\\p{Mn}+")

    /** Lower case, no accents, single spaces: "Café  Map" -> "cafe map". */
    fun fold(text: String): String =
        marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")
            .lowercase()
            .trim()
            .replace(Regex("\\s+"), " ")

    /** A to Z by name (ignoring case and accents), then by package so equal names keep a fixed order. */
    fun sorted(apps: List<AppEntry>): List<AppEntry> =
        apps.sortedWith(compareBy<AppEntry>({ fold(it.label) }, { it.packageName }, { it.activityName }))

    /**
     * 0 = no match. Higher is better: 3 = name starts with the query, 2 = a word in the name starts with it,
     * 1 = the name contains it, or every typed word starts some word in the name ("go ma" finds "Google Maps").
     */
    fun score(label: String, query: String): Int {
        val q = fold(query)
        if (q.isEmpty()) return 1
        val name = fold(label)
        if (name.startsWith(q)) return 3
        val words = name.split(' ')
        if (words.any { it.startsWith(q) }) return 2
        if (name.contains(q)) return 1
        val parts = q.split(' ')
        if (parts.size > 1 && parts.all { p -> words.any { it.startsWith(p) } }) return 1
        return 0
    }

    /** Apps that match [query], best first, then A to Z. An empty query returns every app A to Z. */
    fun search(apps: List<AppEntry>, query: String): List<AppEntry> {
        val scored = sorted(apps).map { it to score(it.label, query) }.filter { it.second > 0 }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    /** First letter for the drawer's letter headings; digits and symbols go under "#". */
    fun section(label: String): String {
        val c = fold(label).firstOrNull() ?: return "#"
        return if (c in 'a'..'z') c.uppercaseChar().toString() else "#"
    }
}
