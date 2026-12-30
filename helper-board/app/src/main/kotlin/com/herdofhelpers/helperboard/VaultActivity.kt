package com.herdofhelpers.helperboard

import com.herdofhelpers.helperboard.core.TimeFormat
import com.herdofhelpers.helperboard.core.TimeStyle

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaPlayer
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.herdofhelpers.helperboard.core.ColourVision
import com.herdofhelpers.helperboard.core.HerdLook
import com.herdofhelpers.helperboard.core.HerdPalette
import com.herdofhelpers.helperboard.core.HerdTheme
import com.herdofhelpers.helperboard.core.NumberStyle
import com.herdofhelpers.helperboard.core.Pt
import java.util.Date

/**
 * The Helper Board app: setup steps, the Take Vault (every take, with Keep / Toss / Re-listen), and all settings.
 * Everything stays on the phone.
 */
class VaultActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var takes: TakeStore
    /** Where the helpers (text, button, toggle...) add things: the open card's body, or the page top. */
    private lateinit var page: LinearLayout
    /** The scrolling page itself: title on top, then the cards in one column (phone) or two (wide screens). */
    private lateinit var root: LinearLayout
    private lateinit var bar: LinearLayout
    /** The live preview pinned in [bar] while a look dial is open; null when this page has no preview. */
    private var pinnedPreview: LinearLayout? = null
    private var openDials = 0
    private var columns: List<LinearLayout> = emptyList()
    private var cardCount = 0
    /** While only the Take Vault is redrawn, its cards go here instead of into a column. */
    private var cardTarget: LinearLayout? = null
    /** The emulator robot test opens every card it draws, so its box is on screen. */
    private var openAll = false
    private val opened by lazy { getSharedPreferences("settings_ui", MODE_PRIVATE) }
    private var player: MediaPlayer? = null
    private var tryBox: EditText? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        takes = TakeStore(this)
        // A plain open starts at the top; only a link (EXTRA_OPEN) jumps to a card (raven575 12-09: leaving the
        // Take Vault picked made the next plain open land there, and the keyboard's link didn't).
        if (savedInstanceState == null && !intent.hasExtra(EXTRA_OPEN)) opened.edit().remove(PANE).apply()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // narrow screens (cover screen) keep less edge so two dials fit side by side
            val p = dp(if (resources.configuration.screenWidthDp < 400) 10 else 16); setPadding(p, p, p, p)
        }
        page = root
        // Android 15 draws apps edge to edge, so adjustResize no longer shrinks the page for the keyboard
        // (raven575 11-23 phone shots: the test box sat under the keyboard). Pad the page by the keyboard
        // and system bars ourselves; the focused box then scrolls into view above the keys.
        // A bar pinned above the page (raven575 20:43 UTC 12-12): the "Go to" menu to move between parts, and a live
        // preview that stays in sight while a look dial is turning. The page scrolls under it.
        bar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(4), dp(10), dp(4)) }
        val sv = ScrollView(this)
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The list sits in a frame with the hide-away quick buttons and the floating live preview over it (CRTV-0148).
        val frame = android.widget.FrameLayout(this)
        frame.addView(sv, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE; setPadding(dp(6), dp(6), dp(6), dp(6)); elevation = dp(6).toFloat() }
        frame.addView(quick, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        floatBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; elevation = dp(8).toFloat() }
        // Docked away from the controls (CRTV-0148 check): big screens over the list on the left, never over the part
        // being changed; phones along the bottom, above the quick buttons, with room left at the end of the page.
        val wideNow = resources.configuration.screenWidthDp >= 600
        val fw = if (wideNow) minOf(dp(340), (resources.displayMetrics.widthPixels * 0.36f).toInt() - dp(8)) else ViewGroup.LayoutParams.MATCH_PARENT
        frame.addView(floatBox, android.widget.FrameLayout.LayoutParams(fw, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
            .apply { setMargins(dp(8), dp(8), dp(8), if (wideNow) dp(8) else dp(76)) })
        outer.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // Turning the phone rebuilds this page: come back at the same spot and fade in (Settings = saved state + fade).
        savedInstanceState?.let { b ->
            savedScroll = Triple(b.getInt("scrollY", 0), b.getInt("listY", 0), b.getInt("detailY", 0))
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                outer.alpha = 0f
                outer.animate().alpha(1f).setStartDelay(60).setDuration(280).setInterpolator(ease).start()
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) outer.setOnApplyWindowInsetsListener { v, insets ->
            val t = android.view.WindowInsets.Type.ime() or android.view.WindowInsets.Type.systemBars()
            val i = insets.getInsets(t)
            v.setPadding(i.left, i.top, i.right, 0)
            sv.setPadding(0, 0, 0, i.bottom)
            (quick.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let { if (it.bottomMargin != i.bottom) { it.bottomMargin = i.bottom; quick.layoutParams = it } }
            sv.post { showFocused() }
            insets
        }
        setContentView(outer)
        // TV: a honey ring (#F2B84B, 3 dp) shows which row the remote is on (CRTV-0148 section 6).
        if (isTv) outer.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            old?.foreground = null
            new?.foreground = android.graphics.drawable.GradientDrawable().apply {
                setStroke(dp(3), 0xFFF2B84B.toInt()); cornerRadius = dp(12).toFloat()
            }
        }
        sv.apply {
            addView(root)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { fitPanes() } }
            setOnScrollChangeListener { _, _, y, _, oldY -> quickScrolled(y, oldY) }
            // Tapping another box while the keyboard is already up: bring that one into view too.
            viewTreeObserver.addOnGlobalFocusChangeListener { _, _ -> post { showFocused() } }
        }
    }

    /**
     * Scrolls the box being typed in so it sits above the keyboard (raven575 12-05: the page didn't move and the
     * text was hidden). The page is padded by the keyboard's height ourselves, and a ScrollView doesn't count that
     * padding when it brings a box into view, so this does it.
     */
    private fun showFocused() {
        val sv = root.parent as? ScrollView ?: return
        val f = currentFocus as? EditText ?: return
        val r = android.graphics.Rect(); f.getDrawingRect(r)
        sv.offsetDescendantRectToMyCoords(f, r)  // now on screen inside the page (scroll already taken off)
        val top = sv.paddingTop
        val bottom = sv.height - sv.paddingBottom
        val margin = dp(24)
        when {
            r.bottom + margin > bottom -> sv.smoothScrollBy(0, r.bottom + margin - bottom)
            r.top - margin < top -> sv.smoothScrollBy(0, r.top - margin - top)
        }
    }

    // A second "open" while the page is already up arrives here, not in onCreate; keep it so build() sees it.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Android can hand a new intent to the page while it is still open and never pause it; draw the test now.
        if (intent.hasExtra(EXTRA_ROBOT)) build()
    }

    override fun onResume() {
        super.onResume()
        // The emulator test opens the layout editor this way (it isn't reachable from outside the app).
        if (intent.getBooleanExtra(EXTRA_EDITOR, false)) {
            intent.removeExtra(EXTRA_EDITOR)
            startActivity(android.content.Intent(this, LayoutEditorActivity::class.java)
                .putExtra("fanStudio", intent.getBooleanExtra("fanStudio", false)).putExtra("dials", intent.getBooleanExtra("dials", false)))
        }
        watchTakes()
        takes.applyRetention(prefs)
        if (intent.hasExtra(EXTRA_OPEN)) savedScroll = null  // a link to a part wins over the old spot
        touchedCard = null  // coming back: the saved spot below, not a tapped part
        build()
        // Back from sharing or saving a file: the page, the list and the right side return to exactly where you were
        // (raven575 12-12: it came back at the top of the part every time you exported).
        savedScroll?.let { (page, list, detail) ->
            savedScroll = null
            root.post {
                (root.parent as? ScrollView)?.scrollTo(0, page)
                listPane?.scrollTo(0, list); detailPane?.scrollTo(0, detail)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("scrollY", (root.parent as? ScrollView)?.scrollY ?: 0)
        outState.putInt("listY", listPane?.scrollY ?: 0); outState.putInt("detailY", detailPane?.scrollY ?: 0)
    }

    /** Where the page, list and right side were scrolled when you left (null = start at the top). */
    private var savedScroll: Triple<Int, Int, Int>? = null

    override fun onPause() {
        savedScroll = Triple((root.parent as? ScrollView)?.scrollY ?: 0, listPane?.scrollY ?: 0, detailPane?.scrollY ?: 0)
        player?.release(); player = null
        main.removeCallbacksAndMessages(null)
        super.onPause()
    }

    // The keyboard can add takes while this page is open (the try-it box). Check every 2 s and redraw only the
    // Take Vault part, so the box keeps its focus and the keyboard stays up.
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var takesBox: LinearLayout? = null
    private var takesSeen = ""
    private fun takesSignature() = takes.all().joinToString { "${it.id}:${it.status}:${it.kept}:${it.trashedAtMs}" }
    private fun watchTakes() {
        main.postDelayed({
            val now = takesSignature()
            if (now != takesSeen) refreshTakes()
            watchTakes()
        }, 2_000)
    }
    private fun refreshTakes() {
        val box = takesBox ?: return
        val real = page
        box.removeAllViews(); cardTarget = box
        try { takesSection() } finally { page = real; cardTarget = null }
        interAll(box)
        takesSeen = takesSignature()
        applyFilter()
    }

    private var pal = HerdTheme.DARK

    // ---- Settings v3.3 (Creative CRTV-0148): six groups that drop open like blinds, Basic / Advanced, quick buttons,
    // a floating live preview, and the paper look. ----
    /** Rows that Basic shows (raven575 18:47 UTC 12-28: "Basic and Advanced yes"). */
    private val basicViews = HashSet<View>()
    private inline fun basic(block: () -> Unit) {
        val box = page; val from = box.childCount
        block()
        for (i in from until box.childCount) basicViews += box.getChildAt(i)
    }
    private class Group(val name: String, val view: LinearLayout, val head: TextView, val sum: TextView, val body: LinearLayout)
    private val groups = LinkedHashMap<String, Group>()
    private var groupsReady = false
    private var tiles = false
    private var openGroup: String? = null
    private var pickedGroupNow: String? = null
    private lateinit var quick: LinearLayout
    private lateinit var floatBox: LinearLayout
    private var floatPreview: LinearLayout? = null
    private var floatClosed = false
    private var floatRoom = 0
    /** Where the last tap on the page ended, on screen (-1 = none since the last check). */
    private var lastTouchY = -1
    private var quickOn = false
    private var quickShown = false
    private var quickAnchor = -1
    private val ease = android.view.animation.PathInterpolator(0.45f, 0f, 0.25f, 1f)

    // Inter (SIL Open Font License 1.1, assets/fonts/Inter-OFL.txt) for the Settings words (CRTV-0148 look).
    private val inter: Typeface? by lazy { runCatching { Typeface.createFromAsset(assets, "fonts/Inter-Regular.ttf") }.getOrNull() }
    private val interBold: Typeface? by lazy { runCatching { Typeface.createFromAsset(assets, "fonts/Inter-Bold.ttf") }.getOrNull() }
    /** Puts Inter on every word of the page, but not inside the live keyboard previews (they show the key font). */
    private fun interAll(v: View) {
        if (v === floatPreview || v === pinnedPreview || lookPreviews.any { it === v }) return
        if (v is TextView && v !is EditText) {
            val bold = v.typeface?.isBold == true
            (if (bold) interBold else inter)?.let { v.typeface = it }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) interAll(v.getChildAt(i))
    }
    private val isTv: Boolean get() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

    private fun groupBodyFor(key: String): LinearLayout? = if (groupsReady) groups[groupOf(key)]?.body else null

    /** The six groups, in Creative's order. Each is a card whose heading opens it; one is open at a time. */
    private fun makeGroups() {
        val col = columns[0]
        val want = forceOpen?.let { groupOf(it) } ?: opened.getString(OPEN_GROUP, null)
        // Basic on a phone: the six groups as tiles, 2 across; the picked one opens full width under them (CRTV-0148).
        tiles = !prefs.settingsAdvanced
        val bodies = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var tileRow: LinearLayout? = null
        for (name in GROUP_ORDER) {
            val view = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = KeyLook.keyBackground(this@VaultActivity, pal.surface, 0, edge = pal.border)
                setPadding(dp(14), dp(4), dp(14), dp(8))
            }
            val head = TextView(this).apply {
                textSize = 20f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.text)
                minHeight = dp(56); gravity = Gravity.CENTER_VERTICAL
            }
            val sum = small("").apply { setPadding(0, 0, 0, dp(6)) }
            val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = if (name == want) View.VISIBLE else View.GONE }
            view.addView(head); view.addView(sum)
            if (tiles) {
                val r = tileRow?.takeIf { it.childCount < 2 } ?: LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    .also { col.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)); tileRow = it }
                head.textSize = 17f
                r.addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) })
                bodies.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else {
                view.addView(body)
                col.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(dp(2), dp(6), dp(2), dp(6)) })
            }
            head.setOnClickListener { toggleGroup(name) }; sum.setOnClickListener { toggleGroup(name) }
            groups[name] = Group(name, view, head, sum, body)
        }
        if (tiles) col.addView(bodies, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        openGroup = want?.takeIf { groups.containsKey(it) }
        groupsReady = true
    }

    /** Each group's heading (▸ / ▾) and its one-line summary: the parts that show in it now. */
    private fun paintGroups() {
        for (g in groups.values) {
            g.head.text = (if (tiles) "" else if (g.name == openGroup) "▾  " else "▸  ") + g.name
            if (tiles) g.view.background = KeyLook.keyBackground(this, if (g.name == openGroup) pal.soft else pal.surface, 0,
                edge = if (g.name == openGroup) pal.accent else pal.border, edgeDp = if (g.name == openGroup) 2 else 1)
            val parts = cards.filter { groupOf(it.key) == g.name && it.view.visibility == View.VISIBLE }
                .map { it.title.substringBefore(" (").substringAfter(" ") }
            g.sum.text = parts.joinToString(" · ")
            g.view.visibility = if (parts.isEmpty() && query.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** Opening a group closes the last one; the page then scrolls so its heading sits at the top. */
    private fun toggleGroup(name: String) {
        val prev = openGroup
        val prevBody = prev?.let { groups[it]?.body }
        prevBody?.let { blinds(it, false) }
        if (prev == name) openGroup = null else {
            openGroup = name
            groups[name]?.let { g ->
                blinds(g.body, true)
                scrollToView(if (tiles) g.body else g.view, if (prevBody != null && android.animation.ValueAnimator.areAnimatorsEnabled()) blindsMs(prevBody) else 0L)
            }
        }
        opened.edit().putString(OPEN_GROUP, openGroup).apply()
        paintGroups(); updateFloat()
    }

    private fun rowsOf(body: LinearLayout) = (0 until body.childCount).map { body.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
    private fun blindsMs(body: LinearLayout) = minOf(900, 260 + 28 * rowsOf(body).size).toLong()

    /**
     * Blinds from the top (raven575 18:47 UTC 12-28: "it needs to come in from the top, not from the side"): the body is
     * revealed top to bottom in 260 ms + 28 ms a row (at most 900), each row settling from 14 dp above with a fade.
     * Closing runs the same in reverse. Off when the phone's remove-animations setting is on.
     */
    private fun blinds(body: LinearLayout, open: Boolean) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) { body.visibility = if (open) View.VISIBLE else View.GONE; return }
        val parent = body.parent as? View ?: return
        if (open) body.visibility = View.VISIBLE
        val w = (parent.width - parent.paddingLeft - parent.paddingRight).coerceAtLeast(1)
        body.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val full = if (open) body.measuredHeight else body.height
        val rows = rowsOf(body)
        val ms = blindsMs(body)
        val lp = body.layoutParams
        lp.height = if (open) 0 else full; body.layoutParams = lp
        val va = android.animation.ValueAnimator.ofInt(if (open) 0 else full, if (open) full else 0).setDuration(ms)
        va.interpolator = ease
        va.addUpdateListener { lp.height = it.animatedValue as Int; body.layoutParams = lp }
        va.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; body.layoutParams = lp
                if (!open) { body.visibility = View.GONE; for (r in rows) { r.alpha = 1f; r.translationY = 0f } }
            }
        })
        val lift = -dp(14).toFloat()
        rows.forEachIndexed { i, r ->
            r.animate().cancel()
            if (open) {
                r.alpha = 0f; r.translationY = lift
                r.animate().alpha(1f).translationY(0f).setStartDelay(28L * i).setDuration(260).setInterpolator(ease).start()
            } else r.animate().alpha(0f).translationY(lift).setStartDelay(28L * (rows.size - 1 - i)).setDuration(260).setInterpolator(ease).start()
        }
        va.start()
    }

    private fun scrollToView(target: View, delayMs: Long) {
        // The nearest scroller holding the view: the page on a phone, or a side's own on a big screen.
        var p = target.parent
        while (p != null && p !is ScrollView) p = p.parent
        val sv = p as? ScrollView ?: return
        val inner = sv.getChildAt(0) ?: return
        main.postDelayed({
            var y = 0; var v: View? = target
            while (v != null && v !== inner) { y += v.top; v = v.parent as? View }
            sv.smoothScrollTo(0, y + inner.top)
        }, delayMs + 16)
    }

    /** Basic / Advanced at the top (saved in Prefs, so updates and settings files keep it). */
    private fun modeChips() {
        val row = FlowRow(this)
        row.addView(smallButton((if (!prefs.settingsAdvanced) "✓ " else "") + "Basic", picked = !prefs.settingsAdvanced) {
            prefs.settingsAdvanced = false; build() })
        row.addView(smallButton((if (prefs.settingsAdvanced) "✓ " else "") + "Advanced", picked = prefs.settingsAdvanced) {
            prefs.settingsAdvanced = true; build() })
        root.addView(row)
        root.addView(small(if (prefs.settingsAdvanced) "Advanced: Everyday first, then every setting in six groups."
            else "Basic: only the everyday settings. Advanced shows all of them.").apply { setPadding(dp(4), 0, 0, dp(4)) })
    }

    /**
     * Hide-away quick buttons (raven575 18:48 UTC 12-28 "Yes, keep them"): the six groups at the bottom of All settings.
     * They rise after the list scrolls more than 120 dp and slide away 2.5 s after scrolling stops.
     */
    private fun buildQuick() {
        quick.removeAllViews(); quick.setBackgroundColor(pal.surface)
        quickOn = paneList == null && prefs.settingsAdvanced
        quickShown = false; quickAnchor = -1; quick.visibility = View.GONE
        if (!quickOn) return
        for (name in GROUP_ORDER) quick.addView(styled(Button(this), size = 18f).apply {
            text = name.substringBefore(" ") + "\n" + QUICK_WORDS[GROUP_ORDER.indexOf(name)]; textSize = 12f
            maxLines = 2; isSingleLine = false
            contentDescription = name.substringAfter(" ")
            minWidth = 0; minimumWidth = 0; minHeight = dp(48); minimumHeight = dp(48); setPadding(0, 0, 0, 0)
            setOnClickListener { if (openGroup != name) toggleGroup(name) else groups[name]?.let { scrollToView(it.view, 0) } }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        // One text size for all six, small enough that the longest word ("Keyboard") never breaks
        // (auto-size can't do this: the buttons are wrap-content tall). Measured with the button's own font.
        val first = quick.getChildAt(0) as Button
        val room = resources.displayMetrics.widthPixels / GROUP_ORDER.size - dp(8)
        val p = android.graphics.Paint(first.paint).apply { typeface = interBold ?: Typeface.DEFAULT_BOLD }  // the wider face, to be safe
        val px12 = 12f * resources.displayMetrics.scaledDensity
        p.textSize = px12
        val need = QUICK_WORDS.maxOf { p.measureText(it) }
        val sp = (12f * room / need).coerceIn(7f, 12f)
        for (i in 0 until quick.childCount) (quick.getChildAt(i) as Button).textSize = sp
    }
    private val hideQuick = Runnable {
        quickAnchor = -1
        if (quickShown) {
            quickShown = false
            quick.animate().translationY(maxOf(quick.height, dp(64)).toFloat()).setDuration(200)
                .withEndAction { if (!quickShown) quick.visibility = View.GONE }.start()
        }
    }
    private fun quickScrolled(y: Int, oldY: Int) {
        if (!quickOn) return
        if (quickAnchor < 0) quickAnchor = oldY
        if (!quickShown && Math.abs(y - quickAnchor) > dp(120)) {
            quickShown = true; quick.visibility = View.VISIBLE
            quick.translationY = dp(64).toFloat(); quick.animate().translationY(0f).setDuration(200).start()
        }
        main.removeCallbacks(hideQuick); main.postDelayed(hideQuick, 2_500)
    }

    /**
     * Floating live preview (raven575 18:47 UTC 12-28): a small live keyboard you can drag anywhere, with its own ✕.
     * It shows while the open group has a look setting; ✕ hides it until the next look change.
     */
    private fun buildFloat() {
        floatBox.removeAllViews()
        floatBox.background = KeyLook.keyBackground(this, pal.surface, 0, edge = pal.accent, edgeDp = 2)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, 0, 0) }
        head.addView(TextView(this).apply { text = "✥ Live preview (drag me)"; textSize = 13f; setTextColor(pal.muted) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(smallButton("✕") { floatClosed = true; floatBox.visibility = View.GONE }.apply { contentDescription = "Close the live preview" })
        var dx = 0f; var dy = 0f
        head.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { dx = floatBox.translationX - e.rawX; dy = floatBox.translationY - e.rawY }
                android.view.MotionEvent.ACTION_MOVE -> { floatBox.translationX = e.rawX + dx; floatBox.translationY = e.rawY + dy }
            }
            true
        }
        floatBox.addView(head)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(2), dp(4), dp(6)) }
        floatBox.addView(box); floatPreview = box
        updateFloat()
    }
    private fun updateFloat() {
        if (!::floatBox.isInitialized) return
        val g = if (paneList != null) pickedGroupNow else openGroup
        val want = !floatClosed && query.isEmpty() && g != null && g in PREVIEW_GROUPS
        if (want) { floatPreview?.let { paintPreview(it) }; floatBox.visibility = View.VISIBLE } else floatBox.visibility = View.GONE
        // Phones: the docked preview covers the bottom of the page, so the page gets that much more room to scroll.
        if (paneList == null) floatBox.post {
            val extra = if (floatBox.visibility == View.VISIBLE) floatBox.height else 0
            if (extra != floatRoom) { floatRoom = extra; root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingLeft + extra) }
            // The row just changed stays above the preview (CRTV-0148 check of build 169).
            val sv = root.parent as? ScrollView
            if (extra > 0 && sv != null && lastTouchY >= 0) {
                val at = IntArray(2); floatBox.getLocationOnScreen(at)
                val over = lastTouchY + dp(56) - at[1]
                if (over > 0) sv.smoothScrollBy(0, over)
                lastTouchY = -1
            }
        }
    }

    private fun build() {
        lookPreviews.clear()
        pal = HerdTheme.PAPER  // Settings v3.3 look (CRTV-0148): paper page, cream cards, ink text, teal
        window.decorView.setBackgroundColor(pal.bg)
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        root.removeAllViews(); page = root; cardCount = 0; cards.clear(); listButtons.clear(); subButtons.clear(); groupFirst.clear()
        basicViews.clear(); groups.clear(); groupsReady = false
        intent.getStringExtra(EXTRA_MODE)?.let { prefs.settingsAdvanced = it == "advanced"; intent.removeExtra(EXTRA_MODE) }
        title("Helper Board")
        text("Types what you meant. Keeps what you said. Never goes online. (Prototype ${versionName()})")
        dialHowTo()
        searchBox()
        modeChips()
        root.post { buildBar() }
        // Phone: one column of cards, tap a heading to open it. Wide screen (inner screen, tablet): a list on the
        // left and the picked part on the right, which stays still instead of two columns jumping (CRTV-0119).
        val wide = resources.configuration.screenWidthDp >= 600
        everyColumn = null
        if (wide && prefs.settingsAdvanced) {
            // Advanced on a big screen (CRTV-0148 section 6): Everyday on the left, All settings (the six groups,
            // blinds and quick buttons, as on a phone) on the right. Each side scrolls on its own.
            val split = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val every = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(8), 0) }
            val all = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            all.addView(TextView(this).apply { text = "All settings"; textSize = 15f; setTypeface(typeface, Typeface.BOLD)
                setTextColor(pal.muted); setPadding(dp(6), dp(10), 0, dp(2)) })
            fun pane(v: View) = ScrollView(this).apply { isNestedScrollingEnabled = true; isFillViewport = true; addView(v) }
            val leftPane = pane(every); val rightPane = pane(all)
            rightPane.setOnScrollChangeListener { _, _, y, _, oldY -> quickScrolled(y, oldY) }
            val upright = resources.configuration.screenHeightDp > resources.configuration.screenWidthDp
            val left = if (upright) 0.46f else 0.38f  // Creative's mockup: tablet upright 46 %, others 38 %
            split.addView(leftPane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, left))
            split.addView(rightPane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - left))
            root.addView(split, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, paneHeight()))
            paneList = null; columns = listOf(all); everyColumn = every
            this.detailPane = rightPane; this.split = split; this.listPane = leftPane
        } else if (wide) {
            val split = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(8), 0) }
            val detail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            // Each side scrolls on its own, and the pair fills the screen (raven575 22:46 UTC 12-10: a card picked low
            // in the list opened at the top of the right side, out of sight). Nested scrolling hands a side's leftover
            // swipe to the page, so the title above still scrolls away.
            fun pane(v: View) = ScrollView(this).apply { isNestedScrollingEnabled = true; isFillViewport = true; addView(v) }
            val listPane = pane(list); val detailPane = pane(detail)
            split.addView(listPane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.36f))
            split.addView(detailPane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.64f))
            root.addView(split, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, paneHeight()))
            paneList = list; columns = listOf(detail); this.detailPane = detailPane; this.split = split; this.listPane = listPane
        } else {
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            root.addView(column); paneList = null; columns = listOf(column); detailPane = null; split = null; listPane = null
        }
        openAll = intent.hasExtra(EXTRA_ROBOT)
        // The emulator test opens straight to the keyboard test, so the box is on screen.
        intent.getStringExtra(EXTRA_ROBOT)?.let { sentence ->
            intent.removeExtra(EXTRA_ROBOT)
            TypingTest.robotRequest = sentence to intent.getIntExtra(EXTRA_ROBOT_GAP, 80)
            android.util.Log.i("HBTEST", "page: robot asked for \"$sentence\"")
            testSection(); return
        }
        if (intent.hasExtra(EXTRA_TEACH)) forceOpen = "📖 My words"
        // CI screenshots: end a take the smoke test left running, so its floating bubble isn't in the pictures.
        if (intent.getBooleanExtra(EXTRA_STOP_TAKE, false)) HelperBoardIme.instance?.stopFromOutside()
        val jump = intent.getStringExtra(EXTRA_OPEN)?.substringBefore(" (")?.trim()
        if (jump != null) { forceOpen = jump; opened.edit().putString(PANE, jump).apply() }
        if (intent.getBooleanExtra(EXTRA_FOCUS_TRY, false)) { forceOpen = SET_UP; opened.edit().putString(PANE, SET_UP).apply() }  // wide screens show the picked part

        // Most-touched first (Creative CRTV-0119). Set up stays first only until it is done, then moves to the end.
        val enabled = (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .enabledInputMethodList.any { it.packageName == packageName }
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val isDefault = isDefaultKeyboard()
        setupSeen = Triple(enabled, micOk, isDefault)
        crashBox()
        // Set up stays first, in place, until all three steps are done (raven575 12-05: after two steps it jumped to
        // the end of the page before the keyboard was picked).
        if (!(enabled && micOk && isDefault)) setupSection(enabled, micOk, isDefault)
        everyColumn?.let { cardTarget = it; try { mostUsedSection() } finally { cardTarget = null } } ?: mostUsedSection()
        if (paneList == null) makeGroups()
        layoutSection()
        keyboardSection()
        typingSection()
        timeDateSection()
        dictionarySection()
        fanSection()
        themeSection()
        soundSection()
        recordingLookSection()
        hiddenRecordingSection()
        takesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        (groupBodyFor("🎙 Voice takes") ?: nextColumn()).addView(takesBox)
        refreshTakes()
        voiceStorageSection()
        privacySection()
        testSection()
        crashHistorySection()
        backupSection()
        if (enabled && micOk && isDefault) setupSection(enabled, micOk, isDefault)
        updatePackSection()
        page = root
        text("© 2026 raven575, Herd of Helpers (claude) & gemini. No internet permission. Nothing leaves your phone. Inter font: SIL Open Font License 1.1.")
        // Basic ends each group with a line to the rest of it (Creative v3.3: "More keyboard settings").
        if (groupsReady && !prefs.settingsAdvanced) for (g in groups.values) {
            val word = g.name.substringAfter(" ").lowercase()
            g.body.addView(styled(Button(this), size = 14f).apply {
                text = "More $word settings ›"; minHeight = dp(48)
                setOnClickListener { prefs.settingsAdvanced = true; build() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(4), dp(6), dp(4), dp(4)) })
        }
        if (paneList == null) root.addView(View(this), LinearLayout.LayoutParams(1, dp(72)))  // room above the quick buttons
        applyFilter()
        buildQuick(); buildFloat()
        interAll(root); interAll(quick); root.post { interAll(bar) }
        if (jump != null) {
            intent.removeExtra(EXTRA_OPEN)  // jump once, not on every return to this page
            val card = cards.firstOrNull { it.key == jump }?.view
            val sv = root.parent as? ScrollView
            if (paneList != null) showPane(jump)
            else if (card != null && sv != null) sv.post {
                var y = 0; var v: View? = card
                while (v != null && v !== root) { y += v.top; v = v.parent as? View }
                sv.scrollTo(0, y)
            }
        } else touchedCard?.let { scrollToCard(it) }
    }

    /**
     * Beta only, remove before shipping (raven575 12-11): the easy button before installing a new test build. One
     * share sheet with the settings file, the swipe log and every take still in the Take Vault (audio + words).
     * Delete takes you don't want sent first; pick Drive and the usual folder.
     */
    private fun updatePackSection() {
        val since = prefs.lastPackAt
        val all = takes.all().filter { it.trashedAtMs == null && takes.audio(it.id).exists() }
        val keep = all.filter { it.createdAtMs > since }
        val log = SwipeLog(this).text()
        val swipes = TakeShare.swipesBetween(log, since, Long.MAX_VALUE).lineSequence().count { it.isNotBlank() }
        val last = if (since > 0) " since " + java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US).format(java.util.Date(since)) else ""
        section("📦 Get ready to update (testing)", "${keep.size} new takes, $swipes new swipes")
        text("One button saves what a new test build needs: your settings, plus only the swipes ($swipes) and takes " +
            "(${keep.size}) that are new$last, so nothing gets sent twice. Delete any take you don't want sent first. " +
            "Then pick Drive and the usual folder. A minute after it saves, the sent takes move to the Take Vault's bin " +
            "(bring one back from there; ✅ kept takes stay) and the sent swipes leave this list.")
        button("📦 Save settings and what's new") { startActivity(TakeShare.packIntent(this, keep, swipes > 0, since)) }
        if (since > 0) page.addView(smallButton("Send everything again (${all.size} takes)") {
            startActivity(TakeShare.packIntent(this, all, log.isNotBlank(), 0L))
        })
    }

    private fun isDefaultKeyboard(): Boolean =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true

    /** The set-up steps as last drawn, so the page redraws when the keyboard picker (a pop-up, no pause) changes one. */
    private var setupSeen: Triple<Boolean, Boolean, Boolean>? = null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || setupSeen == null) return
        val enabled = (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.any { it.packageName == packageName }
        val now = Triple(enabled, checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED, isDefaultKeyboard())
        if (now != setupSeen) build()
    }

    private fun setupSection(enabled: Boolean, micOk: Boolean, isDefault: Boolean) {
        val done = enabled && micOk && isDefault
        section(if (done) "$SET_UP (done)" else SET_UP, if (done) "✓ Set up is done. Open again any time." else "")
        button((if (enabled) "✅ " else "") + "Turn on Helper Board in keyboard settings") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        button((if (micOk) "✅ " else "") + "Allow the microphone for voice typing") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
        button((if (isDefault) "✅ " else "") + "Switch to Helper Board now") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        page.addView(EditText(this).apply {
            hint = "Try Helper Board here"
            setTextColor(pal.text); setHintTextColor(pal.muted)
            // CI screenshots of the number pad: the same box, marked as a number box (made-up data only).
            if (intent.getBooleanExtra(EXTRA_TRY_NUMBER, false)) inputType = android.text.InputType.TYPE_CLASS_NUMBER
            HelperBoardIme.testHold = intent.getBooleanExtra("tryHold", false)
            HelperBoardIme.testPad = intent.getStringExtra("tryPad")?.let { n -> com.herdofhelpers.helperboard.core.PadKind.values().firstOrNull { it.name == n } }
            id = View.generateViewId()
            tryBox = this
        })
        if (intent.getBooleanExtra(EXTRA_FOCUS_TRY, false)) tryBox?.post {
            intent.removeExtra(EXTRA_FOCUS_TRY)  // focus once, not on every return to this page
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            tryBox?.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(tryBox, InputMethodManager.SHOW_IMPLICIT)
        }
        if (!Transcriber(this).available()) text(
            "ℹ️ Voice → text needs Android 13+ with an offline speech pack (Settings › System › Languages › " +
                "On-device speech recognition). Without it, every take is still saved as audio."
        )
    }

    /** ⭐ The settings people touch most, in one card that starts open (CRTV-0119). */
    private fun mostUsedSection() {
        section("⭐ Everyday", "")
        layoutForScreenChoice()
        stepper("Key height", 34, 72, prefs.keyHeightDp, "dp", 2) { prefs.keyHeightDp = it; refreshLookPreviews() }
        defaultPadChoice("small", "Default pad: small screen")
        choice("Colours", HerdLook.values().map { it.label to it }, prefs.herdLook) { prefs.herdLook = it }
        slider("Key buzz strength (0 = off)", 0, 100, prefs.keyBuzzStrength, "%", ticks = true) { prefs.keyBuzzStrength = it; testBuzz(it) }
        toggle("Autocorrect when I press space (⌫ undoes it)", prefs.autocorrect) { prefs.autocorrect = it }
        toggle("Swipe typing", prefs.swipeTyping) { prefs.swipeTyping = it }
        choice("Voice language", listOf("English" to "en-US", "Español" to "es-US"), prefs.language) { prefs.language = it }
        toggle("Words appear as I talk (live voice, offline)", prefs.liveVoice) { prefs.liveVoice = it }
        keyboardPreview()
    }

    /** This screen's layout as quick chips; 🖼 Layout has the pictures and every screen. */
    private fun layoutForScreenChoice() {
        val big = prefs.screenName.startsWith("big"); val side = prefs.sideways
        choice("Layout for this screen (${prefs.screenName}); pictures in 🖼 Layout",
            com.herdofhelpers.helperboard.core.LayoutStyle.values().filter { side || !it.isThumb }.map { it.label to it },
            prefs.styleFor(big, side)) { if (side) prefs.setSidewaysOwn(big, true); prefs.setStyleFor(big, side, it)
                prefs.setLabFor(big, side, "") }  // a pick here wins over a saved design on this screen and turn
    }

    /** Uses a saved design on this screen and turn. Sideways, a one-thumb pick would hide it, so that goes to upright's style. */
    private fun useDesign(big: Boolean, side: Boolean, code: String) {
        prefs.setLabFor(big, side, code)
        if (side && prefs.sidewaysOwn(big) && prefs.styleFor(big, true, own = false).isThumb) prefs.setStyleFor(big, true, prefs.styleFor(big, false))
    }

    /** Number pads v3 (CRTV-0147): which pad 123 opens on a screen size: small (< 600 dp), big, or TV. */
    private fun defaultPadChoice(cls: String, label: String) {
        val names = listOf("Number" to "NUMBER", "Arrows" to "ARROWS", "Combo" to "COMBO")
            .filter { cls != "small" || it.second != "COMBO" }  // Combo's Copy and Paste don't fit under 600 dp
        choice(label, names, prefs.defaultPad(cls).name) { prefs.setDefaultPad(cls, com.herdofhelpers.helperboard.core.PadKind.valueOf(it)) }
    }

    /** Which screen's tab is open in 🖼 Layout: big screen or small, sideways or upright. Starts on the screen in use. */
    private var layoutTab: Pair<Boolean, Boolean>? = null

    /**
     * 🖼 Layout (raven575 02:35 UTC 12-16): a tab per screen (small upright, small sideways, big upright, big sideways;
     * big ones once a fold's inside or a tablet has been seen), a picture of every layout to pick from, and the open
     * layout's own adjustments on dials with a live picture. Sideways can follow upright or have its own pick.
     */
    private fun layoutSection() {
        val bigNow = prefs.screenName.startsWith("big"); val sideNow = prefs.sideways
        val showBig = bigNow || prefs.seenBig
        val tab = layoutTab?.takeIf { showBig || !it.first } ?: (bigNow to sideNow)
        val (big, side) = tab
        fun name(b: Boolean, s: Boolean) = (if (b) "Big" else "Small") + (if (s) " sideways" else " upright")
        section("🖼 Layout", "small ${prefs.styleFor(false, false).label} / ${prefs.styleFor(false, true).label}" +
            if (showBig) " · big ${prefs.styleFor(true, false).label} / ${prefs.styleFor(true, true).label}" else "")
        // Basic shows only the quick chips here (CRTV-0148 check of build 169); the pictures are for Advanced.
        if (!prefs.settingsAdvanced) basic { layoutForScreenChoice() }
        text("Pick a screen, then a layout. The keyboard uses the one for the screen and the way the phone is held." +
            if (!showBig) " Big-screen tabs show up once a fold's inside screen or a tablet has been used." else "")
        val tabs = FlowRow(this)
        val list = mutableListOf(false to false, false to true)
        if (showBig) { list += true to false; list += true to true }
        for (t in list) {
            val icon = if (t.first) "📖" else "📱"
            tabs.addView(smallButton((if (t == tab) "✓ " else "") + "$icon ${name(t.first, t.second)}" + (if (t == (bigNow to sideNow)) " (now)" else ""), picked = t == tab) {
                layoutTab = t; build()
            })
        }
        page.addView(tabs)
        if (!big && !side) basic { choice("I type with my: the hold fan opens away from that thumb", listOf("Right thumb" to 1, "Left thumb" to 2, "Either (guess by side)" to 0),
            prefs.thumbHand) { prefs.thumbHand = it } }
        toggle("Extra top row: @  .com  caps  pad (off by default, more room for letters)", prefs.topRow) { prefs.topRow = it; build() }
        val own = !side || prefs.sidewaysOwn(big)
        if (side) toggle("Use a different layout when sideways", prefs.sidewaysOwn(big)) { prefs.setSidewaysOwn(big, it); build() }
        if (!own) { text("Sideways uses the ${name(big, false).lowercase()} layout: ${prefs.styleFor(big, false).label}. One thumb needs its own pick."); return }
        val picked = prefs.styleFor(big, side, own = false)
        // An own (Lab) layout wins over the picked style on its screen size, so say so and let a tap on any card switch
        // (raven575 17:47 UTC 12-17: picking a style "doesn't change at all" while a saved layout was on).
        val ownCode = prefs.labFor(big, side)
        var ticked = false  // two saved designs can hold the same file: tick only the first (raven575 12-30)
        val ownLab = ownCode.takeIf { it.isNotBlank() }?.let { com.herdofhelpers.helperboard.core.LabLayout.parse(it).getOrNull() }
        if (ownLab != null) text("Your own layout \"${ownLab.name}\" is on for the ${if (big) "big" else "small"} screen. Tap any layout below to use that one instead.")
        // Every layout as a picture; tap one to use it on this screen. Wide-only Split says so on small screens.
        val grid = FlowRow(this)
        // Two across on a phone: the grouped page's frames take ~100 dp of the width (raven575 shot 12-30: one column).
        val cardW = ((resources.displayMetrics.widthPixels / resources.displayMetrics.density - 112) / 2).toInt().coerceIn(120, 220)
        val styles = com.herdofhelpers.helperboard.core.LayoutStyle.values().filter { side || !it.isThumb }
        for (st in styles) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(3), dp(3), dp(3))
                contentDescription = "${st.label} layout" + if (st == picked && ownLab == null) ", picked" else ""
                setOnClickListener { prefs.setStyleFor(big, side, st); prefs.setLabFor(big, side, ""); build() }
            }
            card.addView(LayoutPicture(this, pal, prefs).apply { style = st; sideways = side; wide = big || side; this.picked = st == picked && ownLab == null
                isClickable = false; isFocusable = false })
            val wideOnly = st == com.herdofhelpers.helperboard.core.LayoutStyle.SPLIT && !big && !side
            card.addView(TextView(this).apply {
                text = (if (st == picked && ownLab == null) "✓ " else "") + st.label + if (wideOnly) " (wide screens; Compact here)" else ""
                textSize = 13f; setTextColor(if (st == picked && ownLab == null) pal.accentText() else pal.text); gravity = Gravity.CENTER
            })
            grid.addView(card, ViewGroup.LayoutParams(dp(cardW), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // Designs saved in the layout editor (raven575 19:58 UTC 12-18), newest first; a tap uses one on this screen.
        for (dsg in prefs.myDesigns()) {
            val lab = com.herdofhelpers.helperboard.core.LabLayout.parse(dsg.code).getOrNull() ?: continue
            val on = !ticked && ownCode.trim() == dsg.code.trim(); if (on) ticked = true
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(3), dp(3), dp(3))
                contentDescription = "My design ${lab.name}" + if (on) ", picked" else ""
                setOnClickListener { useDesign(big, side, dsg.code); build() }
            }
            card.addView(LayoutPicture(this, pal, prefs).apply { style = lab.style ?: picked; labRows = lab.rows; sideways = side
                wide = big || side; this.picked = on; isClickable = false; isFocusable = false })
            card.addView(TextView(this).apply {
                text = (if (on) "✓ " else "") + "🗂️ " + lab.name + " · " + java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(dsg.at))
                textSize = 13f; setTextColor(if (on) pal.accentText() else pal.text); gravity = Gravity.CENTER
            })
            grid.addView(card, ViewGroup.LayoutParams(dp(cardW), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // raven575's own designs, built in so they're one tap away (raven575 18:19 UTC 12-17). Each is the layout file
        // from their 12-17 settings export, made for that screen size; either works on either screen.
        for ((label, file) in DESIGNS) {
            val code = runCatching { assets.open(file).bufferedReader().use { it.readText() } }.getOrNull() ?: continue
            val lab = com.herdofhelpers.helperboard.core.LabLayout.parse(code).getOrNull() ?: continue
            val on = !ticked && ownCode.trim() == code.trim(); if (on) ticked = true
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(3), dp(3), dp(3))
                contentDescription = "$label layout" + if (on) ", picked" else ""
                setOnClickListener { useDesign(big, side, code); build() }
            }
            card.addView(LayoutPicture(this, pal, prefs).apply { style = lab.style ?: picked; labRows = lab.rows; sideways = side
                wide = big || side; this.picked = on; isClickable = false; isFocusable = false })
            card.addView(TextView(this).apply {
                text = (if (on) "✓ " else "") + "⭐ " + label
                textSize = 13f; setTextColor(if (on) pal.accentText() else pal.text); gravity = Gravity.CENTER
            })
            grid.addView(card, ViewGroup.LayoutParams(dp(cardW), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        page.addView(grid)
        // The full-window layout editor (raven575 17:34 UTC 12-18): starts from this screen's own layout, or v73.
        button("✏️ Open the layout editor (full window): move, size, lock and shape keys") {
            startActivity(android.content.Intent(this, LayoutEditorActivity::class.java))
        }
        // The picked layout, big, with its own dials; it redraws as each dial turns.
        page.addView(TextView(this).apply { text = "${ownLab?.name ?: picked.label}, live preview:"; textSize = 14f; setTextColor(pal.muted); setPadding(0, dp(8), 0, dp(2)) })
        val big1 = LayoutPicture(this, pal, prefs).apply { style = ownLab?.style ?: picked; labRows = ownLab?.rows; sideways = side; wide = big || side }
        page.addView(big1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        when {
            picked.isThumb && side -> {
                text("Turn the phone sideways to use it. Hold ⇆ on the board to switch hands, hold ⌨ for the normal board.")
                lockedSlider("Turn", -45f, 45f, 1f, prefs.thumbTurnDeg.toFloat(), "°") { prefs.thumbTurnDeg = Math.round(it); big1.invalidate() }
                lockedSlider("Size", 70f, 140f, 1f, prefs.thumbSizePct.toFloat(), "%") { prefs.thumbSizePct = Math.round(it); big1.invalidate() }
                lockedSlider("Move in from the edge", -20f, 200f, 2f, prefs.thumbMoveXDp.toFloat(), "dp") { prefs.thumbMoveXDp = Math.round(it); big1.invalidate() }
                lockedSlider("Move up", -20f, 160f, 2f, prefs.thumbMoveYDp.toFloat(), "dp") { prefs.thumbMoveYDp = Math.round(it); big1.invalidate() }
                lockedSlider("Aim (thumbs land short)", 0f, 24f, 1f, prefs.fanReachDp.toFloat(), "dp") { prefs.fanReachDp = Math.round(it) }
                toggle("Letters stay level as the keys turn", prefs.fanLettersUpright) { prefs.fanLettersUpright = it; big1.invalidate() }
                button("↺ Reset one thumb (turn 0°, size 100%, not moved, aim 10 dp)") {
                    prefs.thumbTurnDeg = 0; prefs.thumbSizePct = 100; prefs.thumbMoveXDp = 0; prefs.thumbMoveYDp = 0; prefs.fanReachDp = 10
                    prefs.fanLettersUpright = true; build()
                }
            }
            picked == com.herdofhelpers.helperboard.core.LayoutStyle.WINGS -> {
                text("Hold ◆ for a number pad on the right, ◇ for arrows on the left; let go and the letters come back. A quick tap keeps a wing open until you tap it again. ◎ on the arrow wing selects as you move.")
                val show = FlowRow(this)
                val names = listOf("Letters", "◆ held", "◇ held")
                val btns = names.mapIndexed { i, n -> smallButton(n, picked = big1.wingShow == i) {}.also { show.addView(it) } }
                btns.forEachIndexed { i, b -> b.setOnClickListener { big1.wingShow = i; btns.forEachIndexed { j, o -> styled(o, picked = i == j, size = 13f) } } }
                page.addView(show)
                big1.wingShow = 1; btns.forEachIndexed { j, o -> styled(o, picked = j == 1, size = 13f) }
                lockedSlider("Wing width", 45f, 80f, 1f, prefs.wingWidthPct.toFloat(), "%") { prefs.wingWidthPct = Math.round(it); big1.invalidate() }
                lockedSlider("Wing speed", 100f, 1000f, 20f, prefs.wingMs.toFloat(), "ms") { prefs.wingMs = Math.round(it) }
                choice("Wing look", listOf("Slide in (Reshuffle)" to false, "Fade over" to true), prefs.wingFade) { prefs.wingFade = it }
                button("↺ Reset Layer Wings (60%, 380 ms, slide in)") { prefs.wingWidthPct = 60; prefs.wingMs = 380; prefs.wingFade = false; build() }
            }
            picked == com.herdofhelpers.helperboard.core.LayoutStyle.SPLIT -> {
                lockedSlider("Split tilt", -10f, 20f, 1f, prefs.splitTiltDeg.toFloat(), "°") { prefs.splitTiltDeg = Math.round(it); big1.invalidate() }
                button("↺ Reset Split tilt (8°)") { prefs.splitTiltDeg = 8; build() }
            }
        }
    }

    private fun numberChoice() = choice("Number row", listOf("Row on top" to NumberStyle.ROW, "Keypad grid" to NumberStyle.GRID, "Off" to NumberStyle.OFF),
        prefs.numberStyle) { prefs.numberStyle = it }

    // ---------- Take Vault ----------

    private fun takesSection() {
        val all = takes.all()
        val live = all.filter { it.trashedAtMs == null }
        val trash = all.filter { it.trashedAtMs != null }
        val mb = takes.totalBytes() / 1_048_576
        section("🎙 Voice takes", "${live.size} takes · ${trash.size} in Trash")
        text("Every take is saved as audio first. Keep it forever, toss it, or Re-listen to make the text again.")
        if (live.isEmpty()) text("No takes yet. Tap 🎙 on the keyboard and talk.")
        for (t in live) takeCard(t, inTrash = false)
        if (trash.isNotEmpty()) {
            text("🗑 Trash (${trash.size}), emptied after ${prefs.trashDays} days")
            for (t in trash) takeCard(t, inTrash = true)
        }
        text("How long takes are kept, and the voice options, are in 🎙 Voice storage and settings.")
    }

    /**
     * Voice storage and the voice options, apart from the takes list (raven575 00:44 UTC 12-19: "separate voice takes
     * and voice storage into two separate areas"). The takes list redraws by itself as takes come in; this part doesn't.
     */
    private fun voiceStorageSection() {
        val mb = takes.totalBytes() / 1_048_576
        section(VOICE_SETTINGS, "$mb MB used · Trash after ${prefs.keepDays} days")
        // Days and limits as chips: a slider made round numbers hard to pick (CRTV-0119).
        text("Untouched takes move to Trash, then Trash empties. Kept takes are never removed. Using $mb MB.")
        fun withNow(list: List<Int>, now: Int) = (list + now).distinct().sorted()
        choice("Move to Trash after", withNow(listOf(3, 7, 14, 30), prefs.keepDays).map { "$it days" to it }, prefs.keepDays) { prefs.keepDays = it }
        choice("Empty Trash after", withNow(listOf(7, 14, 30, 60), prefs.trashDays).map { "$it days" to it }, prefs.trashDays) { prefs.trashDays = it }
        choice("Storage limit", withNow(listOf(0, 100, 250, 500, 1000), prefs.storageCapMb).map { (if (it == 0) "None" else if (it >= 1000) "${it / 1000.0} GB".replace(".0 ", " ") else "$it MB") to it },
            prefs.storageCapMb) { prefs.storageCapMb = it }
        basic { choice("Voice language", listOf("English" to "en-US", "Español" to "es-US"), prefs.language) { prefs.language = it } }
        basic { toggle("Live voice: words appear as I talk (offline)", prefs.liveVoice) { prefs.liveVoice = it } }
        choice("Mark laughter in live voice (offline sound model)",
            listOf("Off" to -1) + com.herdofhelpers.helperboard.core.LaughMarks.STYLES.mapIndexed { i, st -> st.first to i },
            prefs.laughStyle) { prefs.laughStyle = it }
        if (prefs.laughStyle >= 0) slider("How easily laughs are caught (1 big laughs only, 10 faintest chuckle)", 1, 10, prefs.laughEasy, "") { prefs.laughEasy = it }
        text("Laughter is heard by YAMNet (Google) running in TensorFlow Lite, both Apache-2.0, on this phone only. " +
            "Full notice: MODEL-NOTICE.txt in the app.")
        text("Words are read by Whisper (OpenAI) running in whisper.cpp, both MIT, on this phone only. " +
            "English takes are re-read as a whole when you stop; Spanish takes use the phone's own engine.")
        choice("Music while I talk (also: hold 🎙)", listOf("⏸ Pause it" to 0, "🔉 Lower it" to 1, "🎵 Keep it playing" to 2), prefs.recMusic) { prefs.recMusic = it; build() }
        text("Pause gives the clearest recording. Lower or Keep playing use the phone's own mic, because a Bluetooth " +
            "headset's mic switches the headset into call mode and the music sounds like an old phone call. How a " +
            "headset splits its sound between music and mic is set by Bluetooth itself, not by apps.")
        basic { choice("Which mic (also: hold 🎙)", (0..3).map { MicChoice.label(it) to it }, prefs.recMic) { prefs.recMic = it; build() } }
        text("Phone mic or a wired/USB mic: music keeps full quality in your headset. Headset mic: the headset " +
            "switches to call mode, so music pauses while you talk. If the mic you picked isn't connected, the phone mic is used.")
        if (prefs.recMic == MicChoice.AUTO)
            toggle("Auto: use Bluetooth mic (car, headset) when music is paused", prefs.useBluetoothMic) { prefs.useBluetoothMic = it }
    }

    private fun takeCard(t: Take, inTrash: Boolean) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(10); setPadding(p, p, p, p)
            background = KeyLook.keyBackground(this@VaultActivity, pal.surface, 0, edge = pal.border)
        }
        val whenText = DateFormat.format("EEE MMM d, h:mm a", Date(t.createdAtMs))
        val status = when (t.status) {
            Take.STATUS_DONE -> ""
            Take.STATUS_RECOVERED -> " · recovered after the app stopped"
            Take.STATUS_TRANSCRIBING -> " · making text…"
            else -> " · audio only"
        }
        card.addView(small("${if (t.kept) "✅ Kept · " else ""}$whenText · ${takes.seconds(t.id)} s$status"))
        card.addView(TextView(this).apply {
            text = t.text.ifEmpty { "(no text yet)" }; textSize = 16f; setTextIsSelectable(true); setTextColor(pal.text)
        })
        val row = FlowRow(this)
        row.addView(smallButton("▶ Play") { play(t) })
        if (inTrash) {
            row.addView(smallButton("↩ Restore") { t.trashedAtMs = null; takes.touch(t); build() })
            row.addView(smallButton("Delete now") { confirmDelete(t) })
        } else {
            row.addView(smallButton(if (t.kept) "Unkeep" else "✅ Keep") { t.kept = !t.kept; takes.touch(t); build() })
            row.addView(smallButton("🗑 Toss") { t.trashedAtMs = System.currentTimeMillis(); takes.save(t); build() })
        }
        card.addView(row)
        val row2 = FlowRow(this)
        row2.addView(smallButton("🔁 Re-listen") { relisten(t) })
        if (t.text.isNotEmpty()) row2.addView(smallButton("📋 Copy") {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("take", t.text))
            takes.touch(t); toast("Copied")
        })
        row2.addView(smallButton("📤 Share") { takes.touch(t); startActivity(TakeShare.intent(this, t)) })
        card.addView(row2)
        page.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, dp(6), 0, dp(6)) })
    }

    private var pendingDelete: String? = null
    private fun confirmDelete(t: Take) {
        // Two taps, because this can't be undone.
        if (pendingDelete == t.id) { takes.delete(t.id); pendingDelete = null; build() }
        else { pendingDelete = t.id; toast("Tap Delete now again to delete this take for good") }
    }

    private fun play(t: Take) {
        player?.release()
        player = MediaPlayer().apply {
            setDataSource(takes.audio(t.id).path); prepare(); start()
        }
        takes.touch(t)
    }

    private fun relisten(t: Take) {
        t.status = Take.STATUS_TRANSCRIBING; takes.save(t); build()
        Transcriber(this).transcribe(takes.audio(t.id), t.language) { text, reason ->
            if (reason != null && text != null) toast(reason)
            if (text != null) { t.text = text; t.status = Take.STATUS_DONE } else {
                t.status = if (t.text.isEmpty()) Take.STATUS_SAVED else Take.STATUS_DONE
                toast(reason ?: "Couldn't make text")
            }
            takes.touch(t); build()
        }
    }

    // ---------- Settings ----------

    private fun keyboardSection() {
        // Keyboard's parts in Creative's v3.3 order: Size, Number pad, Extra keys, Hints (CRTV-0148 check of build 167).
        section("📏 Size", "Keys ${prefs.keyHeightDp} dp · rows ${prefs.rowGapDp} dp apart")
        basic { stepper("Key height", 34, 72, prefs.keyHeightDp, "dp", 2) { prefs.keyHeightDp = it; refreshLookPreviews() } }
        stepper("Space between rows", 0, 16, prefs.rowGapDp, "dp", 1) { prefs.rowGapDp = it; refreshLookPreviews() }
        section("🔢 Number pad", "Small ${prefs.defaultPad("small").name.lowercase()} · big ${prefs.defaultPad("medium").name.lowercase()} · TV ${prefs.defaultPad("tv").name.lowercase()}")
        defaultPadChoice("small", "Default pad: small screen (phone upright, under 600 dp)")
        defaultPadChoice("medium", "Default pad: big screen (600 dp and up: sideways, inner screen, tablet)")
        defaultPadChoice("tv", "Default pad: TV")
        text("Hold 123 on the keyboard to switch pads for the box you're in.")
        choice("Pad style", com.herdofhelpers.helperboard.core.PadLayout.values().map { it.label to it }, prefs.padLayout) { prefs.padLayout = it }
        basic { numberChoice() }
        section("➕ Extra keys", "Emoji tab ${onOff(prefs.showEmoji)} · coder keys ${onOff(prefs.coderKeys)}")
        toggle("Coder keys row ( ` ~ \\ | { } [ ] < > _ = )", prefs.coderKeys) { prefs.coderKeys = it }
        toggle("Show 🌐 switch and ⌄ hide keys (for phones without them)", prefs.showSystemKeys) { prefs.showSystemKeys = it }
        basic { toggle("Show the 😀 emoji tab", prefs.showEmoji) { prefs.showEmoji = it } }
        stepper("Recent emoji to show", com.herdofhelpers.helperboard.core.EmojiBook.MIN_RECENT,
            com.herdofhelpers.helperboard.core.EmojiBook.MAX_RECENT, prefs.recentEmojiCount, "", 1) { prefs.recentEmojiCount = it }
        multiKeyEditor()
        text("Advanced:")
        labLayoutEditor()
        section("💡 Hints", "Hold hints ${onOff(prefs.holdHints)} · letter above thumb ${onOff(prefs.keyPreview)}")
        toggle("Show hold hints (! over 1, ( over 9)", prefs.holdHints) { prefs.holdHints = it }
        toggle("Show the letter above my thumb", prefs.keyPreview) { prefs.keyPreview = it }
        stepper("Hold ⇧ this long for caps lock (or double-tap ⇧)", 300, 3000, prefs.shiftLockMs, "ms", 100) { prefs.shiftLockMs = it }
        text("Tips: double-tap ⇧ for caps lock. Hold ⌫ to keep deleting (it speeds up to whole words). " +
            "Tap ⚙ on the keyboard, or hold 123, to come straight here. Hold the space bar to switch keyboards.")
    }

    /** 🪭 Fan: the hold-for-more fan, its own category with every value adjustable (raven575 23:07 UTC 12-15). */
    private fun fanSection() {
        section("🪭 Fan (hold a key for more)", if (prefs.holdCompass) "On · ${prefs.fanDim}% dark · ${prefs.fanTextSp} sp" else "Off (straight list)")
        toggle("Hold lists open as a fan (slide toward a choice; off = straight list)", prefs.holdCompass) { prefs.holdCompass = it }
        text("The first choice is picked from the start: lift without sliding to type it. It opens toward the middle of the keyboard, never under your thumb.")
        fanPreviewBox()
        stepper("Background darkness", 0, 90, prefs.fanDim, "%", 2) { replayFan { prefs.fanDim = it } }
        stepper("Background grows out over", 0, 2000, prefs.fanGrowMs, "ms", 50) { replayFan { prefs.fanGrowMs = it } }
        stepper("Choice text size (keys are 20)", 14, 40, prefs.fanTextSp, "sp", 1) { replayFan { prefs.fanTextSp = it } }
        stepper("First choice: distance from the thumb", 0, 80, prefs.fanDefaultPushDp, "dp", 1) { replayFan { prefs.fanDefaultPushDp = it } }
        stepper("Capital: distance from the thumb", 0, 80, prefs.fanCapitalPushDp, "dp", 1) { replayFan { prefs.fanCapitalPushDp = it } }
        stepper("Light line draw time", 100, 2000, prefs.fanTraceMs, "ms", 20) { replayFan { prefs.fanTraceMs = it } }
        stepper("Line brightness once drawn", 0, 100, prefs.fanRestPct, "%", 2) { replayFan { prefs.fanRestPct = it } }
        choice("I type with my (small screen, upright): the fan opens away from that thumb", listOf("Right thumb" to 1, "Left thumb" to 2, "Either (guess by side)" to 0),
            prefs.thumbHand) { replayFan { prefs.thumbHand = it } }
        choice("Highlight colour", listOf("Amber" to 0, "Cyan" to 1, "Pink" to 2, "My theme" to 3), prefs.fanGlow) { replayFan { prefs.fanGlow = it } }
        button("↺ Reset the fan to Creative's defaults") {
            prefs.fanDim = 42; prefs.fanGrowMs = 850; prefs.fanTextSp = 24; prefs.fanDefaultPushDp = 30
            prefs.fanCapitalPushDp = 25; prefs.fanTraceMs = 560; prefs.fanRestPct = 28; prefs.fanGlow = 0; rebuildHere()
        }
    }

    /** Live fan preview (raven575 23:07 UTC 12-15: show the changes on screen): a sample keyboard with the fan
     * opening over "s" exactly as the keyboard draws it; it replays after every change and on a tap. */
    private var fanPreview: CompassView? = null
    private var fanKeys: LinearLayout? = null

    private fun fanPreviewBox() {
        page.addView(TextView(this).apply { text = "Live preview (tap it to replay):"; textSize = 14f; setTextColor(pal.muted); setPadding(0, dp(6), 0, dp(2)) })
        val frame = android.widget.FrameLayout(this)
        val keys = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(6), dp(4), dp(6)) }
        paintPreview(keys)
        // Room above the keys, as on the phone, where the fan reaches up over the app.
        frame.addView(keys, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            .apply { topMargin = dp(130) })
        val ring = CompassView(this)
        frame.addView(ring, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.setOnClickListener { replayFan() }
        page.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fanPreview = ring; fanKeys = keys
        ring.post { replayFan() }
    }

    private fun replayFan(change: () -> Unit = {}) {
        change()
        val ring = fanPreview ?: return; val keys = fanKeys ?: return
        if (!ring.isAttachedToWindow || keys.height == 0) return
        val unit = keys.height / keys.childCount.coerceAtLeast(1).toFloat()
        // Over "s" (near the left) for a left or guessed thumb; over "h" for a right thumb, whose fan opens up-left.
        val kx = keys.left + keys.width * (if (prefs.thumbHand == 1) 0.6f else 0.15f); val ky = keys.top + unit * 2.5f
        ring.look = CompassView.Look(prefs.fanDim / 100f, prefs.fanGrowMs.toLong(), prefs.fanTraceMs.toLong(), prefs.fanRestPct / 100f, prefs.fanGlow)
        val textPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, prefs.fanTextSp.toFloat(), resources.displayMetrics)
        ring.shape = prefs.fanShape("s")
        ring.show(listOf("ß", "S", "ś", "š", "ş"), unit, kx, ky, KeyLook.palette(this, prefs),
            mapOf(0 to dp(prefs.fanDefaultPushDp).toFloat(), 1 to dp(prefs.fanCapitalPushDp).toFloat()), textPx, hand = prefs.thumbHand)
    }

    private fun typingSection() {
        section("✍ Typing help", "Autocorrect ${onOff(prefs.autocorrect)} · swipe ${onOff(prefs.swipeTyping)}")
        basic { toggle("Autocorrect: fix clear slips when I press space (⌫ undoes it)", prefs.autocorrect) { prefs.autocorrect = it } }
        toggle("Emoji ideas: typing, swiping or saying an emoji's name (\"thumbs up\", \"happy\") offers it in the strip; tap it to swap the words for the emoji", prefs.emojiSuggest) { prefs.emojiSuggest = it }
        toggle("Offer a missed space (\"fora\" → \"for a\")", prefs.offerMissedSpace) { prefs.offerMissedSpace = it }
        basic { toggle("Swipe typing (slide across the letters)", prefs.swipeTyping) { prefs.swipeTyping = it } }
        toggle("⌫ after a swipe deletes the whole word (off = one letter)", prefs.swipeBackspaceWord) { prefs.swipeBackspaceWord = it }
        toggle("After a swipe, a tapped letter starts a new word (adds a space first)", prefs.swipeSpaceBeforeLetter) { prefs.swipeSpaceBeforeLetter = it }
        toggle("Show the swipe ink line", prefs.swipeTrail) { prefs.swipeTrail = it }
        val taught = prefs.swipeTaught
        text("Swipe picks the most common word that fits. When you tap a different word, it learns that for next time. Learned: ${taught.size} (listed in 📖 My words, where you can remove them).")
        if (prefs.swipeOffset != Pt(0f, 0f)) button("Forget where my thumb lands") { prefs.swipeOffset = Pt(0f, 0f); build() }
        text("Next-word guesses learn which word you type after which, on this phone only, never in private boxes.")
        if (prefs.nextWords.isNotEmpty()) button("Forget my next-word guesses") {
            prefs.nextWords = ""; prefs.nextWordsCleared = System.currentTimeMillis(); build()
        }
        text("Autocorrect never touches dictation, passwords, or web and email addresses. Word lists: wordfreq by Robyn Speer, CC BY-SA 4.0, " +
            "built from Google Books Ngrams, Wikipedia, ParaCrawl, the Leeds Internet Corpus, OpenSubtitles (opensubtitles.org) " +
            "and the SUBTLEX word lists by Marc Brysbaert et al. (SUBTLEX is freely available data). Full notice: WORDS-NOTICE.txt in the app.")
    }

    /** Spoken times and dates, written your way (raven575 18:21 UTC 12-17). The sample line shows each change at once. */
    private fun timeDateSection() {
        val st = prefs.timeStyle
        val sample = "Moved to tomorrow at 9.05 a.m. Lunch at 12:30 p.m. on 12/18/2026."
        section("🕐 Time and date", TimeFormat.apply("9:05 a.m., 12/18/2026", st))
        text("For voice typing. Example of what you say and what gets typed:")
        page.addView(TextView(this).apply { text = TimeFormat.apply(sample, st); textSize = 17f; setTextColor(pal.accentText())
            setPadding(0, dp(4), 0, dp(6)) })
        fun set(n: TimeStyle) { prefs.timeStyle = n }
        basic { choice("Clock", listOf("12 hour (9:05 AM)" to 12, "24 hour (21:05)" to 24, "Military (2105)" to 0), st.clock) { set(st.copy(clock = it)) } }
        if (st.clock != 0) {
            choice("Between hours and minutes", listOf("Colon  9:05" to ":", "Dot  9.05" to "."), st.sep) { set(st.copy(sep = it)) }
            choice("Leading zero", listOf("9:05" to false, "09:05" to true), st.lead) { set(st.copy(lead = it)) }
        }
        if (st.clock == 12) {
            choice("AM and PM", TimeStyle.AMPM.map { "$it / ${TimeStyle.pmOf(it)}" to it }, st.ampm) { set(st.copy(ampm = it)) }
            choice("Space before AM/PM", listOf("9:05 AM" to true, "9:05AM" to false), st.ampmSpace) { set(st.copy(ampmSpace = it)) }
        }
        choice("Dates written in numbers", listOf("As spoken" to "", "Month Day Year" to "MDY", "Day Month Year" to "DMY", "Year Month Day" to "YMD"),
            st.dateOrder) { set(st.copy(dateOrder = it)) }
        if (st.dateOrder.isNotEmpty())
            choice("Between date parts", listOf("12/18/2026" to "/", "12-18-2026" to "-", "12.18.2026" to "."), st.dateSep) { set(st.copy(dateSep = it)) }
        button("↺ Reset time and date") { set(TimeStyle()); build() }
    }

    private fun soundSection() {
        section("🔊 Sound and buzz", if (prefs.keyBuzzStrength == 0) "Buzz off" else "Buzz ${prefs.keyBuzzStrength}%")
        basic { slider("Key buzz strength (0 = off)", 0, 100, prefs.keyBuzzStrength, "%", ticks = true) { prefs.keyBuzzStrength = it; testBuzz(it) } }
        dialStyleChoices()
    }

    /** How the Settings dials look, click and feel (Creative CRTV-0131, raven575's picks 12-12). Silent mode always wins. */
    private fun dialStyleChoices() {
        val st = DialStyle.load(this)
        fun saveAnd(n: DialStyle, sound: Boolean = false) { DialStyle.save(this, n); if (sound && n.sound > 0) DialSounds.play(n.sound, false); build() }
        page.addView(TextView(this).apply { text = "Dial clicks"; textSize = 14f; setTextColor(pal.text); setPadding(0, dp(8), 0, dp(2)) })
        val snd = FlowRow(this)
        for ((i, name) in listOf(0 to "🔇 Off", 1 to "Soft tock", 2 to "Wood click", 3 to "Muted metal", 4 to "Felt thump"))
            snd.addView(smallButton((if (st.sound == i) "✓ " else "") + name, st.sound == i) { saveAnd(st.copy(sound = i), sound = true) })
        page.addView(snd)
        if (st.sound > 0) {
            val wh = FlowRow(this)
            for ((i, name) in listOf(1 to "More", 2 to "Medium", 3 to "Few", 4 to "Marks only"))
                wh.addView(smallButton((if (st.clickWhen == i) "✓ " else "") + name, st.clickWhen == i) { saveAnd(st.copy(clickWhen = i)) })
            page.addView(wh)
            toggle("Deeper click at the ◆ default", st.markDefault) { saveAnd(st.copy(markDefault = it)) }
            toggle("Deeper click at the ends", st.markEnds) { saveAnd(st.copy(markEnds = it)) }
        }
        page.addView(TextView(this).apply { text = "Dial finish"; textSize = 14f; setTextColor(pal.text); setPadding(0, dp(8), 0, dp(2)) })
        val fin = FlowRow(this)
        for ((k, name) in listOf("ENAMEL" to "Herd enamel", "STEEL" to "Steel", "BRASS" to "Brass"))
            fin.addView(smallButton((if (st.finish == k) "✓ " else "") + name, st.finish == k) { saveAnd(st.copy(finish = k)) })
        page.addView(fin)
        toggle("Dials follow my keyboard colours (off = Herd colours)", st.followTheme) { saveAnd(st.copy(followTheme = it)) }
        toggle("Colour-blind ring (open = white ring, locked = grey)", st.cbRing) { saveAnd(st.copy(cbRing = it)) }
    }

    // ---------- 🎙 Recording key look (HQ-0478 v7, raven575 card "Clean, with Advanced" 21:45 UTC 12-10) ----------

    private var recDarkPreview: Boolean? = null
    private var recSpeed = 1.0
    private var recAdvancedOpen = false
    private var recGroup = 0
    /** The option picked in the dropdown; -1 = all of the group. */
    private var recOpt = 0
    private var recResetArmed = false

    /** A live 🎙 key that plays ready, start, recording and stop, with theme and speed buttons under it. */
    private fun recPreview() {
        val dark = recDarkPreview ?: pal.dark
        page.addView(RecPreviewView(this).apply {
            this.dark = dark; speed = recSpeed; bg = pal.bg; label = pal.muted
            readyFill = pal.accent; readyInk = pal.onAccent
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(6), 0, dp(2)) })
        val row = FlowRow(this)
        row.addView(smallButton((if (dark) "✓ " else "") + "Dark", dark) { recDarkPreview = true; build() })
        row.addView(smallButton((if (!dark) "✓ " else "") + "Light", !dark) { recDarkPreview = false; build() })
        for ((name, v) in listOf("Real time" to 1.0, "¼" to 0.25, "5×" to 5.0, "30×" to 30.0))
            row.addView(smallButton((if (v == recSpeed) "✓ " else "") + name, v == recSpeed) { recSpeed = v; build() })
        page.addView(row)
    }

    private fun recordingLookSection() {
        RecLook.load(this)
        section("🎙 Recording key look", RecLook.currentLook() ?: "My own mix")
        text("How the 🎙 key looks while it records. Every change shows on this key right away.")
        // One preview for both tabs (raven575 22:46 UTC 12-10: Advanced drew a second one further down).
        recPreview()
        val body = page
        val simple = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val adv = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(4)) }
        val tabSimple = styled(Button(this)).apply { text = "Simple" }
        val tabAdv = styled(Button(this)).apply { text = "Advanced: every number" }
        fun show() {
            simple.visibility = if (recAdvancedOpen) View.GONE else View.VISIBLE
            adv.visibility = if (recAdvancedOpen) View.VISIBLE else View.GONE
            styled(tabSimple, picked = !recAdvancedOpen); styled(tabAdv, picked = recAdvancedOpen)
            if (recAdvancedOpen && adv.childCount == 0) fillRecAdvanced(adv)
        }
        tabSimple.setOnClickListener { recAdvancedOpen = false; show() }
        tabAdv.setOnClickListener { recAdvancedOpen = true; show() }
        for (t in listOf(tabSimple, tabAdv)) tabs.addView(t, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        body.addView(tabs); body.addView(simple); body.addView(adv)
        page = simple
        choice("Ready-made look", RecLook.LOOKS.map { it.first to it.first }, RecLook.currentLook() ?: "") { name ->
            RecLook.applyLook(RecLook.LOOKS.first { it.first == name }.second); RecLook.save(this)
        }
        val dark = recDarkPreview ?: pal.dark
        page.addView(small("Colours for " + (if (dark) "dark" else "light") + " keyboards (switch Dark / Light above for the other):")
            .apply { setPadding(0, dp(8), 0, dp(2)) })
        for (col in RecLook.COLOURS) colourPicks(col, dark)
        page = body
        show()
    }

    /**
     * The Advanced tab (raven575 16:26 + 17:30 UTC 12-11, as in the dial playground): three kinds of setting as chips,
     * a dropdown of that kind's options grouped by what they change, then that option's dials. A wide screen can show
     * the whole kind at once ("All in this group").
     */
    private fun fillRecAdvanced(box: LinearLayout) {
        val real = page
        box.removeAllViews(); page = box
        try {
            val chips = FlowRow(this)
            RecLook.GROUPS.forEachIndexed { i, g -> chips.addView(smallButton(g.name, i == recGroup) { recGroup = i; recOpt = if (paneList != null) -1 else 0; fillRecAdvanced(box) }) }
            page.addView(chips)
            val group = RecLook.GROUPS[recGroup]
            val names = group.options.map { "${it.name} (${it.keys.size})" } + "All in this group (${group.options.sumOf { it.keys.size }})"
            val pick = android.widget.Spinner(this)
            pick.adapter = object : android.widget.ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, names) {
                private fun look(v: View) = (v as TextView).apply { setTextColor(pal.text); textSize = 15f; setPadding(dp(10), dp(10), dp(10), dp(10)); setBackgroundColor(pal.surface) }
                override fun getView(i: Int, c: View?, p: ViewGroup) = look(super.getView(i, c, p))
                override fun getDropDownView(i: Int, c: View?, p: ViewGroup) = look(super.getDropDownView(i, c, p))
            }
            val at = if (recOpt < 0) names.size - 1 else recOpt.coerceAtMost(group.options.size - 1)
            pick.setSelection(at, false)
            pick.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, i: Int, id: Long) {
                    val o = if (i == names.size - 1) -1 else i
                    if (o != recOpt) { recOpt = o; fillRecAdvanced(box) }
                }
                override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
            }
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            line.addView(small(group.pick + ":").apply { setPadding(dp(2), 0, dp(8), 0) })
            line.addView(pick, LinearLayout.LayoutParams(0, dp(48), 1f))
            page.addView(line)
            val shown = if (recOpt < 0) group.options else listOf(group.options[recOpt.coerceAtMost(group.options.size - 1)])
            for (o in shown) {
                if (shown.size > 1) page.addView(small(o.name).apply { setPadding(dp(2), dp(8), 0, 0); setTypeface(typeface, Typeface.BOLD) })
                for (k in o.keys) {
                    val s = RecLook.spec(k) ?: continue
                    lockedSlider(RecLook.shortLabel(s), s.min, s.max, s.step, RecLook[s.key], s.unit) { RecLook.set(s.key, it); RecLook.save(this) }
                }
            }
            val resets = FlowRow(this)
            resets.addView(smallButton("↺ These dials back to defaults") { RecLook.resetKeys(shown.flatMap { it.keys }); RecLook.save(this); fillRecAdvanced(box) })
            resets.addView(smallButton(if (recResetArmed) "⚠ Tap again: reset ALL numbers and colours" else "↺ Reset all", recResetArmed) {
                if (recResetArmed) { RecLook.resetAll(); RecLook.save(this); recResetArmed = false; build() } else { recResetArmed = true; fillRecAdvanced(box) }
            })
            page.addView(resets)
        } finally { page = real }
    }

    /** Keep recording when the keyboard hides (raven575 12-11), with a floating recording key and a Stop notice. */
    private fun hiddenRecordingSection() {
        val float = FloatingRecorder.allowed(this)
        val notice = android.os.Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val names = listOf("Stop recording", "Keep recording, small key", "Keep recording, keyboard-size key", "Keep recording, big key")
        section("🎙 When the keyboard hides mid-take", names[prefs.floatingRecorder.coerceIn(0, 3)])
        text("If the keyboard goes away while you talk, the take can keep going. The recording key then floats over " +
            "your apps: drag it anywhere, tap it to stop. A \"recording\" notice with Stop shows too. Your words keep " +
            "going into the same box as you talk (the app may scroll to it each time), or, if you turn that off, they " +
            "wait and go in all at once when you stop. In any other box they stay in the Take Vault.")
        choice("When the keyboard hides", names.mapIndexed { i, n -> n to i }, prefs.floatingRecorder) { prefs.floatingRecorder = it }
        toggle("Show the voice wave beside Buddy while recording", prefs.recWave) { prefs.recWave = it }
        toggle("Keep typing my words into the box while the keyboard is hidden", prefs.hiddenTypeLive) { prefs.hiddenTypeLive = it }
        toggle("⏎ waits for my words to finish before sending (stops the recording, cleans up, then sends)", prefs.finishVoiceBeforeSend) { prefs.finishVoiceBeforeSend = it }
        if (prefs.floatingRecorder > 0) {
            text((if (float) "✅" else "⬜") + " Floating key: " + (if (float) "allowed" else "needs \"Display over other apps\""))
            if (!float) button("Allow the floating key") {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
            }
            text((if (notice) "✅" else "⬜") + " Recording notice: " + (if (notice) "allowed" else "needs notifications on"))
            if (!notice && android.os.Build.VERSION.SDK_INT >= 33) button("Allow the recording notice") {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK_NOTICE)
            }
        }
    }

    /** A colour on one line: its name, then round swatches (the default first); the picked one has a ✓. */
    private fun colourPicks(col: RecLook.Colour, dark: Boolean) {
        val def = if (dark) col.dark else col.light
        val picks = listOf(def) + (if (col.key == "cKey") listOf("#7a1f22", "#3d1218", "#5e1d4a", "#1d3a5e", "#1e4d3a", "#2e2e33")
            else listOf("#ff8a80", "#ffb37a", "#ffe08a", "#b8f0a8", "#9ad8ff", "#ffffff")).map { (0xFF000000 or it.removePrefix("#").toLong(16)).toInt() }
                .filter { it != def }
        val now = RecLook.colour(col.key, dark)
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false }
        line.addView(TextView(this).apply { text = col.label; textSize = 13f; setTextColor(pal.text) },
            LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        val row = FlowRow(this)
        for (c in picks) row.addView(TextView(this).apply {
            text = if (c == now) "✓" else ""; textSize = 15f; gravity = Gravity.CENTER
            setTextColor(if (HerdTheme.contrast(Color.WHITE, c) > 3) Color.WHITE else Color.BLACK)
            background = KeyLook.keyBackground(this@VaultActivity, c, 100, edge = if (c == now) pal.text else pal.border, edgeDp = if (c == now) 3 else 1)
            contentDescription = col.label + (if (c == def) " default" else "") + if (c == now) ", picked" else ""
            isClickable = true; isFocusable = true
            layoutParams = ViewGroup.MarginLayoutParams(dp(36), dp(36)).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
            setOnClickListener { RecLook.setColour(col.key, dark, c); RecLook.save(this@VaultActivity); build() }
        })
        line.addView(row, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        page.addView(line)
    }

    /**
     * A dial that starts locked 🔒 so scrolling the page never moves it (raven575 21:46 UTC 12-10), drawn by [DialView]
     * (Creative HQ-0486; raven575 17:30 UTC 12-11 "change the interface to more dials"). Dials side by side fill a grid
     * that wraps: two across on the cover screen, more on wider screens. Tap the number to type an exact value.
     */
    private fun lockedSlider(s: String, min: Float, max: Float, step: Float, value: Float, unit: String, set: (Float) -> Unit) {
        fun fmt(v: Float) = (if (step >= 1f) Math.round(v).toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')) +
            if (unit.isNotEmpty()) " $unit" else ""
        val grid = (page.getChildAt(page.childCount - 1) as? DialGrid)
            ?: DialGrid(this).also { page.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(3), 0, dp(3)) }) }
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(2), dp(4), dp(2), dp(2))
            background = KeyLook.keyBackground(this@VaultActivity, pal.surface, 0, edge = pal.border, edgeDp = 1)
        }
        cell.addView(TextView(this).apply { text = s; textSize = 12f; setTextColor(pal.text); gravity = Gravity.CENTER; maxLines = 2
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        // v4.4: the number lives under the dial in big type (22 dp compact, 30 dp large); tap ✎ to type one
        val num = TextView(this).apply { textSize = if (max - min > 0 && (max - min) / step <= 100.5f) 22f else 26f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.text); gravity = Gravity.CENTER
            minHeight = dp(40); minWidth = dp(72); contentDescription = "Type a number for $s" }
        val dial = DialView(this, min, max, step, value.coerceIn(min, max), unit, pal, value) { v -> num.text = fmt(v) + " ✎"; set(v) }
        dial.contentDescription = s
        dial.onLock = { o -> dialOpened(dial, o) }
        num.text = fmt(dial.value) + " ✎"
        num.setOnClickListener {
            val box = EditText(this).apply {
                setText(if (step >= 1f) Math.round(dial.value).toString() else "%.2f".format(dial.value)); setSelectAllOnFocus(true)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
            }
            android.app.AlertDialog.Builder(this).setTitle(s).setMessage("From ${fmt(min)} to ${fmt(max)}").setView(box)
                .setPositiveButton("Use") { _, _ -> box.text.toString().toFloatOrNull()?.let { dial.setValueFromOutside(it) } }
                .setNegativeButton("Cancel", null).show()
        }
        cell.addView(dial); cell.addView(num)
        // Dial rows get their one-line note too, inside the cell so the dials still share the width (CRTV-0148).
        ROW_NOTES.firstOrNull { s.startsWith(it.first) }?.second?.let { n ->
            cell.addView(TextView(this).apply { text = n; textSize = 11f; setTextColor(pal.muted); gravity = Gravity.CENTER
                maxLines = 3; setPadding(dp(2), 0, dp(2), dp(2)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            dial.contentDescription = "$s. $n"
        }
        grid.addView(cell)
    }

    /** The pinned bar: on a phone, "☰ Go to" opens a drop-down of every part; a picked part opens and scrolls into view. */
    private fun buildBar() {
        bar.removeAllViews(); bar.setBackgroundColor(pal.bg)
        pinnedPreview = null; openDials = 0
        if (paneList == null && cards.isNotEmpty()) {
            val go = styled(Button(this)).apply {
                text = "☰  Go to a part of Settings"; minHeight = dp(48)
                contentDescription = "Go to a part of Settings"
                setOnClickListener { v ->
                    val menu = android.widget.PopupMenu(this@VaultActivity, v)
                    cards.forEachIndexed { i, c -> menu.menu.add(0, i, i, c.title) }
                    menu.setOnMenuItemClickListener { item -> cards.getOrNull(item.itemId)?.let { goTo(it) }; true }
                    menu.show()
                }
            }
            bar.addView(go, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (lookPreviews.isNotEmpty()) {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(4)); visibility = View.GONE }
            bar.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            pinnedPreview = box
        }
    }

    /** Opens [c] (closing nothing else) and scrolls the page so its heading is at the top. */
    private fun goTo(c: Card) {
        if (query.isNotEmpty()) return
        c.open = true; c.body.visibility = View.VISIBLE; c.summary.visibility = View.GONE
        c.head.text = "▾  " + c.title
        opened.edit().putBoolean(c.key, true).apply()
        val sv = root.parent as? ScrollView ?: return
        sv.post {
            var y = 0; var v: View? = c.view
            while (v != null && v !== root) { y += v.top; v = v.parent as? View }
            sv.smoothScrollTo(0, y + root.top)
        }
    }

    /**
     * While a dial in a part with a live preview is unlocked, the preview is pinned above the page so the change is
     * always in sight, even when the part's own preview has scrolled away (raven575 20:43 UTC 12-12).
     */
    private fun dialOpened(dial: View, open: Boolean) {
        val pin = pinnedPreview ?: return
        val card = cards.firstOrNull { isInside(dial, it.view) } ?: return
        if (lookPreviews.none { isInside(it, card.view) }) return
        openDials = (openDials + if (open) 1 else -1).coerceAtLeast(0)
        if (openDials > 0) { paintPreview(pin); pin.visibility = View.VISIBLE } else { pin.visibility = View.GONE; pin.removeAllViews() }
    }

    private fun isInside(v: View, parent: View): Boolean {
        var p: View? = v
        while (p != null) { if (p === parent) return true; p = p.parent as? View }
        return false
    }

    /** The note at the top of Settings: how the dials move, for the kind of pointer the phone says it has (raven575 16:41 UTC 12-11). */
    private fun dialHowTo() {
        val im = getSystemService(android.hardware.input.InputManager::class.java)
        val mouse = im?.inputDeviceIds?.any { id -> im.getInputDevice(id)?.let { !it.isVirtual && it.supportsSource(android.view.InputDevice.SOURCE_MOUSE) } == true } == true
        val touch = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        val lines = ArrayList<String>()
        if (touch || !mouse) lines += "✋ Touch: press and HOLD a dial's middle 🔒 until the gold ring fills to unlock it. Most dials have one knob: one turn covers everything. Fine-tuning dials add an inner ring for small moves. Open, hold on the scale to jump there."
        if (mouse) lines += "🖱 Mouse: hold the middle to unlock. Drag round the outer ring = big moves, inner ring = fine. Wheel = 1 step (Shift = 10)."
        lines += "Tap a dial's number to type one. Hold the middle 🔓 again to lock it."
        page.addView(TextView(this).apply {
            text = lines.joinToString("\n"); textSize = 13f; setTextColor(pal.text); setPadding(dp(12), dp(8), dp(10), dp(8))
            background = KeyLook.keyBackground(this@VaultActivity, pal.surface, 0, edge = pal.accent, edgeDp = 2)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(6)) })
    }

    /** Live keyboard previews on this page; each look change redraws them (raven575 21:47 UTC 12-10). */
    private val lookPreviews = ArrayList<LinearLayout>()

    /** A small live keyboard drawn from the current look settings: colours, shading, bubble, photo, font, key height. */
    private fun keyboardPreview() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(6), dp(4), dp(6)) }
        page.addView(TextView(this).apply { text = "Live preview:"; textSize = 14f; setTextColor(pal.muted); setPadding(0, dp(6), 0, dp(2)) })
        page.addView(box)
        lookPreviews += box
        paintPreview(box)
    }

    private fun refreshLookPreviews() {
        for (b in lookPreviews) paintPreview(b); pinnedPreview?.takeIf { it.visibility == View.VISIBLE }?.let { paintPreview(it) }
        floatClosed = false; updateFloat()  // ✕ hides the floating preview only until the next look change
    }

    private fun paintPreview(box: LinearLayout) {
        box.removeAllViews()
        val p = KeyLook.palette(this, prefs)
        box.background = KeyLook.background(this, prefs)
        val tf = KeyLook.typeface(prefs)
        val h = (prefs.keyHeightDp * 0.8f).toInt()
        fun key(row: LinearLayout, label: String, weight: Float, fill: Int, ink: Int, mic: Boolean = false) {
            val tv = (if (mic) KeyText(this).apply { micKey = true; readyFill = fill; readyInk = ink; recDark = p.dark } else TextView(this)).apply {
                text = if (mic) "" else label; textSize = 15f; typeface = tf; setTextColor(ink); gravity = Gravity.CENTER
                background = KeyLook.keyBackground(this@VaultActivity, fill, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
                isClickable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(tv, LinearLayout.LayoutParams(0, dp(h), weight).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
        fun row(build: (LinearLayout) -> Unit) = box.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; build(this) })
        row { r -> "qwertyuiop".forEach { key(r, it.toString(), 1f, p.surface, p.text) } }
        row { r -> key(r, "", 0.5f, 0, 0); "asdfghjkl".forEach { key(r, it.toString(), 1f, p.surface, p.text) }; key(r, "", 0.5f, 0, 0) }
        (box.getChildAt(1) as LinearLayout).let { r -> listOf(0, r.childCount - 1).forEach { r.getChildAt(it).background = null } }
        row { r -> key(r, "⇧", 1.5f, p.sunk, p.text); "zxcvbnm".forEach { key(r, it.toString(), 1f, p.surface, p.text) }; key(r, "⌫", 1.5f, p.sunk, p.text) }
        row { r -> key(r, "123", 1.5f, p.sunk, p.text); key(r, "space", 5f, p.surface, p.text); key(r, "🎙", 1.5f, p.accent, p.onAccent, mic = true)
            key(r, "⏎", 2f, p.soft, p.softInk) }
    }

    private fun onOff(b: Boolean) = if (b) "on" else "off"

    /** A short buzz while the strength slider moves, so you feel the setting. */
    private fun testBuzz(strength: Int) {
        if (strength <= 0) return
        val vib = getSystemService(android.os.Vibrator::class.java) ?: return
        val effect = if (vib.hasAmplitudeControl())
            android.os.VibrationEffect.createOneShot(18, (strength * 255 / 100).coerceIn(1, 255))
        else android.os.VibrationEffect.createOneShot((5 + strength * 25 / 100).toLong(), android.os.VibrationEffect.DEFAULT_AMPLITUDE)
        runCatching { vib.vibrate(effect) }
    }

    /** The ✦ multi-key's items, one per line, so an item can hold spaces (a word or short phrase). */
    private fun multiKeyEditor() {
        page.addView(TextView(this).apply {
            text = "✦ multi-key (top letter row). One item per line. Tap ✦ to open the list and tap a choice, or hold ✦, slide to a choice and lift. " +
                "Up to 12 items, 12 characters each. For more control, use the Layout Lab page."
            textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0)
        })
        val box = android.widget.EditText(this).apply {
            setText(prefs.multiKeyItems.joinToString("\n")); setTextColor(pal.text); textSize = 16f
            minLines = 3; maxLines = 12; gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        page.addView(box)
        val row = FlowRow(this)
        row.addView(smallButton("Save ✦ items") {
            val items = box.text.toString().lines().map { it.trim().take(12) }.filter { it.isNotEmpty() }.take(12)
            if (items.isEmpty()) toast("Add at least one item") else { prefs.multiKeyItems = items; toast("Saved"); build() }
        })
        row.addView(smallButton("Reset") {
            prefs.multiKeyItems = com.herdofhelpers.helperboard.core.Layouts.DEFAULT_MULTI; build()
        })
        page.addView(row)
    }

    /** "Use my own key layout": paste code from the Layout Lab page. Bad code is refused with the reason. */
    private fun labLayoutEditor() {
        val now = prefs.labLayout.takeIf { it.isNotBlank() }?.let { com.herdofhelpers.helperboard.core.LabLayout.parse(it).getOrNull() }
        page.addView(TextView(this).apply {
            text = "Use my own key layout. Make one in the Layout Lab page, tap Copy code there, then paste it here. " +
                "It changes the letters page only. The small and big screens each keep their own. " +
                "Now using on the " + prefs.screenName.substringBefore(",") + ": " + (now?.name ?: "Helper Board standard")
            textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0)
        })
        val box = android.widget.EditText(this).apply {
            hint = "Paste Layout Lab code"; setTextColor(pal.text); textSize = 13f; minLines = 2; maxLines = 5
        }
        page.addView(box)
        val row = FlowRow(this)
        row.addView(smallButton("Use on this screen") {
            val code = box.text.toString()
            com.herdofhelpers.helperboard.core.LabLayout.parse(code)
                .onSuccess { prefs.labLayout = code; toast("Using " + it.name + " on the " + prefs.screenName.substringBefore(",")); build() }
                .onFailure { toast(it.message ?: "That code can't be used.") }
        })
        row.addView(smallButton("Use on both screens") {
            val code = box.text.toString()
            com.herdofhelpers.helperboard.core.LabLayout.parse(code)
                .onSuccess { prefs.setLabLayoutEverywhere(code); toast("Using " + it.name + " on both screens"); build() }
                .onFailure { toast(it.message ?: "That code can't be used.") }
        })
        if (now != null) row.addView(smallButton("Back to standard") { prefs.labLayout = ""; toast("Standard keys"); build() })
        page.addView(row)
        // Layout files (raven575, 12-07): copy-paste, or a file saved from the Layout Lab website. Opening one only
        // reads the file you pick; nothing goes online.
        val files = FlowRow(this)
        files.addView(smallButton("📂 Open a layout file") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, LOAD_LAYOUT)
        })
        if (now != null) {
            files.addView(smallButton("💾 Save as a file") {
                startActivityForResult(exportIntent().apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, now.name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "my-layout" } + ".hblayout.json")
                }, SAVE_LAYOUT)
            })
            files.addView(smallButton("📤 Share") {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "Helper Board layout: " + now.name)
                    putExtra(Intent.EXTRA_TEXT, prefs.labLayout)
                }, "Share this layout"))
            })
        }
        page.addView(files)
    }

    /** "My colours": hue, strength and brightness sliders with a live sample. Text colours stay readable by design. */
    private fun customColoursEditor() {
        val sample = TextView(this).apply {
            text = "  Sample  a b c  ⏎  "; textSize = 18f; gravity = android.view.Gravity.CENTER
            setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        fun paint() {
            val p = com.herdofhelpers.helperboard.core.HerdTheme.custom(prefs.customColours)
            sample.setTextColor(p.text)
            sample.background = android.graphics.drawable.LayerDrawable(arrayOf(
                android.graphics.drawable.ColorDrawable(p.bg),
                KeyLook.keyBackground(this, p.surface, prefs.bubble, edge = p.border, gradient = prefs.keyGradient)))
        }
        paint()
        val c = prefs.customColours
        slider("Colour (hue)", 0, 359, c.hue, "°") { prefs.customColours = prefs.customColours.copy(hue = it); paint(); refreshLookPreviews() }
        slider("Colour strength", 0, 100, c.strength, "%") { prefs.customColours = prefs.customColours.copy(strength = it); paint(); refreshLookPreviews() }
        slider("Brightness", 0, 100, c.brightness, "%") { prefs.customColours = prefs.customColours.copy(brightness = it); paint(); refreshLookPreviews() }
        page.addView(sample, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(6), 0, dp(6))
        })
        button("Use these colours on this page too") { build() }
    }

    /**
     * Beta only (raven575 12-05): save every setting to a file you pick (Downloads or Drive), which stays after an
     * uninstall, and load it back after a reinstall. Remove before shipping.
     */
    private fun backupSection() {
        section("💾 Back up my settings (beta)", "")
        text("Saves every setting, your word list and your taught spellings to a file you choose, like Downloads. It stays even if you uninstall. Takes and the keyboard photo aren't included.")
        basic { button("💾 Save settings to a file") {
            startActivityForResult(exportIntent().apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "helper-board-settings-" + exportStamp() + ".json")
            }, SAVE_SETTINGS)
        } }
        button("📂 Load settings from a file") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            }, LOAD_SETTINGS)
        }
    }

    /** If the keyboard stopped, show why, with a Copy button for the tester. Nothing is sent anywhere. */
    private fun crashBox() {
        val log = CrashLog.read(this) ?: return
        section("⚠ The keyboard stopped or froze last time", "")
        text("Tap Copy and paste this to Claude, so the real cause gets fixed. It holds no typed text.")
        text(log.lineSequence().take(12).joinToString("\n"))
        button("📋 Copy the details") {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("crash", log))
        }
        button("Clear it") { CrashLog.clear(this); build() }
    }

    /** The running log of the last 50 crashes and freezes (raven575, 12-05), with Copy and Save. */
    private fun crashHistorySection() {
        val all = CrashLog.history(this)
        section("🗂 Crash and freeze log", "${all.size} saved")
        if (all.isEmpty()) { text("Nothing yet. Every crash or freeze is added here, up to the last 50, with its time."); return }
        text("The last ${all.size}, newest first. No typed text. Save it to a file or copy it and send it to Claude.")
        all.asReversed().take(5).forEach { text("• " + it.lineSequence().first()) }
        if (all.size > 5) text("…and ${all.size - 5} more in the file.")
        val joined = all.asReversed().joinToString("\n\n=====\n\n")
        button("💾 Save the log") {
            startActivityForResult(exportIntent().addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "helper-board-crashes-${exportStamp()}.txt"), SAVE_CRASHES)
        }
        button("📋 Copy the log") {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("crash log", joined))
            toast("Copied ${all.size} entries")
        }
        button("Clear the log") { CrashLog.clearHistory(this); build() }
    }

    private fun themeSection() {
        section("🎨 Look (all free)", "${prefs.herdLook.label} · ${prefs.keyFont.lowercase()} font")
        slider("Status animation speed (100 = as made, 200 = slower)", 50, 200, prefs.statusAnimPercent, "%") { prefs.statusAnimPercent = it }
        keyboardPreview()
        basic { choice("Colours", HerdLook.values().map { it.label to it }, prefs.herdLook) { prefs.herdLook = it } }
        if (prefs.herdLook == HerdLook.CUSTOM) customColoursEditor()
        toggle("Shaded keys (gradient)", prefs.keyGradient) { prefs.keyGradient = it }
        choice("Colour vision", ColourVision.values().map { it.label to it }, prefs.colourVision) { prefs.colourVision = it }
        text(prefs.colourVision.hint)
        button(if (prefs.themePhoto.exists()) "🖼 Change photo" else "🖼 Pick a photo for the keyboard") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
            }, PICK_PHOTO)
        }
        if (prefs.themePhoto.exists()) {
            button("Remove photo") { prefs.themePhoto.delete(); build() }
            slider("Photo strength", 0, 100, prefs.themeOpacity, "%") { prefs.themeOpacity = it; refreshLookPreviews() }
            toggle("Tile the photo", prefs.themeTile) { prefs.themeTile = it }
            choice("Photo position", listOf("Top" to "TOP", "Middle" to "CENTER", "Bottom" to "BOTTOM"), prefs.themeAlign) {
                prefs.themeAlign = it
            }
            choice("Photo tint (Herd colours)", listOf("None" to "NONE", "Teal" to "ACCENT", "Green" to "GOOD",
                "Gold" to "WARN", "Coral" to "STOP"), prefs.themeTint) { prefs.themeTint = it }
        }
        slider("Key roundness and shine", 0, 100, prefs.bubble, "%") { prefs.bubble = it; refreshLookPreviews() }
        basic { choice("Key font", listOf("Standard" to "DEFAULT", "Serif" to "SERIF", "Mono" to "MONO", "Bold" to "BOLD"),
            prefs.keyFont) { prefs.keyFont = it } }
        text("A dyslexia-friendly key font comes next.")
        choice("App icon (by Team Creative)", AppIcons.ALL.map { it.second to it.first }, AppIcons.current(this)) {
            AppIcons.use(this, it)
        }
        text("Your home screen can take a few seconds to show the new icon.")
    }

    @Deprecated("Activity result API needs AndroidX; this prototype stays framework-only.")
    /**
     * Save boxes open in the folder you saved to last. Android's file box picks its own sort order (an app can't set
     * it), so file names carry the time too: the newest is the one with the latest time, and no two clash (12-12).
     */
    private fun exportIntent() = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        opened.getString(LAST_EXPORT, null)?.let { runCatching { putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, android.net.Uri.parse(it)) } }
    }

    private fun exportStamp(): String =
        java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // Remember the folder you saved into, so the next save opens there (raven575 12-12).
        if (resultCode == RESULT_OK && requestCode in listOf(SAVE_SETTINGS, SAVE_CRASHES, SAVE_SWIPES)) data?.data?.let { uri ->
            opened.edit().putString(LAST_EXPORT, uri.toString()).apply()
        }
        if (requestCode == SAVE_SETTINGS && resultCode == RESULT_OK) data?.data?.let { uri ->
            runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(prefs.exportText().toByteArray()) } }
                .onSuccess { toast("Settings saved") }.onFailure { toast("Couldn't save: ${it.message}") }
        }
        if (requestCode == LOAD_SETTINGS && resultCode == RESULT_OK) data?.data?.let { uri ->
            runCatching { prefs.importText(contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }) }
                .onSuccess { toast("Loaded $it settings") }.onFailure { toast("Couldn't load: ${it.message}") }
            build()
        }
        if (requestCode == SAVE_SWIPES && resultCode == RESULT_OK) data?.data?.let { uri ->
            runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(SwipeLog(this).text().toByteArray()) } }
                .onSuccess { toast("Swipe log saved") }.onFailure { toast("Couldn't save: ${it.message}") }
        }
        if (requestCode == SAVE_CRASHES && resultCode == RESULT_OK) data?.data?.let { uri ->
            val text = CrashLog.history(this).asReversed().joinToString("\n\n=====\n\n")
            runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
                .onSuccess { toast("Crash log saved") }.onFailure { toast("Couldn't save: ${it.message}") }
        }
        if (requestCode == LOAD_LAYOUT && resultCode == RESULT_OK) data?.data?.let { uri ->
            val code = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }.getOrNull()
            if (code == null) toast("Couldn't read that file")
            else com.herdofhelpers.helperboard.core.LabLayout.parse(code)
                .onSuccess { prefs.labLayout = code.trim(); toast("Using " + it.name + " on the " + prefs.screenName.substringBefore(",")) }
                .onFailure { toast(it.message ?: "That file can't be used.") }
            build()
        }
        if (requestCode == SAVE_LAYOUT && resultCode == RESULT_OK) data?.data?.let { uri ->
            runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(prefs.labLayout.toByteArray()) } }
                .onSuccess { toast("Layout saved") }.onFailure { toast("Couldn't save: ${it.message}") }
        }
        if (requestCode == PICK_PHOTO && resultCode == RESULT_OK) data?.data?.let { uri ->
            runCatching {
                contentResolver.openInputStream(uri)!!.use { input ->
                    prefs.themePhoto.outputStream().use { input.copyTo(it) }
                }
            }.onFailure { toast("Couldn't read that photo") }
            build()
        }
    }

    /**
     * A word button that removes after a second tap ("🗑 Remove?"), so one stray tap can't delete. The page redraws
     * where it was.
     */
    private fun removable(label: String, remove: () -> Unit): Button {
        var armed = false
        return smallButton(label) {}.also { b ->
            b.setOnClickListener {
                if (!armed) { armed = true; b.text = "🗑 Remove \"$label\"?" } else { remove(); rebuildHere() }
            }
        }
    }

    /** Any redraw after a tap reloads at the top of the part (card) that was tapped in (raven575 22:42 UTC 12-14). */
    private fun rebuildHere() = build()

    /** The part (card) the last touch landed in; a redraw after that tap opens at its top. Cleared on return to the page. */
    private var touchedCard: String? = null

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            val r = android.graphics.Rect()
            touchedCard = cards.lastOrNull { c -> c.view.isShown && c.view.getGlobalVisibleRect(r) && r.contains(e.rawX.toInt(), e.rawY.toInt()) }?.key
        }
        if (e.actionMasked == android.view.MotionEvent.ACTION_UP) lastTouchY = e.rawY.toInt()  // keep it above the preview
        return super.dispatchTouchEvent(e)
    }

    /** After a redraw: the tapped part's top, on the right side (wide screen) or on the page (phone). */
    private fun scrollToCard(key: String) {
        val card = cards.firstOrNull { it.key == key }?.view ?: return
        root.post {
            val pane = detailPane
            val sv = root.parent as? ScrollView
            fun top(inside: View): Int { var y = 0; var v: View? = card; while (v != null && v !== inside) { y += v.top; v = v.parent as? View }; return y }
            if (pane != null) { pane.scrollTo(0, top(pane)); split?.let { sv?.scrollTo(0, it.top) } }
            else if (sv != null) sv.scrollTo(0, top(root))
        }
    }

    private fun dictionarySection() {
        val d = prefs.loadDictionary()
        val taught = com.herdofhelpers.helperboard.core.SpellOnce.parse(prefs.spellOnce).size
        section("📖 My words", "${d.words.size} words · ${d.pending.size} to check · $taught taught spellings")
        text("Words you save are never marked wrong. Nothing is ever changed without your tap.")
        toggle("Learn new words as I type", prefs.learnWords) { prefs.learnWords = it }
        page.addView(small("Always asks before saving."))
        if (d.pending.isNotEmpty()) {
            text("New words to check (${d.pending.size}):")
            for (w in d.pending) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(TextView(this).apply { text = w; textSize = 16f; setTextColor(pal.text) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(smallButton("✓ Keep") { d.approve(w); prefs.saveDictionary(d); rebuildHere() })
                row.addView(smallButton("✕ Skip") { d.reject(w); prefs.saveDictionary(d); rebuildHere() })
                page.addView(row)
            }
            button("✕ Skip all") { d.pending.toList().forEach { d.reject(it) }; prefs.saveDictionary(d); rebuildHere() }
        }
        if (d.words.isNotEmpty()) {
            text("Saved words (${d.words.size}). Tap a word, then tap again to remove it:")
            val row = FlowRow(this)
            for (w in d.words) row.addView(removable(w) { d.remove(w); prefs.saveDictionary(d) })
            page.addView(row)
            button("Clear all my words") { prefs.saveDictionary(com.herdofhelpers.helperboard.core.PersonalDictionary()); rebuildHere() }
        }
        // Learned swipe picks (raven575 12-14): each one can be removed on its own.
        val picks = prefs.swipeTaught
        if (picks.isNotEmpty()) {
            text("Learned swipe picks (${picks.size}): swipe guessed → you picked. Tap one, then tap again to remove it:")
            val row = FlowRow(this)
            for ((guess, picked) in picks) row.addView(removable("$guess → $picked") { prefs.swipeTaught = prefs.swipeTaught - guess })
            page.addView(row)
            button("Forget all learned swipe picks") { prefs.swipeTaught = emptyMap(); rebuildHere() }
        }
        spellOnceEditor()
    }

    /**
     * "Say it, spell it once" (raven575, 11-23): teach how a name sounds and how it is spelled. 12-01: two boxes and
     * an Add button instead of typing "=" lines, each taught word listed with 🗑, and the keyboard's ✏ Teach chip
     * opens this form with the heard word already filled in.
     */
    private fun spellOnceEditor() {
        val so = com.herdofhelpers.helperboard.core.SpellOnce
        page.addView(TextView(this).apply {
            text = "🗣 Say it, spell it once. When voice typing hears a word you taught, it types your spelling. " +
                "If it only sounds close, it asks first."
            textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0)
        })
        for ((heard, spelled) in so.parse(prefs.spellOnce)) {
            page.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                addView(TextView(this@VaultActivity).apply {
                    text = "🗣 $heard  →  ✍ $spelled"; textSize = 16f; setTextColor(pal.text)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(smallButton("🗑") { prefs.spellOnce = so.forget(prefs.spellOnce, heard); rebuildHere() })
            })
        }
        fun box(hintText: String, value: String) = android.widget.EditText(this).apply {
            setText(value); setTextColor(pal.text); textSize = 16f; hint = hintText; setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val teach = intent.getStringExtra(EXTRA_TEACH).orEmpty()
        val sounds = box("Sounds like (what the phone writes), e.g. Alex", teach)
        val spelled = box("Spelled (your way), e.g. Aleks", "")
        page.addView(sounds); page.addView(spelled)
        page.addView(smallButton("＋ Add spelling") {
            val h = sounds.text.toString().trim(); val sp = spelled.text.toString().trim()
            if (h.isEmpty() || sp.isEmpty()) { toast("Fill in both boxes"); return@smallButton }
            prefs.spellOnce = so.teach(prefs.spellOnce, h, sp)
            toast("Saved: $h → $sp"); build()
        })
        if (teach.isNotEmpty()) {
            intent.removeExtra(EXTRA_TEACH)  // only the first drawing jumps here
            spelled.post { spelled.requestFocus(); (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(spelled, 0) }
        }
    }

    private fun privacySection() {
        section("🔒 Privacy", "Saving in private boxes: ${onOff(prefs.allowPrivateSaving)}" + if (prefs.allowPrivateSaving) " (testing)" else "")
        text("Password boxes and private (incognito) boxes are never learned and their takes are never saved.")
        // ON for testing (raven575 11-22); turning it on asks first (CRTV-0119). Revisit the default before beta.
        page.addView(Switch(this).apply {
            text = "Also save in private boxes (not recommended)"; textSize = 15f; isChecked = prefs.allowPrivateSaving; setTextColor(pal.text)
            setOnCheckedChangeListener { b: CompoundButton, on: Boolean ->
                if (!on) { prefs.allowPrivateSaving = false; return@setOnCheckedChangeListener }
                b.isChecked = false
                android.app.AlertDialog.Builder(this@VaultActivity)
                    .setTitle("Are you sure?")
                    .setMessage("Words and takes from password and private boxes would be saved on this phone.")
                    .setPositiveButton("Yes, save them") { _, _ -> prefs.allowPrivateSaving = true; build() }
                    .setNegativeButton("No", null).show()
            }
        })
    }

    /** Settings > 8: type a sentence (or let the robot type it fast) and see speed, dropped keys and aim. */
    private fun testSection() {
        section("🧪 Test the keyboard", "Swipe log ${onOff(prefs.swipeLog)}")
        // Beta swipe log (raven575, 12-05): every swipe's path, the guess, and the right word, kept on the phone.
        val log = SwipeLog(this)
        toggle("Keep a swipe log for testing (beta; never in private boxes)", prefs.swipeLog) { prefs.swipeLog = it }
        text("Swipe log: ${log.count()} swipes. Save it to a file and send it to Claude to tune swipe guessing.")
        page.addView(FlowRow(this).apply {
            addView(smallButton("💾 Save swipe log") {
                startActivityForResult(exportIntent().addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "helper-board-swipes-${exportStamp()}.jsonl"), SAVE_SWIPES)
            })
            addView(smallButton("Clear it") { log.clear(); build() })
        })
        text("Type this sentence in the box below, as fast as you like:")
        page.addView(TextView(this).apply {
            text = TypingTest.SENTENCE; textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.text)
        })
        text("Tap the letters, or swipe each word, then press Show results. Nothing here is saved.")
        val box = EditText(this).apply {
            hint = "Type the sentence here"; contentDescription = "Typing test box"
            privateImeOptions = TypingTest.FIELD
            setTextColor(pal.text); setHintTextColor(pal.muted)
            id = View.generateViewId()
        }
        page.addView(box)
        // The emulator test: put the box on screen and type into it, so the robot can start.
        if (TypingTest.robotRequest != null) box.post {
            (root.parent as? ScrollView)?.scrollTo(0, 0)
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            box.requestFocus()
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT); imm.restartInput(box)
            android.util.Log.i("HBTEST", "page: test box focused=${box.isFocused}")
            startRobotWhenReady(box, 0)
        }
        val results = TextView(this).apply { textSize = 15f; setTextColor(pal.text); setPadding(0, dp(6), 0, dp(6)) }
        fun show(lines: List<String>) { results.text = lines.joinToString("\n") }
        button("Show results") {
            val got = box.text.toString().trim()
            show(listOf("You typed \"$got\" (${if (got.equals(TypingTest.SENTENCE, true)) "matches" else "does not match"}).") +
                TypingTest.report().lines())
        }
        button("Start over") { TypingTest.log.clear(); box.setText(""); results.text = "" }
        button("🤖 Robot test: two fast thumbs, 12 keys a second") {
            box.setText(""); TypingTest.log.clear(); TypingTest.robotResult = emptyList()
            TypingTest.robotRequest = TypingTest.SENTENCE to 80
            box.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(box)
            startRobotWhenReady(box, 0)
            results.text = "The robot starts in a moment. Keep your fingers off the keyboard, then press Show robot results."
        }
        button("Show robot results") { show(TypingTest.robotResult.ifEmpty { listOf("No robot run yet.") }) }
        page.addView(results)
    }

    /** Waits (up to 15 s) for the keyboard to come up in the test box, then lets the robot type. */
    private fun startRobotWhenReady(box: View, tries: Int) {
        val (sentence, gap) = TypingTest.robotRequest ?: return
        if (TypingTest.startRobot?.invoke(sentence, gap) == true) {
            TypingTest.robotRequest = null; android.util.Log.i("HBTEST", "page: robot started after $tries tries"); return
        }
        if (tries < 15) box.postDelayed({ startRobotWhenReady(box, tries + 1) }, 1000)
        else android.util.Log.i("HBTEST", "page: the keyboard never came up in the test box")
    }

    // ---------- Small UI helpers ----------

    private fun dp(v: Int) = KeyLook.dp(this, v)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun versionName(): String = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"

    // Every piece of the page is drawn in the Herd palette (pal), so Herd Dark, Herd Light and colour vision all apply here too.
    private fun title(s: String) = page.addView(TextView(this).apply {
        text = s; textSize = 28f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.text)
    })
    /** Cards fill the columns in turn, so two columns stay about even. */
    private fun nextColumn(): LinearLayout = columns[cardCount++ % columns.size]

    /** One card: its title, its box, its inside, and whether it is open (phone). */
    private class Card(val key: String, val title: String, val view: LinearLayout, val body: LinearLayout,
                       val head: TextView, val summary: TextView, var open: Boolean)
    private val cards = ArrayList<Card>()
    private val listButtons = HashMap<String, Button>()
    /** Wide screens: a part's button under its open category, and each category's first card. */
    private val subButtons = HashMap<String, Button>()
    private val groupFirst = HashMap<String, String>()

    /** Which category a card belongs to in the wide-screen list (a card alone is its own category). */
    private fun groupOf(key: String): String = when {
        key.startsWith("🖼") || key.startsWith("⌨") || key.startsWith("📏") || key.startsWith("🔢") ||
            key.startsWith("➕") || key.startsWith("💡") -> "⌨ Keyboard"
        key.startsWith("✍") || key.startsWith("📖") || key.startsWith("🪭") -> "✍ Typing help"
        key.startsWith("🎙") || key.startsWith("🕐") -> "🎙 Voice"
        key.startsWith("🎨") || key.startsWith("🔊") -> "🎨 Look and sound"
        key.startsWith("🔒") || key.startsWith("💾") -> "🔒 Privacy and backup"
        key.startsWith("🧪") || key.startsWith("🗂") || key.startsWith("📦") || key == SET_UP -> "🧪 Help and testing"
        else -> key
    }
    /** Wide screens: the list on the left (null on a phone). */
    private var paneList: LinearLayout? = null
    /** Wide screens: the right side's own scroller, and the list + right side pair. */
    private var detailPane: ScrollView? = null
    /** Big screen, Advanced: the left column that holds ⭐ Everyday (null otherwise). */
    private var everyColumn: LinearLayout? = null
    private var split: LinearLayout? = null
    private var listPane: ScrollView? = null

    /** The list + right side are as tall as the visible page, so each side scrolls inside the screen. */
    private fun paneHeight(): Int {
        val sv = root.parent as? ScrollView
        val h = if (sv != null && sv.height > 0) sv.height - sv.paddingTop - sv.paddingBottom else resources.displayMetrics.heightPixels - dp(120)
        return (h - root.paddingBottom).coerceAtLeast(dp(320))
    }

    /** Keeps the pair as tall as the screen when the keyboard or a turn changes the visible height. */
    private fun fitPanes() {
        val sp = split ?: return
        val h = paneHeight()
        if (sp.layoutParams.height != h) { sp.layoutParams.height = h; sp.requestLayout() }
    }

    /** After a pick in the list: the right side starts at its top, and the page scrolls so the pair is all on screen. */
    private fun showPane(card: String? = null) {
        val target = card?.let { k -> cards.firstOrNull { it.key == k }?.view }
        detailPane?.let { pane ->
            if (target == null) { pane.scrollTo(0, 0); return@let }
            pane.post {
                var y = 0; var v: View? = target
                while (v != null && v !== pane) { y += v.top; v = v.parent as? View }
                pane.smoothScrollTo(0, y)
            }
        }
        val sv = root.parent as? ScrollView ?: return
        split?.let { sv.smoothScrollTo(0, it.top) }
    }
    /** A card to open on this drawing (the ✏ Teach jump, the try-it box). */
    private var forceOpen: String? = null
    private var query = ""

    /**
     * Starts a new card: a rounded box with a heading you tap to open or close (remembered), like vCGE's Settings.
     * A closed card shows a one-line [summary] of its values. Everything added after this goes inside the card.
     * On a wide screen the card shows on the right when it is picked in the list on the left.
     */
    private fun section(s: String, summary: String = "") {
        val key = s.substringBefore(" (").trim()
        val wideMode = paneList != null
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = KeyLook.keyBackground(this@VaultActivity, pal.surface, 0, edge = pal.border)
            val p = dp(if (resources.configuration.screenWidthDp < 400) 10 else 14); setPadding(p, dp(4), p, dp(10))
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val isOpen = wideMode || openAll || forceOpen == key || opened.getBoolean(key, key.startsWith("⭐") || key == SET_UP)
        body.visibility = if (isOpen) View.VISIBLE else View.GONE
        val sum = small(summary).apply { visibility = if (!isOpen && summary.isNotEmpty()) View.VISIBLE else View.GONE; setPadding(0, 0, 0, dp(6)) }
        val head = TextView(this).apply {
            text = (if (wideMode) "" else if (isOpen) "▾  " else "▸  ") + s
            textSize = 19f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.accentText())
            setPadding(0, dp(10), 0, dp(6)); minHeight = dp(56); gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val c = Card(key, s, card, body, head, sum, isOpen)
        if (!wideMode) head.setOnClickListener {
            c.open = body.visibility != View.VISIBLE
            body.visibility = if (c.open) View.VISIBLE else View.GONE
            sum.visibility = if (!c.open && summary.isNotEmpty()) View.VISIBLE else View.GONE
            head.text = (if (c.open) "▾  " else "▸  ") + s
            opened.edit().putBoolean(key, c.open).apply()
        }
        card.addView(head); card.addView(sum); card.addView(body)
        (cardTarget ?: groupBodyFor(key) ?: nextColumn()).addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
        cards.removeAll { it.key == key }; cards += c
        paneList?.let { list ->
            // Wide screen (raven575 12-11): the list holds categories; the picked one opens like an accordion to show
            // its parts, the right side shows the whole category, and a part jumps to its spot there.
            val group = groupOf(key)
            groupFirst.putIfAbsent(group, key)
            val g = listButtons[group] ?: styled(Button(this)).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL; minHeight = dp(56)
                setOnClickListener { opened.edit().putString(PANE, groupFirst[group] ?: key).apply(); applyFilter(); showPane() }
                list.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(0, dp(3), 0, dp(3)) })
                listButtons[group] = this
            }
            if (group == key) g.text = if (summary.isEmpty()) s else "$s\n$summary" else if (g.text.isNullOrEmpty()) g.text = group
            if (group != key) {
                val sub = subButtons[key] ?: styled(Button(this), size = 13f).apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL; minHeight = dp(44); minimumHeight = dp(44)
                    setOnClickListener { opened.edit().putString(PANE, key).apply(); applyFilter(); showPane(key) }
                    list.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { setMargins(dp(20), dp(1), 0, dp(1)) })
                    subButtons[key] = this
                }
                sub.text = "↳ " + s
            }
        }
        page = body
    }

    /** 🔍 at the top: finds settings by name and by the words people use ("bigger keys", "vibrate"). */
    private fun searchBox() {
        root.addView(EditText(this).apply {
            hint = "🔍 Search settings (try \"bigger keys\" or \"vibrate\")"
            setSingleLine(); setText(query); setTextColor(pal.text); setHintTextColor(pal.muted); minHeight = dp(48)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { query = e?.toString().orEmpty(); applyFilter() }
            })
        })
    }

    /** Shows the cards (and, while searching, only the lines) that match; with no search, the normal open/closed view. */
    private fun applyFilter() {
        val q = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val wideMode = paneList != null
        val basicMode = !prefs.settingsAdvanced
        fun hiddenInBasic(k: String) = basicMode && k.startsWith("⭐")
        val picked = opened.getString(PANE, null)?.takeIf { k -> cards.any { it.key == k } && !hiddenInBasic(k) }
            ?: cards.firstOrNull { !hiddenInBasic(it.key) }?.key
        val pickedGroup = picked?.let { groupOf(it) }
        pickedGroupNow = pickedGroup
        for (c in cards) {
            if (q.isEmpty() && basicMode) {
                // Basic: only the everyday rows, each part shown open.
                val whole = c.key in BASIC_CARDS
                var any = whole
                for (i in 0 until c.body.childCount) {
                    val v = c.body.getChildAt(i); val keep = whole || v in basicViews
                    v.visibility = if (keep) View.VISIBLE else View.GONE; any = any || keep
                }
                if (hiddenInBasic(c.key)) any = false
                c.view.visibility = if (any && (!wideMode || groupOf(c.key) == pickedGroup)) View.VISIBLE else View.GONE
                c.body.visibility = View.VISIBLE; c.summary.visibility = View.GONE
                if (!wideMode) c.head.text = "▾  " + c.title
            } else if (q.isEmpty()) {
                for (i in 0 until c.body.childCount) c.body.getChildAt(i).visibility = View.VISIBLE
                c.view.visibility = if (!wideMode || groupOf(c.key) == pickedGroup) View.VISIBLE else View.GONE
                if (!wideMode) {
                    c.body.visibility = if (c.open) View.VISIBLE else View.GONE
                    c.summary.visibility = if (!c.open && c.summary.text.isNotEmpty()) View.VISIBLE else View.GONE
                }
            } else {
                val all = matches(c.title, q)
                var any = all
                for (i in 0 until c.body.childCount) {
                    val v = c.body.getChildAt(i)
                    val hit = all || matches(textOf(v), q)
                    v.visibility = if (hit) View.VISIBLE else View.GONE
                    any = any || hit
                }
                c.view.visibility = if (any) View.VISIBLE else View.GONE
                c.body.visibility = View.VISIBLE; c.summary.visibility = View.GONE
            }
        }
        for ((k, b) in listButtons) { styled(b, picked = q.isEmpty() && k == pickedGroup); b.visibility = if (hiddenInBasic(k)) View.GONE else View.VISIBLE }
        // Only the open category shows its parts; the part on screen is marked.
        for ((k, b) in subButtons) {
            b.visibility = if (q.isEmpty() && groupOf(k) == pickedGroup) View.VISIBLE else View.GONE
            styled(b, picked = k == picked, size = 13f)
        }
        if (groupsReady) {
            // While searching, every group with a match shows open; otherwise only the open one.
            for (g in groups.values) g.body.visibility = if (q.isNotEmpty() || g.name == openGroup) View.VISIBLE else View.GONE
            paintGroups()
        }
        updateFloat()
    }

    private fun textOf(v: View): String = when (v) {
        is EditText -> "${v.text} ${v.hint ?: ""}"
        is TextView -> v.text.toString()
        is ViewGroup -> (0 until v.childCount).joinToString(" ") { textOf(v.getChildAt(it)) }
        else -> ""
    }

    /** Every word of the search must be in the text, or one of the everyday words that mean it. */
    private fun matches(text: String, q: List<String>): Boolean {
        val t = text.lowercase()
        return q.all { w -> val base = w.removeSuffix("s"); t.contains(base) || SEARCH_WORDS[w]?.any { t.contains(it) } == true || SEARCH_WORDS[base]?.any { t.contains(it) } == true }
    }

    private fun text(s: String) = page.addView(TextView(this).apply {
        text = s; textSize = 15f; setPadding(0, dp(4), 0, dp(4)); setTextColor(pal.text)
    })
    private fun small(s: String) = TextView(this).apply { text = s; textSize = 13f; setTextColor(pal.muted) }
    private fun styled(b: Button, picked: Boolean = false, size: Float = 15f) = b.apply {
        isAllCaps = false; textSize = size; stateListAnimator = null
        setTextColor(if (picked) pal.softInk else pal.text)
        background = KeyLook.keyBackground(this@VaultActivity, if (picked) pal.soft else pal.surface, 0,
            edge = if (picked) pal.accent else pal.border, edgeDp = if (picked) 2 else 1)
        val p = dp(12); setPadding(p, 0, p, 0)
    }
    private fun button(s: String, onClick: () -> Unit) = page.addView(styled(Button(this)).apply {
        text = s; setOnClickListener { onClick() }
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(0, dp(3), 0, dp(3))
    })
    private fun smallButton(s: String, picked: Boolean = false, onClick: () -> Unit) = styled(Button(this), picked, 13f).apply {
        text = s; setOnClickListener { onClick() }
        // No forced width: a button is as wide as its words, so rows of them fit narrow screens.
        minWidth = 0; minimumWidth = 0; minHeight = dp(48); minimumHeight = dp(48)
        setPadding(dp(14), paddingTop, dp(14), paddingBottom)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
    }

    /** Settings v3.3: every row gets a one-line note under it that never hides (CRTV-0148 section 1). */
    private fun rowNote(label: String) {
        val n = ROW_NOTES.firstOrNull { label.startsWith(it.first) }?.second ?: return
        page.addView(small(n).apply { setPadding(0, 0, 0, dp(4)) })
    }

    private fun toggle(s: String, on: Boolean, set: (Boolean) -> Unit) { toggleRow(s, on, set); rowNote(s) }
    private fun toggleRow(s: String, on: Boolean, set: (Boolean) -> Unit) = page.addView(Switch(this).apply {
        text = s; textSize = 15f; isChecked = on; setTextColor(pal.text); minHeight = dp(52)
        val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = android.content.res.ColorStateList(st, intArrayOf(pal.accent, pal.surface))
        trackTintList = android.content.res.ColorStateList(st, intArrayOf(pal.soft, pal.border))
        setOnCheckedChangeListener { _: CompoundButton, v: Boolean -> set(v) }
    })

    /** For feel values with no "right number" (buzz, photo strength). Locked 🔒 until you tap the lock (raven575 12-10). */
    private fun slider(s: String, min: Int, max: Int, value: Int, unit: String, ticks: Boolean = false, set: (Int) -> Unit) =
        lockedSlider(s, min.toFloat(), max.toFloat(), 1f, value.toFloat(), unit) { set(Math.round(it)) }

    /** Options as buttons. The picked one is filled in the Herd accent with a ✓ and a bold edge, so it shows on every look. */
    private fun <T> choice(s: String, options: List<Pair<String, T>>, current: T, set: (T) -> Unit) {
        val group = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(group)
        group.addView(TextView(this).apply { text = s; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0) })
        // The choices wrap onto as many lines as the screen needs.
        val row = FlowRow(this)
        for ((name, v) in options) row.addView(smallButton((if (v == current) "✓ " else "") + name, picked = v == current) {
            set(v); build()
        })
        group.addView(row)
        rowNote(s)
    }

    /** For exact sizes: − value + (Creative CRTV-0119), in steps of [step]. */
    private fun stepper(s: String, min: Int, max: Int, value: Int, unit: String, step: Int, set: (Int) -> Unit) {
        var now = value
        // The name on its own line, then − value + under it, so a narrow screen never squeezes the words.
        page.addView(TextView(this).apply { text = s; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val shown = TextView(this).apply { textSize = 16f; setTextColor(pal.text); gravity = Gravity.CENTER; minWidth = dp(88) }
        fun show() { shown.text = "$now $unit".trim() }
        show()
        val minus = smallButton("−") { now = (now - step).coerceAtLeast(min); set(now); show() }.apply { minWidth = dp(64); minimumWidth = dp(64) }
        val plus = smallButton("+") { now = (now + step).coerceAtMost(max); set(now); show() }.apply { minWidth = dp(64); minimumWidth = dp(64) }
        // Locked 🔒 until the lock is tapped, so a scroll that lands on − or + changes nothing (raven575 21:46 UTC 12-10).
        var open = false
        fun look() { minus.isEnabled = open; plus.isEnabled = open; minus.alpha = if (open) 1f else 0.45f; plus.alpha = minus.alpha }
        val lock = smallButton("🔒") {}
        lock.setOnClickListener {
            open = !open; look(); lock.text = if (open) "🔓" else "🔒"
            styled(lock, picked = false, size = 13f)
            if (open) { lock.setTextColor(pal.onGood); lock.background = KeyLook.keyBackground(this, pal.good, 0, edge = pal.text, edgeDp = 2) }
        }
        look()
        row.addView(minus); row.addView(shown); row.addView(plus); row.addView(lock)
        page.addView(row)
        rowNote(s)
    }

    /** Headings in the accent colour when it reads well on the page, else in the text colour. */
    private fun HerdPalette.accentText(): Int = if (HerdTheme.contrast(accent, bg) >= 4.5) accent else text

    companion object {
        /** Built-in own designs (assets/designs): label to file. */
        val DESIGNS = listOf(
            "Wings (small screen)" to "designs/wings-small.hblayout.json",
            "Wings (big screen)" to "designs/wings-big.hblayout.json",
            "Arc reorg v73 (small screen)" to "designs/arc-reorg-v73-small.hblayout.json",
            "Arc reorg v73 (big screen)" to "designs/arc-reorg-v73-big.hblayout.json",
            "Arc Wings v1" to "designs/arc-wings-v1.hblayout.json",
        )
        private const val SET_UP = "1. Set up"
        private const val OPEN_GROUP = "openGroup"
        const val EXTRA_MODE = "settingsMode"
        /** One-line notes under rows, by the start of the row's name (CRTV-0148: "a one-line note under it that never hides"). */
        private val ROW_NOTES = listOf(
            "Layout for this screen" to "Changes the keys for this screen and the way you hold it now.",
            "I type with my" to "The hold fan opens away from this thumb.",
            "Use a different layout when sideways" to "Off: sideways uses the upright layout.",
            "Extra top row" to "Off leaves more room for the letters.",
            "Key height" to "Taller keys are easier to hit; the keyboard grows with them.",
            "Space between rows" to "More space means fewer slips onto the next row.",
            "Default pad" to "The pad 123 opens. Hold 123 to switch for one box.",
            "Pad style" to "Phone puts 1 2 3 on top; 10-key puts 7 8 9 on top.",
            "Number row" to "Where the numbers sit on the letters page.",
            "Coder keys row" to "A row of symbols for code and file paths.",
            "Show 🌐 switch" to "For phones without their own switch and hide buttons.",
            "Show the 😀 emoji tab" to "Adds the emoji tab beside the letters.",
            "Recent emoji to show" to "How many of your last emoji sit at the front.",
            "Show hold hints" to "A small mark shows what holding a key types.",
            "Show the letter above my thumb" to "A bubble shows each letter as you press it.",
            "Hold ⇧ this long" to "Or double-tap ⇧ for caps lock.",
            "Autocorrect" to "Fixes clear slips when you press space; ⌫ undoes it.",
            "Swipe typing" to "Slide across the letters to type a word.",
            "Voice language" to "The language voice typing listens for.",
            "Words appear as I talk" to "Offline: nothing leaves your phone.",
            "Live voice" to "Offline: nothing leaves your phone.",
            "Which mic" to "Also on the keyboard: hold 🎙.",
            "Move to Trash after" to "Kept takes are never moved.",
            "Empty Trash after" to "Until then, a take in Trash can be brought back.",
            "Storage limit" to "When full, the oldest untouched takes go first.",
            "Clock" to "How voice typing writes times. The example above updates as you pick.",
            "Colours" to "The keyboard's colours. Settings keeps its paper look.",
            "Shaded keys" to "A soft shade from top to bottom on each key.",
            "Colour vision" to "Swaps colours that are hard to tell apart.",
            "Key font" to "The letters on the keys.",
            "Hold lists open as a fan" to "Off shows a straight list instead.",
            "Learn new words as I type" to "Always asks before saving a word.",
            "Keep a swipe log" to "For testing. Never in private boxes.",
            "Mark laughter" to "Uses an offline sound model.",
            // Dials
            "Key buzz strength" to "0 turns the buzz off.",
            "Key roundness and shine" to "Higher is rounder and shinier.",
            "Brightness" to "How light the keyboard's colours are.",
            "Colour (hue)" to "Turns every colour round the wheel.",
            "Colour strength" to "Lower is greyer, higher is brighter.",
            "Photo strength" to "How much your photo shows behind the keys.",
            "Status animation speed" to "Higher plays the status moves slower.",
            "How easily laughs are caught" to "Higher catches quieter laughs.",
            "Aim (thumbs land short)" to "Moves each touch outward to where you meant.",
            "Move in from the edge" to "Slides the fan away from the screen's edge.",
            "Move up" to "Raises the fan off the bottom.",
            "Size" to "Bigger keys; the fan shrinks back if it won't fit.",
            "Split tilt" to "How far the two halves turn.",
            "Turn" to "Turns the fan round your thumb.",
            "Wing speed" to "How fast the wings open.",
            "Wing width" to "How far the wings reach in.",
        )
        private val QUICK_WORDS = listOf("Keyboard", "Typing", "Voice", "Look", "Privacy", "Help")
        private val GROUP_ORDER = listOf("⌨ Keyboard", "✍ Typing help", "🎙 Voice", "🎨 Look and sound", "🔒 Privacy and backup", "🧪 Help and testing")
        /** Groups with look settings: the floating preview shows while one of these is open. */
        private val PREVIEW_GROUPS = setOf("⌨ Keyboard", "🎨 Look and sound")
        /** Parts Basic shows whole (the rest show only their everyday rows). */
        private val BASIC_CARDS = setOf(SET_UP, "🎙 Voice takes", "📖 My words", "🔒 Privacy", "🧪 Test the keyboard")
        private const val PANE = "pane"
        private const val LAST_EXPORT = "lastExport"
        /** Everyday words for settings, so search finds them (Creative CRTV-0119: "bigger keys", "vibrate"). */
        private val SEARCH_WORDS = mapOf(
            "bigger" to listOf("height"), "smaller" to listOf("height"), "size" to listOf("height"), "tall" to listOf("height"),
            "taller" to listOf("height"), "vibrate" to listOf("buzz"), "vibration" to listOf("buzz"), "haptic" to listOf("buzz"),
            "sound" to listOf("buzz"), "theme" to listOf("colour", "look"), "color" to listOf("colour"), "colors" to listOf("colour"),
            "dark" to listOf("colour"), "light" to listOf("colour"), "wallpaper" to listOf("photo"), "dictionary" to listOf("my words", "spell"),
            "spelling" to listOf("spell"), "name" to listOf("spell"), "names" to listOf("spell"), "backup" to listOf("back up"),
            "export" to listOf("back up", "save"), "import" to listOf("load"), "restore" to listOf("load"), "backspace" to listOf("⌫"),
            "delete" to listOf("⌫"), "digit" to listOf("number"), "digits" to listOf("number"), "dictation" to listOf("voice"),
            "mic" to listOf("voice", "mic"), "microphone" to listOf("voice", "mic"), "talk" to listOf("voice"), "landscape" to listOf("sideways"),
            "hand" to listOf("thumb"), "one-handed" to listOf("thumb"), "freeze" to listOf("crash"), "password" to listOf("private"),
            "incognito" to listOf("private"), "gesture" to listOf("swipe"), "glide" to listOf("swipe"), "correct" to listOf("autocorrect"),
            "space" to listOf("space", "storage"), "trash" to listOf("trash"), "font" to listOf("font"), "icon" to listOf("icon"),
        )
        private const val PICK_PHOTO = 7
        private const val ASK_NOTICE = 31
        private const val SAVE_SETTINGS = 8
        private const val SAVE_SWIPES = 10
        private const val SAVE_CRASHES = 11
        private const val LOAD_SETTINGS = 9
        private const val LOAD_LAYOUT = 12
        private const val SAVE_LAYOUT = 13
        /** Used by the emulator smoke test: open with the try-it box focused so the keyboard appears. */
        const val EXTRA_FOCUS_TRY = "focusTry"
        const val EXTRA_TRY_NUMBER = "tryNumber"
        const val EXTRA_STOP_TAKE = "stopTake"
        /** Used by the emulator test: open on the keyboard test and have the robot type this sentence. */
        const val EXTRA_ROBOT = "robot"
        /** A word from the keyboard's ✏ Teach chip, filled into the "Sounds like" box. */
        const val EXTRA_TEACH = "teach"
        /** Opens this page on one card, by its heading without the "(…)" part, e.g. [TAKE_VAULT]. */
        const val EXTRA_OPEN = "open"
        const val EXTRA_EDITOR = "editor"
        const val TAKE_VAULT = "🎙 Voice takes"
        /** The music, mic and storage choices (hold 🎙 ⚙ opens here). */
        const val VOICE_SETTINGS = "🎙 Voice storage and settings"
        const val EXTRA_ROBOT_GAP = "robotGapMs"
    }
}
