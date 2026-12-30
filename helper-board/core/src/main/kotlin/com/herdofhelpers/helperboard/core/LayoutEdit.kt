package com.herdofhelpers.helperboard.core

import kotlin.math.ceil

/**
 * The layout editor's work, kept here so it is tested without a phone (raven575 17:34 UTC 12-18: a full-window editor
 * inside Helper Board; tap a key or a whole row, change its size and padding, hold 2 s to lock a key, drag an unlocked
 * key and the others make room). Every change returns a new [LabLayout]; the editor keeps the old ones for ↶.
 *
 * Locked keys never change and never move: when a drag adds or takes away room in their row, the room is found or
 * given back in the space and the unlocked keys between them and the change.
 */
object LayoutEdit {
    /** Where a key sits, in letter widths across ([x], [w]) and dp down ([y], [h]), before the style bends it. */
    data class Box(val row: Int, val index: Int, val x: Float, val y: Float, val w: Float, val h: Float)

    const val MIN_W = 0.5f
    const val MAX_W = 6f

    /** Every key's box. Tall keys reach into the rows below by their [Key.tall]; nudges ([Key.dx], [Key.dy]) are added. */
    fun boxes(lay: LabLayout): List<Box> {
        val tops = lay.heightsDp.runningFold(0) { a, b -> a + b }
        val out = ArrayList<Box>()
        LabLayout.place(lay.rows).forEachIndexed { r, slots ->
            var x = 0f
            var i = 0
            for (s in slots) {
                x += s.space
                val k = s.key
                if (k != null) {
                    // The key's full width: a top-cut L key's own slot is narrower than the key ([LabLayout.place]).
                    val topCut = span(k) > 1 && k.notchAt?.startsWith("t") == true
                    val cut = if (topCut) k.notchW.coerceIn(0f, k.weight - 0.3f) else 0f
                    val left = if (topCut && k.notchAt == "tl") x - cut else x
                    out += Box(r, i, left + k.dx, tops[r] + k.dy * lay.heightsDp[r], if (topCut) k.weight else s.weight, tallDp(lay, r, k.tall))
                    i++
                }
                x += s.weight
            }
        }
        return out
    }

    /**
     * The corner an L key has cut away, as (x, y, w, h) in the same units as its [Box]; null for a plain key.
     * A top cut takes its first row (or [Key.notchH] rows), a bottom cut the rows below the first (or [Key.notchH] rows).
     */
    fun notch(lay: LabLayout, b: Box): FloatArray? {
        val k = lay.rows[b.row][b.index]
        val c = k.notchAt ?: return null
        if (span(k) < 2 || k.notchW <= 0f) return null
        val w = k.notchW.coerceIn(0f, k.weight - 0.3f)
        val first = lay.heightsDp[b.row].toFloat()
        val depth = if (k.notchH > 0f) tallDp(lay, b.row, k.notchH).coerceAtMost(b.h - 4f) else if (c.startsWith("t")) first else b.h - first
        val x = if (c.endsWith("l")) b.x else b.x + b.w - w
        val y = if (c.startsWith("t")) b.y else b.y + b.h - depth
        return floatArrayOf(x, y, w, depth)
    }

    /** How many dp a key [tall] rows tall starting on row [r] reaches. */
    fun tallDp(lay: LabLayout, r: Int, tall: Float): Float {
        var left = tall; var h = 0f; var n = r
        while (left > 0.001f && n < lay.heightsDp.size) { val part = minOf(1f, left); h += lay.heightsDp[n] * part; left -= part; n++ }
        return h
    }

    /** The key at (x letters, y dp), the top one if keys overlap; null when the point is between keys. */
    fun hit(lay: LabLayout, x: Float, y: Float): Box? = boxes(lay).lastOrNull {
        x >= it.x && x <= it.x + it.w && y >= it.y && y <= it.y + it.h &&
            notch(lay, it)?.let { n -> !(x >= n[0] && x <= n[0] + n[2] && y >= n[1] && y <= n[1] + n[3]) } != false
    }

    /** The row under y dp (the nearest one above or below the board). */
    fun rowAt(lay: LabLayout, y: Float): Int {
        var top = 0f
        lay.heightsDp.forEachIndexed { r, h -> if (y < top + h) return r; top += h }
        return lay.rows.lastIndex
    }

    /** Where a key dropped at x letters goes in row [r]: before the first key whose middle is past x. */
    fun dropIndex(lay: LabLayout, r: Int, x: Float): Int {
        val inRow = boxes(lay).filter { it.row == r }
        return inRow.indexOfFirst { x < it.x + it.w / 2 }.let { if (it < 0) inRow.size else it }
    }

    /** Changes one key, unless it is locked. */
    fun editKey(lay: LabLayout, r: Int, i: Int, change: (Key) -> Key): LabLayout {
        val k = lay.rows.getOrNull(r)?.getOrNull(i) ?: return lay
        if (k.locked) return lay
        return lay.copy(rows = lay.rows.mapIndexed { n, row -> if (n != r) row else row.mapIndexed { j, o -> if (j == i) clean(change(o)) else o } })
    }

    /** Changes every unlocked key in row [r]. */
    fun editRow(lay: LabLayout, r: Int, change: (Key) -> Key): LabLayout =
        lay.copy(rows = lay.rows.mapIndexed { n, row -> if (n != r) row else row.map { if (it.locked) it else clean(change(it)) } })

    /** A row's height in dp (28..80, the same limits the file reader keeps). */
    fun rowHeight(lay: LabLayout, r: Int, dp: Int): LabLayout =
        lay.copy(heightsDp = lay.heightsDp.mapIndexed { n, h -> if (n == r) dp.coerceIn(28, 80) else h })

    /** Locks or unlocks one key. */
    fun toggleLock(lay: LabLayout, r: Int, i: Int): LabLayout {
        val k = lay.rows.getOrNull(r)?.getOrNull(i) ?: return lay
        return lay.copy(rows = lay.rows.mapIndexed { n, row -> if (n != r) row else row.mapIndexed { j, o -> if (j == i) k.copy(locked = !k.locked) else o } })
    }

    private fun clean(k: Key) = k.copy(
        weight = round2(k.weight.coerceIn(MIN_W, MAX_W)), gap = round2(k.gap.coerceIn(0f, 3f)),
        tall = Math.round(k.tall.coerceIn(1f, 3f) * 10) / 10f, turn = k.turn.coerceIn(-45f, 45f),
        dx = round2(k.dx.coerceIn(-2f, 2f)), dy = round2(k.dy.coerceIn(-2f, 2f)),
        notchW = round2(k.notchW.coerceIn(0f, 5f)), notchH = Math.round(k.notchH.coerceIn(0f, 3f) * 20) / 20f,
    )

    private fun round2(f: Float) = Math.round(f * 100) / 100f

    /**
     * Moves the key at ([fromRow], [fromIndex]) to [toIndex] in [toRow] (an index among that row's keys as they are
     * now). A locked key, or the last key of a row, doesn't move. Locked keys in both rows stay where they were.
     */
    fun move(lay: LabLayout, fromRow: Int, fromIndex: Int, toRow: Int, toIndex: Int): LabLayout {
        val src = lay.rows.getOrNull(fromRow) ?: return lay
        val k = src.getOrNull(fromIndex) ?: return lay
        if (k.locked || toRow !in lay.rows.indices) return lay
        if (fromRow != toRow && src.size <= 1) return lay
        if (fromRow == toRow && (toIndex == fromIndex || toIndex == fromIndex + 1)) return lay
        val bothKeys = lay.both.mapNotNull { (r, i) -> lay.rows.getOrNull(r)?.getOrNull(i) }
        val rows = lay.rows.map { it.toMutableList() }.toMutableList()
        val before = listOf(fromRow, toRow).distinct().associateWith { lockedStarts(rows[it]) }
        rows[fromRow].removeAt(fromIndex)
        val at = (if (fromRow == toRow && fromIndex < toIndex) toIndex - 1 else toIndex).coerceIn(0, rows[toRow].size)
        rows[toRow].add(at, k.copy(gap = 0f))
        for ((r, starts) in before) rows[r] = keepLocked(rows[r], starts).toMutableList()
        val newRows = rows.map { it.toList() }
        val both = bothKeys.mapNotNull { b -> newRows.withIndex().firstNotNullOfOrNull { (r, row) -> row.indexOfFirst { it === b }.takeIf { it >= 0 }?.let { r to it } } }.toSet()
        val cuts = lay.cuts.mapIndexed { r, c -> if (r == fromRow || r == toRow) null else c }
        return lay.copy(rows = newRows, both = both, cuts = cuts)
    }

    /**
     * Adds [k] into row [r] at [at] (raven575 03:20 UTC 12-19: add keys in the editor). Locked keys stay where they
     * are; the row's other keys make room. Null when the row is full (20 keys).
     */
    fun addKey(lay: LabLayout, r: Int, at: Int, k: Key): LabLayout? {
        val row = lay.rows.getOrNull(r) ?: return null
        if (row.size >= 20) return null
        val bothKeys = lay.both.mapNotNull { (rr, i) -> lay.rows.getOrNull(rr)?.getOrNull(i) }
        val starts = lockedStarts(row)
        val next = row.toMutableList().apply { add(at.coerceIn(0, size), clean(k.copy(locked = false))) }
        val rows = lay.rows.toMutableList().apply { this[r] = keepLocked(next, starts) }
        return lay.copy(rows = rows, both = remapBoth(rows, bothKeys), cuts = lay.cuts.mapIndexed { i, c -> if (i == r) null else c })
    }

    /**
     * Takes key (r, i) away. Null (and why) when it can't go: it is locked, the row's only key, or the layout's
     * last ⌫, ⏎ or space bar.
     */
    fun removeKey(lay: LabLayout, r: Int, i: Int): Pair<LabLayout?, String?> {
        val row = lay.rows.getOrNull(r) ?: return null to "No such key."
        val k = row.getOrNull(i) ?: return null to "No such key."
        if (k.locked) return null to "It is locked. Hold it 2 seconds to unlock it first."
        if (row.size <= 1) return null to "It is the only key in its row."
        val needed = mapOf(KeyKind.BACKSPACE to "⌫", KeyKind.ENTER to "⏎", KeyKind.SPACE to "space bar")
        needed[k.kind]?.let { name -> if (lay.rows.flatten().count { it.kind == k.kind } <= 1) return null to "The keyboard needs its $name." }
        val bothKeys = lay.both.mapNotNull { (rr, j) -> lay.rows.getOrNull(rr)?.getOrNull(j) }.filter { it !== k }
        val starts = lockedStarts(row)
        val rows = lay.rows.toMutableList().apply { this[r] = keepLocked(row.filterIndexed { j, _ -> j != i }, starts) }
        return lay.copy(rows = rows, both = remapBoth(rows, bothKeys), cuts = lay.cuts.mapIndexed { j, c -> if (j == r) null else c }) to null
    }

    private fun remapBoth(rows: List<List<Key>>, keys: List<Key>) = keys.mapNotNull { b ->
        rows.withIndex().firstNotNullOfOrNull { (r, row) -> row.indexOfFirst { it === b }.takeIf { it >= 0 }?.let { r to it } }
    }.toSet()

    /** Each locked key in [row] (by identity) and where it starts, in letter widths. */
    private fun lockedStarts(row: List<Key>): List<Pair<Key, Float>> {
        var x = 0f
        val out = ArrayList<Pair<Key, Float>>()
        for (k in row) { x += k.gap; if (k.locked) out += k to x; x += k.weight }
        return out
    }

    /**
     * Puts each locked key back where it started. Moved left: the space before it grows. Moved right: the room is taken
     * from the spaces, then from the unlocked keys (down to [MIN_W]) between it and the locked key before it.
     */
    private fun keepLocked(row0: List<Key>, starts: List<Pair<Key, Float>>): List<Key> {
        val row = row0.toMutableList()
        var lastLocked = -1
        for ((lk, want) in starts) {
            val i = row.indexOfFirst { it === lk }
            if (i < 0) continue
            var now = row.take(i).sumOf { (it.gap + it.weight).toDouble() }.toFloat() + row[i].gap
            if (now < want - 0.001f) {
                row[i] = row[i].copy(gap = round2(row[i].gap + (want - now)))
            } else if (now > want + 0.001f) {
                var over = now - want
                // First the spaces, from the locked key back.
                for (j in i downTo lastLocked + 1) {
                    if (over <= 0.001f) break
                    val take = minOf(row[j].gap, over); row[j] = row[j].copy(gap = round2(row[j].gap - take)); over -= take
                }
                // Then the unlocked keys between, shrunk evenly as far as they can go.
                val free = (lastLocked + 1 until i).filter { !row[it].locked }
                var guard = 0
                while (over > 0.001f && guard++ < 20) {
                    val can = free.filter { row[it].weight > MIN_W + 0.001f }
                    if (can.isEmpty()) break
                    val each = over / can.size
                    for (j in can) { val take = minOf(row[j].weight - MIN_W, each); row[j] = row[j].copy(weight = round2(row[j].weight - take)); over -= take }
                }
            }
            lastLocked = i
        }
        return row
    }

    /** Writes the layout as a layout file the reader ([LabLayout.parse]) reads back the same. */
    fun toJson(lay: LabLayout): String {
        val b = StringBuilder()
        b.append("{\n \"format\": \"").append(LabLayout.FORMAT).append("\",\n \"version\": 1,\n \"name\": ").append(str(lay.name)).append(",\n")
        when (lay.style) {
            LayoutStyle.COMPACT -> b.append(" \"style\": \"plain\",\n")
            LayoutStyle.ARC -> b.append(" \"style\": \"arc\",\n")
            LayoutStyle.SPLIT -> b.append(" \"style\": \"split\",\n")
            else -> {}
        }
        b.append(" \"bend\": ").append(num(lay.bendDp.toFloat())).append(",\n \"tilt\": ").append(num(lay.tiltDeg)).append(",\n")
        if (lay.pad) b.append(" \"pad\": \"ten\",\n")
        val f = lay.face
        b.append(" \"face\": {\"lx\": ${num(f.lx)}, \"ly\": ${num(f.ly)}, \"hx\": ${num(f.hx)}, \"hy\": ${num(f.hy)}},\n")
        b.append(" \"rows\": [\n")
        lay.rows.forEachIndexed { r, row ->
            b.append("  {\"h\": ").append(num(lay.heightsDp[r].toFloat()))
            lay.cuts.getOrNull(r)?.let { b.append(", \"c\": ").append(num(it.toFloat())) }
            b.append(", \"keys\": [\n")
            row.forEachIndexed { i, k ->
                b.append("   {\"l\": ").append(str(k.label)).append(", \"o\": ").append(str(k.output)).append(", \"k\": \"").append(k.kind.name).append('"')
                b.append(", \"w\": ").append(num(k.weight))
                if (k.gap != 0f) b.append(", \"g\": ").append(num(k.gap))
                k.items?.let { items -> b.append(", \"m\": [").append(items.joinToString(", ") { str(it) }).append(']') }
                if (k.tall != 1f) b.append(", \"s\": ").append(num(k.tall))
                if (k.turn != 0f) b.append(", \"t\": ").append(num(k.turn))
                k.notchAt?.let { b.append(", \"n\": {\"c\": \"").append(it).append("\", \"w\": ").append(num(k.notchW)).append(", \"h\": ").append(num(k.notchH)).append('}') }
                k.hold?.let { b.append(", \"h\": ").append(str(it)) }
                if (k.dx != 0f) b.append(", \"x\": ").append(num(k.dx))
                if (k.dy != 0f) b.append(", \"y\": ").append(num(k.dy))
                if ((r to i) in lay.both) b.append(", \"b\": true")
                if (k.locked) b.append(", \"lk\": true")
                b.append('}').append(if (i < row.lastIndex) ",\n" else "\n")
            }
            b.append("  ]}").append(if (r < lay.rows.lastIndex) ",\n" else "\n")
        }
        b.append(" ]\n}\n")
        return b.toString()
    }

    /** Always with a point (48.0), since some readers of the file only take decimals. */
    private fun num(f: Float): String {
        val s = (Math.round(f * 1000) / 1000.0).toString()
        return if (s.contains('.') || s.contains('E')) s else "$s.0"
    }

    private fun str(s: String): String {
        val b = StringBuilder("\"")
        for (c in s) when {
            c == '"' -> b.append("\\\"")
            c == '\\' -> b.append("\\\\")
            c == '\n' -> b.append("\\n")
            c == '\t' -> b.append("\\t")
            c == '\r' -> b.append("\\r")
            c < ' ' -> b.append("\\u%04x".format(c.code))
            else -> b.append(c)
        }
        return b.append('"').toString()
    }

    /** How many whole rows a key spans (1..3). */
    fun span(k: Key) = ceil(k.tall - 0.05f).toInt().coerceIn(1, 3)
}
