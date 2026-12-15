package com.herdofhelpers.helperlauncher.core

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Tester log (raven575 12-15: "get the log files going on Helper Launcher early, so I can upload them easier").
 * A plain-text diary of what the launcher did, kept ON THE PHONE ONLY, plus crashes and freezes. The person saves
 * or shares it with one tap; nothing is ever sent by the app (it has no internet permission).
 *
 * Privacy: lines say what kind of thing happened (which Easy button, which screen, which setting), never typed
 * search text, contact data or the list of installed apps. [clean] keeps each line to one short line.
 */
object TesterLog {
    /** Newest lines kept; older ones fall off so the file stays small (about 100 KB at most). */
    const val KEEP_LINES = 1000
    const val MAX_TEXT = 300

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss'Z'").withZone(ZoneOffset.UTC)
    private val FILE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm'Z'").withZone(ZoneOffset.UTC)

    /** One line, no line breaks or column marks inside, cut to [MAX_TEXT] characters. */
    fun clean(text: String): String {
        val one = text.replace(Regex("[\\r\\n\\t|]+"), " ").replace(Regex(" {2,}"), " ").trim()
        return if (one.length <= MAX_TEXT) one else one.take(MAX_TEXT - 1) + "…"
    }

    /** "2026-12-15 00:50:12Z | tap | Easy button Camera: opened" */
    fun line(atMs: Long, kind: String, text: String): String =
        "${STAMP.format(Instant.ofEpochMilli(atMs))} | ${clean(kind).ifEmpty { "note" }} | ${clean(text)}"

    /** Adds [line] and keeps only the newest [keep] lines. */
    fun append(lines: List<String>, line: String, keep: Int = KEEP_LINES): List<String> =
        (lines + line).takeLast(keep.coerceAtLeast(1))

    /** Suggested name for a saved copy, e.g. helper-launcher-log-20261215-0050Z.txt (UTC, sorts by time). */
    fun fileName(nowMs: Long): String = "helper-launcher-log-${FILE.format(Instant.ofEpochMilli(nowMs))}.txt"

    /** The whole file a tester saves or shares: a short header, then problems, then the diary, oldest first. */
    fun report(nowMs: Long, build: String, android: String, device: String, offline: Boolean,
               problems: List<String>, lines: List<String>): String = buildString {
        appendLine("Helper Launcher tester log")
        appendLine("Saved (UTC): ${STAMP.format(Instant.ofEpochMilli(nowMs))}")
        appendLine("App build: ${clean(build)}")
        appendLine("Android: ${clean(android)}")
        appendLine("Phone: ${clean(device)}")
        appendLine("Internet permission: ${if (offline) "none (cannot go online)" else "PRESENT"}")
        appendLine("Kept on this phone only. No typed text, contacts or app list are in this file.")
        appendLine()
        appendLine("== Crashes and freezes (${problems.size}) ==")
        if (problems.isEmpty()) appendLine("None.")
        problems.forEach { appendLine(it.trim()); appendLine("-----") }
        appendLine()
        appendLine("== What happened (${lines.size} lines, oldest first) ==")
        if (lines.isEmpty()) appendLine("Nothing yet.")
        lines.forEach { appendLine(it) }
    }
}
