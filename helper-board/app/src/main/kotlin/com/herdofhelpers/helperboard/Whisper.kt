package com.herdofhelpers.helperboard

import android.content.Context
import com.herdofhelpers.helperboard.core.Wav
import java.io.File
import java.io.FileInputStream

/**
 * Offline Whisper (base, English) on the phone (raven575 12-08 card: "Whisper base, about 60 MB"). It hears a whole
 * take at once, so words keep the sentence around them; the phone's own engine hears 3-second pieces and lost words
 * ("staying comb", "remove the tech"). whisper.cpp and the Whisper model are both MIT; see MODEL-NOTICE.txt.
 *
 * The model ships inside the app and is copied once to the app's own storage (whisper.cpp reads a file). Nothing
 * leaves the phone: the app has no internet permission.
 */
object Whisper {
    const val MODEL_ASSET = "whisper-base.en-q5_1.bin"
    /** Longest take read in one go (10 minutes), so memory stays small. Longer takes use the phone engine. */
    const val MAX_SECONDS = 600

    /**
     * Whisper is built for the arm64 dot-product and half-float maths (CMakeLists.txt). An older chip without them
     * (raven575 12-20: an Android 11 tablet stopped twice with a native crash) would crash on the first take, so
     * those chips load the plain armv8-a copy (hbwhisper_v8: same Whisper, slower). Reads the chip's feature list;
     * unknown = the fast copy. If the plain copy is missing, the phone's own engine is used.
     */
    private val chipOk: Boolean = runCatching {
        if (android.os.Build.SUPPORTED_ABIS.firstOrNull() != "arm64-v8a") return@runCatching true
        val features = File("/proc/cpuinfo").readLines().filter { it.startsWith("Features") }
        features.isEmpty() || features.all { line -> val f = line.substringAfter(':').trim().split(' ')
            "asimddp" in f && "asimdhp" in f }
    }.getOrDefault(true)
    private val loaded: Boolean = runCatching { System.loadLibrary(if (chipOk) "hbwhisper" else "hbwhisper_v8"); true }
        .getOrDefault(false)
    private var handle = 0L
    private val lock = Any()
    /** Why Whisper isn't running, for the notice; null when it is fine. */
    @Volatile var problem: String? = when {
        loaded -> null
        !chipOk -> "This device's chip is too old for Whisper, so the phone's own voice engine is used"
        else -> "Whisper isn't in this build"
    }; private set

    @JvmStatic private external fun nativeInit(path: String): Long
    @JvmStatic private external fun nativeFree(handle: Long)
    @JvmStatic private external fun nativeTranscribe(handle: Long, audio: FloatArray, threads: Int, prompt: String?): ByteArray?

    /** Whisper can read this take (English, the model is in the app, not too long). */
    fun canRead(context: Context, language: String, audio: File): Boolean =
        loaded && language.startsWith("en") && hasModel(context) &&
            Wav.seconds((audio.length() - Wav.HEADER_BYTES).coerceAtLeast(0)) <= MAX_SECONDS

    private fun hasModel(context: Context) = runCatching { context.assets.list("")?.contains(MODEL_ASSET) == true }.getOrDefault(false)

    /** The model file in the app's own storage, copied from the app once (and again if a new build changed it). */
    private fun modelFile(context: Context): File {
        val f = File(context.noBackupFilesDir, MODEL_ASSET)
        val size = runCatching { context.assets.openFd(MODEL_ASSET).use { it.length } }.getOrDefault(-1L)
        if (!f.exists() || (size > 0 && f.length() != size)) {
            val tmp = File(f.path + ".part")
            context.assets.open(MODEL_ASSET).use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 16) } }
            tmp.renameTo(f)
        }
        return f
    }

    /**
     * The take's words, or null (with [problem] set). Slow: call off the main thread. [hints] are taught words
     * (Settings > My words), given to Whisper as a lead-in so it spells them your way.
     */
    fun read(context: Context, audio: File, hints: List<String> = emptyList(), fromByte: Long = 0L, toByte: Long = Long.MAX_VALUE,
             lead: String? = null): String? = synchronized(lock) {
        if (!loaded) return null
        try {
            if (handle == 0L) {
                handle = nativeInit(modelFile(context).path)
                if (handle == 0L) { problem = "Whisper model didn't load"; return null }
            }
            // A stretch of the take ([fromByte] to [toByte] of its audio): the as-you-go re-read (raven575 12-09).
            val all = samplesOf(audio)
            val a = (fromByte / 2).coerceIn(0L, all.size.toLong()).toInt(); val b = (toByte / 2).coerceIn(a.toLong(), all.size.toLong()).toInt()
            val samples = if (a == 0 && b == all.size) all else all.copyOfRange(a, b)
            if (samples.size < 16_000 / 2) return null   // under half a second: nothing to read
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            // Taught words first, then the words just before this stretch, so it carries on the same sentence.
            val prompt = listOfNotNull(hints.takeIf { it.isNotEmpty() }?.joinToString(", "), lead?.takeLast(200)?.ifBlank { null })
                .joinToString(" ").ifEmpty { null }
            val bytes = nativeTranscribe(handle, samples, threads, prompt) ?: run { problem = "Whisper couldn't read this take"; return null }
            problem = null
            return com.herdofhelpers.helperboard.core.DictationJoin.dropLoops(clean(String(bytes, Charsets.UTF_8))).takeIf { it.isNotEmpty() }
        } catch (t: Throwable) {
            problem = "Whisper stopped: ${t.javaClass.simpleName}"
            return null
        }
    }

    /** Frees the model's memory (about 100 MB) when the keyboard goes away. */
    fun release() = synchronized(lock) { if (handle != 0L) { nativeFree(handle); handle = 0L } }

    /** Whisper marks sounds like "[BLANK_AUDIO]" or "(wind blowing)": those aren't words you said. */
    internal fun clean(s: String): String =
        s.replace(Regex("\\[[^\\]]*\\]|\\((?:[a-z ]+)\\)"), " ").replace(Regex("\\s+"), " ").trim()
            // A take stopped mid-sentence ends in "..." (raven575 12-09, three stop-starts): the next take carries on.
            .replace(Regex("(?:\\.\\.\\.|…)$"), "").trim()

    /** 16 kHz 16-bit mono PCM after the header, as -1..1 numbers. */
    private fun samplesOf(audio: File): FloatArray {
        val bytes = (audio.length() - Wav.HEADER_BYTES).coerceAtLeast(0).toInt() and 1.inv()
        val out = FloatArray(bytes / 2)
        FileInputStream(audio).use { input ->
            input.skip(Wav.HEADER_BYTES.toLong())
            val buf = ByteArray(1 shl 16)
            var i = 0
            while (i < out.size) {
                val n = input.read(buf, 0, minOf(buf.size, (out.size - i) * 2))
                if (n <= 0) break
                var j = 0
                while (j + 1 < n) { out[i++] = ((buf[j].toInt() and 0xff) or (buf[j + 1].toInt() shl 8)).toShort() / 32768f; j += 2 }
            }
        }
        return out
    }
}
