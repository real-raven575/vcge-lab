package com.herdofhelpers.helperboard

import android.content.Context
import com.herdofhelpers.helperboard.core.Pt
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Beta testing add-on (raven575, 12-05): every swipe, where the finger went on the keyboard, what Helper Board
 * guessed, and what the right word turned out to be (a choice you tapped, or what you typed after ⌫ removed the
 * guess). On the phone only, never in password or private boxes, newest 1,000 swipes. Settings > 8 saves it to a file.
 */
class SwipeLog(context: Context) {
    private val file = File(context.applicationContext.filesDir, "swipe-log.jsonl")
    private var pending: JSONObject? = null
    /** ⌫ removed the guess: the next finished word is the right one. */
    var awaitingRetype = false; private set

    /** A new swipe: [path] in keyboard-relative points (0..1 across, 0..1 down), with the keyboard's size in px. */
    fun swiped(path: List<Pt>, width: Int, height: Int, layout: String, guess: String, others: List<String>, ms: Long = -1) {
        flush()
        pending = JSONObject().apply {
            put("when", java.time.Instant.now().toString()); put("layout", layout); put("kbW", width); put("kbH", height)
            put("path", JSONArray().apply { path.forEach { put(JSONArray().put(round(it.x)).put(round(it.y))) } })
            put("guess", guess); put("others", JSONArray(others)); if (ms >= 0) put("ms", ms)
        }
    }

    fun picked(word: String) { pending?.put("right", word)?.put("how", "tapped a choice"); flush() }
    fun deleted() { pending?.put("deleted", true); awaitingRetype = true }
    fun retyped(word: String) { if (awaitingRetype) { pending?.put("right", word)?.put("how", "typed after ⌫"); flush() } }
    fun kept() { pending?.let { if (!it.has("right") && !it.optBoolean("deleted")) it.put("right", it.getString("guess")).put("how", "kept") }; flush() }

    fun text(): String = runCatching { file.readText() }.getOrDefault("")
    fun count(): Int = runCatching { file.useLines { it.count() } }.getOrDefault(0)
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
