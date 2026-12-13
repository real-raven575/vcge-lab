package com.herdofhelpers.helperlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import com.herdofhelpers.helperlauncher.core.HomeColumns
import com.herdofhelpers.helperlauncher.core.InputKind
import com.herdofhelpers.helperlauncher.core.SettingsLock

/**
 * Settings, locked until the person holds the lock on purpose (Herd settings rule, raven575 12-10). Every look
 * change shows a live preview. A note at the top says how to use it with touch or with a mouse, as the phone reports.
 */
class SettingsActivity : Activity() {
    private lateinit var store: Store
    private val lock = SettingsLock()
    private val ticker = Handler(Looper.getMainLooper())
    private var wasUnlocked = false

    // Re-checks the lock every few seconds, so the screen shows it locking itself after a minute idle.
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (wasUnlocked != lock.isUnlocked(now)) render()
            ticker.postDelayed(this, 3000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this) // onResume draws the page
    }

    override fun onResume() { super.onResume(); render(); ticker.post(tick) } // re-check the home app after the phone's settings

    override fun onPause() {
        ticker.removeCallbacks(tick)
        lock.lock() // leaving Settings always locks it again
        super.onPause()
    }

    private fun now() = SystemClock.elapsedRealtime()

    /** Runs a change only while unlocked, and counts it as activity so the lock stays open. */
    private fun change(action: () -> Unit) {
        if (!lock.isUnlocked(now())) { render(); return }
        lock.touched(now())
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
        val unlocked = lock.isUnlocked(now())
        wasUnlocked = unlocked
        val page = Ui.vertical(this, 18)
        page.setBackgroundColor(Ui.NAVY)

        page.addView(Ui.text(this, "Settings", 30f, bold = true))
        val how = if (usesMouse())
            "🖱 Mouse: click a setting to change it. To unlock, hold the mouse button down on the lock for 2 seconds."
        else
            "👆 Touch: tap a setting to change it. To unlock, press and hold the lock for 2 seconds."
        page.addView(Ui.text(this, how, 16f).apply { setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 12)) })

        page.addView(lockButton(unlocked), Ui.wide(this, 6))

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

        controls.addView(section("Apps across (Full style)"))
        val cols = Ui.row(this)
        cols.addView(Ui.button(this, "−") { change { store.changeColumns(HomeColumns.step(store.columns, -1)) } }.apply { isEnabled = unlocked })
        cols.addView(Ui.text(this, "${store.columns} across", 22f, bold = true).apply { gravity = Gravity.CENTER }, Ui.weighted(this))
        cols.addView(Ui.button(this, "+") { change { store.changeColumns(HomeColumns.step(store.columns, 1)) } }.apply { isEnabled = unlocked })
        controls.addView(cols)
        controls.addView(columnsPreview(store.columns), Ui.wide(this, 8))

        controls.addView(section("Easy home buttons"))
        controls.addView(Ui.button(this, "Choose what goes on the Easy home screen") {
            change { startActivity(Intent(this, EasyPickerActivity::class.java)) }
        }.apply { isEnabled = unlocked }, Ui.wide(this, 4))

        controls.addView(section("Recent changes"))
        val log = store.log
        val recent = log.recent(5)
        if (recent.isEmpty()) controls.addView(Ui.text(this, "No changes yet.", 16f))
        recent.forEach { c ->
            val line = Ui.row(this)
            line.addView(Ui.text(this, "${c.label}: ${shortValue(c.before)} → ${shortValue(c.after)}", 16f), Ui.weighted(this))
            if (log.canUndo(c.id)) line.addView(Ui.button(this, "↩ Undo", Ui.TILE_COLOURS[3]) {
                change { store.undo(c.id) }
            }.apply { isEnabled = unlocked; contentDescription = "Undo ${c.label}" })
            controls.addView(line, Ui.wide(this, 2))
        }

        controls.addView(section("Home app"))
        if (Ui.isMyHome(this)) {
            controls.addView(Ui.text(this, "✅ Helper Launcher is your home app.", 17f), Ui.wide(this, 4))
        } else {
            controls.addView(Ui.text(this, "🏠 Your Home button opens another app right now.", 17f), Ui.wide(this, 4))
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
            "Default apps, then Home app, and pick the one you used before. The button below opens that page.", 16f))
        page.addView(Ui.button(this, "Open the Home app choice", Ui.TILE_COLOURS[7]) { openHomeSettings() }, Ui.wide(this, 4))

        val badge = if (Permissions.offline(this)) "✅ No internet: Helper Launcher cannot go online; your choices stay on this phone."
        else "⚠️ This build can go online."
        page.addView(Ui.text(this, badge, 14f).apply {
            setPadding(0, Ui.dp(context, 24), 0, 0)
        })
        setContentView(Ui.page(this, page))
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
        v.contains('/') -> count(v.split('|').size, "app")
        v.all { it.isUpperCase() || it == '_' || it == ',' } -> count(v.split(',').size, "button")
        else -> v
    }

    private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    @SuppressLint("ClickableViewAccessibility")
    private fun lockButton(unlocked: Boolean): View {
        val b = Ui.button(this, if (unlocked) "🔓 Unlocked: tap to lock now" else "🔒 Locked: hold here to unlock",
            if (unlocked) Ui.TILE_COLOURS[2] else Ui.TILE_COLOURS[0]) {}
        b.contentDescription = if (unlocked) "Settings unlocked. Tap to lock." else "Settings locked. Press and hold to unlock."
        var downAt = 0L
        b.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downAt = now(); v.isPressed = true }
                MotionEvent.ACTION_UP -> {
                    v.isPressed = false
                    if (lock.isUnlocked(now())) lock.lock() else lock.release(now() - downAt, now())
                    render()
                }
                MotionEvent.ACTION_CANCEL -> v.isPressed = false
            }
            true
        }
        // Screen readers: a long-press action unlocks too.
        b.setOnLongClickListener { lock.release(SettingsLock.HOLD_MS, now()); render(); true }
        return b
    }

    /** Live preview: one row of the Full home screen at the chosen width. */
    private fun columnsPreview(n: Int): View = GridLayout(this).apply {
        columnCount = n
        contentDescription = "Preview: $n apps across"
        repeat(n) { i ->
            addView(View(context).apply {
                background = Ui.round(Ui.TILE_COLOURS[i % Ui.TILE_COLOURS.size], Ui.dp(context, 10).toFloat())
            }, Ui.cell(context, marginDp = 4).apply { height = Ui.dp(context, 40) }) // a plain View would fill the screen
        }
    }

    private fun section(title: String) = Ui.text(this, title, 20f, bold = true).apply {
        setPadding(0, Ui.dp(context, 18), 0, Ui.dp(context, 4))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }
}
