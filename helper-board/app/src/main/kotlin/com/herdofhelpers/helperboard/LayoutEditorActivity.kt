package com.herdofhelpers.helperboard

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.herdofhelpers.helperboard.core.HerdPalette
import com.herdofhelpers.helperboard.core.Key
import com.herdofhelpers.helperboard.core.LabLayout
import com.herdofhelpers.helperboard.core.LayoutEdit
import com.herdofhelpers.helperboard.core.LayoutStyle

/**
 * The layout editor, full window (raven575 17:34 UTC 12-18, card "Inside Helper Board"). Part 1: the keyboard at its
 * real size for this screen, tap a key or a row and change its size, padding, height, turn and shape on dials;
 * hold a key 2 s to lock it; drag an unlocked key and the rest make room; ↶ undo; 💾 saves it as this screen's own
 * layout (the same layout file Settings opens and shares). Parts 2 (what a key does, its hold options and their
 * order) and 3 (the hold fan's look) come next.
 */
class LayoutEditorActivity : Activity(), EditorBoard.Host {
    private lateinit var prefs: Prefs
    private lateinit var pal: HerdPalette
    private lateinit var board: EditorBoard
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var undoButton: Button
    private lateinit var pickers: LinearLayout
    private var big = false
    private var lay: LabLayout = LabLayout("My layout", emptyList(), emptyList())
    private var saved = ""
    /** ↶ steps: an older layout, or a fan's older shape ([FanStep]). */
    private val undo = ArrayDeque<Any>()
    private data class FanStep(val key: String?, val prev: String?)
    private var lastGroup = ""
    private var lastAt = 0L
    private var picked: Pair<Int, Int>? = null
    /** Fan mode (raven575 00:47 UTC 12-19): the key whose hold fan is shown and changed, which ring, and whether the
     *  change is for this key only or every key. */
    private var fanFor: Pair<Int, Int>? = null
    private var fanAll = false
    private var fanRing = 0
    private lateinit var fanView: CompassView
    private lateinit var fanRoom: View
    private lateinit var world: android.widget.FrameLayout
    private lateinit var boardFrame: android.widget.FrameLayout
    private lateinit var sv: ScrollView
    /** Fan studio: the dials sheet is open; Try mode (hold and slide on the picture to test). */
    private var dialsOpen = false
    private var tryMode = false
    /** A picture of the top strip (suggestions + 🎙) at its set height, 🎙 size and side. */
    private lateinit var strip: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pal = KeyLook.palette(this, prefs)
        big = prefs.screenName.startsWith("big")
        // Designs saved before the "My designs" list existed are kept in it now, so a later replace can't lose them.
        for (b in listOf(false, true)) prefs.labFor(b).takeIf { it.isNotBlank() && LabLayout.parse(it).isSuccess }?.let { code ->
            if (prefs.myDesigns().none { it.code.trim() == code.trim() }) prefs.addMyDesign(b, code)
        }
        lay = startLayout()
        saved = LayoutEdit.toJson(lay)

        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pal.bg) }
        // Top bar: ✕ close, ↶ undo, 💾 save.
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(4), dp(6), dp(4)) }
        bar.addView(button("✕ Close") { close() })
        bar.addView(TextView(this).apply { text = "Layout editor"; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.text); gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        undoButton = button("↶ Undo") { undoOnce() }
        bar.addView(undoButton)
        bar.addView(button("💾 Save", picked = true) { save() })
        outer.addView(bar)
        status = TextView(this).apply { textSize = 13f; setTextColor(pal.muted); setPadding(dp(10), 0, dp(10), dp(4)) }
        outer.addView(status)
        // The two drop-downs (raven575 21:42 UTC 12-18): which keyboard (Standard or Wings), then its shape on top.
        pickers = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), dp(4)) }
        outer.addView(pickers)
        board = EditorBoard(this, pal, this)
        strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), dp(2), dp(6), dp(2)); setBackgroundColor(pal.sunk) }
        outer.addView(strip)
        // The board, with room above it for the fan picture in fan mode, and the fan drawn over both.
        val boardFrame = android.widget.FrameLayout(this)
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fanRoom = View(this).apply { visibility = View.GONE }
        stack.addView(fanRoom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)))
        stack.addView(board, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // "world" holds the keyboard picture and the fan, so pinching empty space zooms both together.
        world = android.widget.FrameLayout(this).apply { pivotX = 0f; pivotY = 0f }
        world.addView(stack, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        fanView = CompassView(this).apply { visibility = View.INVISIBLE }
        world.addView(fanView, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        boardFrame.addView(world, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        boardFrame.clipChildren = true
        fanView.setOnTouchListener { _, e -> fanTouch(e) }
        this.boardFrame = boardFrame
        outer.addView(boardFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(6), dp(10), dp(16)) }
        sv = ScrollView(this).apply { addView(panel) }
        outer.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (android.os.Build.VERSION.SDK_INT >= 30) outer.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            v.setPadding(i.left, i.top, i.right, i.bottom); insets
        }
        setContentView(outer)
        fanView.pinned = true
        // A new size (folding or unfolding the phone, the dials sheet) redraws the fan on its key.
        fanView.addOnLayoutChangeListener { _, l, t, rr, b, ol, ot, orr, ob -> if (fanFor != null && (rr - l != orr - ol || b - t != ob - ot)) drawFan() }
        board.addOnLayoutChangeListener { _, _, t, _, _, _, ot, _, _ -> if (fanFor != null && t != ot) drawFan() }
        // The emulator test opens the fan studio straight away (on the first letter key), dials open or shut.
        if (intent.getBooleanExtra("fanStudio", false)) {
            lay.rows.withIndex().firstNotNullOfOrNull { (r, row) -> row.indexOfFirst { it.kind == com.herdofhelpers.helperboard.core.KeyKind.CHAR }.takeIf { it >= 0 }?.let { r to it } }?.let {
                picked = it; fanFor = it; dialsOpen = intent.getBooleanExtra("dials", false)
            }
        }
        show()
        if (fanFor != null) sv.postDelayed({
            android.util.Log.i("HBTEST", "studio dials=$dialsOpen sv=${sv.visibility} svH=${sv.height} panel=${panel.childCount} frameH=${boardFrame.height} fan=${fanView.width}x${fanView.height}")
        }, 1500)
    }

    /** This screen's own layout if it has one, else raven575's built-in design for this screen size. */
    private fun startLayout(): LabLayout {
        prefs.labFor(big).takeIf { it.isNotBlank() }?.let { LabLayout.parse(it).getOrNull() }?.let { return it }
        return design(baseFile(wings = true)) ?: LabLayout("My layout", listOf(listOf(Key("space", " ", 4f, com.herdofhelpers.helperboard.core.KeyKind.SPACE))), listOf(48))
    }

    /** raven575's two starting keyboards for this screen size: Standard (the v73 art layout) or Wings (12-18 shot). */
    private fun baseFile(wings: Boolean) = when {
        wings -> if (big) "designs/wings-big.hblayout.json" else "designs/wings-small.hblayout.json"
        else -> if (big) "designs/arc-reorg-v73-big.hblayout.json" else "designs/arc-reorg-v73-small.hblayout.json"
    }

    private fun isWings(l: LabLayout) = l.rows.flatten().any { it.kind == com.herdofhelpers.helperboard.core.KeyKind.WING_NUM || it.kind == com.herdofhelpers.helperboard.core.KeyKind.WING_NAV }

    private fun shapeName(st: LayoutStyle?) = when (st) {
        null -> "Follow Settings"; LayoutStyle.COMPACT -> "Plain"; LayoutStyle.ARC -> "Arc"; LayoutStyle.SPLIT -> "Split"; else -> st.label
    }

    private fun showPickers() {
        pickers.removeAllViews()
        if (fanFor != null) {
            // Fan studio tools (raven575 05:52 UTC 12-19): the dials are a sheet that opens and closes.
            pickers.addView(button(if (dialsOpen) "🎛 Hide dials ▴" else "🎛 Dials ▾", picked = dialsOpen) { dialsOpen = !dialsOpen; show() })
            pickers.addView(button("🧪 Try", picked = tryMode) { tryMode = !tryMode; show() })
            pickers.addView(button("↺ Reset") { fanFor?.let { (r, i) -> rememberFan(r, i); prefs.setFanShape(fanPrefKey(r, i), null); fanRing = 0; show() } })
            pickers.addView(button("⟲ Fit") { world.scaleX = 1f; world.scaleY = 1f; world.translationX = 0f; world.translationY = 0f })
            pickers.addView(button("✓ Done") { fanFor = null; tryMode = false; show() })
            return
        }
        val wings = isWings(lay)
        pickers.addView(button("⌨ Keyboard: ${if (wings) "Wings" else "Standard"} ▾") {}.also { b ->
            b.setOnClickListener {
                val m = android.widget.PopupMenu(this, b)
                m.menu.add(0, 0, 0, "Standard"); m.menu.add(0, 1, 1, "Wings")
                m.setOnMenuItemClickListener { item ->
                    // The other keyboard, keeping the shape picked now (Arc or Split goes onto either one).
                    design(baseFile(item.itemId == 1))?.let { load(it.copy(style = lay.style, bendDp = lay.bendDp, tiltDeg = lay.tiltDeg)) }; true
                }
                m.show()
            }
        })
        pickers.addView(button("◠ Shape: ${shapeName(lay.style)} ▾") {}.also { b ->
            b.setOnClickListener {
                val m = android.widget.PopupMenu(this, b)
                val all = listOf(LayoutStyle.COMPACT, LayoutStyle.ARC, LayoutStyle.SPLIT, null)
                all.forEachIndexed { i, st -> m.menu.add(0, i, i, shapeName(st)) }
                m.setOnMenuItemClickListener { item ->
                    val st = all[item.itemId]
                    // Arc picked with no bend set yet gets the standard bend, so the curve shows.
                    change(lay.copy(style = st, bendDp = if (st == LayoutStyle.ARC && lay.bendDp == 0) LabLayout.BEND else lay.bendDp), "style", rebuild = true); true
                }
                m.show()
            }
        })
    }

    private fun design(file: String) = runCatching { assets.open(file).bufferedReader().use { it.readText() } }.getOrNull()
        ?.let { LabLayout.parse(it).getOrNull() }

    // ---- Changes and undo ----

    /** Uses [next] as the layout. Turning one dial is one step of ↶, not one per click of the dial. */
    private fun change(next: LabLayout, group: String, rebuild: Boolean = false) {
        if (next == lay) return
        val now = SystemClock.uptimeMillis()
        if (group != lastGroup || now - lastAt > 1500) { undo.addLast(lay); if (undo.size > 60) undo.removeFirst() }
        lastGroup = group; lastAt = now
        lay = next
        if (rebuild) show() else {
            board.arcDp = if ((lay.style ?: prefs.layoutStyle) == LayoutStyle.ARC) lay.bendDp else 0
            board.lay = lay; showStatus()
        }
    }

    private fun undoOnce() {
        val prev = undo.removeLastOrNull() ?: return
        lastGroup = ""
        if (prev is FanStep) { prefs.setFanShapeRaw(prev.key, prev.prev); show(); return }
        lay = prev as LabLayout
        if (picked?.let { (r, i) -> r >= lay.rows.size || (i >= 0 && i >= lay.rows[r].size) } == true) picked = null
        show()
    }

    private fun save() {
        val code = LayoutEdit.toJson(lay)
        // Read it back first, so a layout the keyboard can't use is never saved.
        LabLayout.parse(code).onFailure { Toast.makeText(this, "Not saved: ${it.message}", Toast.LENGTH_LONG).show(); return }
        prefs.setLabFor(big, code)
        prefs.addMyDesign(big, code)
        saved = code
        Toast.makeText(this, "Saved for the ${if (big) "big" else "small"} screen, and kept in 🗂️ My designs", Toast.LENGTH_SHORT).show()
        showStatus()
    }

    private fun close() {
        if (LayoutEdit.toJson(lay) == saved) { finish(); return }
        AlertDialog.Builder(this).setTitle("Save your changes?")
            .setPositiveButton("Save") { _, _ -> save(); finish() }
            .setNegativeButton("Leave without saving") { _, _ -> finish() }
            .setNeutralButton("Keep editing", null).show()
    }

    @Deprecated("Back closes the editor the same way ✕ does")
    override fun onBackPressed() = close()

    // ---- The board tells us ----

    override fun pickKey(r: Int, i: Int) { picked = r to i; if (fanFor != null) { fanFor = r to i; fanRing = 0 }; show() }
    override fun pickRow(r: Int) { picked = r to -1; fanFor = null; show() }
    override fun pickNone() { picked = null; fanFor = null; show() }
    override fun toggleLock(r: Int, i: Int) {
        picked = r to i
        change(LayoutEdit.toggleLock(lay, r, i), "lock", rebuild = true)
        Toast.makeText(this, if (lay.rows[r][i].locked) "🔒 Locked in place" else "🔓 Unlocked", Toast.LENGTH_SHORT).show()
    }
    override fun moveKey(fromRow: Int, fromIndex: Int, toRow: Int, toIndex: Int) {
        val next = LayoutEdit.move(lay, fromRow, fromIndex, toRow, toIndex)
        if (next == lay) {
            if (lay.rows[fromRow].size <= 1 && fromRow != toRow) Toast.makeText(this, "A row keeps at least one key", Toast.LENGTH_SHORT).show()
            return
        }
        val k = lay.rows[fromRow][fromIndex]
        val at = (if (fromRow == toRow && fromIndex < toIndex) toIndex - 1 else toIndex).coerceIn(0, next.rows[toRow].lastIndex)
        picked = toRow to next.rows[toRow].indexOfFirst { it.label == k.label && it.kind == k.kind }.takeIf { it >= 0 }.let { it ?: at }
        change(next, "move", rebuild = true)
    }
    override fun lockedTouched() { Toast.makeText(this, "🔒 That key is locked. Hold it 2 seconds to unlock it.", Toast.LENGTH_SHORT).show() }

    // ---- Drawing the page ----

    private fun show() {
        showPickers()
        drawStrip()
        board.arcDp = if ((lay.style ?: prefs.layoutStyle) == LayoutStyle.ARC) lay.bendDp else 0
        board.lay = lay
        board.picked = picked
        showStatus()
        panel.removeAllViews()
        val p = picked
        val studio = fanFor != null
        (boardFrame.layoutParams as LinearLayout.LayoutParams).apply { height = if (studio) 0 else ViewGroup.LayoutParams.WRAP_CONTENT; weight = if (studio) 1f else 0f }
        (fanRoom.layoutParams as LinearLayout.LayoutParams).apply { height = if (studio) 0 else dp(150); weight = if (studio) 1f else 0f }
        (sv.layoutParams as LinearLayout.LayoutParams).apply { height = if (studio) (resources.displayMetrics.heightPixels * 0.38f).toInt() else 0; weight = if (studio) 0f else 1f }
        sv.visibility = if (!studio || dialsOpen) View.VISIBLE else View.GONE
        strip.visibility = if (studio) View.GONE else View.VISIBLE
        if (!studio) { world.scaleX = 1f; world.scaleY = 1f; world.translationX = 0f; world.translationY = 0f }
        boardFrame.requestLayout()
        drawFan()
        when {
            fanFor != null -> fanPanel(fanFor!!.first, fanFor!!.second)
            p == null -> layoutPanel()
            p.second < 0 -> rowPanel(p.first)
            else -> keyPanel(p.first, p.second)
        }
    }

    private fun showStatus() {
        undoButton.isEnabled = undo.isNotEmpty(); undoButton.alpha = if (undo.isEmpty()) 0.45f else 1f
        val unsaved = LayoutEdit.toJson(lay) != saved
        status.text = "\"${lay.name}\" for the ${if (big) "big" else "small"} screen" + (if (unsaved) " · not saved yet" else " · saved") +
            if (fanFor != null) (if (tryMode) "\n🧪 Slide from the key across the fan to try it." else
                "\nTap a ring · drag its edge in or out · twist 2 fingers to turn it · pinch it to spread · long-press a choice to change it · drag a choice onto another to swap · double-tap a ring for Auto · pinch empty space to zoom.")
            else "\nTap a key, or ≡ for a whole row. Hold a key 2 s to lock it. Drag an unlocked key to move it."
    }

    private fun heading(s: String) = panel.addView(TextView(this).apply { text = s; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.text); setPadding(0, dp(6), 0, dp(2)) })
    private fun note(s: String) = panel.addView(TextView(this).apply { text = s; textSize = 13f; setTextColor(pal.muted); setPadding(0, dp(2), 0, dp(4)) })

    private fun dialNote() = note("Dials: hold the middle a moment to unlock one, then turn the outer ring for big moves and the inner ring for fine ones. Hold the middle again to lock it.")

    /** Loads [next], asking first when there are changes that aren't saved (raven575 19:58 UTC 12-18). */
    private fun load(next: LabLayout) {
        fun go() { picked = null; change(next, "design", rebuild = true) }
        if (LayoutEdit.toJson(lay) == saved) { go(); return }
        AlertDialog.Builder(this).setTitle("You have changes that aren't saved")
            .setMessage("Save \"${lay.name}\" first? If you don't, ↶ Undo still brings it back while the editor is open.")
            .setPositiveButton("Save, then open") { _, _ -> save(); go() }
            .setNegativeButton("Open without saving") { _, _ -> go() }
            .setNeutralButton("Cancel", null).show()
    }

    private fun rename() {
        val box = android.widget.EditText(this).apply { setText(lay.name); setSelectAllOnFocus(true) }
        AlertDialog.Builder(this).setTitle("Name this design").setView(box)
            .setPositiveButton("Use") { _, _ -> box.text.toString().trim().take(40).takeIf { it.isNotEmpty() }?.let { change(lay.copy(name = it), "name", rebuild = true) } }
            .setNegativeButton("Cancel", null).show()
    }

    private fun drawStrip() {
        strip.removeAllViews()
        val h = dp(prefs.stripHeightDp)
        val words = TextView(this).apply { text = "suggestions · words · notes"; textSize = 13f; setTextColor(pal.muted); gravity = Gravity.CENTER_VERTICAL }
        val micOnBoard = lay.rows.flatten().any { it.kind == com.herdofhelpers.helperboard.core.KeyKind.MIC }
        val mic = TextView(this).apply {
            text = "🎙"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(pal.onAccent)
            background = KeyLook.keyBackground(this@LayoutEditorActivity, pal.accent, 0)
        }
        val micLp = LinearLayout.LayoutParams(dp(prefs.stripMicWidthDp), h).apply { setMargins(dp(2), 0, dp(2), 0) }
        strip.addView(words, LinearLayout.LayoutParams(0, h, 1f))
        if (!micOnBoard) { if (prefs.stripMicLeft) strip.addView(mic, 0, micLp) else strip.addView(mic, micLp) }
    }

    private fun stripPanel() {
        heading("Top strip (suggestions and 🎙)")
        val micOnBoard = lay.rows.flatten().any { it.kind == com.herdofhelpers.helperboard.core.KeyKind.MIC }
        note(if (micOnBoard) "This layout has a 🎙 key on the keyboard, so the strip has none. To have it in the strip again, remove that key." else
            "The 🎙 sits in the strip. To put it on the keyboard instead, tap a key, then + Add a key, and pick 🎙 Mic for what it does.")
        val g = DialGrid(this); panel.addView(g)
        dial(g, "Strip height", 24f, 60f, 1f, prefs.stripHeightDp.toFloat(), "dp") { v -> prefs.stripHeightDp = Math.round(v); drawStrip() }
        if (!micOnBoard) dial(g, "🎙 width", 40f, 140f, 1f, prefs.stripMicWidthDp.toFloat(), "dp") { v -> prefs.stripMicWidthDp = Math.round(v); drawStrip() }
        if (!micOnBoard) panel.addView(FlowRow(this).apply {
            addView(chip("🎙 at the left end", prefs.stripMicLeft) { prefs.stripMicLeft = true; show() })
            addView(chip("🎙 at the right end", !prefs.stripMicLeft) { prefs.stripMicLeft = false; show() })
        })
        note("These are kept as you change them (not part of Save) and the keyboard uses them next time it opens.")
    }

    private fun layoutPanel() {
        stripPanel()
        heading("Whole keyboard")
        panel.addView(FlowRow(this).apply { addView(chip("✏️ Name: ${lay.name}") { rename() }) })
        note("Nothing picked. Tap a key or a row's ≡ to change it.")
        note("Pick Standard or Wings, then Plain, Arc or Split, from the two drop-downs at the top. Arc's curve shows here as you change it. Split's two halves show on the keyboard itself.")
        if ((lay.style ?: prefs.layoutStyle) == LayoutStyle.ARC) {
            dialNote()
            val g = DialGrid(this); panel.addView(g)
            dial(g, "Arc bend", 0f, 40f, 1f, lay.bendDp.toFloat(), "dp") { v -> change(lay.copy(bendDp = Math.round(v)), "bend") }
        }
        if ((lay.style ?: prefs.layoutStyle) == LayoutStyle.SPLIT) {
            dialNote()
            val g = DialGrid(this); panel.addView(g)
            dial(g, "Split tilt", 0f, 15f, 1f, lay.tiltDeg, "°") { v -> change(lay.copy(tiltDeg = v), "tilt") }
        }
        val mine = prefs.myDesigns()
        panel.addView(TextView(this).apply { text = "🗂️ My designs (every save is kept here)"; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(10), 0, 0) })
        if (mine.isEmpty()) note("Nothing saved yet. 💾 Save adds the design here.")
        else note("Tap one to open it. Hold one to remove it from the list.")
        val fmt = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
        panel.addView(FlowRow(this).apply {
            for (dsg in mine) {
                val l = LabLayout.parse(dsg.code).getOrNull() ?: continue
                addView(chip("🗂️ ${l.name} · ${fmt.format(java.util.Date(dsg.at))} · ${if (dsg.big) "big" else "small"} screen") { load(l) }.apply {
                    setOnLongClickListener {
                        AlertDialog.Builder(this@LayoutEditorActivity).setTitle("Remove \"${l.name}\" from My designs?")
                            .setMessage("Saved ${fmt.format(java.util.Date(dsg.at))}. This can't be undone.")
                            .setPositiveButton("Remove") { _, _ -> prefs.removeMyDesign(dsg.key); show() }
                            .setNegativeButton("Keep it", null).show()
                        true
                    }
                })
            }
        })
        panel.addView(TextView(this).apply { text = "Start from a built-in design"; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(10), 0, 0) })
        panel.addView(FlowRow(this).apply {
            for ((label, file) in VaultActivity.DESIGNS) addView(chip("⭐ $label") { design(file)?.let { load(it) } })
        })
        note("↶ Undo brings back the layout you had before.")
    }

    private fun rowPanel(r: Int) {
        val keys = lay.rows[r]
        val free = keys.filter { !it.locked }
        heading("Row ${r + 1} · ${keys.size} keys" + if (free.size < keys.size) " (${keys.size - free.size} locked 🔒, left as they are)" else "")
        dialNote()
        val g = DialGrid(this); panel.addView(g)
        dial(g, "Row height", 28f, 80f, 1f, lay.heightsDp[r].toFloat(), "dp") { v -> change(LayoutEdit.rowHeight(lay, r, Math.round(v)), "rowh$r") }
        if (free.isNotEmpty()) {
            val avgW = free.map { it.weight }.average().toFloat()
            dial(g, "Every key's width", LayoutEdit.MIN_W, LayoutEdit.MAX_W, 0.05f, avgW, "keys") { v ->
                change(LayoutEdit.editRow(lay, r) { it.copy(weight = v) }, "roww$r")
            }
            val avgG = free.map { it.gap }.average().toFloat()
            dial(g, "Space before each key", 0f, 1.5f, 0.05f, avgG, "keys") { v ->
                change(LayoutEdit.editRow(lay, r) { it.copy(gap = v) }, "rowg$r")
            }
        }
        panel.addView(FlowRow(this).apply {
            addView(chip("↔ Same width for all") {
                val w = free.map { it.weight }.average().toFloat()
                change(LayoutEdit.editRow(lay, r) { it.copy(weight = w) }, "roweven$r", rebuild = true)
            })
            addView(chip("✕ No space between") { change(LayoutEdit.editRow(lay, r) { it.copy(gap = 0f) }, "rownogap$r", rebuild = true) })
            addView(chip("+ Add a key at the end") { addKeyAt(r, lay.rows[r].size) })
        })
    }

    // ---- Adding keys and what a key does (raven575 03:20 UTC 12-19) ----

    private fun addKeyAt(r: Int, at: Int) {
        val next = LayoutEdit.addKey(lay, r, at, Key("?", "?", 1f, com.herdofhelpers.helperboard.core.KeyKind.CHAR))
            ?: return Unit.also { Toast.makeText(this, "That row is full (20 keys).", Toast.LENGTH_SHORT).show() }
        picked = r to at.coerceAtMost(next.rows[r].lastIndex); fanFor = null
        change(next, "add", rebuild = true)
        Toast.makeText(this, "Added a ? key. Pick what it does below.", Toast.LENGTH_SHORT).show()
    }

    private fun removeKeyAt(r: Int, i: Int) {
        val (next, why) = LayoutEdit.removeKey(lay, r, i)
        if (next == null) { Toast.makeText(this, why, Toast.LENGTH_LONG).show(); return }
        picked = null; fanFor = null
        change(next, "remove", rebuild = true)
    }

    /** Every thing a key can do, with the label it gets when picked. */
    private val KINDS = listOf(
        "Types text" to com.herdofhelpers.helperboard.core.KeyKind.CHAR, "🎙 Mic" to com.herdofhelpers.helperboard.core.KeyKind.MIC,
        "⌫ Delete" to com.herdofhelpers.helperboard.core.KeyKind.BACKSPACE, "⏎ Enter" to com.herdofhelpers.helperboard.core.KeyKind.ENTER,
        "space" to com.herdofhelpers.helperboard.core.KeyKind.SPACE, "⇧ Shift" to com.herdofhelpers.helperboard.core.KeyKind.SHIFT,
        "⇪ Caps lock" to com.herdofhelpers.helperboard.core.KeyKind.CAPS_LOCK, "⇥ Tab" to com.herdofhelpers.helperboard.core.KeyKind.TAB,
        "↶ Undo" to com.herdofhelpers.helperboard.core.KeyKind.UNDO, "↷ Redo" to com.herdofhelpers.helperboard.core.KeyKind.REDO,
        "◀ Left" to com.herdofhelpers.helperboard.core.KeyKind.LEFT, "▶ Right" to com.herdofhelpers.helperboard.core.KeyKind.RIGHT,
        "▲ Up" to com.herdofhelpers.helperboard.core.KeyKind.UP, "▼ Down" to com.herdofhelpers.helperboard.core.KeyKind.DOWN,
        "123 Numbers" to com.herdofhelpers.helperboard.core.KeyKind.MODE_NUMBERS, "#+= Symbols" to com.herdofhelpers.helperboard.core.KeyKind.MODE_SYMBOLS,
        "ABC Letters" to com.herdofhelpers.helperboard.core.KeyKind.MODE_ABC, "😀 Emoji" to com.herdofhelpers.helperboard.core.KeyKind.MODE_EMOJI,
        "🎧 Takes" to com.herdofhelpers.helperboard.core.KeyKind.MODE_TAKES, "✦ List key" to com.herdofhelpers.helperboard.core.KeyKind.MULTI,
        "⚙ Settings" to com.herdofhelpers.helperboard.core.KeyKind.SETTINGS,
        "◆ Number wing" to com.herdofhelpers.helperboard.core.KeyKind.WING_NUM, "◇ Arrow wing" to com.herdofhelpers.helperboard.core.KeyKind.WING_NAV,
    )

    private fun ask(title: String, now: String, use: (String) -> Unit) {
        val box = android.widget.EditText(this).apply { setText(now); setSelectAllOnFocus(true) }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("Use") { _, _ -> use(box.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun doesPanel(r: Int, i: Int) {
        val k = lay.rows[r][i]
        fun key(group: String, f: (Key) -> Key) = change(LayoutEdit.editKey(lay, r, i, f), "$group$r.$i", rebuild = true)
        panel.addView(TextView(this).apply { text = "What it does"; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0) })
        panel.addView(FlowRow(this).apply {
            for ((n, kind) in KINDS) addView(chip(n, k.kind == kind) {
                val label = if (kind == com.herdofhelpers.helperboard.core.KeyKind.CHAR) (k.output.takeIf { it.isNotBlank() && k.kind == kind } ?: "?") else n.substringBefore(' ')
                key("kind") { it.copy(kind = kind, label = label, output = if (kind == com.herdofhelpers.helperboard.core.KeyKind.CHAR) label else it.output,
                    items = if (kind == com.herdofhelpers.helperboard.core.KeyKind.MULTI) (it.items ?: listOf("@", ".com")) else it.items) }
            })
        })
        panel.addView(FlowRow(this).apply {
            addView(chip("✏️ Shows: ${k.label}") { ask("What the key shows (up to 12 letters)", k.label) { t -> t.take(12).takeIf { it.isNotEmpty() }?.let { v -> key("label") { it.copy(label = v) } } } })
            if (k.kind == com.herdofhelpers.helperboard.core.KeyKind.CHAR) addView(chip("✏️ Types: ${k.output}") {
                ask("What a tap types (up to 24 letters)", k.output) { t -> t.take(24).takeIf { it.isNotEmpty() }?.let { v -> key("out") { it.copy(output = v) } } }
            })
        })
        note("Its hold choices (the fan) and their order are in 🪭 Change this key's hold fan.")
        panel.addView(FlowRow(this).apply {
            addView(chip("+ Add a key after this") { addKeyAt(r, i + 1) })
            addView(chip("+ Add a key before this") { addKeyAt(r, i) })
            addView(chip("🗑 Remove this key") { removeKeyAt(r, i) })
        })
    }

    private fun keyPanel(r: Int, i: Int) {
        val k = lay.rows[r][i]
        heading("Key \"${k.label.lineSequence().first()}\" · row ${r + 1}, key ${i + 1}")
        panel.addView(FlowRow(this).apply {
            addView(chip("🪭 Change this key's hold fan (full screen)") { fanFor = r to i; fanRing = 0; fanAll = false; dialsOpen = false; tryMode = false; show() })
        })
        if (!k.locked) doesPanel(r, i)
        if (k.locked) {
            note("🔒 Locked in place. Hold it on the keyboard above for 2 seconds to unlock it, then you can change and move it.")
            return
        }
        note("Drag it on the keyboard above to move it. Hold it 2 seconds to lock it.")
        dialNote()
        val g = DialGrid(this); panel.addView(g)
        fun key(group: String, f: (Key) -> Key) = change(LayoutEdit.editKey(lay, r, i, f), "$group$r.$i")
        dial(g, "Width", LayoutEdit.MIN_W, LayoutEdit.MAX_W, 0.05f, k.weight, "keys") { v -> key("w") { it.copy(weight = v) } }
        dial(g, "Space before it", 0f, 3f, 0.05f, k.gap, "keys") { v -> key("g") { it.copy(gap = v) } }
        dial(g, "Height", 1f, 3f, 0.1f, k.tall, "rows") { v -> key("s") { it.copy(tall = v) } }
        dial(g, "Turn", -45f, 45f, 1f, k.turn, "°") { v -> key("t") { it.copy(turn = v) } }
        dial(g, "Nudge across", -2f, 2f, 0.05f, k.dx, "keys") { v -> key("x") { it.copy(dx = v) } }
        dial(g, "Nudge down", -2f, 2f, 0.05f, k.dy, "rows") { v -> key("y") { it.copy(dy = v) } }
        panel.addView(TextView(this).apply { text = "Shape"; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0) })
        val shapes = listOf<Pair<String, String?>>("▭ Plain" to null, "▙ Cut top left" to "tl", "▟ Cut top right" to "tr", "▛ Cut bottom left" to "bl", "▜ Cut bottom right" to "br")
        panel.addView(FlowRow(this).apply {
            for ((n, c) in shapes) addView(chip(n, k.notchAt == c) {
                key("n") { it.copy(notchAt = c, notchW = if (c == null) 0f else it.notchW.takeIf { w -> w > 0f } ?: (it.weight / 2), tall = if (c != null && it.tall < 2f) 2f else it.tall) }
                show()
            })
        })
        if (k.notchAt != null) {
            note("An L-shaped key needs to be at least 2 rows tall. The cut is the corner taken away.")
            val g2 = DialGrid(this); panel.addView(g2)
            dial(g2, "Cut width", 0f, 5f, 0.05f, k.notchW, "keys") { v -> key("nw") { it.copy(notchW = v) } }
            dial(g2, "Cut depth (0 = one row)", 0f, 3f, 0.05f, k.notchH, "rows") { v -> key("nh") { it.copy(notchH = v) } }
        }
        panel.addView(FlowRow(this).apply {
            addView(chip("↺ Reset this key's size and place") {
                key("reset") { it.copy(weight = 1f, gap = 0f, tall = 1f, turn = 0f, dx = 0f, dy = 0f, notchAt = null, notchW = 0f, notchH = 0f) }
                show()
            })
        })
    }

    // ---- The hold fan (raven575 00:47 UTC 12-19) ----

    private fun fanKeyName(r: Int, i: Int) = lay.rows[r][i].label.lowercase()
    private fun fanShapeNow(r: Int, i: Int) = if (fanAll) prefs.fanShape() else prefs.fanShape(fanKeyName(r, i))

    /** Draws the picked key's fan, still, over the keyboard, with the ring being changed outlined. */
    private fun drawFan() {
        val f = fanFor
        if (f == null || f.first >= lay.rows.size || f.second >= lay.rows[f.first].size) {
            fanFor = null; fanRoom.visibility = View.GONE; fanView.hide(); return
        }
        fanRoom.visibility = View.VISIBLE
        fanView.post {
            val (r, i) = fanFor ?: return@post
            val spot = board.keySpot(r, i) ?: return@post
            val k = lay.rows[r][i]
            val shape = fanShapeNow(r, i)
            // Its real choices, then ◦ for the empty places, so every place in every ring shows.
            val real = k.items ?: com.herdofhelpers.helperboard.core.Alternates.forKey(k.label, hold = k.hold)
            val opts = (real + List((shape.total - real.size).coerceAtLeast(0)) { "◦" }).take(shape.total)
            fanView.look = CompassView.Look(prefs.fanDim / 100f, 1, 1, prefs.fanRestPct / 100f, prefs.fanGlow)
            fanView.shape = shape; fanView.markRing = fanRing.coerceAtMost(shape.rings.lastIndex)
            val textPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, prefs.fanTextSp.toFloat(), resources.displayMetrics)
            fanView.show(opts, spot.third, spot.first, spot.second + board.top, pal,
                mapOf(0 to dp(prefs.fanDefaultPushDp).toFloat()), textPx, hand = prefs.thumbHand)
        }
    }

    private fun fanPanel(r: Int, i: Int) {
        val name = lay.rows[r][i].label.lineSequence().first()
        heading("🪭 Hold fan · key \"$name\"")
        note("The fan above is what holding this key opens. Tap a ring of it (or a chip below) to change that ring. Tap another key to see its fan. Changes are kept as you go and the keyboard uses them at once.")
        panel.addView(FlowRow(this).apply {
            addView(chip("This key only", !fanAll) { fanAll = false; show() })
            addView(chip("Every key", fanAll) { fanAll = true; show() })
        })
        val fk = lay.rows[r][i]
        if (fk.kind == com.herdofhelpers.helperboard.core.KeyKind.CHAR || fk.kind == com.herdofhelpers.helperboard.core.KeyKind.MULTI) {
            val list = fk.items ?: com.herdofhelpers.helperboard.core.Alternates.forKey(fk.label, hold = fk.hold)
            panel.addView(TextView(this).apply { text = "Choices when held, in order: " + list.joinToString("  ").ifEmpty { "none" }; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0) })
            panel.addView(FlowRow(this).apply {
                addView(chip("✏️ Change the choices") {
                    ask("Choices, in order, with a space between (first = straight out)", list.joinToString(" ")) { t ->
                        val items = t.split(Regex("\\s+")).map { it.take(12) }.filter { it.isNotEmpty() }.take(12)
                        if (items.isNotEmpty()) change(LayoutEdit.editKey(lay, r, i) { it.copy(items = items) }, "items$r.$i", rebuild = true)
                    }
                })
                if (fk.items != null && fk.kind == com.herdofhelpers.helperboard.core.KeyKind.CHAR) addView(chip("↺ Built-in choices") {
                    change(LayoutEdit.editKey(lay, r, i) { it.copy(items = null) }, "items$r.$i", rebuild = true)
                })
            })
            note("The choice list is part of the layout: press 💾 Save to keep it. The fan's shape below is kept as you go.")
        }
        if (!fanAll) note(if (prefs.hasOwnFan(fanKeyName(r, i))) "This key has its own fan." else "This key uses the fan for every key. Changing it here gives it its own.")
        val shape = fanShapeNow(r, i)
        fanRing = fanRing.coerceIn(0, shape.rings.lastIndex)
        fun keep(s: com.herdofhelpers.helperboard.core.CompassRing.FanShape) = fanKeep(r, i, s, "fandial$fanRing")
        panel.addView(FlowRow(this).apply {
            shape.rings.forEachIndexed { n, ring -> addView(chip("Ring ${n + 1} (${ring.count})", n == fanRing) { fanRing = n; show() }) }
            if (shape.rings.size < com.herdofhelpers.helperboard.core.CompassRing.MAX_RINGS) addView(chip("+ Add a ring") {
                val last = shape.rings.last()
                keep(shape.copy(rings = shape.rings + last.copy(gap = 0.06f, depth = 0.99f))); fanRing = shape.rings.size; show()
            })
            if (shape.rings.size > 1) addView(chip("− Remove ring ${shape.rings.size}") {
                keep(shape.copy(rings = shape.rings.dropLast(1))); fanRing = 0; show()
            })
        })
        val ring = shape.rings[fanRing]
        fun edit(f: (com.herdofhelpers.helperboard.core.CompassRing.FanRing) -> com.herdofhelpers.helperboard.core.CompassRing.FanRing) {
            val now = fanShapeNow(r, i)
            keep(now.copy(rings = now.rings.mapIndexed { n, x -> if (n == fanRing) f(x) else x }))
        }
        heading("Ring ${fanRing + 1}")
        dialNote()
        val g = DialGrid(this); panel.addView(g)
        val maxN = com.herdofhelpers.helperboard.core.CompassRing.MAX_PER_RING.toFloat()
        dial(g, "Choices in this ring", 1f, maxN, 1f, ring.count.toFloat(), "") { v -> edit { it.copy(count = Math.round(v)) } }
        dial(g, if (fanRing == 0) "Distance from the key" else "Gap from ring $fanRing", 0f, 3f, 0.02f, ring.gap, "keys") { v -> edit { it.copy(gap = v) } }
        dial(g, "How far it reaches (depth)", 0.4f, 3f, 0.02f, ring.depth, "keys") { v -> edit { it.copy(depth = v) } }
        dial(g, "Spacing (0 = Auto)", 0f, 90f, 1f, ring.spacing, "°") { v -> edit { it.copy(spacing = v) } }
        dial(g, "Auto: smallest slice", 8f, 60f, 1f, ring.minWidth, "°") { v -> edit { it.copy(minWidth = v) } }
        dial(g, "Middle of the ring", 0f, 359f, 1f, ring.centre, "°") { v -> edit { it.copy(centre = v) } }
        dial(g, "First choice sits at", 0f, 359f, 1f, ring.first, "°") { v -> edit { it.copy(first = v) } }
        note("Angles: 90° is straight up, 0° right, 180° left, 270° straight down. This is for a left thumb; a right thumb gets the mirror image. Auto spreads the choices round the middle, at least the smallest slice wide each, at most 60° apart.")
        panel.addView(FlowRow(this).apply {
            addView(chip("↺ Back to the standard fan") {
                rememberFan(r, i); prefs.setFanShape(fanPrefKey(r, i), null); fanRing = 0; show()
            })
        })
    }

    // ---- Fan studio touch (raven575 05:52 UTC 12-19) ----

    private fun fanPrefKey(r: Int, i: Int) = if (fanAll) null else fanKeyName(r, i)

    /** One ↶ step for the fan as it is now. */
    private fun rememberFan(r: Int, i: Int) {
        undo.addLast(FanStep(fanPrefKey(r, i), prefs.fanShapeRaw(fanPrefKey(r, i)))); if (undo.size > 60) undo.removeFirst()
        lastGroup = ""; showStatus()
    }

    /** Keeps [s] as the fan; a dial turned on and off within 1.5 s is one ↶ step. */
    private fun fanKeep(r: Int, i: Int, s: com.herdofhelpers.helperboard.core.CompassRing.FanShape, group: String) {
        val now = SystemClock.uptimeMillis()
        if (group != lastGroup || now - lastAt > 1500) rememberFan(r, i)
        lastGroup = group; lastAt = now
        prefs.setFanShape(fanPrefKey(r, i), s); drawFan()
    }

    private var gMode = 0  // 0 none, 1 outer edge, 2 inner edge, 3 slice, 4 two fingers (not yet sure), 5 turn, 6 pinch ring, 7 one finger off the fan, 9 zoom view, 8 try
    private var gRing = 0
    private var gSlice: Int? = null
    private var gX = 0f; private var gY = 0f
    private var gMoved = false
    private var gRemembered = false
    private var gShape0: com.herdofhelpers.helperboard.core.CompassRing.FanShape? = null
    private var gAng0 = 0f; private var gDist0 = 1f; private var gMidX0 = 0f; private var gMidY0 = 0f
    private var gScale0 = 1f; private var gTx0 = 0f; private var gTy0 = 0f
    private var tapAt = 0L; private var tapRing = -1
    private val longPress = Runnable {
        if (gMode == 3 && !gMoved) { gMode = 0; gSlice?.let { s -> fanFor?.let { (r, i) -> editSlice(r, i, s) } } }
    }

    /** The choices the picked key's fan shows, in order (its own list, else the built-in one). */
    private fun choicesOf(k: Key) = k.items ?: com.herdofhelpers.helperboard.core.Alternates.forKey(k.label, hold = k.hold)

    private fun editSlice(r: Int, i: Int, s: Int) {
        val k = lay.rows[r][i]
        if (k.kind != com.herdofhelpers.helperboard.core.KeyKind.CHAR && k.kind != com.herdofhelpers.helperboard.core.KeyKind.MULTI) return
        val list = choicesOf(k).toMutableList()
        ask("Choice ${s + 1} (empty = take it away)", list.getOrNull(s) ?: "") { t ->
            val v = t.trim().take(12)
            when {
                v.isEmpty() && s < list.size -> list.removeAt(s)
                v.isEmpty() -> return@ask
                s < list.size -> list[s] = v
                else -> list += v
            }
            if (list.isNotEmpty()) change(LayoutEdit.editKey(lay, r, i) { it.copy(items = list.take(12)) }, "items$r.$i", rebuild = true)
        }
    }

    private fun fanEditRing(r: Int, i: Int, ring: Int, f: (com.herdofhelpers.helperboard.core.CompassRing.FanRing) -> com.herdofhelpers.helperboard.core.CompassRing.FanRing) {
        if (!gRemembered) { rememberFan(r, i); gRemembered = true }
        val now = fanShapeNow(r, i)
        if (ring !in now.rings.indices) return
        prefs.setFanShape(fanPrefKey(r, i), now.copy(rings = now.rings.mapIndexed { n, x -> if (n == ring) f(x) else x })); drawFan()
    }

    private fun angleOf(e: android.view.MotionEvent) =
        Math.toDegrees(kotlin.math.atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()
    private fun spreadOf(e: android.view.MotionEvent) = kotlin.math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)).coerceAtLeast(1f)
    /** A point on the fan's view, in the frame's own place (the view zooms, the frame does not). */
    private fun frameX(x: Float) = x * world.scaleX + world.translationX
    private fun frameY(y: Float) = y * world.scaleY + world.translationY

    private fun fanTouch(e: android.view.MotionEvent): Boolean {
        val (r, i) = fanFor ?: return false
        val unit = fanView.ringUnit.coerceAtLeast(1f)
        val count = fanView.options.size
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                gX = e.x; gY = e.y; gMoved = false; gRemembered = false
                if (tryMode) { gMode = 8; fanView.lit = fanView.pickAt(e.x, e.y); return true }
                val on = fanView.onFan(e.x, e.y)
                // Off the fan and on the keys: let the keys have it (pick another key).
                if (!on && e.y >= board.top) { gMode = 0; return false }
                if (!on) { gMode = 7; return true }
                val shape = fanShapeNow(r, i)
                val rs = com.herdofhelpers.helperboard.core.CompassRing.rings(count, shape)
                val d = kotlin.math.hypot(e.x - fanView.centreX, e.y - fanView.centreY) / unit
                gRing = fanView.ringAt(e.x, e.y).coerceAtMost(rs.lastIndex)
                val edge = dp(16) / unit
                gMode = when {
                    kotlin.math.abs(d - rs[gRing].outer) < edge -> 1
                    kotlin.math.abs(d - rs[gRing].inner) < edge -> 2
                    else -> 3
                }
                if (gMode == 3) { gSlice = fanView.sliceAt(e.x, e.y); fanView.postDelayed(longPress, 550) }
                return true
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                fanView.removeCallbacks(longPress)
                if (e.pointerCount != 2 || tryMode) return true
                val mx = (e.getX(0) + e.getX(1)) / 2f; val my = (e.getY(0) + e.getY(1)) / 2f
                gAng0 = angleOf(e); gDist0 = spreadOf(e); gRemembered = false
                gMidX0 = frameX(mx); gMidY0 = frameY(my)
                gScale0 = world.scaleX; gTx0 = world.translationX; gTy0 = world.translationY
                gShape0 = fanShapeNow(r, i)
                if (fanView.onFan(mx, my) && gMode != 7) { gMode = 4; gRing = fanView.ringAt(mx, my) } else gMode = 9
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (!gMoved && kotlin.math.hypot(e.x - gX, e.y - gY) > dp(8)) { gMoved = true; fanView.removeCallbacks(longPress) }
                val shape0 = gShape0
                when (gMode) {
                    8 -> fanView.lit = fanView.pickAt(e.x, e.y)
                    1, 2 -> {
                        val rs = com.herdofhelpers.helperboard.core.CompassRing.rings(count, fanShapeNow(r, i))
                        val d = kotlin.math.hypot(e.x - fanView.centreX, e.y - fanView.centreY) / unit
                        if (gMode == 1) fanEditRing(r, i, gRing) { it.copy(depth = (d - rs[gRing].inner).coerceIn(0.4f, 3f)) }
                        else fanEditRing(r, i, gRing) { it.copy(gap = (d - (rs.getOrNull(gRing - 1)?.outer ?: 0f)).coerceIn(0f, 3f)) }
                    }
                    3 -> if (gMoved) fanView.lit = fanView.sliceAt(e.x, e.y)
                    4, 5, 6 -> if (e.pointerCount >= 2 && shape0 != null) {
                        var turn = angleOf(e) - gAng0
                        if (turn > 180) turn -= 360f; if (turn < -180) turn += 360f
                        val ratio = spreadOf(e) / gDist0
                        if (gMode == 4) gMode = when { kotlin.math.abs(turn) > 15f -> 5; kotlin.math.abs(ratio - 1f) > 0.2f -> 6; else -> 4 }
                        val ring0 = shape0.rings.getOrNull(gRing) ?: return true
                        // Screen angles run clockwise; the fan's run anticlockwise, and a right thumb's fan is mirrored.
                        val delta = if (fanView.mirrored) turn else -turn
                        if (gMode == 5) fanEditRing(r, i, gRing) { it.copy(centre = com.herdofhelpers.helperboard.core.CompassRing.norm(ring0.centre + delta), first = com.herdofhelpers.helperboard.core.CompassRing.norm(ring0.first + delta)) }
                        if (gMode == 6) fanEditRing(r, i, gRing) { it.copy(spacing = (ring0.step() * ratio).coerceIn(4f, minOf(90f, 360f / ring0.count))) }
                    }
                    9 -> if (e.pointerCount >= 2) {
                        val s = (gScale0 * spreadOf(e) / gDist0).coerceIn(0.5f, 3f)
                        val mx = (e.getX(0) + e.getX(1)) / 2f; val my = (e.getY(0) + e.getY(1)) / 2f
                        // Keep the point between the fingers under the fingers while zooming, and follow them.
                        val wx = (gMidX0 - gTx0) / gScale0; val wy = (gMidY0 - gTy0) / gScale0
                        val fx = mx * world.scaleX + world.translationX; val fy = my * world.scaleY + world.translationY
                        world.scaleX = s; world.scaleY = s
                        world.translationX = fx - wx * s; world.translationY = fy - wy * s
                    }
                }
                return true
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                fanView.removeCallbacks(longPress)
                val up = e.actionMasked == android.view.MotionEvent.ACTION_UP
                when (gMode) {
                    8 -> {
                        val pick = fanView.lit?.let { fanView.options.getOrNull(it) }
                        if (up) Toast.makeText(this, if (pick == null || pick == "◦") "Would type nothing (cancelled)" else "Would type: $pick", Toast.LENGTH_SHORT).show()
                        fanView.lit = 0
                    }
                    3 -> if (up && gMoved) {
                        val a = gSlice; val b = fanView.sliceAt(e.x, e.y)
                        val k = lay.rows[r][i]; val list = choicesOf(k).toMutableList()
                        if (a != null && b != null && a != b && a < list.size && b < list.size) {
                            val t = list[a]; list[a] = list[b]; list[b] = t
                            change(LayoutEdit.editKey(lay, r, i) { it.copy(items = list) }, "swap$r.$i.${SystemClock.uptimeMillis()}", rebuild = true)
                        } else drawFan()
                    } else if (up) {
                        val now = SystemClock.uptimeMillis()
                        if (now - tapAt < 320 && tapRing == gRing) {
                            fanEditRing(r, i, gRing) { if (it.spacing > 0f) it.copy(spacing = 0f) else it.copy(spacing = Math.round(it.step()).toFloat()) }
                            tapAt = 0L
                            Toast.makeText(this, if (fanShapeNow(r, i).rings.getOrNull(gRing)?.spacing == 0f) "Ring ${gRing + 1}: Auto spacing" else "Ring ${gRing + 1}: own spacing", Toast.LENGTH_SHORT).show()
                        } else { tapAt = now; tapRing = gRing }
                        fanRing = gRing; show()
                    }
                    1, 2, 5, 6 -> { fanRing = gRing; show() }
                }
                gMode = 0
                return true
            }
            android.view.MotionEvent.ACTION_POINTER_UP -> return true
        }
        return true
    }

    // ---- Small parts ----

    private fun dial(grid: DialGrid, name: String, min: Float, max: Float, step: Float, value: Float, unit: String, set: (Float) -> Unit) {
        fun fmt(v: Float) = (if (step >= 1f) Math.round(v).toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')) + if (unit.isNotEmpty()) " $unit" else ""
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(2), dp(4), dp(2), dp(2))
            background = KeyLook.keyBackground(this@LayoutEditorActivity, pal.surface, 0, edge = pal.border, edgeDp = 1)
        }
        cell.addView(TextView(this).apply { text = name; textSize = 12f; setTextColor(pal.text); gravity = Gravity.CENTER; maxLines = 2
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        val num = TextView(this).apply { textSize = 20f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.text); gravity = Gravity.CENTER; minHeight = dp(36) }
        val v0 = value.coerceIn(min, max)
        val dv = DialView(this, min, max, step, v0, unit, pal, v0) { v -> num.text = fmt(v); set(v) }
        dv.contentDescription = name
        num.text = fmt(dv.value)
        cell.addView(dv); cell.addView(num)
        grid.addView(cell)
    }

    private fun button(s: String, picked: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 14f; stateListAnimator = null
        setTextColor(if (picked) pal.onAccent else pal.text)
        background = KeyLook.keyBackground(this@LayoutEditorActivity, if (picked) pal.accent else pal.surface, 0, edge = pal.border, edgeDp = 1)
        minWidth = 0; minimumWidth = 0; minHeight = dp(44); minimumHeight = dp(44); setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(3), 0, dp(3), 0) }
    }

    private fun chip(s: String, on: Boolean = false, onClick: () -> Unit) = button((if (on) "✓ " else "") + s, on, onClick).apply {
        textSize = 13f; minHeight = dp(48); minimumHeight = dp(48)
        layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
