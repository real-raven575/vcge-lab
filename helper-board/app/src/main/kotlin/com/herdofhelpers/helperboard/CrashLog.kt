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
                file.writeText("When (UTC): ${java.time.Instant.now()}\nApp build: $build\n" +
                    "Android: ${android.os.Build.VERSION.RELEASE}\nThread: ${t.name}\n\n$trace\n")
            }
            before?.uncaughtException(t, e)
        }
    }

    fun read(context: Context): String? {
        val crash = File(context.filesDir, NAME).takeIf { it.exists() }?.readText()
        val freeze = lastFreeze(context)
        return listOfNotNull(crash, freeze).joinToString("\n\n").ifEmpty { null }
    }

    fun clear(context: Context) {
        File(context.filesDir, NAME).delete()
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
        val kind = if (info.reason == android.app.ApplicationExitInfo.REASON_ANR) "Froze (not responding)" else "Stopped (native crash)"
        // The trace lists every thread; keep the main thread's part, which shows where the keyboard was stuck.
        val trace = runCatching {
            info.traceInputStream?.bufferedReader()?.useLines { lines ->
                lines.dropWhile { !it.startsWith("\"main\"") }.take(40).joinToString("\n")
            }
        }.getOrNull().orEmpty()
        return "$kind at (UTC): ${java.time.Instant.ofEpochMilli(info.timestamp)}\n" +
            "Android says: ${info.description ?: "no detail"}\n\n$trace"
    }
}
