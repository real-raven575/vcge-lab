package com.herdofhelpers.helperboard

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
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(16); setPadding(p, p, p, p)
        }
        page = root
        // Android 15 draws apps edge to edge, so adjustResize no longer shrinks the page for the keyboard
        // (raven575 11-23 phone shots: the test box sat under the keyboard). Pad the page by the keyboard
        // and system bars ourselves; the focused box then scrolls into view above the keys.
        setContentView(ScrollView(this).apply {
            addView(root)
            if (android.os.Build.VERSION.SDK_INT >= 30) setOnApplyWindowInsetsListener { v, insets ->
                val t = android.view.WindowInsets.Type.ime() or android.view.WindowInsets.Type.systemBars()
                val i = insets.getInsets(t)
                v.setPadding(i.left, i.top, i.right, i.bottom)
                insets
            }
        })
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
        watchTakes()
        takes.applyRetention(prefs)
        build()
    }

    override fun onPause() {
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
        takesSeen = takesSignature()
    }

    private var pal = HerdTheme.DARK

    private fun build() {
        pal = KeyLook.palette(this, prefs)
        window.decorView.setBackgroundColor(pal.bg)
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        root.removeAllViews(); page = root; cardCount = 0
        title("Helper Board")
        text("Types what you meant. Keeps what you said. Never goes online. (Prototype ${versionName()})")
        text("Tap a heading to open or close it.")
        // One column on a phone; two side by side when the screen is wide (the inner screen of a fold, a tablet).
        val wide = resources.configuration.screenWidthDp >= 600
        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        columns = List(if (wide) 2 else 1) { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
        columns.forEach { grid.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
        root.addView(grid)
        openAll = intent.hasExtra(EXTRA_ROBOT)
        // The emulator test opens straight to the keyboard test, so the box is on screen.
        intent.getStringExtra(EXTRA_ROBOT)?.let { sentence ->
            intent.removeExtra(EXTRA_ROBOT)
            TypingTest.robotRequest = sentence to intent.getIntExtra(EXTRA_ROBOT_GAP, 80)
            android.util.Log.i("HBTEST", "page: robot asked for \"$sentence\"")
            testSection(); return
        }

        section("1. Set up")
        val enabled = (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .enabledInputMethodList.any { it.packageName == packageName }
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        button((if (enabled) "✅ " else "") + "Turn on Helper Board in keyboard settings") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        button((if (micOk) "✅ " else "") + "Allow the microphone for voice typing") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
        button("Switch to Helper Board now") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        page.addView(EditText(this).apply {
            hint = "Try Helper Board here"
            setTextColor(pal.text); setHintTextColor(pal.muted)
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

        takesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nextColumn().addView(takesBox)
        refreshTakes()
        keyboardSection()
        themeSection()
        dictionarySection()
        privacySection()
        cleanupSection()
        testSection()
        page = root
        text("© 2026 raven575, Herd of Helpers (claude) & gemini. No internet permission. Nothing leaves your phone.")
    }

    // ---------- Take Vault ----------

    private fun takesSection() {
        val all = takes.all()
        val live = all.filter { it.trashedAtMs == null }
        val trash = all.filter { it.trashedAtMs != null }
        section("2. Take Vault (${live.size})")
        text("Every take is saved as audio first. Keep it forever, toss it, or Re-listen to make the text again.")
        if (live.isEmpty()) text("No takes yet. Tap 🎙 on the keyboard and talk.")
        for (t in live) takeCard(t, inTrash = false)
        if (trash.isNotEmpty()) {
            section("🗑 Trash (${trash.size}), emptied after ${prefs.trashDays} days")
            for (t in trash) takeCard(t, inTrash = true)
        }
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
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(smallButton("▶ Play") { play(t) })
        if (inTrash) {
            row.addView(smallButton("↩ Restore") { t.trashedAtMs = null; takes.touch(t); build() })
            row.addView(smallButton("Delete now") { confirmDelete(t) })
        } else {
            row.addView(smallButton(if (t.kept) "Unkeep" else "✅ Keep") { t.kept = !t.kept; takes.touch(t); build() })
            row.addView(smallButton("🗑 Toss") { t.trashedAtMs = System.currentTimeMillis(); takes.save(t); build() })
        }
        card.addView(row)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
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
        section("3. Keys")
        choice("Numbers", listOf("Row on top" to NumberStyle.ROW, "Keypad grid" to NumberStyle.GRID, "Off" to NumberStyle.OFF),
            prefs.numberStyle) { prefs.numberStyle = it }
        // Creative's v2.2 layouts (CRTV-0118, 12-04). Compact: ⌫ over ⏎ in one tall column, ↶ and 🎙 at the right of
        // the strip. More keys: ⇧ on both sides and a big ⏎, for the wide inner screen. Classic: build 44.
        // Remembered per screen: set it once folded and once open (and upright / sideways) and each keeps its own.
        // Split needs a wide screen; on a narrow one it shows Compact.
        choice("Letter layout for this screen (${prefs.screenName})", com.herdofhelpers.helperboard.core.LayoutStyle.values().map { it.label to it },
            prefs.layoutStyle) { prefs.layoutStyle = it }
        choice("Number pad", com.herdofhelpers.helperboard.core.PadLayout.values().map { it.label to it }, prefs.padLayout) { prefs.padLayout = it }
        multiKeyEditor()
        labLayoutEditor()
        slider("Key height", 34, 72, prefs.keyHeightDp, "dp") { prefs.keyHeightDp = it }
        slider("Space between rows", 0, 16, prefs.rowGapDp, "dp") { prefs.rowGapDp = it }
        choice("Voice language", listOf("English" to "en-US", "Español" to "es-US"), prefs.language) { prefs.language = it }
        slider("Key buzz strength (0 = off)", 0, 100, prefs.keyBuzzStrength, "%") { prefs.keyBuzzStrength = it; testBuzz(it) }
        toggle("Swipe typing (slide across the letters)", prefs.swipeTyping) { prefs.swipeTyping = it }
        toggle("⌫ after a swipe deletes the whole word (off = one letter)", prefs.swipeBackspaceWord) { prefs.swipeBackspaceWord = it }
        toggle("After a swipe, a tapped letter starts a new word (adds a space first)", prefs.swipeSpaceBeforeLetter) { prefs.swipeSpaceBeforeLetter = it }
        toggle("Offer a missed space (\"fora\" → \"for a\")", prefs.offerMissedSpace) { prefs.offerMissedSpace = it }
        toggle("Show the swipe ink line", prefs.swipeTrail) { prefs.swipeTrail = it }
        toggle("Show hold hints (! over 1, ( over 9)", prefs.holdHints) { prefs.holdHints = it }
        toggle("Coder keys row ( ` ~ \\ | { } [ ] < > _ = )", prefs.coderKeys) { prefs.coderKeys = it }
        toggle("Show 🌐 switch and ⌄ hide keys (for phones without them)", prefs.showSystemKeys) { prefs.showSystemKeys = it }
        toggle("Autocorrect: fix clear slips when I press space (⌫ undoes it)", prefs.autocorrect) { prefs.autocorrect = it }
        text("Autocorrect never touches dictation, passwords, or web and email addresses. Word lists: wordfreq by Robyn Speer, CC BY-SA 4.0, " +
            "built from Google Books Ngrams, Wikipedia, ParaCrawl, the Leeds Internet Corpus, OpenSubtitles (opensubtitles.org) " +
            "and the SUBTLEX word lists by Marc Brysbaert et al. (SUBTLEX is freely available data). Full notice: WORDS-NOTICE.txt in the app.")
        toggle("Show the letter above my thumb", prefs.keyPreview) { prefs.keyPreview = it }
        toggle("Live voice: words appear as I talk (offline)", prefs.liveVoice) { prefs.liveVoice = it }
        choice("Mark laughter in live voice (offline sound model)",
            listOf("Off" to -1) + com.herdofhelpers.helperboard.core.LaughMarks.STYLES.mapIndexed { i, st -> st.first to i },
            prefs.laughStyle) { prefs.laughStyle = it }
        text("Laughter is heard by YAMNet (Google) running in TensorFlow Lite, both Apache-2.0, on this phone only. " +
            "Full notice: MODEL-NOTICE.txt in the app.")
        toggle("Use Bluetooth mic (car, headset)", prefs.useBluetoothMic) { prefs.useBluetoothMic = it }
        toggle("Show the 😀 emoji tab", prefs.showEmoji) { prefs.showEmoji = it }
        slider("Recent emoji to show", com.herdofhelpers.helperboard.core.EmojiBook.MIN_RECENT,
            com.herdofhelpers.helperboard.core.EmojiBook.MAX_RECENT, prefs.recentEmojiCount, "") { prefs.recentEmojiCount = it }
        text("Tips: double-tap ⇧ for caps lock. Hold ⌫ to keep deleting (it speeds up to whole words). " +
            "Tap ⚙ on the keyboard, or hold 123, to come straight here. Hold the space bar to switch keyboards.")
        backupSection()
        crashBox()
        crashHistorySection()
    }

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
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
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
                "It changes the letters page only. Now using: " + (now?.name ?: "Helper Board standard")
            textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0)
        })
        val box = android.widget.EditText(this).apply {
            hint = "Paste Layout Lab code"; setTextColor(pal.text); textSize = 13f; minLines = 2; maxLines = 5
        }
        page.addView(box)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(smallButton("Use this layout") {
            val code = box.text.toString()
            com.herdofhelpers.helperboard.core.LabLayout.parse(code)
                .onSuccess { prefs.labLayout = code; toast("Using " + it.name); build() }
                .onFailure { toast(it.message ?: "That code can't be used.") }
        })
        if (now != null) row.addView(smallButton("Back to standard") { prefs.labLayout = ""; toast("Standard keys"); build() })
        page.addView(row)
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
        slider("Colour (hue)", 0, 359, c.hue, "°") { prefs.customColours = prefs.customColours.copy(hue = it); paint() }
        slider("Colour strength", 0, 100, c.strength, "%") { prefs.customColours = prefs.customColours.copy(strength = it); paint() }
        slider("Brightness", 0, 100, c.brightness, "%") { prefs.customColours = prefs.customColours.copy(brightness = it); paint() }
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
        section("💾 Save my settings (beta)")
        text("Saves every setting and your word list to a file you choose, like Downloads. It stays even if you uninstall. Takes and the keyboard photo aren't included.")
        button("💾 Save settings to a file") {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "helper-board-settings-" + java.time.LocalDate.now() + ".json")
            }, SAVE_SETTINGS)
        }
        button("📂 Load settings from a file") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            }, LOAD_SETTINGS)
        }
    }

    /** If the keyboard stopped, show why, with a Copy button for the tester. Nothing is sent anywhere. */
    private fun crashBox() {
        val log = CrashLog.read(this) ?: return
        section("⚠ The keyboard stopped or froze last time")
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
        section("🗂 Crash and freeze log (${all.size})")
        if (all.isEmpty()) { text("Nothing yet. Every crash or freeze is added here, up to the last 50, with its time."); return }
        text("The last ${all.size}, newest first. No typed text. Save it to a file or copy it and send it to Claude.")
        all.asReversed().take(5).forEach { text("• " + it.lineSequence().first()) }
        if (all.size > 5) text("…and ${all.size - 5} more in the file.")
        val joined = all.asReversed().joinToString("\n\n=====\n\n")
        button("💾 Save the log") {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "helper-board-crashes-${java.time.LocalDate.now()}.txt"), SAVE_CRASHES)
        }
        button("📋 Copy the log") {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("crash log", joined))
            toast("Copied ${all.size} entries")
        }
        button("Clear the log") { CrashLog.clearHistory(this); build() }
    }

    private fun themeSection() {
        section("4. Look (all free)")
        choice("Colours", HerdLook.values().map { it.label to it }, prefs.herdLook) { prefs.herdLook = it }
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
            slider("Photo strength", 0, 100, prefs.themeOpacity, "%") { prefs.themeOpacity = it }
            toggle("Tile the photo", prefs.themeTile) { prefs.themeTile = it }
            choice("Photo position", listOf("Top" to "TOP", "Middle" to "CENTER", "Bottom" to "BOTTOM"), prefs.themeAlign) {
                prefs.themeAlign = it
            }
            choice("Photo tint (Herd colours)", listOf("None" to "NONE", "Teal" to "ACCENT", "Green" to "GOOD",
                "Gold" to "WARN", "Coral" to "STOP"), prefs.themeTint) { prefs.themeTint = it }
        }
        slider("Bubble look", 0, 100, prefs.bubble, "%") { prefs.bubble = it }
        choice("Key font", listOf("Standard" to "DEFAULT", "Serif" to "SERIF", "Mono" to "MONO", "Bold" to "BOLD"),
            prefs.keyFont) { prefs.keyFont = it }
        text("A dyslexia-friendly key font comes next.")
        choice("App icon (by Team Creative)", AppIcons.ALL.map { it.second to it.first }, AppIcons.current(this)) {
            AppIcons.use(this, it)
        }
        text("Your home screen can take a few seconds to show the new icon.")
    }

    @Deprecated("Activity result API needs AndroidX; this prototype stays framework-only.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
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
        if (requestCode == PICK_PHOTO && resultCode == RESULT_OK) data?.data?.let { uri ->
            runCatching {
                contentResolver.openInputStream(uri)!!.use { input ->
                    prefs.themePhoto.outputStream().use { input.copyTo(it) }
                }
            }.onFailure { toast("Couldn't read that photo") }
            build()
        }
    }

    private fun dictionarySection() {
        val d = prefs.loadDictionary()
        section("5. My words (${d.words.size})")
        text("Words you save are never marked wrong. Nothing is ever changed without your tap.")
        toggle("Learn new words as I type (asks before saving)", prefs.learnWords) { prefs.learnWords = it }
        for (w in d.pending) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(this).apply { text = "Save \"$w\"?"; textSize = 16f; setTextColor(pal.text) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(smallButton("Yes") { d.approve(w); prefs.saveDictionary(d); build() })
            row.addView(smallButton("No") { d.reject(w); prefs.saveDictionary(d); build() })
            page.addView(row)
        }
        if (d.words.isNotEmpty()) {
            text(d.words.joinToString(" · "))
            button("Clear all my words") { prefs.saveDictionary(com.herdofhelpers.helperboard.core.PersonalDictionary()); build() }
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
                addView(smallButton("🗑") { prefs.spellOnce = so.forget(prefs.spellOnce, heard); build() })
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
        section("6. Privacy")
        text("Password boxes and private (incognito) boxes are never learned and their takes are never saved.")
        toggle("Also save in private boxes (not recommended)", prefs.allowPrivateSaving) { prefs.allowPrivateSaving = it }
    }

    /** Settings > 8: type a sentence (or let the robot type it fast) and see speed, dropped keys and aim. */
    private fun testSection() {
        section("8. Test the keyboard")
        // Beta swipe log (raven575, 12-05): every swipe's path, the guess, and the right word, kept on the phone.
        val log = SwipeLog(this)
        toggle("Keep a swipe log for testing (beta; never in private boxes)", prefs.swipeLog) { prefs.swipeLog = it }
        text("Swipe log: ${log.count()} swipes. Save it to a file and send it to Claude to tune swipe guessing.")
        page.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(smallButton("💾 Save swipe log") {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "helper-board-swipes-${java.time.LocalDate.now()}.jsonl"), SAVE_SWIPES)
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

    private fun cleanupSection() {
        section("7. Cleanup")
        text("Untouched takes move to Trash, then Trash empties. Kept takes are never removed. Using ${takes.totalBytes() / 1_048_576} MB.")
        slider("Move to Trash after", 1, 60, prefs.keepDays, "days") { prefs.keepDays = it }
        slider("Empty Trash after", 1, 60, prefs.trashDays, "days") { prefs.trashDays = it }
        slider("Storage limit (0 = none)", 0, 2000, prefs.storageCapMb, "MB") { prefs.storageCapMb = it }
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

    /**
     * Starts a new card: a rounded box with a heading you tap to open or close (remembered), like vCGE's Settings.
     * Everything added after this goes inside the card. Only "1. Set up" starts open.
     */
    private fun section(s: String) {
        val key = s.substringBefore(" (").trim()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = KeyLook.keyBackground(this@VaultActivity, pal.surface, 0, edge = pal.border)
            val p = dp(14); setPadding(p, dp(4), p, dp(10))
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val isOpen = openAll || opened.getBoolean(key, key.startsWith("1."))
        body.visibility = if (isOpen) View.VISIBLE else View.GONE
        val head = TextView(this).apply {
            text = (if (isOpen) "▾  " else "▸  ") + s
            textSize = 19f; setTypeface(typeface, Typeface.BOLD); setTextColor(pal.accentText())
            setPadding(0, dp(10), 0, dp(6)); minHeight = dp(48); gravity = android.view.Gravity.CENTER_VERTICAL
            setOnClickListener {
                val now = body.visibility != View.VISIBLE
                body.visibility = if (now) View.VISIBLE else View.GONE
                text = (if (now) "▾  " else "▸  ") + s
                opened.edit().putBoolean(key, now).apply()
            }
        }
        card.addView(head); card.addView(body)
        (cardTarget ?: nextColumn()).addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
        page = body
    }
    private fun text(s: String) = page.addView(TextView(this).apply {
        text = s; textSize = 15f; setPadding(0, dp(4), 0, dp(4)); setTextColor(pal.text)
    })
    private fun small(s: String) = TextView(this).apply { text = s; textSize = 13f; setTextColor(pal.muted) }
    private fun styled(b: Button, picked: Boolean = false, size: Float = 15f) = b.apply {
        isAllCaps = false; textSize = size; stateListAnimator = null
        setTextColor(if (picked) pal.onAccent else pal.text)
        background = KeyLook.keyBackground(this@VaultActivity, if (picked) pal.accent else pal.surface, 0,
            edge = if (picked) pal.text else pal.border, edgeDp = if (picked) 2 else 1)
        val p = dp(12); setPadding(p, 0, p, 0)
    }
    private fun button(s: String, onClick: () -> Unit) = page.addView(styled(Button(this)).apply {
        text = s; setOnClickListener { onClick() }
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(0, dp(3), 0, dp(3))
    })
    private fun smallButton(s: String, picked: Boolean = false, onClick: () -> Unit) = styled(Button(this), picked, 13f).apply {
        text = s; setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
    }

    private fun toggle(s: String, on: Boolean, set: (Boolean) -> Unit) = page.addView(Switch(this).apply {
        text = s; textSize = 15f; isChecked = on; setTextColor(pal.text)
        setOnCheckedChangeListener { _: CompoundButton, v: Boolean -> set(v) }
    })

    private fun slider(s: String, min: Int, max: Int, value: Int, unit: String, set: (Int) -> Unit) {
        val label = TextView(this).apply { text = "$s: $value $unit"; textSize = 15f; setTextColor(pal.text) }
        page.addView(label)
        page.addView(SeekBar(this).apply {
            this.max = max - min; progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    label.text = "$s: ${p + min} $unit"; if (fromUser) set(p + min)
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        })
    }

    /** Options as buttons. The picked one is filled in the Herd accent with a ✓ and a bold edge, so it shows on every look. */
    private fun <T> choice(s: String, options: List<Pair<String, T>>, current: T, set: (T) -> Unit) {
        page.addView(TextView(this).apply { text = s; textSize = 15f; setTextColor(pal.text); setPadding(0, dp(8), 0, 0) })
        options.chunked(3).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((name, v) in chunk) row.addView(smallButton((if (v == current) "✓ " else "") + name, picked = v == current) {
                set(v); build()
            })
            page.addView(row)
        }
    }

    /** Headings in the accent colour when it reads well on the page, else in the text colour. */
    private fun HerdPalette.accentText(): Int = if (HerdTheme.contrast(accent, bg) >= 4.5) accent else text

    companion object {
        private const val PICK_PHOTO = 7
        private const val SAVE_SETTINGS = 8
        private const val SAVE_SWIPES = 10
        private const val SAVE_CRASHES = 11
        private const val LOAD_SETTINGS = 9
        /** Used by the emulator smoke test: open with the try-it box focused so the keyboard appears. */
        const val EXTRA_FOCUS_TRY = "focusTry"
        /** Used by the emulator test: open on the keyboard test and have the robot type this sentence. */
        const val EXTRA_ROBOT = "robot"
        /** A word from the keyboard's ✏ Teach chip, filled into the "Sounds like" box. */
        const val EXTRA_TEACH = "teach"
        const val EXTRA_ROBOT_GAP = "robotGapMs"
    }
}
