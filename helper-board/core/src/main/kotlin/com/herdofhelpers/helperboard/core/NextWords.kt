package com.herdofhelpers.helperboard.core

/**
 * Guesses the next word before you type it, and puts likely ones first while you type (raven575 12-09: "a line of
 * most likely next words ... then as you start typing, it changes"). It learns which word you type after which, on
 * this phone only, and starts from a small built-in set of everyday pairs (written by hand for Helper Board).
 * Nothing is learned in private boxes; the caller checks that.
 */
class NextWords(saved: String = "") {
    /** previous word -> (next word -> count), all lower case. */
    private val pairs = HashMap<String, HashMap<String, Int>>()

    init {
        for (line in saved.lines()) {
            val parts = line.split('\t')
            if (parts.size == 3) parts[2].toIntOrNull()?.let { pairs.getOrPut(parts[0]) { HashMap() }[parts[1]] = it }
        }
    }

    /** Remembers that [next] came after [prev] ("" = the start of a sentence). */
    fun learn(prev: String, next: String) {
        val p = prev.lowercase(); val n = next.lowercase()
        if (n.isEmpty() || !n.all { it.isLetter() || it == '\'' }) return
        val m = pairs.getOrPut(p) { HashMap() }
        m[n] = (m[n] ?: 0) + 1
        if (m.size > MAX_PER_WORD) m.minByOrNull { it.value }?.let { m.remove(it.key) }
        if (pairs.size > MAX_WORDS) pairs.keys.firstOrNull { it != p }?.let { pairs.remove(it) }
    }

    /**
     * Up to [max] words likely after [prev] ("" = start of a sentence) that begin with [prefix]: yours first (most
     * used), then the built-in ones, then [fallback] (the common-word list's own completions).
     */
    fun guess(prev: String, prefix: String = "", max: Int = 3, fallback: List<String> = emptyList()): List<String> {
        val p = prev.lowercase(); val pre = prefix.lowercase()
        val mine = pairs[p].orEmpty().entries.sortedByDescending { it.value }.map { it.key }
        val built = BUILT_IN[p].orEmpty().map { it.lowercase() }
        return (mine + built + bySentence(p) + fallback.map { it.lowercase() })
            .filter { it.startsWith(pre) && it != pre }
            .distinct().take(max)
    }

    /** One "prev<TAB>next<TAB>count" line per pair, for saving. */
    fun serialize(): String = pairs.entries.flatMap { (p, m) -> m.entries.map { (n, c) -> "$p\t$n\t$c" } }.joinToString("\n")

    companion object {
        const val MAX_PER_WORD = 12
        const val MAX_WORDS = 4000

        /** The word before the cursor's current word, and that word: ("" at a sentence start). */
        fun context(before: String): Pair<String, String> {
            val text = before.takeLast(120)
            val m = Regex("([\\p{L}']+)?([^\\p{L}']*)([\\p{L}']*)$").find(text) ?: return "" to ""
            val gap = m.groupValues[2]
            val prev = if (m.groupValues[1].isEmpty() || gap.any { it in ".?!\n" }) "" else m.groupValues[1]
            return prev to m.groupValues[3]
        }

        /**
         * When neither you nor the built-in pairs know the last word, guess from how sentences are built (raven575
         * 12-12: "based on the dictionary and the way that sentences are constructed"): after "the" or "my" comes a
         * thing, after "to" or "with" comes "the", after "he" or "they" comes a verb, and so on.
         */
        fun bySentence(prev: String): List<String> {
            val p = prev.lowercase()
            return when {
                p.isEmpty() -> emptyList()
                p in SUBJECT_ONE -> listOf("is", "was", "has", "will", "can", "said")
                p in SUBJECT_MANY -> listOf("are", "were", "have", "will", "can", "said")
                p in DETERMINER -> listOf("best", "first", "next", "same", "other", "new", "time", "way")
                p in PREPOSITION -> listOf("the", "my", "a", "your", "this", "me", "you", "it")
                p in HELPER_VERB -> listOf("be", "have", "not", "you", "do", "get")
                p.endsWith("ing") -> listOf("the", "to", "a", "it", "my", "with")
                p.endsWith("ed") -> listOf("the", "to", "it", "a", "by", "my")
                p.endsWith("ly") -> listOf("the", "a", "be", "to", "good", "done")
                else -> listOf("and", "is", "to", "of", "for", "that")
            }
        }
        private val SUBJECT_ONE = setOf("he", "she", "it", "this", "that", "everyone", "someone", "nobody", "there")
        private val SUBJECT_MANY = setOf("they", "we", "you", "people", "these", "those")
        private val DETERMINER = setOf("the", "a", "an", "my", "your", "our", "his", "her", "their", "its", "this", "that",
            "these", "those", "some", "any", "every", "each", "no", "another", "which", "what")
        private val PREPOSITION = setOf("to", "of", "in", "on", "for", "at", "with", "from", "about", "by", "into", "over",
            "after", "before", "under", "between", "through", "without", "like", "near")
        private val HELPER_VERB = setOf("will", "would", "can", "could", "should", "might", "must", "may", "shall",
            "won't", "can't", "don't", "didn't", "doesn't", "wouldn't", "couldn't", "shouldn't")

        /** Everyday English pairs to start from (hand-written; the person's own typing soon outranks them). */
        val BUILT_IN: Map<String, List<String>> = mapOf(
            "" to listOf("I", "The", "Thanks", "Hi", "We", "It", "Can", "What"),
            "i" to listOf("am", "think", "have", "will", "was", "don't", "need", "can"),
            "i'm" to listOf("going", "not", "sure", "so", "on"),
            "you" to listOf("are", "can", "have", "know", "want", "for"),
            "thank" to listOf("you"), "thanks" to listOf("for", "so", "again"),
            "can" to listOf("you", "I", "we", "be"), "will" to listOf("be", "you", "do"),
            "to" to listOf("the", "be", "do", "get", "go", "see", "make"),
            "of" to listOf("the", "my", "a", "this", "it"), "in" to listOf("the", "a", "my", "this"),
            "on" to listOf("the", "my", "it", "a"), "for" to listOf("the", "you", "a", "me", "my"),
            "at" to listOf("the", "home", "work"), "with" to listOf("the", "you", "my", "a"),
            "going" to listOf("to"), "want" to listOf("to"), "need" to listOf("to"), "have" to listOf("a", "to", "been", "you"),
            "it" to listOf("is", "was", "will", "would"), "it's" to listOf("a", "not", "the", "going"),
            "is" to listOf("a", "the", "it", "not"), "was" to listOf("a", "the", "it", "not"),
            "are" to listOf("you", "the", "we", "going"), "we" to listOf("are", "can", "have", "will", "need"),
            "the" to listOf("same", "best", "first", "other", "way"), "a" to listOf("lot", "few", "little", "good"),
            "let" to listOf("me", "us"), "let's" to listOf("go", "see", "do"), "see" to listOf("you", "if", "the"),
            "how" to listOf("are", "do", "is", "about"), "what" to listOf("is", "do", "are", "about"),
            "do" to listOf("you", "not", "it"), "don't" to listOf("know", "have", "want", "think"),
            "good" to listOf("morning", "night", "luck"), "love" to listOf("you"), "on my" to listOf("way"),
            "my" to listOf("way", "phone", "name", "own"), "this" to listOf("is", "morning", "week"),
            "and" to listOf("I", "the", "then", "we"), "but" to listOf("I", "the", "it"),
            "so" to listOf("much", "I", "we"), "please" to listOf("let"), "talk" to listOf("to", "soon"),
            "be" to listOf("a", "the", "there", "able"), "get" to listOf("the", "a", "it", "back"),
            "just" to listOf("a", "wanted", "the"), "how's" to listOf("it"), "that" to listOf("is", "I", "you", "the"),
        )
    }
}
