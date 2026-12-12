package com.herdofhelpers.helperboard.core

/**
 * "Say it, spell it once" (raven575, 11-23/24: a name the voice kept mishearing nearly put the wrong email address on
 * a draft). The person teaches a word once: how it sounds ("Alex") and how it is spelled ("Aleks"). Dictated words
 * are then compared by sound:
 *  - a sure match (the taught word itself, or the same sound key) is typed the taught way;
 *  - a near match (one sound apart) is left alone and offered as a "Did you mean…?" choice; tapping it also
 *    teaches that spelling of the sound, so next time it is sure.
 * Examples use made-up names only; the person's real list stays on the phone.
 */
class SpellOnce(entries: List<Pair<String, String>>) {
    data class Entry(val soundsLike: String, val spelled: String) {
        internal val keys = setOf(soundKey(soundsLike), soundKey(spelled)).filter { it.isNotEmpty() }.toSet()
    }
    data class Result(val text: String, val changed: List<Pair<String, String>>, val askAbout: List<Pair<String, String>>)

    val entries = entries.filter { it.first.isNotBlank() && it.second.isNotBlank() }.map { Entry(it.first.trim(), it.second.trim()) }

    /**
     * Fixes sure matches in [text]; near matches come back in [Result.askAbout] as (heard, taught spelling).
     * [isCommon] says a word is an everyday word (the keyboard's word list): those are only changed when they are
     * the taught word itself, never by a sound match, and never asked about (raven575 12-09: a taught name was
     * offered on everyday words over and over).
     */
    fun apply(text: String, isCommon: (String) -> Boolean = { false }): Result {
        if (entries.isEmpty()) return Result(text, emptyList(), emptyList())
        val changed = ArrayList<Pair<String, String>>(); val ask = ArrayList<Pair<String, String>>()
        val out = Regex("[\\p{L}']+").replace(text) { m ->
            val heard = m.value
            if (heard.length < 2) return@replace heard
            val key = soundKey(heard)
            // Sure: the very word taught, or the same sounds ("Alecks" for "Alex"). raven575 11-24/12-01: a taught
            // name still came out the phone's way, so the same sounds now count even when the vowels differ.
            // One sound apart might be a different word, so it asks (only for keys of 3+ sounds: two-sound keys like
            // "call" and "Kasha" are too short to tell apart).
            val exact = entries.firstOrNull { e -> heard.equals(e.soundsLike, true) || heard.equals(e.spelled, true) }
            val common = exact == null && isCommon(heard.lowercase())
            val sure = exact ?: if (common) null else entries.firstOrNull { e -> key in e.keys }
            if (sure != null) {
                if (!heard.equals(sure.spelled, true)) changed += heard to sure.spelled
                return@replace sure.spelled
            }
            if (!common && key.length >= 2) entries.firstOrNull { e -> e.keys.any { maxOf(key.length, it.length) >= 3 && oneApart(key, it) } }
                ?.let { if (!heard.equals(it.spelled, true)) ask += heard to it.spelled }
            heard
        }
        return Result(out, changed, ask)
    }

    companion object {
        /** Lines "sounds like = spelled" (Settings) to pairs; lines without "=" are skipped. */
        fun parse(lines: String): List<Pair<String, String>> = lines.lines().flatMap { l ->
            val i = l.indexOf('=')
            if (i < 0) emptyList() else {
                val spelled = l.substring(i + 1).trim()
                // Several sound-alikes may share one spelling: "Alex, Alix = Aleks".
                l.substring(0, i).split(',').map { it.trim() to spelled }
            }
        }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }

        /** The list with [heard] added as another way the phone writes [spelled] (after a "Did you mean" tap). */
        fun learn(lines: String, heard: String, spelled: String): String {
            val pairs = parse(lines)
            if (pairs.any { it.first.equals(heard, true) }) return lines
            return format(pairs + (heard to spelled))
        }

        /** The list with [heard] now spelled [spelled], replacing any older spelling for it (the Add form, 12-01). */
        fun teach(lines: String, heard: String, spelled: String): String {
            val h = heard.trim(); val sp = spelled.trim()
            if (h.isEmpty() || sp.isEmpty() || '=' in h || '=' in sp) return lines
            return format(parse(lines).filterNot { it.first.equals(h, true) } + (h to sp))
        }

        /** The list without the sound-alike [heard] (the 🗑 button). */
        fun forget(lines: String, heard: String): String = format(parse(lines).filterNot { it.first.equals(heard, true) })

        /** Pairs back to lines, sound-alikes that share a spelling on one line: "Alex, Alix = Aleks". */
        fun format(pairs: List<Pair<String, String>>): String = pairs.groupBy({ it.second }, { it.first })
            .entries.joinToString("\n") { (sp, alikes) -> alikes.joinToString(", ") + " = " + sp }

        /**
         * A rough English sound key: letters that sound alike map to one symbol, vowels after the first letter and
         * doubled letters drop out. "Aleks", "Alex" and "Alecks" all give the same key. Made for short names, not a
         * full phonetics engine.
         */
        fun soundKey(word: String): String {
            var w = word.lowercase().filter { it in 'a'..'z' }
            if (w.isEmpty()) return ""
            w = w.replace("ph", "f").replace("ck", "k").replace("cks", "x").replace("ks", "x").replace("cs", "x")
                .replace("sch", "s").replace("sh", "s").replace("ch", "C").replace("tch", "C").replace("th", "0")
                .replace("gh", "").replace("kn", "n").replace("wr", "r").replace("qu", "kw").replace("dg", "j")
                .replace("ce", "se").replace("ci", "si").replace("cy", "sy").replace("ge", "je").replace("gi", "ji")
            val map = mapOf('c' to 'k', 'q' to 'k', 'z' to 's', 'v' to 'f', 'y' to 'i', 'w' to 'u', 'j' to 'j', 'x' to 'x')
            val sb = StringBuilder()
            for ((i, ch0) in w.withIndex()) {
                val ch = map[ch0] ?: ch0
                val vowel = ch in "aeiou"
                if (i > 0 && vowel) continue
                if (sb.isNotEmpty() && sb.last() == (if (i == 0 && vowel) 'A' else ch)) continue
                sb.append(if (i == 0 && vowel) 'A' else ch)
            }
            return sb.toString()
        }

        /** True when [a] and [b] differ by one added, dropped or changed sound. */
        fun oneApart(a: String, b: String): Boolean {
            if (a == b || kotlin.math.abs(a.length - b.length) > 1) return false
            var i = 0; var j = 0; var edits = 0
            while (i < a.length && j < b.length) {
                if (a[i] == b[j]) { i++; j++; continue }
                if (++edits > 1) return false
                when { a.length > b.length -> i++; a.length < b.length -> j++; else -> { i++; j++ } }
            }
            return edits + (a.length - i) + (b.length - j) <= 1
        }
    }
}
