package com.herdofhelpers.helperlauncher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.Toast
import com.herdofhelpers.helperlauncher.core.AppEntry
import com.herdofhelpers.helperlauncher.core.AppSearch
import com.herdofhelpers.helperlauncher.core.EasyChoice
import com.herdofhelpers.helperlauncher.core.EasyChoices
import com.herdofhelpers.helperlauncher.core.HomeClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The home screen. Three views: a first-run welcome (choose Easy or Full), Easy (a few big buttons the person
 * picked), and Full (pinned apps + an "All apps" drawer with search). Home and Back never leave the home screen.
 */
class HomeActivity : Activity() {
    private lateinit var store: Store
    private lateinit var catalog: AppCatalog
    private var drawerOpen = false
    private var query = ""

    /** For the CI smoke test only: show a mode without saving it. Any app may send it; it changes nothing kept. */
    private var previewMode: Store.Mode? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        catalog = AppCatalog(this) { appsChanged() }
        readTestExtras(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home while the drawer is open goes back to the home screen, like every home app.
        drawerOpen = false
        query = ""
        readTestExtras(intent)
        render()
    }

    override fun onResume() {
        super.onResume()
        catalog.refresh()
        render()
    }

    // Apps change in bursts (at start-up Android can report dozens in two seconds). Rebuilding the screen for each
    // one swallowed taps: the finger went down on the old screen and up on the new one (CI run 49060641248). So
    // app changes wait for a quiet moment and never redraw while a finger is on the screen.
    private val main = Handler(Looper.getMainLooper())
    private var fingerDown = false
    private var renderWaiting = false
    /** While the All apps list is open, app changes only refill the list, so the search box keeps its typing. */
    private var refillDrawer: (() -> Unit)? = null
    private val quietRender = Runnable {
        when {
            fingerDown -> renderWaiting = true
            drawerOpen && refillDrawer != null -> { Log.i(TAG, "apps changed: refill list"); refillDrawer?.invoke() }
            // The welcome and Easy screens show no app list, so app installs need no redraw there. Redrawing them
            // during the start-up burst of app changes swallowed the first tap (CI run 49865121209).
            lastScreen == "welcome" || lastScreen == "Easy home" -> Log.i(TAG, "apps changed: no redraw on $lastScreen")
            else -> render()
        }
    }

    private fun appsChanged() {
        Log.i(TAG, "apps changed")
        main.removeCallbacks(quietRender)
        main.postDelayed(quietRender, APPS_QUIET_MS)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> fingerDown = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fingerDown = false
        }
        val handled = super.dispatchTouchEvent(ev)
        if (!fingerDown && renderWaiting) { renderWaiting = false; appsChanged() }
        return handled
    }

    override fun onDestroy() {
        main.removeCallbacks(quietRender)
        catalog.close()
        super.onDestroy()
    }

    @Deprecated("Home has nowhere to go back to; Back only closes the drawer.")
    override fun onBackPressed() {
        if (drawerOpen) { drawerOpen = false; query = ""; render() }
    }

    private fun readTestExtras(i: Intent?) {
        i ?: return
        i.getStringExtra("previewMode")?.let { m -> previewMode = Store.Mode.entries.firstOrNull { it.name.equals(m, true) } }
        if (i.getBooleanExtra("openDrawer", false)) drawerOpen = true
        i.getStringExtra("query")?.let { query = it }
    }

    private val mode: Store.Mode get() = previewMode ?: store.mode

    // ---------------------------------------------------------------- views

    private var lastScreen = ""

    private fun render() {
        Log.i(TAG, "render firstRun=${store.firstRun} mode=$mode drawer=$drawerOpen")
        refillDrawer = null // set again below only if the drawer is built
        val screen = when {
            previewMode == null && store.firstRun -> "welcome"
            mode == Store.Mode.EASY -> "Easy home"
            drawerOpen -> "All apps"
            else -> "Full home"
        }
        if (screen != lastScreen) { lastScreen = screen; LogBook.note("screen", "Showing $screen") }
        val body = when {
            previewMode == null && store.firstRun -> welcomeView()
            mode == Store.Mode.EASY -> easyView()
            drawerOpen -> drawerView()
            else -> fullView()
        }
        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(Ui.SCRIM)
            addView(body, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
    }

    private fun header(big: Boolean): View = Ui.vertical(this).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(TextClock(this@HomeActivity).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (big) 72f else 56f)
            setTextColor(Color.WHITE)
            contentDescription = "Time"
        })
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val day = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date())
        addView(Ui.text(context, "${HomeClock.greeting(hour)} · $day", if (big) 24f else 18f).apply { gravity = Gravity.CENTER })
    }

    private fun welcomeView(): View = scroll(Ui.vertical(this, 20).apply {
        addView(header(big = false))
        addView(Ui.text(context, "Welcome to Helper Launcher", 30f, bold = true).apply { setPadding(0, Ui.dp(context, 28), 0, Ui.dp(context, 8)) })
        addView(Ui.text(context, "How would you like your home screen? You can change this any time in Settings.", 18f))
        addView(Ui.button(context, "🟢  Easy: a few big buttons", Ui.TILE_COLOURS[2]) {
            store.mode = Store.Mode.EASY
            startActivity(Intent(this@HomeActivity, EasyPickerActivity::class.java))
        }, Ui.wide(context, 10))
        addView(Ui.button(context, "🔷  Full: all my apps, my way", Ui.BLUE) {
            Log.i(TAG, "welcome: Full chosen")
            store.mode = Store.Mode.FULL
            pinStarterApps()
            render()
        }, Ui.wide(context, 10))
        addView(Ui.text(context, "🏠 To use Helper Launcher every time you press Home, choose it as your home app:", 16f).apply {
            setPadding(0, Ui.dp(context, 24), 0, Ui.dp(context, 6))
        })
        addView(Ui.button(context, "Choose my home app", Ui.BLUE) { openHomeSettings() }, Ui.wide(context, 10))
        addView(Ui.text(context, "🔒 Helper Launcher has no internet access. Your apps and choices stay on this phone.", 15f).apply {
            setPadding(0, Ui.dp(context, 20), 0, 0)
        })
    })

    private fun easyView(): View {
        val picks = store.easy
        val page = Ui.vertical(this, 14)
        page.addView(header(big = true))
        if (picks.isEmpty()) {
            page.addView(Ui.text(this, "No buttons yet. Tap Settings below to choose what goes here.", 22f).apply {
                setPadding(0, Ui.dp(context, 32), 0, 0)
            })
        }
        val grid = GridLayout(this).apply { columnCount = EasyChoices.columns(picks.size) }
        picks.forEachIndexed { i, choice -> grid.addView(easyTile(choice, Ui.TILE_COLOURS[i % Ui.TILE_COLOURS.size]), Ui.cell(this, marginDp = 8)) }
        page.addView(grid, Ui.wide(this, 0))
        page.addView(Ui.button(this, "⚙  Settings", Ui.NAVY) { openSettings() }, Ui.wide(this, 12))
        return scroll(page)
    }

    private fun easyTile(choice: EasyChoice, colour: Int): View = Ui.vertical(this, 12).apply {
        gravity = Gravity.CENTER
        minimumHeight = Ui.dp(context, 150)
        background = Ui.round(colour, Ui.dp(context, 22).toFloat())
        contentDescription = choice.title
        addView(Ui.easyIcon(context, store.iconTheme, choice, 76))
        addView(Ui.text(context, choice.title, 26f, bold = true).apply { gravity = Gravity.CENTER })
        setOnClickListener {
            // First tap of a button asks once which app it should open (raven575 12-16); Phone settings has only one.
            if (choice != EasyChoice.SETTINGS && !store.asked(choice) && store.easyApps[choice] == null) {
                LogBook.note("tap", "Easy button ${choice.title}: asked which app")
                AppChooser.show(this@HomeActivity, catalog.apps, choice) { key ->
                    store.changeEasyApp(choice, key); store.markAsked(choice); openEasy(choice)
                }
                return@setOnClickListener
            }
            openEasy(choice)
        }
    }

    private fun openEasy(choice: EasyChoice) {
        val open = EasyResolver.resolve(this, choice, store.easyApps[choice])
        if (open == null) { LogBook.note("tap", "Easy button ${choice.title}: no app for it"); toast("There is no ${choice.title} app on this phone yet.") }
        else runCatching { startActivity(open); LogBook.note("tap", "Easy button ${choice.title}: opened") }
            .onFailure { LogBook.note("tap", "Easy button ${choice.title}: could not open (${it.javaClass.simpleName})"); toast("${choice.title} did not open. Please try again.") }
    }

    private fun fullView(): View {
        val page = Ui.vertical(this, 12)
        page.addView(header(big = false))
        page.addView(searchBox(focus = false) { typed ->
            if (typed.isNotBlank()) { query = typed; drawerOpen = true; render() }
        }, Ui.wide(this, 10))

        val pinned = store.home.keys.mapNotNull { catalog.find(it) }
        if (pinned.isEmpty()) {
            page.addView(Ui.text(this, "Your home screen is empty. Tap All apps, then press and hold an app until a menu shows, and pick Add to home screen.", 18f).apply {
                setPadding(Ui.dp(context, 8), Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 24))
            })
        }
        val grid = GridLayout(this).apply { columnCount = store.columns }
        pinned.forEach { grid.addView(appTile(it, onHome = true), Ui.cell(this)) }
        page.addView(grid, Ui.wide(this, 0))

        val bar = Ui.row(this)
        bar.addView(Ui.button(this, "▦  All apps") { drawerOpen = true; query = ""; render() }, Ui.weighted(this))
        bar.addView(Ui.button(this, "⚙  Settings", Ui.NAVY) { openSettings() }, Ui.weighted(this))
        page.addView(bar, Ui.wide(this, 6))
        return scroll(page)
    }

    private fun drawerView(): View {
        val page = Ui.vertical(this, 12)
        val top = Ui.row(this)
        top.addView(Ui.text(this, "All apps", 28f, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(Ui.button(this, "✕  Close", Ui.NAVY) { drawerOpen = false; query = ""; render() })
        page.addView(top, Ui.wide(this, 6))

        val grid = GridLayout(this).apply { columnCount = store.columns }
        fun fill() {
            grid.removeAllViews()
            val found = AppSearch.search(catalog.apps, query)
            if (found.isEmpty()) {
                grid.addView(Ui.text(this, "No app called “$query” on this phone.", 18f), Ui.cell(this, span = grid.columnCount))
                return
            }
            var section = ""
            found.forEach { app ->
                val s = AppSearch.section(app.label)
                if (query.isBlank() && s != section) {
                    section = s
                    grid.addView(Ui.text(this, s, 20f, bold = true).apply { setPadding(Ui.dp(context, 6), Ui.dp(context, 10), 0, 0) },
                        Ui.cell(this, span = grid.columnCount, marginDp = 2))
                }
                grid.addView(appTile(app, onHome = false), Ui.cell(this))
            }
        }
        page.addView(searchBox(focus = query.isNotEmpty()) { typed -> query = typed; fill() }, Ui.wide(this, 8))
        fill()
        refillDrawer = ::fill
        page.addView(grid, Ui.wide(this, 0))
        return scroll(page)
    }

    private fun searchBox(focus: Boolean, onType: (String) -> Unit): EditText = EditText(this).apply {
        hint = "🔍  Search apps"
        setText(query)
        setSelection(text.length)
        setTextColor(Color.WHITE)
        setHintTextColor(0xCCFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        isSingleLine = true
        minHeight = Ui.dp(context, 52)
        background = Ui.round(0x33FFFFFF, Ui.dp(context, 26).toFloat())
        setPadding(Ui.dp(context, 18), 0, Ui.dp(context, 18), 0)
        contentDescription = "Search apps"
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = onType(s?.toString().orEmpty())
        })
        if (focus) post {
            requestFocus()
            getSystemService(InputMethodManager::class.java)?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun appTile(app: AppEntry, onHome: Boolean): View = Ui.vertical(this, 4).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        contentDescription = app.label
        addView(ImageView(context).apply { setImageDrawable(catalog.icon(app)) }, LinearLayout.LayoutParams(Ui.dp(context, 52), Ui.dp(context, 52)))
        addView(Ui.text(context, app.label, 13f).apply {
            maxLines = 2; gravity = Gravity.CENTER; ellipsize = android.text.TextUtils.TruncateAt.END
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        })
        setOnClickListener { LogBook.note("tap", if (onHome) "Opened an app from the home screen" else "Opened an app from All apps"); catalog.launch(app, it) }
        setOnLongClickListener { showMenu(it, app, onHome); true }
    }

    private fun showMenu(anchor: View, app: AppEntry, onHome: Boolean) {
        val menu = PopupMenu(this, anchor)
        val pinned = store.home.contains(app.key)
        if (onHome) {
            menu.menu.add(0, 1, 0, "◀  Move left")
            menu.menu.add(0, 2, 1, "▶  Move right")
        }
        menu.menu.add(0, if (pinned) 3 else 4, 2, if (pinned) "Remove from home screen" else "Add to home screen")
        menu.menu.add(0, 5, 3, "App info")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> store.changeHome(store.home.move(app.key, -1))
                2 -> store.changeHome(store.home.move(app.key, 1))
                3 -> store.changeHome(store.home.remove(app.key))
                4 -> {
                    val before = store.home
                    store.changeHome(before.add(app.key))
                    toast(if (store.home == before) "The home screen is full. Remove an app to make room." else "${app.label} is on your home screen.")
                }
                5 -> catalog.openAppInfo(app)
            }
            render()
            true
        }
        menu.show()
    }

    // ---------------------------------------------------------------- helpers

    /** A new Full home screen starts with the phone's own Phone, Messages, People and Camera apps, if found. */
    private fun pinStarterApps() {
        if (store.home.keys.isNotEmpty()) return
        var layout = store.home
        EasyChoices.DEFAULT.forEach { choice ->
            EasyResolver.packageFor(this, choice)?.let { pkg -> catalog.forPackage(pkg)?.let { layout = layout.add(it.key) } }
        }
        store.home = layout
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    private fun openHomeSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    private fun scroll(v: View) = ScrollView(this).apply { isFillViewport = true; addView(v) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private companion object {
        const val APPS_QUIET_MS = 400L
        const val TAG = "HLTEST"
    }
}
