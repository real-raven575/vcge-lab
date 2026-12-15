package com.herdofhelpers.helperlauncher

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.herdofhelpers.helperlauncher.core.TesterLog
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Starts the tester log before any screen opens, so a crash at start-up is caught too. */
class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LogBook.start(this)
    }
}

/**
 * The tester log on the phone (core TesterLog has the format and tests). Same idea as Helper Board's crash log:
 * crashes, freezes over 3 s, and Android's own "not responding" records are written down, plus a short diary of
 * what the launcher did. Nothing leaves the phone unless the person taps Save or Share in Settings.
 */
object LogBook {
    private const val DIARY = "tester-log.txt"
    private const val PROBLEMS = "tester-problems.txt"
    private const val SPLIT = "\n=====\n"
    private const val KEEP_PROBLEMS = 50
    private const val FREEZE_MS = 3000L
    @Volatile private var app: Context? = null

    fun start(context: Context) {
        if (app != null) return
        val c = context.applicationContext
        app = c
        importAndroidRecords(c)
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val trace = e.stackTraceToString().lineSequence().take(40).joinToString("\n")
                problem(c, "Crashed at (UTC): ${java.time.Instant.now()}\nApp build: ${build(c)}\nThread: ${t.name}\n\n$trace")
                note("crash", "${e.javaClass.simpleName} on ${t.name} (details under Crashes and freezes)")
            }
            before?.uncaughtException(t, e)
        }
        watchFreezes(c)
        note("start", "Helper Launcher started, build ${build(c)}")
    }

    /** Adds one diary line. Safe to call from anywhere; never throws. */
    fun note(kind: String, text: String) {
        val c = app ?: return
        runCatching {
            synchronized(this) {
                val f = File(c.filesDir, DIARY)
                val lines = if (f.exists()) f.readLines() else emptyList()
                f.writeText(TesterLog.append(lines, TesterLog.line(System.currentTimeMillis(), kind, text)).joinToString("\n") + "\n")
            }
        }
    }

    fun lineCount(c: Context): Int = runCatching { File(c.filesDir, DIARY).takeIf { it.exists() }?.readLines()?.size ?: 0 }.getOrDefault(0)
    fun problemCount(c: Context): Int = problems(c).size

    /** The whole file to save or share. */
    fun report(c: Context): String {
        importAndroidRecords(c)
        val lines = runCatching { File(c.filesDir, DIARY).takeIf { it.exists() }?.readLines() ?: emptyList() }.getOrDefault(emptyList())
        return TesterLog.report(System.currentTimeMillis(), build(c), "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "${Build.MANUFACTURER} ${Build.MODEL}", Permissions.offline(c), problems(c), lines)
    }

    fun clear(c: Context) {
        synchronized(this) { File(c.filesDir, DIARY).delete(); File(c.filesDir, PROBLEMS).delete() }
        note("log", "Log cleared by the person in Settings")
    }

    private fun build(c: Context): String = runCatching {
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        @Suppress("DEPRECATION") val code = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
        "${p.versionName} ($code)"
    }.getOrDefault("unknown")

    private fun problems(c: Context): List<String> = runCatching {
        val f = File(c.filesDir, PROBLEMS)
        if (f.exists()) f.readText().split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
    }.getOrDefault(emptyList())

    @Synchronized private fun problem(c: Context, entry: String) {
        val all = problems(c) + entry.trim()
        File(c.filesDir, PROBLEMS).writeText(all.takeLast(KEEP_PROBLEMS).joinToString(SPLIT) + "\n")
    }

    /** A helper thread pings the main thread; if it hasn't answered in 3 s, write down where our code is stuck. */
    private fun watchFreezes(c: Context) {
        val main = Handler(Looper.getMainLooper())
        val answered = AtomicLong(SystemClock.uptimeMillis())
        Thread({
            var written = false
            while (true) {
                main.post { answered.set(SystemClock.uptimeMillis()) }
                Thread.sleep(500)
                val late = SystemClock.uptimeMillis() - answered.get()
                if (late > FREEZE_MS && !written) {
                    written = true
                    val trace = Looper.getMainLooper().thread.stackTrace.take(30).joinToString("\n") { "  at $it" }
                    runCatching {
                        problem(c, "Stuck ${late / 1000} s+ at (UTC): ${java.time.Instant.now()}\n$trace")
                        note("freeze", "Screen stuck ${late / 1000} s+ (details under Crashes and freezes)")
                    }
                }
                if (late < 1000) written = false
            }
        }, "hl-freeze-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** Android 11+ keeps records of "not responding" and native crashes; copy in any we have not seen yet. */
    private fun importAndroidRecords(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val sp = c.getSharedPreferences("tester_log", Context.MODE_PRIVATE)
            val since = sp.getLong("importedMs", 0)
            val am = c.getSystemService(ActivityManager::class.java) ?: return
            val infos = am.getHistoricalProcessExitReasons(c.packageName, 0, 16)
            infos.filter { it.timestamp > since && (it.reason == ApplicationExitInfo.REASON_ANR ||
                it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) }.sortedBy { it.timestamp }
                .forEach { problem(c, describe(it)) }
            infos.maxOfOrNull { it.timestamp }?.let { sp.edit().putLong("importedMs", maxOf(it, since)).apply() }
        }
    }

    private fun describe(info: ApplicationExitInfo): String {
        val kind = if (info.reason == ApplicationExitInfo.REASON_ANR) "Froze (not responding)" else "Stopped (native crash)"
        val trace = runCatching {
            info.traceInputStream?.bufferedReader()?.useLines { lines ->
                val main = lines.dropWhile { !it.startsWith("\"main\"") }.drop(1).takeWhile { it.isNotBlank() }.toList()
                (main.filter { it.trimStart().startsWith("at ") || it.trimStart().startsWith("- ") }.take(30)
                    .ifEmpty { main.take(30) }).joinToString("\n")
            }
        }.getOrNull().orEmpty()
        return "$kind at (UTC): ${java.time.Instant.ofEpochMilli(info.timestamp)}\nAndroid says: ${info.description ?: "no detail"}\n\n$trace"
    }
}
