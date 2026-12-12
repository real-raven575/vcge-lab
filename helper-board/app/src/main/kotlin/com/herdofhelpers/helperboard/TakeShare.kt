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
        return when (uri.lastPathSegment) {
            PACK_SETTINGS -> Prefs(c).exportText().toByteArray()
            PACK_SWIPES -> SwipeLog(c).text().toByteArray()
            else -> null
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("Takes are shared read-only")
        audioFor(uri)?.let { return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        val bytes = packFor(uri) ?: textFor(uri) ?: return null
        val (read, write) = ParcelFileDescriptor.createPipe()
        Thread { ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(bytes) } }.start()
        return read
    }

    override fun getType(uri: Uri) = when {
        uri.lastPathSegment == PACK_SETTINGS -> "application/json"
        uri.lastPathSegment == PACK_SWIPES || parts(uri)?.second == true -> "text/plain"
        else -> "audio/wav"
    }

    override fun query(uri: Uri, projection: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        packFor(uri)?.let { bytes ->
            val day = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))
            val name = if (uri.lastPathSegment == PACK_SETTINGS) "helper-board-settings-$day.json" else "helper-board-swipes-$day.jsonl"
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(name, bytes.size.toLong())) }
        }
        val (id, text) = parts(uri) ?: return null
        val size: Long = if (text) (textFor(uri) ?: return null).size.toLong() else (audioFor(uri) ?: return null).length()
        val t = TakeStore(context ?: return null).load(id)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
            .apply { addRow(arrayOf(fileName(t?.createdAtMs ?: 0L, id, if (text) "txt" else "wav"), size)) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val PACK_SETTINGS = "pack-settings.json"
        const val PACK_SWIPES = "pack-swipes.jsonl"

        /**
         * Beta "get ready to update" pack (raven575 12-11: one button instead of saving settings, the swipe log and
         * every take by hand before each new build). One share: settings, swipe log (if any), and every take still in
         * the Take Vault (not the bin), audio + words. The person picks Drive and the folder; nothing goes online here.
         */
        fun packIntent(c: Context, takes: List<Take>, withSwipes: Boolean): Intent {
            val base = "content://${c.packageName}.takes/"
            val uris = arrayListOf(Uri.parse(base + PACK_SETTINGS))
            if (withSwipes) uris += Uri.parse(base + PACK_SWIPES)
            for (t in takes) { uris += Uri.parse("$base${t.id}.wav"); uris += Uri.parse("$base${t.id}.txt") }
            return Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_SUBJECT, "Helper Board update pack " + java.time.LocalDate.now())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("pack", uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
            }, "Save the update pack")
        }

        /** HelperBoard_take_20261208-153900.wav and .txt: the pair sorts together, by when it was said. */
        fun fileName(createdAtMs: Long, id: String, ext: String): String {
            val stamp = if (createdAtMs > 0) java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date(createdAtMs)) else id
            return "HelperBoard_take_$stamp.$ext"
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
                putExtra(Intent.EXTRA_SUBJECT, fileName(take.createdAtMs, take.id, "wav").removeSuffix(".wav"))
                putExtra(Intent.EXTRA_TEXT, "What Helper Board heard:\n$words")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("take", wav).apply { addItem(android.content.ClipData.Item(txt)) }
            }, "Share this take")
        }
    }
}
