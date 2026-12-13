package com.herdofhelpers.helperboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

/**
 * Share a take (raven575, 11-24: send the audio and the words it made, to compare them). Hands one take's WAV to the
 * app the person picks, read-only and only for that share: the provider isn't exported, and the picked app gets a
 * one-time grant. No internet is involved; the person chooses where it goes.
 */
class TakeShare : ContentProvider() {
    override fun onCreate() = true

    /** "<id>.wav" is the audio, "<id>.txt" the words it made. Only a take id, never a path. */
    private fun parts(uri: Uri): Pair<String, Boolean>? {
        val seg = uri.lastPathSegment ?: return null
        val text = seg.endsWith(".txt")
        val id = seg.removeSuffix(".wav").removeSuffix(".txt")
        if (!id.matches(Regex("[A-Za-z0-9_-]+"))) return null
        return id to text
    }

    private fun audioFor(uri: Uri): File? {
        val (id, text) = parts(uri) ?: return null
        if (text) return null
        return TakeStore(context ?: return null).audio(id).takeIf { it.exists() }
    }

    private fun textFor(uri: Uri): ByteArray? {
        val (id, text) = parts(uri) ?: return null
        if (!text) return null
        val t = TakeStore(context ?: return null).load(id) ?: return null
        return (t.text.ifEmpty { "(no text yet)" } + "\n").toByteArray()
    }

    /** The update pack's settings and swipe log (beta only), made fresh when the picked app reads them. */
    private fun packFor(uri: Uri): ByteArray? {
        val c = context ?: return null
        val since = uri.getQueryParameter("since")?.toLongOrNull() ?: 0L
        val upto = uri.getQueryParameter("upto")?.toLongOrNull() ?: Long.MAX_VALUE
        return when (uri.lastPathSegment) {
            PACK_SETTINGS -> Prefs(c).exportText().toByteArray()
            PACK_SWIPES -> swipesBetween(SwipeLog(c).text(), since, upto).toByteArray()
            // Crash and freeze records (raven575 12-13: a crash on stop could only be read on the phone).
            PACK_CRASHES -> {
                // Which build made this pack, so old records can be told from new ones (12-13).
                val build = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull()
                ("Pack from build $build at ${java.time.Instant.now()}\n=====\n" +
                    CrashLog.history(c).joinToString("\n=====\n").ifEmpty { "(no crashes or freezes recorded)" } + "\n").toByteArray()
            }
            else -> null
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("Takes are shared read-only")
        audioFor(uri)?.let { return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        val bytes = packFor(uri) ?: textFor(uri) ?: return null
        // The pack counts as saved once the picked app reads its settings file: the next pack starts from here.
        if (uri.lastPathSegment == PACK_SETTINGS) uri.getQueryParameter("upto")?.toLongOrNull()?.let { upto ->
            packSaved(context!!, uri.getQueryParameter("since")?.toLongOrNull() ?: 0L, upto)
        }
        val (read, write) = ParcelFileDescriptor.createPipe()
        Thread { ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(bytes) } }.start()
        return read
    }

    /**
     * The pack was saved, so tidy up (raven575 12-12: "a clearing so that it doesn't clog up the settings page"):
     * the takes it sent move to the Take Vault's bin (they stay there for the usual bin days, so a take can be brought
     * back; ✅ kept takes stay put), and the swipe lines it sent leave the phone's log. Drive keeps the copies.
     * Delayed a minute so the app saving the pack can still read the takes' audio and words.
     */
    private fun packSaved(c: Context, since: Long, upto: Long) {
        Prefs(c).lastPackAt = upto
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            val store = TakeStore(c)
            store.all().filter { it.trashedAtMs == null && !it.kept && it.createdAtMs > since && it.createdAtMs <= upto }
                .forEach { it.trashedAtMs = System.currentTimeMillis(); store.save(it) }
            Thread { SwipeLog(c).dropUpTo(upto) }.start()
        }, 60_000)
    }

    override fun getType(uri: Uri) = when {
        uri.lastPathSegment == PACK_SETTINGS -> "application/json"
        uri.lastPathSegment == PACK_SWIPES || uri.lastPathSegment == PACK_CRASHES || parts(uri)?.second == true -> "text/plain"
        else -> "audio/wav"
    }

    override fun query(uri: Uri, projection: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        packFor(uri)?.let { bytes ->
            val day = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))
            val b = AppBuild.tag(context!!)
            val name = when (uri.lastPathSegment) {
                PACK_SETTINGS -> "helper-board-settings-${day}_$b.json"
                PACK_CRASHES -> "helper-board-crashes-${day}_$b.txt"
                else -> "helper-board-swipes-${day}_$b.jsonl"
            }
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(name, bytes.size.toLong())) }
        }
        val (id, text) = parts(uri) ?: return null
        val size: Long = if (text) (textFor(uri) ?: return null).size.toLong() else (audioFor(uri) ?: return null).length()
        val t = TakeStore(context ?: return null).load(id)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
            .apply { addRow(arrayOf(fileName(t?.createdAtMs ?: 0L, id, if (text) "txt" else "wav", t?.build ?: ""), size)) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val PACK_SETTINGS = "pack-settings.json"
        const val PACK_SWIPES = "pack-swipes.jsonl"
        const val PACK_CRASHES = "pack-crashes.txt"

        /**
         * Beta "get ready to update" pack (raven575 12-11: one button instead of saving settings, the swipe log and
         * every take by hand before each new build). One share: settings, swipe log (if any), and every take still in
         * the Take Vault (not the bin), audio + words. The person picks Drive and the folder; nothing goes online here.
         */
        fun packIntent(c: Context, takes: List<Take>, withSwipes: Boolean, since: Long = 0L): Intent {
            val base = "content://${c.packageName}.takes/"
            val window = "?since=$since&upto=${System.currentTimeMillis()}"
            val uris = arrayListOf(Uri.parse(base + PACK_SETTINGS + window))
            if (withSwipes) uris += Uri.parse(base + PACK_SWIPES + window)
            uris += Uri.parse(base + PACK_CRASHES)
            for (t in takes) { uris += Uri.parse("$base${t.id}.wav"); uris += Uri.parse("$base${t.id}.txt") }
            return Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_SUBJECT, "Helper Board update pack " + java.time.LocalDate.now())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("pack", uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
            }, "Save the update pack")
        }

        /**
         * Only the swipe-log lines written after the last pack (raven575 12-12: an update keeps everything, so a full
         * log would send the same swipes again). A line without a readable time is kept, so nothing is lost.
         */
        fun swipesBetween(log: String, since: Long, upto: Long): String =
            log.lineSequence().filter { it.isNotBlank() }.filter { line ->
                val t = Regex("\"when\":\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                    ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return@filter true
                t > since && t <= upto
            }.joinToString("\n", postfix = "\n")

        /** HelperBoard_take_20261208-153900.wav and .txt: the pair sorts together, by when it was said. */
        fun fileName(createdAtMs: Long, id: String, ext: String, build: String = ""): String {
            val stamp = if (createdAtMs > 0) java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date(createdAtMs)) else id
            // The build that recorded it (12-13): HelperBoard_take_20261213-115642_b123.wav
            val b = build.substringBefore('-').substringAfterLast('.').takeIf { build.isNotEmpty() }?.let { "_b$it" } ?: ""
            return "HelperBoard_take_$stamp$b.$ext"
        }

        /**
         * Shares the audio AND a text file of the words it made (raven575 12-08: Drive kept only the audio, so the
         * words had to be screenshotted). Both carry the same time-stamped name.
         */
        fun intent(c: Context, take: Take): Intent {
            val wav = Uri.parse("content://${c.packageName}.takes/${take.id}.wav")
            val txt = Uri.parse("content://${c.packageName}.takes/${take.id}.txt")
            val words = take.text.ifEmpty { "(no text yet)" }
            return Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(wav, txt))
                putExtra(Intent.EXTRA_SUBJECT, fileName(take.createdAtMs, take.id, "wav", take.build).removeSuffix(".wav"))
                putExtra(Intent.EXTRA_TEXT, "What Helper Board heard:\n$words")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("take", wav).apply { addItem(android.content.ClipData.Item(txt)) }
            }, "Share this take")
        }
    }
}
