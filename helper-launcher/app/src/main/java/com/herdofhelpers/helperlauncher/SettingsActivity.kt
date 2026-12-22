package com.herdofhelpers.helperlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import com.herdofhelpers.helperlauncher.core.EasyChoice
import com.herdofhelpers.helperlauncher.core.HomeColumns
import com.herdofhelpers.helperlauncher.core.IconTheme
import com.herdofhelpers.helperlauncher.core.InputKind
import com.herdofhelpers.helperlauncher.core.HoldLock
import com.herdofhelpers.helperlauncher.core.TesterLog
import android.widget.Toast

/**
 * Settings, locked until the person holds the lock on purpose (Herd settings rule, raven575 12-10). Every look
 * change shows a live preview. A note at the top says how to use it with touch or with a mouse, as the phone reports.
 */
class SettingsActivity : Activity() {
    private lateinit var store: Store
    /** Same hold-to-unlock as Helper Board's dial (raven575 12-13). Stays open until held again or Settings closes. */
    private val lock = HoldLock()
    private var scroller: android.widget.ScrollView? = null
    private var catalog: AppCatalog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this) // onResume draws the page
        catalog = AppCatalog(this) { render() }
        LogBook.note("screen", "Settings opened")
    }

    override fun onResume() { super.onResume(); render() } // re-check the home app after the phone's settings

    override fun onDestroy() { catalog?.close(); super.onDestroy() }

    override fun onPause() {
        lock.lock() // leaving Settings always locks it again
        super.onPause()
    }

    /** Runs a change only while unlocked, and counts it as activity so the lock stays open. */
    private fun change(action: () -> Unit) {
        if (!lock.open) { render(); return }
        action()
        render()
    }

    /** Set the first time a real mouse pointer is used here; then the note switches to mouse wording. */
    private var mouseUsed = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        noteTool(ev); return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        noteTool(ev); return super.dispatchGenericMotionEvent(ev)
    }

    private fun noteTool(ev: MotionEvent) {
        if (!mouseUsed && ev.pointerCount > 0 && ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
            mouseUsed = true
            window.decorView.post { render() }
        }
    }

    private fun usesMouse(): Boolean =
        InputKind.choose(packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN), mouseUsed) == InputKind.MOUSE

    private fun render() {
        val unlocked = lock.open
        val page = Ui.vertical(this, 18)
        page.setBackgroundColor(Ui.NAVY)

        page.addView(Ui.text(this, "Settings", 30f, bold = true))
        val how = if (usesMouse())
            "🖱 Click a setting to change it. To unlock, hold the mouse button down on the 🔒 lock until the gold ring is full."
        else
            "👆 Tap a setting to change it. Settings are locked so nothing changes by mistake. To unlock, press and hold the 🔒 lock until the gold ring is full."
        page.addView(Ui.text(this, how, 16f).apply { setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 12)) })

        page.addView(LockHoldView(this, lock) { render() }, Ui.wide(this, 6))

        val controls = Ui.vertical(this)
        controls.alpha = if (unlocked) 1f else 0.45f

        controls.addView(section("Home screen style"))
        val modes = Ui.row(this)
        Store.Mode.entries.forEach { m ->
            val on = store.mode == m
            val label = (if (on) "✓ " else "") + if (m == Store.Mode.EASY) "Easy" else "Full"
            modes.addView(Ui.button(this, label, if (on) Ui.TILE_COLOURS[2] else 0x33FFFFFF) {
                change { store.changeMode(m) }
            }.apply { isEnabled = unlocked }, Ui.weighted(this))
        }
        controls.addView(modes)

        controls.addView(section("Apps in each row (Full style)"))
        val cols = Ui.row(this)
        cols.addView(Ui.button(this, "−") { change { store.changeColumns(HomeColumns.step(store.columns, -1)) } }.apply { isEnabled = unlocked })
        cols.addView(Ui.text(this, "${store.columns} in a row", 22f, bold = true).apply { gravity = Gravity.CENTER }, Ui.weighted(this))
        cols.addView(Ui.button(this, "+") { change { store.changeColumns(HomeColumns.step(store.columns, 1)) } }.apply { isEnabled = unlocked })
        controls.addView(cols)
        controls.addView(columnsPreview(store.columns), Ui.wide(this, 8))

        controls.addView(section("Easy home buttons"))
        controls.addView(Ui.button(this, "Choose what goes on the Easy home screen") {
            change { startActivity(Intent(this, EasyPickerActivity::class.java)) }
        }.apply { isEnabled = unlocked }, Ui.wide(this, 4))

        controls.addView(section("Which app each button opens"))
        val apps = store.easyApps
        store.easy.forEach { ch ->
            val now = apps[ch]?.let { catalog?.find(it)?.label } ?: "system default"
            controls.addView(Ui.button(this, "${ch.emoji}  ${ch.title}: $now", 0x33FFFFFF) {
                change { chooseApp(ch) }
            }.apply { isEnabled = unlocked }, Ui.wide(this, 4))
        }

        controls.addView(section("Button pictures (Easy style)"))
        IconTheme.entries.forEach { t ->
            val on = store.iconTheme == t
            controls.addView(Ui.button(this, (if (on) "✓ " else "") + t.title, if (on) Ui.TILE_COLOURS[2] else 0x33FFFFFF) {
                change { store.changeIconTheme(t) }
            }.apply { isEnabled = unlocked }, Ui.wide(this, 4))
        }
        controls.addView(iconPreview(store.iconTheme), Ui.wide(this, 8))

        controls.addView(section("Connect a computer (for helpers)"))
        controls.addView(Ui.button(this, "🔌 Set up developer mode + debugging") {
            change { startActivity(Intent(this, ComputerLinkActivity::class.java)) }
        }.apply { isEnabled = unlocked }, Ui.wide(this, 4))

        controls.addView(section("Recent changes"))
        val log = store.log
        val recent = log.recent(5)
        if (recent.isEmpty()) controls.addView(Ui.text(this, "No changes yet.", 16f))
        recent.forEach { c ->
            val line = Ui.row(this)
            line.addView(Ui.text(this, "${c.label}: ${shortValue(c.before)} → ${shortValue(c.after)}", 16f).apply {
                contentDescription = "${c.label} changed from ${shortValue(c.before)} to ${shortValue(c.after)}" // TalkBack reads → aloud (9to5, HQ-0519)
            }, Ui.weighted(this))
            if (log.canUndo(c.id)) line.addView(Ui.button(this, "↩ Undo", Ui.TILE_COLOURS[3]) {
                change { store.undo(c.id) }
            }.apply { isEnabled = unlocked; contentDescription = "Undo ${c.label}" })
            controls.addView(line, Ui.wide(this, 2))
        }

        controls.addView(section("Home app"))
        if (Ui.isMyHome(this)) {
            controls.addView(Ui.text(this, "✅ Helper Launcher is your home app.", 17f), Ui.wide(this, 4))
        } else {
            controls.addView(Ui.text(this, "🏠 Right now, the Home button opens a different home screen, not Helper Launcher.", 17f), Ui.wide(this, 4))
            controls.addView(Ui.button(this, "Make Helper Launcher my home app", Ui.BLUE) {
                change { openHomeSettings() }
            }.apply { isEnabled = unlocked }, Ui.wide(this, 4))
        }
        controls.addView(Ui.button(this, "Go back to my old home screen", Ui.TILE_COLOURS[7]) {
            change { openHomeSettings() }
        }.apply { isEnabled = unlocked }, Ui.wide(this, 4))
        page.addView(controls)

        // These two never lock: seeing what the app can do and getting back out must always work.
        page.addView(section("Privacy"))
        page.addView(Ui.button(this, "🔍 What this app can see") {
            startActivity(Intent(this, PermissionsActivity::class.java))
        }, Ui.wide(this, 4))
        page.addView(section("If something goes wrong"))
        page.addView(Ui.text(this, "To get your old home screen back: open the phone's Settings, then Apps, then " +
            "Default apps, then Home app, and pick the one you used before. Some phones use slightly different names. The button below takes you straight there.", 16f))
        page.addView(Ui.button(this, "Open the phone's Home app setting", Ui.TILE_COLOURS[7]) { openHomeSettings() }, Ui.wide(this, 4))

        // Tester log (raven575 12-15): never locked, so a tester can always get it off the phone after a problem.
        page.addView(section("📋 Tester log"))
        val problems = LogBook.problemCount(this)
        page.addView(Ui.text(this, "Helper Launcher keeps a short diary of what it did, plus any crashes or freezes " +
            "(${LogBook.lineCount(this)} lines, $problems ${if (problems == 1) "problem" else "problems"}). It stays on " +
            "this phone. Save it as a file, or share it to send it to your helper. It never holds what you type, your contacts or your list of apps.", 16f))
        page.addView(Ui.button(this, "💾 Save log file", Ui.BLUE) { saveLog() }, Ui.wide(this, 4))
        page.addView(Ui.button(this, "📤 Share log") { shareLog() }, Ui.wide(this, 4))
        page.addView(Ui.button(this, "🗑 Clear log", Ui.TILE_COLOURS[7]) {
            if (!lock.open) { render(); return@button }
            android.app.AlertDialog.Builder(this).setTitle("Clear the tester log?")
                .setMessage("Are you sure? This deletes the diary and the crash list on this phone. Save it first if you need it.")
                .setPositiveButton("Yes, clear it") { _, _ -> LogBook.clear(this); render() }
                .setNegativeButton("Keep it", null).show()
        }.apply { isEnabled = unlocked; contentDescription = "Clear log (unlock Settings first)" }, Ui.wide(this, 4))

        val badge = if (Permissions.offline(this)) "✅ No internet: Helper Launcher cannot go online; your choices stay on this phone."
        else "⚠️ This copy of Helper Launcher can go online. Please tell your helper."
        page.addView(Ui.text(this, badge, 14f).apply {
            setPadding(0, Ui.dp(context, 24), 0, 0)
        })
        val keepY = scroller?.scrollY ?: 0 // a change redraws the page; stay where the person was
        val sv = Ui.page(this, page); scroller = sv
        setContentView(sv)
        if (keepY > 0) sv.post { sv.scrollTo(0, keepY) }
    }

    /** Lets the person pick where the file goes (Downloads, Drive, ...). No storage permission needed. */
    private fun saveLog() {
        val pick = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
            .putExtra(Intent.EXTRA_TITLE, TesterLog.fileName(System.currentTimeMillis()))
        runCatching { startActivityForResult(pick, SAVE_LOG) }
            .onFailure { Toast.makeText(this, "This phone can't save the file here. Please use Share log instead.", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Plain Activity, no AndroidX: the classic result call is the simple way here.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SAVE_LOG) return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        val ok = runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(LogBook.report(this).toByteArray()) }
        }.isSuccess
        LogBook.note("log", if (ok) "Log file saved by the person" else "Saving the log file failed")
        Toast.makeText(this, if (ok) "✅ Log file saved." else "⚠️ The log file was not saved. Please try again, or use Share log.", Toast.LENGTH_LONG).show()
    }

    /** Hands the log text to an app the person picks (Gmail, Drive, Messages...). The app itself sends nothing. */
    private fun shareLog() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, TesterLog.fileName(System.currentTimeMillis()))
            .putExtra(Intent.EXTRA_TEXT, LogBook.report(this))
        LogBook.note("log", "Log shared by the person")
        runCatching { startActivity(Intent.createChooser(send, "Share the tester log")) }
    }

    private fun openHomeSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    /** Log values are stored text; show short, plain versions of them. */
    private fun shortValue(v: String): String = when {
        v.isEmpty() -> "none"
        v == "EASY" -> "Easy"
        v == "FULL" -> "Full"
        IconTheme.entries.any { it.id == v } -> IconTheme.decode(v).title
        v.contains('=') -> count(v.split(';').size, "app pick")
        v.contains('/') -> count(v.split('|').size, "app")
        v.all { it.isUpperCase() || it == '_' || it == ',' } -> count(v.split(',').size, "button")
        else -> v
    }

    private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    @SuppressLint("ClickableViewAccessibility")
    /** Live preview: one row of the Full home screen at the chosen width. */
    private fun columnsPreview(n: Int): View = GridLayout(this).apply {
        columnCount = n
        contentDescription = "Preview: $n apps in a row"
        repeat(n) { i ->
            addView(View(context).apply {
                background = Ui.round(Ui.TILE_COLOURS[i % Ui.TILE_COLOURS.size], Ui.dp(context, 10).toFloat())
            }, Ui.cell(context, marginDp = 4).apply { height = Ui.dp(context, 40) }) // a plain View would fill the screen
        }
    }

    /** Picking an app saves it for this button (logged, undo-able). */
    private fun chooseApp(ch: EasyChoice) {
        val all = catalog?.apps ?: return
        AppChooser.show(this, all, ch) { key -> change { store.changeEasyApp(ch, key); store.markAsked(ch) } }
    }

    /** Live preview: four Easy buttons drawn in the chosen picture set. */
    private fun iconPreview(t: IconTheme): View = Ui.row(this).apply {
        gravity = Gravity.CENTER
        contentDescription = "Preview: ${t.title}"
        listOf(EasyChoice.PHONE, EasyChoice.MESSAGES, EasyChoice.CAMERA, EasyChoice.PHOTOS).forEachIndexed { i, ch ->
            addView(Ui.vertical(context, 6).apply {
                gravity = Gravity.CENTER
                background = Ui.round(Ui.TILE_COLOURS[i % Ui.TILE_COLOURS.size], Ui.dp(context, 12).toFloat())
                addView(Ui.easyIcon(context, t, ch, 48))
            }, LinearLayout.LayoutParams(0, Ui.dp(this@SettingsActivity, 72), 1f).apply { setMargins(Ui.dp(this@SettingsActivity, 4), 0, Ui.dp(this@SettingsActivity, 4), 0) })
        }
    }

    private fun section(title: String) = Ui.text(this, title, 20f, bold = true).apply {
        setPadding(0, Ui.dp(context, 18), 0, Ui.dp(context, 4))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private companion object { const val SAVE_LOG = 41 }
}
