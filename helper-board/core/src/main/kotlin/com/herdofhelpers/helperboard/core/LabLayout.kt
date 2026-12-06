package com.herdofhelpers.helperboard.core

/**
 * A key layout made in the Layout Lab page (testbench/www/layout-lab.html) and pasted into Settings.
 * Format: {"format":"helper-board-layout","version":1,"name":..,"rows":[{"h":48,"keys":[{"l","o","k","w","g"}]}]}
 * l = what the key shows, o = what it types, k = KeyKind name, w = width in letters, g = space before it,
 * m = a ✦ multi-key's items (tap types the first, hold shows all).
 * Optional "face":{"lx","ly","hx","hy"} places the letter and the hold mark on every key (see [KeyFace]).
 * A row shorter than the widest gets the rest as empty space at its end, the same as the Lab draws it.
 *
 * Arc and Split (raven575 02:26 UTC 12-06): optional "style" is "plain", "arc" or "split"; left out, the board follows
 * the style picked in Settings. "bend" = how far Arc lifts the ends of the letter rows (dp, 0..40, standard 14).
 * "tilt" = how far each Split half turns (degrees, 0..15, standard 8). On Split, a row's "c" is the key where the
 * right half starts (left out: the key nearest the middle), and a key with "b":true shows on both halves.
 *
 * Turn and tall keys (raven575 16:29 UTC 12-06): a key's "t" turns it (degrees, -45..45, clockwise is +), and its "s"
 * makes it 1 to 3 rows tall. A tall key hangs down into the rows below at the same place across; those rows make
 * room for it, so their keys move along to the right of it (see [place]).
 */
/**
 * Where the writing sits on every key, as parts of the key's width and height.
 * [lx], [ly]: the main letter's nudge from the middle (-0.35..0.35). [hx], [hy]: the centre of the small hold mark (0.1..0.9).
 */
data class KeyFace(val lx: Float = 0f, val ly: Float = 0f, val hx: Float = 0.8f, val hy: Float = 0.24f) {
    companion object {
        fun of(m: Map<*, *>?): KeyFace {
            fun f(k: String, d: Float, lo: Float, hi: Float) = ((m?.get(k) as? Double)?.toFloat() ?: d).coerceIn(lo, hi)
            val d = KeyFace()
            return KeyFace(f("lx", d.lx, -0.35f, 0.35f), f("ly", d.ly, -0.35f, 0.35f), f("hx", d.hx, 0.1f, 0.9f), f("hy", d.hy, 0.1f, 0.9f))
        }
    }
}

/** One place in a laid-out Lab row: a key, or a hole for a tall key from above (key = null). See [LabLayout.place]. */
data class Slot(val key: Key?, val space: Float, val weight: Float, val owner: Pair<Int, Int>? = null)

data class LabLayout(
    val name: String, val rows: List<List<Key>>, val heightsDp: List<Int>, val face: KeyFace = KeyFace(),
    /** null = follow the style picked in Settings; COMPACT = always plain; ARC or SPLIT = always that. */
    val style: LayoutStyle? = null,
    val bendDp: Int = BEND, val tiltDeg: Float = TILT,
    /** Per row: the index of the first key on the right half (null = nearest the middle). */
    val cuts: List<Int?> = emptyList(),
    /** Keys (row, index) that show on both halves. */
    val both: Set<Pair<Int, Int>> = emptySet(),
) {
    val widest: Float get() = place(rows).maxOf { slots(it) }

    /** Where the right half starts in row [r]: the saved cut, else the first key whose middle is past half the row. */
    fun cut(r: Int): Int {
        val keys = rows[r]
        cuts.getOrNull(r)?.let { return it.coerceIn(0, keys.size) }
        val half = units(keys) / 2
        var run = 0f
        keys.forEachIndexed { i, k -> if (run + k.gap + k.weight / 2 > half) return i; run += k.gap + k.weight }
        return keys.size
    }

    /** The two halves for Split: each row cut in two, with "both" keys on each side. */
    fun halves(): Pair<List<List<Key>>, List<List<Key>>> {
        val l = ArrayList<List<Key>>(); val r = ArrayList<List<Key>>()
        rows.forEachIndexed { n, keys ->
            val c = cut(n)
            l += keys.filterIndexed { i, _ -> i < c || (n to i) in both }
            r += keys.filterIndexed { i, _ -> i >= c || (n to i) in both }.mapIndexed { i, k -> if (i == 0) k.copy(gap = 0f) else k }
        }
        return l to r
    }

    companion object {
        const val FORMAT = "helper-board-layout"
        const val BEND = 14
        const val TILT = 8f
        private val ALLOWED = setOf(
            KeyKind.CHAR, KeyKind.MULTI, KeyKind.SHIFT, KeyKind.BACKSPACE, KeyKind.ENTER, KeyKind.SPACE, KeyKind.MIC,
            KeyKind.LEFT, KeyKind.RIGHT, KeyKind.UNDO, KeyKind.CAPS_LOCK, KeyKind.MODE_NUMBERS, KeyKind.MODE_SYMBOLS,
            KeyKind.MODE_EMOJI, KeyKind.MODE_TAKES, KeyKind.SETTINGS,
        )

        fun units(row: List<Key>): Float = row.sumOf { (it.weight + it.gap).toDouble() }.toFloat()
        fun slots(row: List<Slot>): Float = row.sumOf { (it.space + it.weight).toDouble() }.toFloat()

        /**
         * Lays out rows that may hold tall keys. Each row becomes slots: a key with [Slot.space] before it, or a hole
         * (key = null) kept free for a tall key from a row above. A hole sits at the same place across as its key; when
         * a key of the lower row is already there, the hole goes right after it. [Slot.owner] = (row, index) of the tall
         * key, on its own slot and on each of its holes, so the drawing can stretch it from the first to the last.
         */
        fun place(rows: List<List<Key>>): List<List<Slot>> {
            class Hole(val start: Float, val w: Float, val owner: Pair<Int, Int>)
            val holes = List(rows.size) { ArrayList<Hole>() }
            return rows.mapIndexed { r, keys ->
                val out = ArrayList<Slot>()
                var x = 0f
                val waiting = holes[r].sortedBy { it.start }.toMutableList()
                fun hole(h: Hole) { val at = maxOf(x, h.start); out += Slot(null, at - x, h.w, h.owner); x = at + h.w }
                keys.forEachIndexed { i, k ->
                    while (waiting.isNotEmpty() && waiting[0].start <= x + k.gap + 0.01f) hole(waiting.removeAt(0))
                    val start = x + k.gap
                    out += Slot(k, k.gap, k.weight, if (k.rows > 1) r to i else null)
                    for (n in 1 until k.rows) if (r + n < rows.size) holes[r + n] += Hole(start, k.weight, r to i)
                    x = start + k.weight
                }
                waiting.forEach { hole(it) }
                out
            }
        }

        /** Reads Lab code. Returns the layout, or a plain-words reason it can't be used. */
        fun parse(text: String): Result<LabLayout> = runCatching {
            val top = MiniJson(text.trim()).read() as? Map<*, *> ?: fail("That isn't Layout Lab code.")
            if (top["format"] != FORMAT) fail("That isn't Layout Lab code.")
            val rowsIn = top["rows"] as? List<*> ?: fail("The code has no rows.")
            if (rowsIn.isEmpty() || rowsIn.size > 10) fail("A layout needs 1 to 10 rows.")
            val heights = mutableListOf<Int>()
            val cuts = mutableListOf<Int?>()
            val both = mutableSetOf<Pair<Int, Int>>()
            val rows = rowsIn.mapIndexed { r, rowAny ->
                val row = rowAny as? Map<*, *> ?: fail("Row ${r + 1} is broken.")
                heights += ((row["h"] as? Double) ?: 48.0).toInt().coerceIn(28, 80)
                cuts += (row["c"] as? Double)?.toInt()
                val keys = row["keys"] as? List<*> ?: fail("Row ${r + 1} has no keys.")
                if (keys.isEmpty() || keys.size > 20) fail("Row ${r + 1} needs 1 to 20 keys.")
                keys.mapIndexed { i, kAny ->
                    val k = kAny as? Map<*, *> ?: fail("A key in row ${r + 1} is broken.")
                    if (k["b"] == true) both += r to i
                    val kind = runCatching { KeyKind.valueOf(k["k"] as String) }.getOrNull()
                        ?.takeIf { it in ALLOWED } ?: fail("Row ${r + 1} has a key kind Helper Board doesn't know.")
                    val label = (k["l"] as? String)?.take(12) ?: ""
                    val out = (k["o"] as? String)?.take(24) ?: ""
                    if (kind == KeyKind.CHAR && out.isEmpty()) fail("A letter key in row ${r + 1} types nothing.")
                    val items = (k["m"] as? List<*>)?.filterIsInstance<String>()?.map { it.take(12) }?.filter { it.isNotEmpty() }
                        ?.take(12)?.takeIf { kind == KeyKind.MULTI && it.isNotEmpty() }
                    Key(
                        label = label, output = items?.first() ?: if (kind == KeyKind.CHAR || kind == KeyKind.MULTI) out else label,
                        items = items,
                        weight = ((k["w"] as? Double) ?: 1.0).toFloat().coerceIn(0.5f, 6f), kind = kind,
                        gap = ((k["g"] as? Double) ?: 0.0).toFloat().coerceIn(0f, 3f),
                        rows = ((k["s"] as? Double) ?: 1.0).toInt().coerceIn(1, 3),
                        turn = ((k["t"] as? Double) ?: 0.0).toFloat().coerceIn(-45f, 45f),
                    )
                }
            }
            val all = rows.flatten().map { it.kind }.toSet()
            for ((need, words) in listOf(KeyKind.BACKSPACE to "⌫", KeyKind.ENTER to "⏎", KeyKind.SPACE to "space"))
                if (need !in all) fail("The layout needs a $words key.")
            val style = when (top["style"]) {
                null -> null
                "plain" -> LayoutStyle.COMPACT
                "arc" -> LayoutStyle.ARC
                "split" -> LayoutStyle.SPLIT
                else -> fail("The style must be plain, arc or split.")
            }
            LabLayout((top["name"] as? String)?.take(40) ?: "My layout", rows, heights, KeyFace.of(top["face"] as? Map<*, *>),
                style, ((top["bend"] as? Double) ?: BEND.toDouble()).toInt().coerceIn(0, 40),
                ((top["tilt"] as? Double)?.toFloat() ?: TILT).coerceIn(0f, 15f), cuts, both)
        }

        private fun fail(why: String): Nothing = throw IllegalArgumentException(why)
    }
}

/** A small JSON reader (objects, arrays, strings, numbers, true/false/null), so the core stays free of Android. */
internal class MiniJson(private val s: String) {
    private var i = 0
    fun read(): Any? { val v = value(); ws(); require(i == s.length) { "extra text" }; return v }
    private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
    private fun value(): Any? {
        ws(); require(i < s.length) { "end of text" }
        return when (s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> word("true", true)
            'f' -> word("false", false)
            'n' -> word("null", null)
            else -> { val st = i; while (i < s.length && s[i] in "-+.eE0123456789") i++; s.substring(st, i).toDouble() }
        }
    }
    private fun obj(): Map<String, Any?> {
        i++; val m = LinkedHashMap<String, Any?>(); ws()
        if (s[i] == '}') { i++; return m }
        while (true) {
            ws(); val k = str(); ws(); require(s[i++] == ':'); m[k] = value(); ws()
            if (s[i] == ',') i++ else { require(s[i++] == '}'); return m }
        }
    }
    private fun arr(): List<Any?> {
        i++; val l = ArrayList<Any?>(); ws()
        if (s[i] == ']') { i++; return l }
        while (true) { l += value(); ws(); if (s[i] == ',') i++ else { require(s[i++] == ']'); return l } }
    }
    private fun word(w: String, v: Any?): Any? { require(s.startsWith(w, i)); i += w.length; return v }
    private fun str(): String {
        require(s[i++] == '"'); val b = StringBuilder()
        while (true) {
            val c = s[i++]
            when (c) {
                '"' -> return b.toString()
                '\\' -> when (val e = s[i++]) {
                    'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                    'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                    else -> b.append(e)
                }
                else -> b.append(c)
            }
        }
    }
}
