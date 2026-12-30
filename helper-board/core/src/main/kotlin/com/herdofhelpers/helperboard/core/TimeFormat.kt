package com.herdofhelpers.helperboard.core

/**
 * Times and dates in spoken words come back in the speech engine's own style ("11.30 a.m.", "12/17/2026").
 * This rewrites them the way the person likes (raven575 18:21 UTC 12-17): ":" or ".", a leading 0, 12 hour,
 * 24 hour or four-digit military time, and how AM/PM is written. Numeric dates get the chosen order and mark.
 */
data class TimeStyle(
    /** Between hours and minutes: ":" or ".". */
    val sep: String = ":",
    /** Always two hour digits: 09:30. */
    val lead: Boolean = false,
    /** 12 = 11:30 AM, 24 = 23:30, 0 = military 2330 (always four digits, no AM/PM). */
    val clock: Int = 12,
    /** How AM/PM is written: one of [AMPM]. */
    val ampm: String = "AM",
    /** A space before AM/PM: 11:30 AM vs 11:30AM. */
    val ampmSpace: Boolean = true,
    /** Numeric dates: "MDY", "DMY" or "YMD"; "" leaves dates as they came. */
    val dateOrder: String = "",
    /** Between date parts: "/", "-" or ".". */
    val dateSep: String = "/",
) {
    fun encode() = listOf(sep, if (lead) "1" else "0", clock.toString(), ampm, if (ampmSpace) "1" else "0", dateOrder, dateSep).joinToString("|")

    companion object {
        /** AM written these ways; PM follows the same pattern. */
        val AMPM = listOf("AM", "am", "a.m.", "A.M.", "a", "A")
        fun decode(s: String?): TimeStyle = runCatching {
            val p = s!!.split("|")
            TimeStyle(p[0], p[1] == "1", p[2].toInt(), p[3], p[4] == "1", p[5], p[6])
        }.getOrDefault(TimeStyle())
        fun pmOf(am: String) = am.replace('a', 'p').replace('A', 'P')
    }
}

object TimeFormat {
    private const val MARK = "[aApP]\\.?\\s?[mM]\\.?"
    // 11:30, 11.30 or 11 then an optional AM/PM. A dot (or no minutes) only counts as a time with AM/PM or after
    // "at", "by", "until"...; otherwise "3.50" could be money.
    private val TIME = Regex("(?<![\\d.:])(\\d{1,2})(?:([:.])(\\d{2}))?(?:\\s?($MARK))?(?![\\d\\p{L}])")
    private val CUE = Regex("(?i)(?:\\b(?:at|by|until|till|til|from|around|about|before|after|to|and)\\s)$")
    private val DATE = Regex("(?<![\\d/.-])(\\d{1,4})([/.-])(\\d{1,2})\\2(\\d{2,4})(?![\\d/.-])")

    fun apply(text: String, st: TimeStyle): String = dates(times(text, st), st)

    private fun times(text: String, st: TimeStyle): String {
        val out = StringBuilder(); var last = 0
        for (m in TIME.findAll(text)) {
            val (hs, sepIn, ms, markIn) = m.destructured
            val h = hs.toInt(); val min = ms.ifEmpty { null }?.toInt()
            val hasMark = markIn.isNotEmpty()
            val cue = CUE.containsMatchIn(text.substring(0, m.range.first))
            val isTime = when {
                h > 24 || (min != null && min > 59) -> false
                hasMark -> h in 1..12
                sepIn == ":" -> true
                sepIn == "." -> cue && h <= 23  // "at 11.30"; "3.50" alone stays a number
                else -> false  // a bare number
            }
            if (!isTime) continue
            val pm = markIn.lowercase().startsWith("p")
            val am = hasMark && !pm
            var hh = h
            if (st.clock != 12 && hasMark) hh = when { pm && h < 12 -> h + 12; am && h == 12 -> 0; else -> h }
            val minutes = min ?: 0
            val body = when (st.clock) {
                0 -> "%02d%02d".format(hh, minutes)
                else -> (if (st.lead) "%02d".format(hh) else hh.toString()) +
                    (if (min != null || st.clock == 24) st.sep + "%02d".format(minutes) else "")
            }
            var mark = if (st.clock == 12 && hasMark) (if (st.ampmSpace) " " else "") + (if (pm) TimeStyle.pmOf(st.ampm) else st.ampm) else ""
            // "a.m." also ended the sentence ("11.30 a.m. Luckily"): keep that full stop when the new mark has none.
            val after = text.substring(m.range.last + 1)
            val endedSentence = markIn.endsWith(".") && (after.isEmpty() || Regex("^\\s+[\\p{Lu}\"]").containsMatchIn(after))
            if (endedSentence && !mark.endsWith(".")) mark += "."
            if (markIn.isEmpty() && st.clock == 12) mark = ""
            out.append(text, last, m.range.first).append(body).append(mark)
            last = m.range.last + 1
            // No ". ." when the new mark ends in a dot and the old text already had one after it.
            if (mark.endsWith(".") && after.startsWith(".")) last++
        }
        return out.append(text.substring(last)).toString()
    }

    private fun dates(text: String, st: TimeStyle): String {
        if (st.dateOrder.isEmpty()) return text
        return DATE.replace(text) { m ->
            val (a, sep, b, c) = m.destructured
            // Read the date as it came: year first if 4 digits lead, else month/day/year (English speech engines).
            val (y, mo, d) = if (a.length == 4) Triple(a, b, c) else Triple(c, a, b)
            if (sep == "." && a.length != 4) return@replace m.value  // 1.5.20 could be a version number
            val mi = mo.toIntOrNull() ?: return@replace m.value; val di = d.toIntOrNull() ?: return@replace m.value
            if (mi !in 1..12 || di !in 1..31) return@replace m.value
            val s = st.dateSep
            when (st.dateOrder) {
                "DMY" -> "$d$s$mo$s$y"
                "YMD" -> "$y$s${mo.padStart(2, '0')}$s${d.padStart(2, '0')}"
                else -> "$mo$s$d$s$y"
            }
        }
    }
}
