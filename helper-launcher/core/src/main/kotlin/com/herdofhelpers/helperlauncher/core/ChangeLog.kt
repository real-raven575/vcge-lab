package com.herdofhelpers.helperlauncher.core

/**
 * Step 1.2 of the project tree (9to5's APPLY/UNDO rule, History's log format): every settings change is written
 * down with what it was before, so one tap can put it back. The log only grows; an undo is a new line, never a
 * deletion. Until Herd Core's encrypted store (step 2.1) exists it lives in the app's private settings on the phone.
 */
data class Change(
    val id: Long,
    val atMs: Long,
    val key: String,
    val label: String,
    val before: String,
    val after: String,
    val undoOf: Long? = null,
)

class ChangeLog(entries: List<Change> = emptyList()) {
    private val list = entries.toMutableList()
    val entries: List<Change> get() = list

    /** Writes down one change. A "change" that keeps the same value is not written. */
    fun record(atMs: Long, key: String, label: String, before: String, after: String): Change? {
        if (before == after) return null
        val c = Change(nextId(), atMs, key, label, before, after)
        list += c
        trim()
        return c
    }

    /** True when [id] is a change that has not been undone yet (undo lines themselves can be undone too). */
    fun canUndo(id: Long): Boolean = list.any { it.id == id } && list.none { it.undoOf == id }

    /** Adds the undo line and returns it; the caller puts [Change.after] of the result back into settings. */
    fun undo(id: Long, atMs: Long): Change? {
        if (!canUndo(id)) return null
        val c = list.first { it.id == id }
        val u = Change(nextId(), atMs, c.key, "Undo: ${c.label}", c.after, c.before, undoOf = id)
        list += u
        trim()
        return u
    }

    /** Newest first, for the Settings screen. */
    fun recent(n: Int): List<Change> = list.asReversed().take(n)

    fun encode(): String = list.joinToString("\n") { c ->
        listOf(c.id.toString(), c.atMs.toString(), c.key, c.label, c.before, c.after, c.undoOf?.toString() ?: "")
            .joinToString("\t") { esc(it) }
    }

    private fun nextId(): Long = (list.maxOfOrNull { it.id } ?: 0L) + 1

    /** Oldest lines fall off past [MAX] so the file stays small; the newest are always kept. */
    private fun trim() { while (list.size > MAX) list.removeAt(0) }

    companion object {
        const val MAX = 200

        fun decode(text: String?): ChangeLog {
            if (text.isNullOrEmpty()) return ChangeLog()
            val out = text.split('\n').mapNotNull { line ->
                val f = line.split('\t').map { unesc(it) }
                if (f.size != 7) return@mapNotNull null
                val id = f[0].toLongOrNull() ?: return@mapNotNull null
                val at = f[1].toLongOrNull() ?: return@mapNotNull null
                Change(id, at, f[2], f[3], f[4], f[5], f[6].toLongOrNull())
            }
            return ChangeLog(out.takeLast(MAX))
        }

        private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
        private fun unesc(s: String): String {
            val b = StringBuilder(); var i = 0
            while (i < s.length) {
                val ch = s[i]
                if (ch == '\\' && i + 1 < s.length) {
                    b.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; else -> s[i + 1] }); i += 2
                } else { b.append(ch); i++ }
            }
            return b.toString()
        }
    }
}
