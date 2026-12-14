package com.herdofhelpers.helperboard.core

/** A point on the keyboard, in pixels. */
data class Pt(val x: Float, val y: Float)

/**
 * Swipe typing (raven575, 11-21), written here from scratch, offline. The finger's path is compared with the
 * path each word would draw through the key centres; the closest paths win, and common words break near-ties.
 * Words are only offered, the same as any suggestion: the best one is typed, the next ones wait in the word bar.
 */
class SwipeDecoder(private val keys: Map<Char, Pt>, private val keyWidth: Float, private val list: WordList) {
    private val samples = 32

    /**
     * The best words for a swipe, best first. Empty when the path is too short to be a swipe.
     *
     * Among the words whose paths fit about as well as the best one (within [CLOSE] key widths), the most common
     * word comes first (raven575 12-05: "and" came out "ans"; "assume the most common word, unless taught
     * otherwise"). [taught] maps a first guess to the word you picked instead last time: when that word fits too,
     * it comes first.
     */
    fun decode(path: List<Pt>, max: Int = 4, taught: Map<String, String> = emptyMap(), offset: Pt = Pt(0f, 0f),
               extra: List<String> = emptyList()): List<String> {
        if (path.size < 2 || keyWidth <= 0f) return emptyList()
        // Thumbs land a little off the key's middle, the same way each time: [offset] (in key widths) is where this
        // person's swipes start and end compared with the letters they meant, learned from swipes they kept.
        val moved = if (offset.x == 0f && offset.y == 0f) path else path.map { Pt(it.x - offset.x * keyWidth, it.y - offset.y * keyWidth) }
        val user = resample(moved)
        val start = nearestKeys(moved.first(), 3)
        val end = nearestKeys(moved.last(), 3)
        class Fit(val word: String, val rank: Int, val location: Double, val score: Double)
        val scored = ArrayList<Fit>()
        val plains = list.plainWords
        // Your own words (My words, 12-09: "silo" swiped as "solo" three times) count as fairly common words.
        val mine = extra.map { it.trim() }.filter { it.isNotEmpty() && (list.rankOf(it) ?: Int.MAX_VALUE) >= WordList.CORE }.distinctBy { it.lowercase() }
        fun consider(w: String, plain: String, rank: Int) {
            val letters = plain.replace("'", "")  // "isn't" is swiped as i-s-n-t (raven575, 12-05: offer contractions)
            if (letters.length < 2 || letters.any { it !in keys }) return
            if (letters.first() !in start || letters.last() !in end) return
            val ideal = resample(pathFor(letters) ?: return)
            var sum = 0.0
            for (i in 0 until samples) sum += dist(user[i], ideal[i])
            val location = sum / samples / keyWidth
            // Turns in the finger's path should match the word's letters: a straight swipe isn't "hello".
            val score = location + Math.log10(rank + 10.0) * 0.08
            scored.add(Fit(w, rank, location, score))
        }
        val core = list.coreWords
        for (i in core.indices) consider(core[i], plains[i], i)
        for (w in mine) consider(w, WordList.plain(w.lowercase()), MINE_RANK)
        if (scored.isEmpty()) return emptyList()
        val bestFit = scored.minOf { it.location }
        var common = scored.filter { it.location <= bestFit + CLOSE }.minByOrNull { it.rank }!!
        // The everyday base words ("and", "the", "you") win over a better-fitting rarer word from a wider window
        // (raven575 12-13: "sms" kept beating "and"), unless the swipe began and ended right on the rarer word's
        // first and last keys while missing the everyday word's: then it was meant.
        fun ends(w: String): Double {
            val l = WordList.plain(w.lowercase()).replace("'", "")
            val a = keys[l.first()] ?: return 9.0; val b = keys[l.last()] ?: return 9.0
            return maxOf(dist(moved.first(), a), dist(moved.last(), b)) / keyWidth
        }
        scored.filter { it.rank < TOP_RANK && it.location <= bestFit + TOP_CLOSE }.minByOrNull { it.rank }?.let { top ->
            if (top.rank < common.rank && !(ends(common.word) <= ON_KEY && ends(top.word) > OFF_KEY)) common = top
        }
        val ordered = (listOf(common) + scored.sortedBy { it.score }.filter { it !== common }).map { it.word }
        // A taught word only wins when it fits this swipe about as well as the best one. (raven575 12-07: "not" and
        // "bit" each taught to the other kept swapping places, whichever key the swipe started on.)
        val pick = taught[ordered[0].lowercase()]?.let { t -> scored.firstOrNull { it.word.equals(t, ignoreCase = true) && it.location <= bestFit + TAUGHT_CLOSE }?.word }
        val first = pick ?: ordered[0]
        // Same letters, different word ("well" / "we'll", "were" / "we're"): the swipe can't tell them apart, so the
        // twin is the first choice to tap (raven575's 12-11 log had it 2nd or 3rd, behind "el" and "ere").
        val firstPlain = WordList.plain(first.lowercase()).replace("'", "")
        val twins = scored.filter { it.word != first && WordList.plain(it.word.lowercase()).replace("'", "") == firstPlain }
            .sortedBy { it.rank }.map { it.word }
        // Rare short words ("tp", "tpp", "ere") filled the choices ahead of the word meant ("to" came 4th, 12-11 log).
        // They can still be the guess when nothing else fits; words from My words always stay.
        val mineSet = mine.map { it.lowercase() }.toSet()
        val rest = ordered.filter { it != first && it !in twins }
            .filter { w -> w.lowercase() in mineSet || !(w.replace("'", "").length <= 3 && (list.rankOf(w) ?: 0) > RARE_SHORT_RANK) }
        return (listOf(first) + twins + rest).take(max)
    }

    companion object {
        /** How much worse (in key widths, on average along the path) a common word's fit may be and still come first. */
        const val CLOSE = 0.3
        /** How much worse a taught word's fit may be and still come first. */
        const val TAUGHT_CLOSE = 0.45
        /** The most common words (base words like "and") come first when their fit is within this of the best. */
        const val TOP_RANK = 200
        const val TOP_CLOSE = 0.6
        /** "Started and stopped right on its keys": within this many key widths of the first and last letters. */
        const val ON_KEY = 0.3
        const val OFF_KEY = 0.55
        /** Short words (3 letters or fewer) rarer than this are left out of the choices: mostly letter strings, not words. */
        const val RARE_SHORT_RANK = 16_000
        /** Where a word from My words ranks among common words when a swipe fits several. */
        const val MINE_RANK = 3000
        /** The furthest a learned touch offset may move a swipe, in key widths. */
        const val MAX_OFFSET = 0.4f
    }

    /**
     * Where this swipe started and ended compared with the first and last letters of [word] (the word the person
     * kept), in key widths, or null when [word] has a letter that isn't on the board.
     */
    fun touchOffset(path: List<Pt>, word: String): Pt? {
        if (path.size < 2 || keyWidth <= 0f) return null
        val letters = WordList.plain(word).replace("'", "")
        if (letters.length < 2) return null
        val a = keys[letters.first()] ?: return null; val b = keys[letters.last()] ?: return null
        return Pt(((path.first().x - a.x) + (path.last().x - b.x)) / 2 / keyWidth, ((path.first().y - a.y) + (path.last().y - b.y)) / 2 / keyWidth)
    }

    /** The key-centre path for a word; double letters ("ll") draw one point. */
    private fun pathFor(letters: String): List<Pt>? {
        val pts = ArrayList<Pt>()
        var last: Char? = null
        for (c in letters) { if (c != last) pts.add(keys[c] ?: return null); last = c }
        return if (pts.size == 1) listOf(pts[0], pts[0]) else pts
    }

    private fun nearestKeys(p: Pt, n: Int): Set<Char> =
        keys.entries.sortedBy { dist(it.value, p) }.take(n).map { it.key }.toSet()

    private fun dist(a: Pt, b: Pt): Double { val dx = (a.x - b.x).toDouble(); val dy = (a.y - b.y).toDouble(); return Math.sqrt(dx * dx + dy * dy) }

    /** [samples] points spread evenly along the path. */
    fun resample(path: List<Pt>): List<Pt> {
        val total = (1 until path.size).sumOf { dist(path[it - 1], path[it]) }
        if (total == 0.0) return List(samples) { path.first() }
        val step = total / (samples - 1)
        val out = ArrayList<Pt>(samples).apply { add(path.first()) }
        var i = 1; var prev = path.first(); var carried = 0.0
        while (out.size < samples && i < path.size) {
            val cur = path[i]
            val d = dist(prev, cur)
            if (carried + d >= step && d > 0) {
                val t = ((step - carried) / d).toFloat()
                val np = Pt(prev.x + (cur.x - prev.x) * t, prev.y + (cur.y - prev.y) * t)
                out.add(np); prev = np; carried = 0.0
            } else { carried += d; prev = cur; i++ }
        }
        while (out.size < samples) out.add(path.last())
        return out
    }
}
