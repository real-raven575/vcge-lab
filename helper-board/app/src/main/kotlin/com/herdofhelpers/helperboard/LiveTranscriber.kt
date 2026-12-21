package com.herdofhelpers.helperboard

import android.os.Handler
import android.os.Looper
import com.herdofhelpers.helperboard.core.Pauses
import com.herdofhelpers.helperboard.core.Wav
import java.io.File
import java.io.RandomAccessFile

/**
 * Live voice (raven575, 11-21): text appears while you talk, still fully offline.
 *
 * The whole take keeps recording to its file (nothing is ever lost). Every 0.4 s this reads the newest audio from
 * that file, measures how loud it is (for the meter), and when a pause shows a talking part has ended, sends just
 * that part to the phone's on-device speech engine while recording carries on. Each part's text is handed back in
 * order, a second or so after it was said. When recording stops, the last part is read the same way.
 */
class LiveTranscriber(
    private val transcriber: Transcriber,
    private val audio: File,
    private val language: String,
    /** Each part's text, the pause before it in ms (0 for the first part), and its bytes in the take's audio. */
    private val onText: (String, Long, LongRange) -> Unit,
    /** Laughter markers: the detector and the (laugh, giggle) words, or null when turned off. */
    private val laughs: Pair<LaughDetector, Pair<String, String>>? = null,
    /**
     * Whisper as you go (raven575 card 21:41 UTC 12-20): devices older than Android 13 can't feed saved audio to the
     * phone's offline engine, so offline Whisper reads each part instead. Whisper is slower, so every part that
     * piled up while it was busy is read together (more words around each one, fewer reads on a slow chip).
     */
    private val whisper: ((LongRange, String?) -> String?)? = null,
) {
    private val listener = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopping = false
    @Volatile var level: Int = 0; private set
    private var levels = IntArray(0)
    private var sentUpTo = 0           // frames already sent to the engine
    private val queue = ArrayDeque<LongRange>()
    private var busy = false
    private var scannerDone = false
    private val texts = mutableListOf<Pair<String, Long>>()
    private var lastEnd = -1L          // byte where the previous part ended, for the pause before the next
    var emptyParts = 0; private set
    var parts = 0; private set
    private var onFinished: ((String?) -> Unit)? = null

    fun start() {
        Thread({
            while (true) {
                val last = stopping
                runCatching { scan(final = last) }
                if (last) break
                Thread.sleep(200)  // look for finished parts 5 times a second (12-01: text in about 2 s)
            }
            main.post { scannerDone = true; pump() }
        }, "helper-board-live").start()
    }

    /** Call after the recorder has stopped and flushed. [done] gets all the text (or null) on the main thread. */
    fun finish(done: (String?) -> Unit) { onFinished = done; stopping = true }

    private fun scan(final: Boolean) {
        val dataBytes = (audio.length() - Wav.HEADER_BYTES).coerceAtLeast(0)
        val haveFrames = levels.size
        val newFrames = (dataBytes / Pauses.FRAME_BYTES).toInt() - haveFrames
        if (newFrames > 0) {
            val buf = ByteArray(newFrames * Pauses.FRAME_BYTES)
            RandomAccessFile(audio, "r").use { raf ->
                raf.seek(Wav.HEADER_BYTES + haveFrames.toLong() * Pauses.FRAME_BYTES)
                raf.readFully(buf)
            }
            levels += Pauses.levels(buf)
            level = levels.takeLast(5).maxOrNull() ?: 0
        }
        var ready = Pauses.finishedParts(levels, sentUpTo, final)
        if (ready.isEmpty()) return
        // The first part always starts at the very beginning of the take, so a soft first word that stayed under
        // the loudness bar is still sent (raven575 12-12: the first word or two went missing).
        if (sentUpTo == 0 && ready.first().first > 0) ready = listOf(0..ready.first().last) + ready.drop(1)
        sentUpTo = ready.last().last + 1
        val ranges = ready.map { Pauses.byteRange(it, levels.size.toLong() * Pauses.FRAME_BYTES) }
        main.post { queue.addAll(ranges); parts += ranges.size; pump() }
    }

    /** One part at a time, in order, so the text lands in the order it was said. */
    private fun pump() {
        if (busy) return
        val next = queue.removeFirstOrNull()
        if (next == null) {
            if (scannerDone) onFinished?.let { cb -> onFinished = null; cb(com.herdofhelpers.helperboard.core.DictationJoin.joinParts(texts).ifEmpty { null }) }
            return
        }
        var range: LongRange = next
        if (whisper != null) while (true) { val more = queue.removeFirstOrNull() ?: break; range = range.first..more.last }
        busy = true
        // The silence between parts, in ms (16 kHz, 16-bit: 32 bytes per ms). Each part carries 0.3 s of padding at
        // both ends, so a gap between parts is the pause minus 0.6 s; parts cut only for length touch (pause 0).
        val raw = if (lastEnd < 0) 0L else (next.first - lastEnd) / 32
        val gapMs = if (raw > 0) raw + 600 else 0L
        lastEnd = range.last
        val read: (((String?, Int?) -> Unit) -> Unit) = { cb ->
            val w = whisper
            if (w == null) transcriber.recognize(audio, range, language, cb)
            else {
                val lead = texts.joinToString(" ") { it.first }.takeLast(200).ifEmpty { null }
                listener.execute { val t = runCatching { w(range, lead) }.getOrNull(); main.post { cb(t, null) } }
            }
        }
        read { text, _ ->
            val words = text?.trim().orEmpty()
            fun done(t: String) {
                busy = false
                if (t.isEmpty()) emptyParts++ else { texts += t to gapMs; onText(t, gapMs, range) }
                pump()
            }
            val l = laughs
            if (l == null || !l.first.available) done(words)
            else listener.execute {
                // The speech engine drops laughing; the sound model listens to the same part (raven575, 11-24).
                val heard = runCatching { l.first.listen(audio, range) }.getOrDefault(emptyList())
                val t = com.herdofhelpers.helperboard.core.LaughMarks.place(words, heard, l.second.first, l.second.second)
                main.post { done(t) }
            }
        }
    }
}
