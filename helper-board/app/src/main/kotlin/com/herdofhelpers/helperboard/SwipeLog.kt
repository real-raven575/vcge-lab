package com.herdofhelpers.helperboard

import android.content.Context
import com.herdofhelpers.helperboard.core.Pt
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Beta testing add-on (raven575, 12-05): every swipe, where the finger went on the keyboard, what Helper Board
 * guessed, and what the right word turned out to be (a choice you tapped, or what you typed after ⌫ removed the
 * guess). Every swipe now gets an answer (raven575 12-10): "tapped" + "choice" (0 = ✓, 1 = first other) when a
 * chip was tapped, else how the guess stayed (space, next swipe, typing on, box closed). On the phone only, never in password or private boxes, newest 1,000 swipes. Settings > 8 saves it to a file.
 */
class SwipeLog(context: Context) {
    private val build = AppBuild.name(context)
    private val file = File(context.applicationContext.filesDir, "swipe-log.jsonl")
    private var pending: JSONObject? = null
    /** ⌫ removed the guess: the next finished word is the right one. */
    var awaitingRetype = false; private set

    /** A new swipe: [path] in keyboard-relative points (0..1 across, 0..1 down), with the keyboard's size in px. */
    fun swiped(path: List<Pt>, width: Int, height: Int, layout: String, guess: String, others: List<String>, ms: Long = -1) {
        kept("kept, swiped on")
        pending = JSONObject().apply {
            put("when", java.time.Instant.now().toString()); put("build", build); put("layout", layout); put("kbW", width); put("kbH", height)
            put("path", JSONArray().apply { path.forEach { put(JSONArray().put(round(it.x)).put(round(it.y))) } })
            put("guess", guess); put("others", JSONArray(others)); if (ms >= 0) put("ms", ms)
        }
    }

    /** A choice chip was tapped: [choice] is its place in the row (1 = first one after ✓). raven575 12-10. */
    fun picked(word: String, choice: Int) {
        pending?.put("right", word)?.put("how", "tapped a choice")?.put("tapped", word)?.put("choice", choice); flush()
    }
    /** The lit ✓ chip (the guess itself) was tapped. */
    fun tappedGuess() { pending?.let { it.put("right", it.getString("guess")).put("how", "tapped ✓").put("tapped", it.getString("guess")).put("choice", 0) }; flush() }
    fun deleted() { pending?.put("deleted", true); awaitingRetype = true }
    fun retyped(word: String) { if (awaitingRetype) { pending?.put("right", word)?.put("how", "typed after ⌫"); flush() } }
    /** The guess stayed: a space, the next swipe, a typed letter or mark, or the box closed. */
    fun kept(how: String = "kept") { pending?.let { if (!it.has("right") && !it.optBoolean("deleted")) it.put("right", it.getString("guess")).put("how", how) }; flush() }

    fun text(): String = runCatching { file.readText() }.getOrDefault("")
    fun count(): Int = runCatching { file.useLines { it.count() } }.getOrDefault(0)
    /** Drops the lines already saved in an update pack (written at or before [ms]), so Settings shows only what's new. */
    fun dropUpTo(ms: Long) = synchronized(file) {
        runCatching {
            val keep = file.readLines().filter { line ->
                val t = Regex("\"when\":\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                    ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return@filter true
                t > ms
            }
            file.writeText(if (keep.isEmpty()) "" else keep.joinToString("\n", postfix = "\n"))
        }
    }
    fun clear() { pending = null; awaitingRetype = false; file.delete() }

    private fun flush() {
        val p = pending ?: return
        pending = null; awaitingRetype = false
        val line = p.toString()
        Thread {
            runCatching {
                synchronized(file) {
                    file.appendText(line + "\n")
                    val lines = file.readLines()
                    if (lines.size > 1000) file.writeText(lines.takeLast(1000).joinToString("\n", postfix = "\n"))
                }
            }
        }.start()
    }

    private fun round(f: Float) = Math.round(f * 1000) / 1000.0
}
