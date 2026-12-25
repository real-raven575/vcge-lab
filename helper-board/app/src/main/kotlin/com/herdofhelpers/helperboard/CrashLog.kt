package com.herdofhelpers.helperboard

import android.content.Context
import java.io.File

/**
 * If the keyboard ever stops, the reason is written to a small file on the phone (never sent anywhere).
 * Settings shows it with a Copy button, so a tester can paste the real cause instead of guessing.
 * Only the error and where it happened are saved: no typed text.
 */
object CrashLog {
    private const val NAME = "last-crash.txt"
    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val file = File(context.filesDir, NAME)
        val build = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val trace = e.stackTraceToString().lineSequence().take(40).joinToString("\n")
                val entry = "Crashed at (UTC): ${java.time.Instant.now()}\nApp build: $build\n" +
                    "Android: ${android.os.Build.VERSION.RELEASE}\nThread: ${t.name}\n\n$trace\n"
                file.writeText(entry)
                addToHistory(context, entry)
            }
            before?.uncaughtException(t, e)
        }
    }

    /**
     * Freeze watch (12-05): a helper thread pings the main thread every half second. If the main thread hasn't
     * answered after 3 s, it writes down exactly which lines of our code the main thread is stuck on, before
     * Android gives up at 10 s. Settings shows it in the same box. No typed text is saved.
     */
    fun watchFreezes(context: Context) {
        if (watching) return
        watching = true
        val file = File(context.applicationContext.filesDir, STALL)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val answered = java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.uptimeMillis())
        Thread({
            var written = false
            while (true) {
                main.post { answered.set(android.os.SystemClock.uptimeMillis()) }
                Thread.sleep(500)
                val late = android.os.SystemClock.uptimeMillis() - answered.get()
                if (late > 3000 && !written) {
                    written = true
                    val frames = android.os.Looper.getMainLooper().thread.stackTrace
                    // 12-25: a 35 s "stall" from 12-23 showed the main thread idle (nativePollOnce): the phone had paused
                    // the app, nothing was stuck. Only save a stall when the main thread is busy in real code.
                    if (frames.firstOrNull()?.methodName == "nativePollOnce") continue
                    val trace = frames.take(30).joinToString("\n") { "  at $it" }
                    val entry = "Stuck ${late / 1000} s+ at (UTC): ${java.time.Instant.now()}\n$trace\n"
                    runCatching { file.writeText(entry); addToHistory(context, entry) }
                }
                if (late < 1000) written = false
            }
        }, "hb-freeze-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
    @Volatile private var watching = false
    private const val STALL = "last-stall.txt"

    // ---------- Running log (raven575, 12-05): the last 50 crashes and freezes, oldest first, kept on the phone ----------
    private const val HISTORY = "crash-history.txt"
    private const val SPLIT = "\n=====\n"
    private const val KEEP = 50

    @Synchronized fun addToHistory(context: Context, entry: String) {
        val f = File(context.applicationContext.filesDir, HISTORY)
        val all = (if (f.exists()) f.readText().split(SPLIT).filter { it.isNotBlank() } else emptyList()) + entry.trim()
        f.writeText(all.takeLast(KEEP).joinToString(SPLIT) + "\n")
    }

    /** Every entry, after copying in any Android freeze or native-crash records not seen yet. */
    fun history(context: Context): List<String> {
        importAndroidRecords(context)
        val f = File(context.applicationContext.filesDir, HISTORY)
        return if (f.exists()) f.readText().split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
    }

    fun clearHistory(context: Context) { File(context.applicationContext.filesDir, HISTORY).delete() }

    private fun importAndroidRecords(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val sp = context.getSharedPreferences("crashlog", Context.MODE_PRIVATE)
        val since = sp.getLong("historyImportedMs", 0)
        val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return
        val infos = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 16) }.getOrNull() ?: return
        val fresh = infos.filter { it.timestamp > since && (it.reason == android.app.ApplicationExitInfo.REASON_ANR ||
            it.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) }.sortedBy { it.timestamp }
        for (info in fresh) addToHistory(context, describe(info))
        infos.maxOfOrNull { it.timestamp }?.let { sp.edit().putLong("historyImportedMs", maxOf(it, since)).apply() }
    }

    fun read(context: Context): String? {
        val stall = File(context.filesDir, STALL).takeIf { it.exists() }?.readText()
        val crash = File(context.filesDir, NAME).takeIf { it.exists() }?.readText()
        val freeze = lastFreeze(context)
        return listOfNotNull(crash, stall, freeze).joinToString("\n\n").ifEmpty { null }
    }

    fun clear(context: Context) {
        File(context.filesDir, NAME).delete(); File(context.filesDir, STALL).delete()
        context.getSharedPreferences("crashlog", Context.MODE_PRIVATE).edit()
            .putLong("freezeSeenMs", System.currentTimeMillis()).apply()
    }

    /**
     * Freezes are not crashes, so nothing above catches them (raven575 12-01: "it freezes ... and many times it
     * crashes"). Android 11 and newer keep a record of why the app last stopped, including "not responding", with
     * what the keyboard was doing at that moment. Only the keyboard's own lines are kept: no typed text.
     */
    private fun lastFreeze(context: Context): String? {
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        val seen = context.getSharedPreferences("crashlog", Context.MODE_PRIVATE).getLong("freezeSeenMs", 0)
        val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return null
        val info = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 10) }.getOrNull()
            ?.firstOrNull { it.timestamp > seen && (it.reason == android.app.ApplicationExitInfo.REASON_ANR ||
                it.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) } ?: return null
        return describe(info)
    }

    private fun describe(info: android.app.ApplicationExitInfo): String {
        val kind = if (info.reason == android.app.ApplicationExitInfo.REASON_ANR) "Froze (not responding)" else "Stopped (native crash)"
        // The trace lists every thread; keep the main thread's part, which shows where the keyboard was stuck.
        val trace = runCatching {
            info.traceInputStream?.bufferedReader()?.useLines { lines ->
                // The main thread's Java lines (where in our code it was stuck), not the native ones above them.
                val main = lines.dropWhile { !it.startsWith("\"main\"") }.drop(1).takeWhile { it.isNotBlank() }.toList()
                (main.filter { it.trimStart().startsWith("at ") || it.trimStart().startsWith("- ") }.take(30)
                    .ifEmpty { main.take(30) }).joinToString("\n")
            }
        }.getOrNull().orEmpty()
        return "$kind at (UTC): ${java.time.Instant.ofEpochMilli(info.timestamp)}\n" +
            "Android says: ${info.description ?: "no detail"}\n\n$trace"
    }
}
