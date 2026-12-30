package com.herdofhelpers.helperboard

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.herdofhelpers.helperboard.core.Alternates
import com.herdofhelpers.helperboard.core.Autocorrect
import com.herdofhelpers.helperboard.core.Pt
import com.herdofhelpers.helperboard.core.SwipeDecoder
import com.herdofhelpers.helperboard.core.WordList
import com.herdofhelpers.helperboard.core.EmojiBook
import com.herdofhelpers.helperboard.core.EmojiGroup
import com.herdofhelpers.helperboard.core.FieldPolicy
import com.herdofhelpers.helperboard.core.NumberStyle
import com.herdofhelpers.helperboard.core.Key
import com.herdofhelpers.helperboard.core.KeyKind
import com.herdofhelpers.helperboard.core.Layouts
import com.herdofhelpers.helperboard.core.Mode
import com.herdofhelpers.helperboard.core.PersonalDictionary
import com.herdofhelpers.helperboard.core.Shift
import com.herdofhelpers.helperboard.core.ShiftKey

/**
 * The Helper Board keyboard. Promises kept here:
 *  - never lose a take: the mic records to a file first (TakeRecorder), then text is made from that file;
 *  - never change what you said: no autocorrect; space types a space; suggestions only apply when tapped;
 *  - private boxes (passwords, incognito) are never learned or saved unless the user opted in.
 */
class HelperBoardIme : InputMethodService() {
    private lateinit var prefs: Prefs
    private lateinit var takes: TakeStore
    private lateinit var dict: PersonalDictionary
    private val shift = ShiftKey()
    private var mode = Mode.ABC
    private var policy = FieldPolicy(learnWords = true, saveTakes = true, isPrivate = false, isWebOrEmail = false)
    private var root: LinearLayout? = null
    private var preview: TextView? = null
    private var frameView: FrameLayout? = null
    private var spaceView: View? = null
    private var altBar: LinearLayout? = null
    private var compass: CompassView? = null
    /** Where the finger last touched a key (screen px), so a hold's compass ring opens under it. */
    private var touchRawX = 0f; private var touchRawY = 0f
    private var trail: InkTrail? = null
    private var altOptions: List<String> = emptyList()
    private var altPicked = 0

    // Words: the common-word list for the voice language (loaded off the main thread), what was typed by keys since
    // the last space (only that is ever autocorrected, never dictation), and the last fix so ⌫ can undo it.
    @Volatile private var words: WordList? = null
    private var wordsLang = ""
    private val typed = StringBuilder()
    private var lastFix: Pair<String, String>? = null
    // Swipe typing: the finger's path over the letter keys, and the other words the last swipe could have been.
    private val letterViews = HashMap<Char, View>()
    private val keyViews = ArrayList<Pair<Key, KeyText>>()
    private val swipePath = ArrayList<Pt>()
    private var swiping = false
    private var swipeView: View? = null
    private var swipeAlternatives: List<String> = emptyList()
    private var lastSwiped: String? = null
    private val swipeLog by lazy { SwipeLog(this) }
    private fun logSwipes() = prefs.swipeLog && !policy.isPrivate
    private var suggestionRow: LinearLayout? = null
    private var micLabel: TextView? = null
    /** When this recording began (uptime ms), 0 when not recording: the 🎙 key's ring and minutes run from it. */
    private var recStartedAt = 0L
    /** When the last recording stopped (uptime ms) and how long it ran (s): the 🎙 key's stop animation. */
    private var recStoppedAt = 0L
    private var recStoppedT = 0.0
    private val main = Handler(Looper.getMainLooper())

    private var recorder: TakeRecorder? = null
    private var recordingTake: Take? = null
    private var live: LiveTranscriber? = null
    private var liveInsert = true
    private var notice: String? = null
    /** What tapping the notice does besides closing it (null = just close). */
    private var noticeTap: (() -> Unit)? = null

    /** Short notes; the newest leads the suggestion strip and leaves on its own after a few seconds (raven575 12-09, 12-12). */
    private class Toast(val text: String, val tap: (() -> Unit)?) { var view: View? = null; var folded = false; var played = false; var art: android.graphics.drawable.Drawable? = null; var animEnd = 0L }
    private val toasts = ArrayList<Toast>()
    private var toastBox: LinearLayout? = null

    /** A note that clears itself (raven575 12-09: notes piled up and each needed a tap). Longer notes stay longer. */
    /**
     * Hold ⏎: press the box's Send (or Go, Done, Search, Next) even in a chat box where a tap of ⏎ makes a new line.
     * Apps say what their box's action is in imeOptions, also when they ask the keyboard not to show it on ⏎
     * (IME_FLAG_NO_ENTER_ACTION, common in messengers). With no action at all, it types a new line.
     */
    private fun holdEnter() {
        val ic = currentInputConnection ?: return
        if (sendAfterVoice { holdEnter() }) return
        val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val custom = currentInputEditorInfo?.actionId ?: 0
        val sends = action in listOf(EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_NEXT)
        when {
            sends -> { ic.finishComposingText(); ic.performEditorAction(action) }
            custom != 0 -> { ic.finishComposingText(); ic.performEditorAction(custom) }
            else -> {
                ic.finishComposingText()
                val way = sendWays.getInt(currentInputEditorInfo?.packageName ?: "", -1)
                when {
                    way in SEND_WAYS.indices -> trySend(way, learn = false)
                    // Every way was tried here and none sent (raven575 card 05:43 UTC 12-14: remember it, stop asking).
                    way == NO_SEND && SendHelper.isOn -> trySend(HELPER_WAY, learn = false)
                    way == NO_SEND -> timedNotice("This app ignores keyboard sends: tap its own Send button. (Tap here to try the ways again.)", 5000) {
                        sendWays.edit().remove(currentInputEditorInfo?.packageName ?: "").remove("failed." + (currentInputEditorInfo?.packageName ?: "")).apply()
                    }
                    else -> { sendPicking = true; refreshSuggestions() }
                }
            }
        }
        updateAutoCap(); refresh()
    }

    /**
     * Boxes with no Send action (raven575 12-13: the Claude app's chat box). An app's own Send button can't be pressed
     * by a keyboard directly, but many apps answer a key the way a real keyboard would. Holding ⏎ shows these ways as
     * chips; the one that sends is remembered for that app and used on the next hold. A tap of ⏎ is never changed.
     */
    private var sendPicking = false
    /** Hold 🎙: the music-while-you-talk choices are showing in the strip. */
    private val sendWays by lazy { getSharedPreferences("hold_enter_ways", MODE_PRIVATE) }
    private val NO_SEND = -2
    /** A way failed while picking; once all have failed, the app is marked [NO_SEND]. */
    private fun sendWayFailed(pkg: String, way: Int) {
        val failed = (sendWays.getStringSet("failed.$pkg", emptySet()) ?: emptySet()) + way.toString()
        val e = sendWays.edit().putStringSet("failed.$pkg", failed)
        if ((0 until HELPER_WAY).all { it.toString() in failed }) {
            e.putInt(pkg, NO_SEND)
            e.apply()
            timedNotice("None of the ways send in this app. Holding ⏎ here will just remind you to tap its Send button.", 6000)
            return
        }
        e.apply()
    }
    private val SEND_WAYS = listOf("Send action", "Ctrl+⏎", "⏎ key", "Shift+⏎", "Alt+⏎", "⇥ then ⏎", "🖐 Tap Send (helper)")
    /** The optional Accessibility helper (SendHelper) taps the app's own Send button. raven575 05:44 UTC 12-14. */
    private val HELPER_WAY = 6

    private fun trySend(way: Int, learn: Boolean) {
        val ic = currentInputConnection ?: return
        val pkg = currentInputEditorInfo?.packageName ?: ""
        fun boxText() = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString()
            ?: ic.getTextBeforeCursor(4000, 0)?.toString()
        fun key(code: Int, meta: Int = 0) {
            val t = SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
            ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
        }
        val before = boxText()
        val name = SEND_WAYS[way]
        when (way) {
            0 -> ic.performEditorAction(EditorInfo.IME_ACTION_SEND)
            1 -> key(KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
            2 -> key(KeyEvent.KEYCODE_ENTER)
            3 -> key(KeyEvent.KEYCODE_ENTER, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
            4 -> key(KeyEvent.KEYCODE_ENTER, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
            5 -> { key(KeyEvent.KEYCODE_TAB); Handler(mainLooper).postDelayed({ key(KeyEvent.KEYCODE_ENTER) }, 150) }
            HELPER_WAY -> if (!SendHelper.isOn) {
                // Off: open Android's Accessibility page so it can be turned on there (it is never turned on for you).
                timedNotice("🖐 Turn on \"Helper Board: hold ⏎ to Send\" in Accessibility, then hold ⏎ again.", 8000)
                runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return
            } else if (!SendHelper.tapSend(pkg)) {
                if (!learn) sendWays.edit().remove(pkg).apply()
                timedNotice("🖐 The helper found no Send button here.", 5000)
                return
            }
        }
        Handler(mainLooper).postDelayed({
            val same = currentInputConnection === ic
            val after = if (same) boxText() else null
            when {
                same && after != null && before != null && after.length == before.length + 1 -> {
                    // it typed a new line or a tab instead of sending: take it back
                    ic.deleteSurroundingText(1, 0)
                    if (!learn) sendWays.edit().remove(pkg).apply()
                    timedNotice("$name made a new line here, not a send. Hold ⏎ to try another way.")
                    if (learn) sendWayFailed(pkg, way)
                }
                !same || after != before -> {
                    if (learn) { sendWays.edit().putInt(pkg, way).remove("failed.$pkg").apply(); timedNotice("✓ $name sent it. Holding ⏎ in this app will use it from now on.") }
                }
                else -> {
                    if (!learn) sendWays.edit().remove(pkg).apply()
                    timedNotice("$name did nothing here. Hold ⏎ to try another way.")
                    if (learn) sendWayFailed(pkg, way)
                }
            }
            updateAutoCap(); refreshSuggestions()
        }, if (way == 5) 550L else 400L)
    }

    private fun timedNotice(text: String, ms: Long = 0, tap: (() -> Unit)? = null) {
        toasts.removeAll { it.text == text }
        val t = Toast(text, tap); toasts += t
        // One note at a time, in the suggestion strip (raven575 12-12: stacked notes covered the app's Send button).
        while (toasts.size > 1) toasts.removeAt(0)
        // Shorter than before (raven575 12-11: the voice notes stayed too long): 3 s plus a little per letter, 9 s at most.
        // A note with an animation stays until it has fully played plus a moment to see the end (raven575 12-13: the
        // crayon check left before it finished).
        val anim = artLength(t)
        val stay = maxOf(if (ms > 0) ms else (3000L + 40L * text.length).coerceAtMost(9_000L), anim + 2500L)
        main.postDelayed({ dismissToast(t) }, stay)
        // Option B (raven575 12-12): the pill folds to its icon after 4 s, giving the room back to word guesses.
        main.postDelayed({ if (t in toasts && !t.folded) { t.folded = true; refreshSuggestions() } }, maxOf(FOLD_MS, anim + 1500L))
        showToasts()
    }

    /** A note leaves with a short shrink and fade, never just vanishing (raven575 12-11). */
    private fun dismissToast(t: Toast) {
        if (t !in toasts) return
        val v = t.view
        if (v == null || !v.isAttachedToWindow) { toasts.remove(t); showToasts(); return }
        v.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(260)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { if (toasts.remove(t)) showToasts() }.start()
    }

    /**
     * Notes no longer get rows of their own above the keys: the newest one leads the suggestion strip on one line,
     * so nothing ever floats over the app (raven575 12-12). Tap it to close it.
     */
    private fun showToasts() {
        toastBox?.visibility = View.GONE
        refreshSuggestions()
    }

    private val FOLD_MS = 4000L

    /**
     * The crayon check after a Whisper re-read. While talking, re-reads come every few seconds and the check kept
     * restarting (raven575 03:19 UTC 12-14), so: never while one is still showing, and at most once per [CHECK_GAP_MS]
     * for as-you-go re-reads. The last re-read after stopping always gets one unless a check is already up.
     */
    private var lastCheckAt = 0L
    private val CHECK_GAP_MS = 10_000L
    private fun checkNotice(secs: String, ms: Long, final: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (toasts.any { it.text.startsWith("✅") }) return
        if (!final && now - lastCheckAt < CHECK_GAP_MS) return
        lastCheckAt = now
        timedNotice("✅ ${secs}s", ms)
    }

    /** How long a note's animation runs (frame animations only), 0 if it has none. */
    private fun artLength(t: Toast): Long {
        val id = noticeArt(t) ?: return 0L
        val a = (try { getDrawable(id) } catch (e: Exception) { null }) as? android.graphics.drawable.AnimationDrawable ?: return 0L
        val pct = prefs.statusAnimPercent
        return (0 until a.numberOfFrames).sumOf { maxOf(10, a.getDuration(it) * pct / 100).toLong() }
    }

    /**
     * The newest note as a pill at the left of the strip (raven575 picked option B, 12-12). Folded, it shows only its
     * first icon; tap a folded note to open it again for 4 s, tap an open one to act on it (or close it). Swipe it
     * sideways to clear it.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun addToastChip(row: LinearLayout) {
        val t = toasts.lastOrNull() ?: return
        val art = noticeArt(t)
        val rest = t.text.substringAfter(' ', "").replace(" TXT", "")
        val shown = when {
            art != null && t.folded -> ""
            art != null -> rest
            t.folded -> t.text.substringBefore(' ')
            else -> t.text
        }
        val c = chip(shown, false) {
            if (t.folded) {
                t.folded = false; refreshSuggestions()
                main.postDelayed({ if (t in toasts) { t.folded = true; refreshSuggestions() } }, FOLD_MS)
            } else { dismissToast(t); t.tap?.invoke() }
        }
        c.maxLines = 1; c.ellipsize = android.text.TextUtils.TruncateAt.END
        c.maxWidth = (resources.displayMetrics.widthPixels * 0.5f).toInt()
        c.contentDescription = t.text
        var downX = 0f
        val swipe = KeyLook.dp(this, 36).toFloat()
        c.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downX = e.rawX; false }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; v.translationX = dx; v.alpha = 1f - minOf(1f, Math.abs(dx) / (swipe * 3))
                    if (Math.abs(dx) > swipe) { v.parent?.requestDisallowInterceptTouchEvent(true) }
                    Math.abs(dx) > swipe / 3
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val dx = e.rawX - downX
                    if (Math.abs(dx) > swipe) { toasts.remove(t); refreshSuggestions(); true }
                    else { v.translationX = 0f; v.alpha = 1f; Math.abs(dx) > swipe / 3 }
                }
                else -> false
            }
        }
        // The note's picture is made once and kept: the strip is redrawn often, and a fresh picture each time showed
        // the finished check at once (raven575 12-13). It starts the first time only.
        val d = t.art ?: art?.let { id -> getDrawable(id)?.let { scaledFrames(it) } }?.also { t.art = it }
        if (d != null) {
            c.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null)
            c.compoundDrawablePadding = if (shown.isEmpty()) 0 else KeyLook.dp(this, 4)
            if (d is android.graphics.drawable.Animatable && !t.played) {
                t.played = true; t.animEnd = SystemClock.uptimeMillis() + artLength(t); c.post { d.start() }
            } else if (d is android.graphics.drawable.Animatable && SystemClock.uptimeMillis() < t.animEnd) {
                // The strip was redrawn mid-play: the old chip let go of the picture and froze it on a frame
                // (raven575 03:19 UTC 12-14). Hide and show it once the new chip is up, so it carries on from there.
                c.post { d.setVisible(false, false); d.setVisible(true, false) }
            }
        }
        t.view = c
        row.addView(c)
    }

    /**
     * A small pill showing a looping Keycap Buddy animation (Creative HQ-0495 final): "reading_glass" while Whisper
     * re-reads, "listen_ears_glow" while recording. The drawable is kept, so redrawing the strip doesn't restart it.
     * Removed animations in the phone's settings get the still picture.
     */
    private val buddyArt = HashMap<String, android.graphics.drawable.Drawable>()
    private val buddyFailed = HashSet<String>()
    private fun buddyChip(part: String, said: String): TextView {
        val calm = android.provider.Settings.Global.getFloat(contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val theme = if (KeyLook.palette(this, prefs).dark) "dark" else "light"
        val name = if (calm) "ic_kb_${part}_v3_still_$theme" else "avd_kb_${part}_v3_$theme"
        val c = chip("", false) {}
        c.contentDescription = said
        @Suppress("DiscouragedApi")
        val id = resources.getIdentifier(name, "drawable", packageName)
        // A picture that fails to load or start must never take the keyboard down: show the emoji and note it.
        val d = try {
            (buddyArt[name] ?: (if (id != 0) getDrawable(id) else null)?.also { buddyArt[name] = it })?.also { d ->
                if (d is android.graphics.drawable.Animatable && !d.isRunning) d.start()
            }
        } catch (e: Exception) {
            buddyArt.remove(name)
            // Once per picture per run, with the build and time, so a repeat can't push real crashes out of the log.
            if (buddyFailed.add(name)) CrashLog.addToHistory(this, "Buddy picture $name failed (build " +
                runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() + ", " +
                java.time.Instant.now() + "): " + android.util.Log.getStackTraceString(e).take(1500))
            null
        }
        if (d != null) {
            c.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null); c.compoundDrawablePadding = 0
        } else c.text = if (part == "reading_glass") "📖" else "👂"
        return c
    }

    /**
     * Creative's Keycap Buddy art for a note, the FINAL set raven575 approved (HQ-0495 final v3.1, 20:23 UTC 12-12):
     * 📖 the magnifier loops while Whisper re-reads; ✅ the crayon check A (real crayon frames) plays once, then a
     * redraw shows its still; 🚫 the no-text icon. Removed animations in the phone's settings always get the stills.
     */
    private fun noticeArt(t: Toast): Int? {
        val calm = android.provider.Settings.Global.getFloat(contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val theme = if (KeyLook.palette(this, prefs).dark) "dark" else "light"
        val name = when {
            t.text.startsWith("📖") -> if (calm) "ic_kb_reading_glass_v3_still_$theme" else "avd_kb_reading_glass_v3_$theme"
            t.text.startsWith("✅") -> if (calm || t.played) "kb_check_crayon_v3_a_${theme}_still" else "anim_kb_check_crayon_v3_a_$theme"
            t.text.startsWith("🚫") -> "ic_kb_icon_notext_$theme"
            else -> return null
        }
        @Suppress("DiscouragedApi")
        return resources.getIdentifier(name, "drawable", packageName).takeIf { it != 0 }
    }

    /**
     * Frame animations (the crayon check) play at the speed set in Settings > Look ("Status animation speed",
     * raven575 12-12 asked for a dial). 100 = as Creative made them; 200 = twice as long.
     */
    private fun scaledFrames(d: android.graphics.drawable.Drawable): android.graphics.drawable.Drawable {
        val a = d as? android.graphics.drawable.AnimationDrawable ?: return d
        val pct = prefs.statusAnimPercent
        if (pct == 100) return a
        return android.graphics.drawable.AnimationDrawable().apply {
            isOneShot = a.isOneShot
            for (i in 0 until a.numberOfFrames) addFrame(a.getFrame(i), maxOf(10, a.getDuration(i) * pct / 100))
        }
    }

    /** A finished take whose words never reached a box (the keyboard was hidden): one tap types it. */
    private var unplacedTake: String? = null
        set(v) { field = v; unplacedAt = SystemClock.uptimeMillis() }
    private var unplacedAt = 0L

    private fun addTakeChip(row: LinearLayout) {
        val t = unplacedTake ?: return
        if (policy.isPrivate) return
        // Offered for 5 minutes, and gone once you type anything else (raven575 03:13 UTC 12-14: it kept coming back).
        if (SystemClock.uptimeMillis() - unplacedAt > 5 * 60_000L) { unplacedTake = null; return }
        row.addView(chip("🎙 " + com.herdofhelpers.helperboard.core.PastePreview.words(t) + " · take", true) {
            unplacedTake = null
            currentInputConnection?.commitText(t.trim() + " ", 1); updateAutoCap(); refresh()
        })
        row.addView(chip("✕", false) { unplacedTake = null; refreshSuggestions() })
    }

    /** The copied item already pasted or closed with ✕, so its chip doesn't come back (its clip timestamp). */
    private var pasteDoneStamp = -1L

    /**
     * 📋 Paste chip (raven575 12-12): something copied in the last 2 minutes is offered first in the empty strip,
     * with just its first few words so you know it's the whole copied item. Text marked sensitive (passwords) and
     * private boxes show only "📋 Paste". Tap pastes it all; ✕ hides it until something new is copied.
     */
    private fun addPasteChip(row: LinearLayout) {
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return
        val desc = clip.description
        val stamp = if (android.os.Build.VERSION.SDK_INT >= 26) desc.timestamp else 0L
        if (stamp == pasteDoneStamp) return
        if (android.os.Build.VERSION.SDK_INT >= 26 && System.currentTimeMillis() - stamp > PASTE_FRESH_MS) return
        val text = (0 until clip.itemCount).joinToString(" ") { clip.getItemAt(it).coerceToText(this)?.toString() ?: "" }.trim()
        if (text.isEmpty()) return
        val sensitive = android.os.Build.VERSION.SDK_INT >= 33 &&
            desc.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE) == true
        val link = text.startsWith("http://") || text.startsWith("https://")
        val tag = com.herdofhelpers.helperboard.core.PastePreview.tag(text)
        val label = when {
            sensitive || policy.isPrivate -> "📋 🔒 •••"
            link -> "📋 · link"
            else -> "📋 " + com.herdofhelpers.helperboard.core.PastePreview.of(text, 20) + tag
        }
        val c = chip(label, true) {
            pasteDoneStamp = stamp
            currentInputConnection?.commitText(text, 1); updateAutoCap(); refresh()
        }
        row.addView(c)
        // Long copies show about 20 letters first, then shrink to the first few words over 2 s (raven575 12-12).
        if (!sensitive && !policy.isPrivate && !link && text.length > 20) main.postDelayed({
            if (c.isAttachedToWindow) c.text = "📋 " + com.herdofhelpers.helperboard.core.PastePreview.words(text) + tag
        }, 2000)
        row.addView(chip("✕", false) { pasteDoneStamp = stamp; refreshSuggestions() })
    }

    /**
     * Voice words follow ⇧ like typed and swiped ones (raven575 17:20 UTC 12-18): caps lock = all capitals, ⇧ once =
     * the first letter (then ⇧ lets go). A re-read keeps the capital its first word already had ([firstWasCap]).
     */
    private fun voiceCase(text: String, firstWasCap: Boolean? = null): String {
        if (shift.state == com.herdofhelpers.helperboard.core.Shift.LOCKED) return text.uppercase()
        if (firstWasCap == true) return text.replaceFirstChar { it.uppercase() }
        if (firstWasCap == null && shift.state == com.herdofhelpers.helperboard.core.Shift.ONCE && text.isNotEmpty()) {
            shift.afterLetter(); return text.replaceFirstChar { it.uppercase() }
        }
        return text
    }

    /** Spoken lists become written ones, only where the box takes more than one line (a new line could send). */
    private fun spokenLists(text: String): String {
        val multi = (currentInputEditorInfo?.inputType ?: 0) and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        return if (multi) com.herdofhelpers.helperboard.core.DictationLists.format(text) else text
    }

    private fun openTakeVault() {
        startActivity(Intent(this, VaultActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(VaultActivity.EXTRA_OPEN, VaultActivity.TAKE_VAULT))
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        takes = TakeStore(this)
        dict = prefs.loadDictionary()
        CrashLog.install(this); CrashLog.watchFreezes(this)
        instance = this
    }

    companion object {
        /** The running keyboard, so the "recording" notification's Stop can reach it. */
        @Volatile var instance: HelperBoardIme? = null
        /** CI screenshots only: the pad a number box opens on (null = the normal pick). Set by Settings' try box link. */
        @Volatile var testPad: com.herdofhelpers.helperboard.core.PadKind? = null
        /** CI screenshots only: the next keyboard opening holds 123 by itself once. */
        @Volatile var testHold = false
    }

    /**
     * The keyboard hid while recording, and the take kept going (raven575 12-11). Its words are held, not typed, so the
     * app doesn't jump back to the box while you read elsewhere; they go into the box in one go when you stop (or the
     * keyboard comes back) in the same box, else they stay in the Take Vault (raven575 12-13).
     */
    private var wentHidden = false
    /** Which box the take started in (app + field), so held words only ever go back into that box. */
    private var recBox: String? = null
    private fun boxId(info: EditorInfo?) = info?.let { "${it.packageName}#${it.fieldId}#${it.inputType}" }
    private fun sameBox() = recBox != null && currentInputConnection != null && boxId(currentInputEditorInfo) == recBox
    /** Hidden mid-take and the words should wait (the setting says hold, or the box the take began in is gone). */
    private fun holdWhileHidden() = wentHidden && (!prefs.hiddenTypeLive || !sameBox())
    /**
     * Stopped while the keyboard was hidden and the box couldn't be reached (most apps let go of the box when the
     * keyboard hides): the held words wait for that box and go in by themselves when the keyboard next opens there,
     * within [DEFER_MS] (raven575 12-13: stopping with the keyboard hidden never filled the box).
     */
    private var deferBox: String? = null
    private var deferTake: String? = null
    private var deferAt = 0L
    private val DEFER_MS = 30 * 60_000L
    private val floater: FloatingRecorder by lazy { FloatingRecorder(this, prefs) { stopFromOutside() } }

    /** Stop from the floating key or the notification: the take is kept, nothing is typed into whatever box is open. */
    // No take running but the bubble still up (seen in CI shots, build 163): just take the bubble down.
    fun stopFromOutside(): Boolean = main.post { if (recorder != null) stopRecording(insert = true) else floater.hide() }

    override fun onCreateInputView(): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root = r
        // The key preview floats over the keys, so the keyboard sits in a frame with the bubble on top.
        val bubble = TextView(this).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            elevation = KeyLook.dp(this@HelperBoardIme, 8).toFloat()
        }
        preview = bubble
        val frame = FrameLayout(this)
        frame.addView(r, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        frame.addView(bubble, FrameLayout.LayoutParams(0, 0))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; visibility = View.GONE
            elevation = KeyLook.dp(this@HelperBoardIme, 10).toFloat()
        }
        altBar = bar
        frame.addView(bar, FrameLayout.LayoutParams(0, 0))
        // Hold lists as a compass ring (raven575 picked Creative's option B, 03:05 UTC 12-14).
        // It lives in its own pop-up window over the app and the keys (raven575 12-15: "draw on top"), only while open.
        compassPop?.dismiss(); compassPop = null
        compass = CompassView(this).apply { visibility = View.INVISIBLE }
        // The swipe trail sits on top of everything and never takes touches.
        val inkLine = InkTrail(this)
        trail = inkLine
        frame.addView(inkLine, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frameView = frame
        // Big screens show a taskbar over the bottom of the keyboard window (Creative CRTV-0147, build 163 inner screen:
        // the space / 0 / . row was cut off). Lift the keys above whatever bar overlaps the window; 0 when none does.
        if (android.os.Build.VERSION.SDK_INT >= 30) frame.setOnApplyWindowInsetsListener { v, ins ->
            val t = android.view.WindowInsets.Type.navigationBars() or android.view.WindowInsets.Type.tappableElement()
            val b = ins.getInsets(t).bottom
            if (v.paddingBottom != b) v.setPadding(0, 0, 0, b)
            ins
        }
        render()
        return frame
    }

    /** The pad picked from the hold-123 list for this box (null = this screen's default). */
    private var padNow: com.herdofhelpers.helperboard.core.PadKind? = null
    /** The pad on screen now, for the ✓ in the hold list. */
    private var padShown: com.herdofhelpers.helperboard.core.PadKind? = null
    /** Each pad key's last box on screen, by its spec id: turning the screen glides keys from here. */
    private val padBoxes = HashMap<String, android.graphics.RectF>()
    private var padSpec: org.json.JSONObject? = null

    private fun padClass(): String {
        val c = resources.configuration
        val tv = (c.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        return com.herdofhelpers.helperboard.core.NumberPads.sizeClass(c.screenWidthDp, tv)
    }

    /**
     * Number pads v3 (Creative CRTV-0147): each key sits at the spec's own box in dp, shrunk only if the screen is
     * narrower than the pad, and centred. Turning the screen glides each key from its old box to its new one
     * (280 ms, cubic-bezier 0.45 0 0.25 1; new keys fade in over the last 140 ms), unless the phone's
     * remove-animations setting is on.
     */
    private fun padBoard(): View? {
        val spec = padSpec ?: runCatching {
            org.json.JSONObject(assets.open("pads-v3.json").bufferedReader().use { it.readText() }).getJSONObject("layouts")
        }.getOrNull()?.also { padSpec = it } ?: return null
        val cls = padClass()
        val kind = com.herdofhelpers.helperboard.core.NumberPads.pick(padNow ?: testPad ?: prefs.defaultPad(cls), cls)
        val lay = spec.optJSONObject(com.herdofhelpers.helperboard.core.NumberPads.layoutName(cls, kind)) ?: return null
        padShown = kind
        val keys = lay.getJSONArray("keys")
        val phone = prefs.padLayout == com.herdofhelpers.helperboard.core.PadLayout.PHONE
        val ys = HashMap<String, Double>()
        for (i in 0 until keys.length()) keys.getJSONObject(i).let { ys[it.getString("id")] = it.getDouble("y") }
        // The spec's frame is as wide as its keys plus the same margin both sides: medium Arrows keys run 172..588 dp
        // in a 760 dp frame, so the pad's middle (◎) lands dead centre (CRTV-0147 check of build 169).
        var wDp = 0.0; var minX = Double.MAX_VALUE
        for (i in 0 until keys.length()) keys.getJSONObject(i).let { wDp = maxOf(wDp, it.getDouble("x") + it.getDouble("w")); minX = minOf(minX, it.getDouble("x")) }
        wDp += minX.coerceAtLeast(2.0)
        val hDp = lay.getDouble("keyboard_height_dp")
        val d = resources.displayMetrics.density
        val availDp = resources.displayMetrics.widthPixels / d - 8.0  // the keyboard's own side edges
        val k = minOf(1.0, availDp / wDp)
        val left = ((availDp - wDp * k) / 2.0).coerceAtLeast(0.0)
        val frame = FrameLayout(this)
        val from = glideFrom ?: HashMap(padBoxes)
        val glide = android.animation.ValueAnimator.areAnimatorsEnabled() && from.isNotEmpty()
        val ease = android.view.animation.PathInterpolator(0.45f, 0f, 0.25f, 1f)
        val newBoxes = HashMap<String, android.graphics.RectF>()
        for (i in 0 until keys.length()) {
            val o = keys.getJSONObject(i)
            val id = o.getString("id")
            val y = (if (phone) com.herdofhelpers.helperboard.core.NumberPads.phoneRowSwap(id)?.let { ys[it] } else null) ?: o.getDouble("y")
            val box = android.graphics.RectF(((left + o.getDouble("x") * k) * d).toFloat(), (y * k * d).toFloat(),
                ((left + (o.getDouble("x") + o.getDouble("w")) * k) * d).toFloat(), ((y + o.getDouble("h")) * k * d).toFloat())
            val v = keyView(com.herdofhelpers.helperboard.core.NumberPads.key(id, o.getString("label")))
            v.textSize = (o.optDouble("font", 19.0) * k).toFloat().coerceAtLeast(11f)
            frame.addView(v, FrameLayout.LayoutParams(box.width().toInt(), box.height().toInt()).apply {
                leftMargin = box.left.toInt(); topMargin = box.top.toInt() })
            newBoxes[id] = box
            val old = from[id]
            if (glide && old != null) {
                v.pivotX = 0f; v.pivotY = 0f
                v.translationX = old.left - box.left; v.translationY = old.top - box.top
                v.scaleX = old.width() / box.width(); v.scaleY = old.height() / box.height()
                v.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(ease).start()
            } else if (glide) {
                v.alpha = 0f
                v.animate().alpha(1f).setStartDelay(140).setDuration(140).setInterpolator(ease).start()
            }
        }
        padBoxes.clear(); padBoxes.putAll(newBoxes)
        frame.minimumHeight = (hDp * k * d).toInt()
        return frame
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        if (!restarting) { sendPicking = false }
        super.onStartInputView(info, restarting)
        floater.hide()  // the keyboard is back; its own 🎙 key shows the take is still recording
        // CI screenshots only: open the hold-123 list on its own, so the list can be pictured (CRTV-0147 owed shot).
        if (testHold) { testHold = false; main.postDelayed({
            keyViews.firstOrNull { it.first.kind == KeyKind.MODE_NUMBERS || it.first.kind == KeyKind.MODE_ABC }?.second?.performLongClick()
        }, 900) }
        if (recorder == null && deferBox != null) {
            if (boxId(info) == deferBox && SystemClock.uptimeMillis() - deferAt < DEFER_MS) {
                val text = heldLive.toString().trim(); heldLive.setLength(0)
                if (text.isNotEmpty()) insertDictation(text, true)
                deferBox = null
            } else if (SystemClock.uptimeMillis() - deferAt >= DEFER_MS) { deferBox = null; heldLive.setLength(0) }
        }
        if (recorder != null && wentHidden && boxId(info) == recBox) {
            // Back in the same box mid-take: type what was said while hidden, then carry on typing as you talk.
            wentHidden = false
            if (!holdLive) flushHeldLive()
        }
        dict = prefs.loadDictionary()
        policy = FieldPolicy.from(info.inputType, info.imeOptions, prefs.allowPrivateSaving)
        shift.doubleTapMs = 400 // double-tap locks again; so does a hold, its time set in Settings (raven575 12-15)
        // A box that changes kind while the keyboard stays up (build 163 inner screen: a number box opened on letters) also
        // picks its page again; the same box restarting keeps the page the person chose.
        val wantsPad = FieldPolicy.wantsNumberPad(info.inputType)
        if (!restarting || wantsPad != lastWantsPad) mode = if (wantsPad) Mode.NUMBERS else Mode.ABC
        lastWantsPad = wantsPad
        if (!restarting) padNow = null
        typed.clear(); lastFix = null; swipeAlternatives = emptyList(); lastSwiped = null
        loadWords()
        // Opening the keyboard reads the box from what Android already sent with it, not by asking the app: a slow
        // app froze the keyboard 3 s+ right here (raven575's freeze log, 05:26 UTC 12-12).
        startBefore = if (android.os.Build.VERSION.SDK_INT >= 30) info.getInitialTextBeforeCursor(120, 0)?.toString() ?: "" else null
        if (startBefore != null) shift.setAutoCap(info.initialCapsMode != 0) else updateAutoCap()
        // Some apps restart the box when it empties (⌫ on the only word). Rebuilding every key then dropped the next
        // swipe or two (raven575 12-15), so the same box keeps its keys and only relabels them.
        val sig = listOf(info.inputType, info.imeOptions, info.packageName, mode, policy).hashCode()
        if (restarting && sig == lastStartSig && keyViews.isNotEmpty() && emojiQuery == null) refresh() else render()
        lastStartSig = sig
        startBefore = null
        if (testing) startTypingTest()
        android.util.Log.i("HBTEST", "keyboard: started in a box; test box: $testing")
    }

    private var lastWantsPad = false

    /** Text before the cursor as Android handed it over when the keyboard opened (null once opened). */
    private var startBefore: String? = null

    private fun textBefore(n: Int): String =
        startBefore?.takeLast(n) ?: currentInputConnection?.getTextBeforeCursor(n, 0)?.toString() ?: ""

    override fun onDestroy() {
        if (recorder != null) stopRecording(insert = false)
        floater.hide(); RecordingService.stop(this)
        if (instance === this) instance = null
        Thread { Whisper.release() }.start()   // waits for any reading in progress, so never on the main thread
        super.onDestroy()
    }

    /**
     * Pressing the app's Send empties the box while the mic is still on: stop recording then, like other keyboards
     * do (raven575 12-09: tapping elsewhere stopped it, Send didn't). The take is kept, as always.
     */
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // The cursor moved with no key pressed just before: you tapped into the text (raven575 03:13 UTC 12-14).
        if (recorder == null && newSelStart == newSelEnd && newSelStart != oldSelStart &&
            SystemClock.uptimeMillis() - lastKeyAt > 500) main.post { cursorMoved() }
        if (recorder == null || wentHidden || oldSelStart <= 0 || newSelStart != 0 || newSelEnd != 0) return
        val ic = currentInputConnection ?: return
        val empty = ic.getTextBeforeCursor(1, 0).isNullOrEmpty() && ic.getTextAfterCursor(1, 0).isNullOrEmpty()
        if (empty) stopRecording(insert = false)
    }

    /** A new box in the same app (some apps start fresh after Send): the mic stops too. */
    override fun onStartInput(attribute: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        if (recorder != null && !restarting && !wentHidden) stopRecording(insert = false)
        super.onStartInput(attribute, restarting)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (compassPop?.isShowing == true) hideAlternates()
        if (recorder != null) {
            if (prefs.floatingRecorder > 0) {
                // Keep talking: the take goes on, its words now go to the Take Vault only (the box may be gone), and
                // the recording key floats over other apps (tap it, or the notification's Stop, to stop).
                wentHidden = true; heldMark = null
                val p = KeyLook.palette(this, prefs)
                floater.show(recStartedAt, p.dark, p.accent, p.onAccent)
            } else stopRecording(insert = false)
        }
        if (learnedSinceSave > 0) { learnedSinceSave = 0; prefs.nextWords = nextWords.serialize() }
        sidewaysOffer = false
        if (logSwipes()) swipeLog.kept("kept, box closed")
        main.removeCallbacksAndMessages(repeatToken)
        hidePreview(); hideAlternates()
        super.onFinishInputView(finishingInput)
    }

    // ---------- Drawing ----------

    /** Where the letter and the hold mark sit on each key: the Layout Lab layout's, else the standard place. */
    private var face = com.herdofhelpers.helperboard.core.KeyFace()

    private fun render() {
        val r = root ?: return
        hidePreview(); hideAlternates()
        letterViews.clear(); spaceView = null; keyViews.clear()
        r.removeAllViews()
        // Arc, turned, tall and L-shaped keys reach past their row: no row or frame may cut them off (raven575 12-06).
        r.post { unclip(r); (r.parent as? ViewGroup)?.let { it.clipChildren = false; it.clipToPadding = false } }
        fanFrame = null; fanSlots.clear(); fanEcho = null
        val sidewaysNow = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val fanStyle = prefs.layoutStyle
        if (sidewaysNow && fanStyle.isThumb && emojiQuery == null && mode == Mode.ABC) {
            // One-thumb fan (CRTV-0119): only the strip on one side is the keyboard; the rest shows the app.
            r.background = null; r.setPadding(0, 0, 0, 0); arcing = false
            r.addView(fanBoard(fanStyle == com.herdofhelpers.helperboard.core.LayoutStyle.THUMB_LEFT))
            refreshSuggestions(); return
        }
        r.background = KeyLook.background(this, prefs)
        // The phone's bar under the keyboard takes the keyboard's own colour, so it doesn't read as a black gap.
        window?.window?.navigationBarColor = KeyLook.palette(this, prefs).bg
        val pad = KeyLook.dp(this, 4)
        r.setPadding(pad, pad, pad, pad)

        // No mode strip any more (raven575, 12-07): hold 123 (or ABC) for numbers, symbols, letters, emoji, takes and ⚙.
        // That leaves the whole top strip for the status and suggestions.
        labNow = if (emojiQuery == null && mode == Mode.ABC && prefs.labLayout.isNotBlank())
            com.herdofhelpers.helperboard.core.LabLayout.parse(prefs.labLayout).getOrNull() else null
        // The first time the phone turns sideways, offer the one-thumb board once. Ignoring it keeps the normal board.
        if (sidewaysNow && mode == Mode.ABC && !prefs.sidewaysAsked) { prefs.sidewaysAsked = true; sidewaysOffer = true }
        if (sidewaysOffer && sidewaysNow && mode == Mode.ABC) r.addView(sidewaysOfferRow())
        if (mode != Mode.EMOJI) emojiQuery = null
        if (mode == Mode.EMOJI) { suggestionRow = null; r.addView(emojiPanel()) } else r.addView(suggestionBar())
        if (mode == Mode.TAKES) r.addView(takesDrawer())
        // While searching emoji, the letter keys type into the search line instead of the text box.
        val rows = if (emojiQuery != null) Layouts.abc(NumberStyle.OFF, myRow = emptyList())
        else Layouts.forMode(mode, prefs.numberStyle, myRow = prefs.myRow(), pad = prefs.padLayout, multi = prefs.multiKeyItems, coder = prefs.coderKeys,
            style = prefs.layoutStyle, spanish = prefs.language.startsWith("es"))
        face = com.herdofhelpers.helperboard.core.KeyFace()
        val lab = labNow
        arcViews.clear(); baseTurn.clear(); baseShiftY.clear(); arcPadded = false; arcDp = com.herdofhelpers.helperboard.core.LabLayout.BEND
        if (lab != null) {
            // A Lab layout can name its own style (plain, Arc, Split); otherwise it follows the one picked in Settings.
            face = lab.face
            val labStyle = lab.style ?: prefs.layoutStyle
            if (labStyle == com.herdofhelpers.helperboard.core.LayoutStyle.SPLIT && prefs.wideScreen) {
                val (lRows, rRows) = lab.halves()
                // A very big screen (840 dp and up: a tablet, or a big fold sideways) also gets the 10-key pad in the middle.
                val pad = if (lab.pad && resources.configuration.screenWidthDp >= 840) lab.tenKeyPad() else null
                r.addView(splitBoard(lRows to rRows, lab.tiltDeg, lab.heightsDp, pad)); refreshSuggestions(); return
            }
            arcing = labStyle == com.herdofhelpers.helperboard.core.LayoutStyle.ARC && lab.bendDp > 0
            arcDp = lab.bendDp
            wingBox = null; wingLayer = null; wingOpen = 0; wingLatched = false; wingSelect = false; wingLab = false
            val board = labBoard(lab.rows, lab.heightsDp, lab.widest)
            r.addView(board)
            // A drawn layout with ◆ or ◇ (Arc Wings): the wings slide over every row but the bottom one.
            if (lab.rows.flatten().any { it.kind == KeyKind.WING_NUM || it.kind == KeyKind.WING_NAV }) {
                wingBox = board as FrameLayout; wingLetters = board.getChildAt(0) as LinearLayout; wingLab = true
            }
            if (arcing) r.post { applyArc(r) }
            refreshSuggestions(); return
        }
        // The 123 page is raven575's drawn calculator pad (12-07), drawn like a Lab board: gaps, a tall ⏎.
        if (mode == Mode.NUMBERS && emojiQuery == null) {
            // It takes the same Arc bend as the letters (the Lab layout's, else Settings); plain when Arc is off.
            // Creative's number pads v3 (CRTV-0147): Number / Arrows / Combo at raven575's picked sizes, drawn from the
            // spec's own key boxes. The old calculator pad stays as the fallback if the spec file can't be read.
            padBoard()?.let { r.addView(it); refreshSuggestions(); return }
            val pad = Layouts.calcPad()
            val own = prefs.labLayout.takeIf { it.isNotBlank() }?.let { com.herdofhelpers.helperboard.core.LabLayout.parse(it).getOrNull() }
            arcing = (own?.style ?: prefs.layoutStyle) == com.herdofhelpers.helperboard.core.LayoutStyle.ARC
            arcDp = own?.bendDp ?: com.herdofhelpers.helperboard.core.LabLayout.BEND
            val full = com.herdofhelpers.helperboard.core.LabLayout.place(pad).maxOf { com.herdofhelpers.helperboard.core.LabLayout.slots(it) }
            r.addView(labBoard(pad, List(pad.size) { 56 }, full, bendAll = true))
            if (arcing) r.post { applyArc(r) }
            refreshSuggestions(); return
        }
        val style = prefs.layoutStyle
        val letters = emojiQuery == null && (mode == Mode.ABC || mode == Mode.TAKES)
        if (letters && style == com.herdofhelpers.helperboard.core.LayoutStyle.SPLIT && prefs.wideScreen) {
            r.addView(splitBoard(Layouts.split(prefs.numberStyle, prefs.multiKeyItems, prefs.language.startsWith("es")), prefs.splitTiltDeg.toFloat())); refreshSuggestions(); return
        }
        arcing = letters && style == com.herdofhelpers.helperboard.core.LayoutStyle.ARC
        wingBox = null; wingLayer = null; wingOpen = 0; wingLatched = false; wingSelect = false
        if (letters && style == com.herdofhelpers.helperboard.core.LayoutStyle.WINGS && rows.size >= 4) {
            // Layer Wings: the 3 letter rows sit in a box the wings slide over; the bottom row is always there.
            val n = rows.size
            rows.take(n - 4).forEach { r.addView(keyRow(it)) }
            val box = FrameLayout(this).apply { clipChildren = false }
            val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            rows.subList(n - 4, n - 1).forEach { inner.addView(keyRow(it)) }
            box.addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            wingBox = box; wingLetters = inner
            r.addView(box)
            r.addView(keyRow(rows[n - 1]))
            refreshSuggestions(); return
        }
        var i = 0
        while (i < rows.size) {
            val side = rows[i].lastOrNull()?.takeIf { it.rows == 3 && it.below != null && i + 2 < rows.size }
            if (side != null) { r.addView(sideColumn(listOf(rows[i].dropLast(1), rows[i + 1], rows[i + 2]), side, side.below!!)); i += 3; continue }
            val tall = rows[i].lastOrNull()?.takeIf { it.rows == 2 && i + 1 < rows.size }
            if (tall != null) { r.addView(tallBlock(rows[i].dropLast(1), rows[i + 1], tall)); i += 2 }
            else { r.addView(keyRow(rows[i])); i++ }
        }
        if (arcing) r.post { applyArc(r) }
        refreshSuggestions()
    }

    private fun unclip(v: View) {
        if (v !is ViewGroup) return
        v.clipChildren = false; v.clipToPadding = false
        for (i in 0 until v.childCount) unclip(v.getChildAt(i))
    }

    // ---------- Arc and Split (Creative v2.2, CRTV-0118) ----------

    /** Arc: the letter rows' keys, bent onto a curve after layout. The number row, space row and ⌫ ⏎ stay straight. */
    private val arcViews = ArrayList<View>()
    /** Lab keys' own turn and nudge, so Arc adds its bend on top instead of replacing them. */
    private val baseTurn = HashMap<View, Float>()
    private val baseShiftY = HashMap<View, Float>()
    private var arcing = false
    private var arcPadded = false
    /** How far Arc lifts the row ends: 14 dp, or a Lab layout's own "bend". */
    private var arcDp = 14

    /**
     * Each letter key's centre rises by 14 dp × n², where n is how far it sits from the middle (−1 to 1), and the key
     * turns to follow the curve. The first letter row gets 14 dp more room on top so the raised ends never clip.
     */
    private fun applyArc(board: View) {
        val w = board.width.toFloat(); if (w <= 0f) return
        val k = KeyLook.dp(this, arcDp).toFloat()
        val b = IntArray(2); board.getLocationInWindow(b)
        val at = IntArray(2)
        for (v in arcViews) {
            v.getLocationInWindow(at)
            val n = ((at[0] - b[0] + v.width / 2f - w / 2f) / (w / 2f)).coerceIn(-1f, 1f)
            v.translationY = (baseShiftY[v] ?: 0f) - k * n * n
            v.rotation = (baseTurn[v] ?: 0f) + Math.toDegrees(Math.atan((-2.0 * k * n) / (w / 2.0))).toFloat()
        }
    }

    // ---------- Layer Wings (Creative HQ-0513, raven575 12-16) ----------
    private var wingBox: FrameLayout? = null
    private var wingLetters: LinearLayout? = null
    private var wingLayer: View? = null
    /** 0 = no wing, 1 = ◆ number pad (right side), 2 = ◇ arrows (left side). */
    private var wingOpen = 0
    private var wingDownAt = 0L
    private var wingUsed = false
    private var wingLatched = false
    private var wingIgnoreUp = false
    /** ◎ on: arrows, Home and End select as they move. */
    private var wingSelect = false
    /** The wing is over a drawn (Lab) board: it covers every row but the last, and leaves the bottom row free. */
    private var wingLab = false

    /** Hold ◆ or ◇: the wing opens while held and closes on letting go. A quick tap with nothing pressed keeps it open. */
    private fun wingTouch(v: View, e: MotionEvent, which: Int, k: Key, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, pressed = true, edge = p.border)
                buzz(v)
                if (wingOpen == which && wingLatched) { wingIgnoreUp = true; wingLatched = false; closeWing(); return }
                wingIgnoreUp = false; wingLatched = false; wingUsed = false; wingDownAt = SystemClock.uptimeMillis()
                openWing(which)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
                if (wingIgnoreUp) { wingIgnoreUp = false; return }
                val quick = SystemClock.uptimeMillis() - wingDownAt < 300
                if (e.actionMasked == MotionEvent.ACTION_UP && quick && !wingUsed) wingLatched = true else closeWing()
            }
        }
    }

    private fun openWing(which: Int) {
        val box = wingBox ?: return; val letters = wingLetters ?: return
        if (box.width == 0 || box.height == 0) return
        wingLayer?.let { box.removeView(it) }
        wingOpen = which
        val keys = if (which == 1) Layouts.wingPad() else Layouts.wingNav()
        val layerW = (box.width * prefs.wingWidthPct / 100f).toInt()
        val layerH = if (wingLab) (box.height - (letters.getChildAt(letters.childCount - 1)?.height ?: 0)).coerceAtLeast(1) else box.height
        val rowDp = Math.round(layerH / keys.size / resources.displayMetrics.density)
        val layer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        keys.forEach { layer.addView(keyRow(it, rowDp)) }
        box.addView(layer, FrameLayout.LayoutParams(layerW, layerH, Gravity.TOP or if (which == 1) Gravity.END else Gravity.START))
        wingLayer = layer
        val ms = prefs.wingMs.toLong()
        // R Reshuffle (default): the wing grows out from its edge while the letters under it shrink away.
        // F Fade over: the letters stay, dimmed to a quarter, and the wing fades in on top.
        val fade = prefs.wingFade
        layer.alpha = 0f
        if (!fade) { layer.pivotX = if (which == 1) layerW.toFloat() else 0f; layer.pivotY = layerH / 2f; layer.scaleX = 0.6f }
        layer.animate().alpha(1f).scaleX(1f).setDuration(ms).setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
        val edge = if (which == 1) box.width - layerW else layerW
        forEachKey(letters) { v ->
            val at = IntArray(2); v.getLocationInWindow(at); val boxAt = IntArray(2); box.getLocationInWindow(boxAt)
            val cx = at[0] - boxAt[0] + v.width / 2
            val cy = at[1] - boxAt[1] + v.height / 2
            val under = (if (which == 1) cx > edge else cx < edge) && cy < layerH
            if (under) {
                if (!fade) { v.pivotX = if (which == 1) v.width.toFloat() else 0f }
                v.animate().alpha(if (fade) 0.25f else 0f).scaleX(if (fade) 1f else 0.4f).setDuration(ms).start()
            }
        }
    }

    private fun closeWing() {
        val layer = wingLayer; val box = wingBox
        wingOpen = 0; wingLayer = null; wingSelect = false
        val ms = prefs.wingMs.toLong()
        wingLetters?.let { forEachKey(it) { v -> v.animate().alpha(1f).scaleX(1f).setDuration(ms).start() } }
        if (layer != null && box != null) layer.animate().alpha(0f).scaleX(if (prefs.wingFade) 1f else 0.6f).setDuration(ms)
            .withEndAction { box.removeView(layer) }.start()
    }

    private fun forEachKey(g: ViewGroup, f: (View) -> Unit) {
        for (i in 0 until g.childCount) { val c = g.getChildAt(i); if (c is KeyText) f(c) else if (c is ViewGroup) forEachKey(c, f) }
    }

    /** An arrow (or Home/End) that selects as it moves while ◎ is on. */
    private fun arrowKey(code: Int) {
        if (!wingSelect) { sendDownUpKeyEvents(code); return }
        val ic = currentInputConnection ?: return
        val t = SystemClock.uptimeMillis(); val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    /**
     * Split, for wide screens: two halves, each 42% of the width, pinned at their outer bottom corners and tilted 8°
     * with the inner ends lower. The middle keys are on both halves. Room is left underneath for the tilt.
     */
    private fun splitBoard(halves: Pair<List<List<Key>>, List<List<Key>>>, tilt: Float = 8f, heightsDp: List<Int>? = null,
                           pad: List<List<Key>>? = null): View {
        val (lRows, rRows) = halves
        val width = (root?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - KeyLook.dp(this, 8)
        // With the 10-key pad: halves 36% each and the pad 24% in the middle, its rows lined up with the bottom rows.
        val halfW = (width * (if (pad != null) 0.36f else 0.42f)).toInt()
        val drop = (halfW * Math.abs(Math.sin(Math.toRadians(tilt.toDouble())))).toInt()
        val box = FrameLayout(this).apply { setPadding(0, 0, 0, drop) }
        fun half(rows: List<List<Key>>, gravity: Int, angle: Float, pivotAtRight: Boolean) {
            val h = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            // Lab halves keep the Lab's row heights, and one key size per unit across the half.
            if (heightsDp != null) {
                val full = com.herdofhelpers.helperboard.core.LabLayout.place(rows).maxOf { com.herdofhelpers.helperboard.core.LabLayout.slots(it) }
                h.addView(labBoard(rows, heightsDp, full))
            } else rows.forEach { h.addView(keyRow(it)) }
            box.addView(h, FrameLayout.LayoutParams(halfW, ViewGroup.LayoutParams.WRAP_CONTENT, gravity or Gravity.BOTTOM))
            h.post { h.pivotX = if (pivotAtRight) h.width.toFloat() else 0f; h.pivotY = h.height.toFloat(); h.rotation = angle }
        }
        half(lRows, Gravity.START, tilt, pivotAtRight = false)
        half(rRows, Gravity.END, -tilt, pivotAtRight = true)
        if (pad != null) {
            val heights = (heightsDp ?: List(pad.size) { prefs.keyHeightDp }).takeLast(pad.size)
            box.addView(labBoard(pad, heights, 4f), FrameLayout.LayoutParams((width * 0.22f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = 0 })
        }
        return box
    }

    /** A key's true centre on screen, even when it or its half is turned (Arc, Split, the fan): swipe needs the real spot. */
    private fun centreOnScreen(v: View): Pt = toScreen(v, v.width / 2f, v.height / 2f)

    /** A spot on a view, in screen pixels, through every turn and shift of the view and the views it sits in. */
    private fun toScreen(v: View, x: Float, y: Float): Pt {
        val p = floatArrayOf(x, y)
        var c = v
        while (true) {
            val m = c.matrix
            if (!m.isIdentity) m.mapPoints(p)
            p[0] += c.left; p[1] += c.top
            val parent = c.parent as? View ?: break
            p[0] -= parent.scrollX; p[1] -= parent.scrollY
            c = parent
        }
        val loc = IntArray(2); c.getLocationOnScreen(loc)
        return Pt(p[0] - c.left + loc[0], p[1] - c.top + loc[1])
    }

    // ---------- One-thumb fan (Creative CRTV-0119; raven575 chose "Both now" 16:03 UTC 12-05) ----------

    private var fanFrame: FanFrame? = null
    private val fanSlots = ArrayList<KeyText>()
    private var fanEcho: TextView? = null
    /** The strip's left and right edge in the keyboard's window, so touches beside it reach the app. */
    private var fanStrip = 0 to 0
    private var sidewaysOffer = false

    private fun fanBoard(left: Boolean): View {
        val d = resources.displayMetrics.density
        val p = KeyLook.palette(this, prefs)
        // Android 15 counts the status bar in screenHeightDp (targetSdk 35), and the fan ran under it (raven575 12-30
        // shot: P, L and ⌫ cut off at the top). Leave the status bar's height free.
        val barId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val barDp = if (barId > 0) (resources.getDimensionPixelSize(barId) / d).toInt() else 24
        val hDp = (resources.configuration.screenHeightDp - barDp - 6).coerceIn(220, 480).toFloat()
        val s = com.herdofhelpers.helperboard.core.ThumbFan.scale(hDp)
        // Shrunk only as far as needed so the top keys stay on screen (raven575 12-30: P, L and ⌫ ran off the top).
        val size = com.herdofhelpers.helperboard.core.ThumbFan.fitSize(hDp,
            com.herdofhelpers.helperboard.core.ThumbFan.PIVOT_BOTTOM + prefs.thumbMoveYDp.toFloat(), left,
            prefs.language.startsWith("es"), prefs.multiKeyItems, prefs.thumbTurnDeg.toFloat(), prefs.thumbSizePct / 100f)
        val keys = com.herdofhelpers.helperboard.core.ThumbFan.keys(hDp, left, prefs.language.startsWith("es"), prefs.multiKeyItems,
            prefs.thumbTurnDeg.toFloat(), size)
        val wPx = resources.displayMetrics.widthPixels
        val hPx = (hDp * d).toInt()
        // Moved and turned (raven575 12-16): the strip reaches as far out as the furthest key, so every key takes touches.
        val moveX = prefs.thumbMoveXDp.toFloat(); val moveY = prefs.thumbMoveYDp.toFloat()
        val reach = keys.maxOf { k ->
            val c = if (k.p0 <= 0f && k.p1 >= 0f) 1.0 else maxOf(Math.cos(Math.toRadians(k.p0.toDouble())), Math.cos(Math.toRadians(k.p1.toDouble())))
            (k.r1 * c).toFloat()
        }
        val stripDp = maxOf(com.herdofhelpers.helperboard.core.ThumbFan.stripWidth(hDp) * size, reach + 16f) + moveX
        val stripW = (stripDp * d).toInt().coerceIn((60 * d).toInt(), wPx)
        fanStrip = if (left) 0 to stripW else (wPx - stripW) to wPx
        val f = FanFrame(this).apply {
            leftHand = left; reachDp = prefs.fanReachDp.toFloat(); this.keys = keys
            val side = (com.herdofhelpers.helperboard.core.ThumbFan.PIVOT_SIDE + moveX) * d
            thumbX = if (left) side else wPx - side
            thumbY = hPx - (com.herdofhelpers.helperboard.core.ThumbFan.PIVOT_BOTTOM + moveY) * d
        }
        fanFrame = f
        f.addView(View(this).apply { background = KeyLook.background(this@HelperBoardIme, prefs) },
            FrameLayout.LayoutParams(stripW, hPx, if (left) Gravity.START else Gravity.END))
        // Writing a bit low on the key, the hold mark above it (both stay upright on the turned keys).
        face = com.herdofhelpers.helperboard.core.KeyFace(lx = 0f, ly = 0.1f, hx = 0.5f, hy = 0.18f)
        // Suggestions come from the same strip as the normal board, kept off screen; its first three show in the fan.
        suggestionRow = LinearLayout(this).apply {
            setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) = updateFanSlots()
                override fun onChildViewRemoved(parent: View?, child: View?) = updateFanSlots()
            })
        }
        for (k in keys) {
            val v = k.key?.let { keyView(it) } ?: KeyText(this).apply {
                val slot = k.slot
                gravity = Gravity.CENTER; textSize = 14f; typeface = KeyLook.typeface(prefs); maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (slot == 0) p.accent else p.softInk)
                background = KeyLook.keyBackground(this@HelperBoardIme, p.soft, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
                setOnClickListener { suggestionRow?.getChildAt(slot)?.performClick() }
                fanSlots += this
            }
            (v as? KeyText)?.keepUpright = prefs.fanLettersUpright
            f.place(k, v)
        }
        // The far corner, out of the thumb's reach: what you're typing, and hold-only buttons for the other side and the
        // normal board, plus 🎙 (tap). Nothing here can be hit by accident while typing.
        val side = (8 * d).toInt()
        val cornerX = if (left) stripW - side - (40 * s * d).toInt() else wPx - stripW + side
        fanEcho = TextView(this).apply {
            textSize = 14f; maxLines = 3; setTextColor(p.text); ellipsize = TextUtils.TruncateAt.START
            gravity = if (left) Gravity.END else Gravity.START
        }
        f.addView(fanEcho, FrameLayout.LayoutParams((120 * s * d).toInt(), FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = side; if (left) leftMargin = stripW - side - (120 * s * d).toInt() else leftMargin = wPx - stripW + side
        })
        val btn = (40 * s * d).toInt()
        fun corner(label: String, caption: String, top: Float, hold: (() -> Unit)?, key: Key? = null) {
            val v = key?.let { keyView(it) } ?: KeyText(this).apply {
                text = label; gravity = Gravity.CENTER; textSize = 18f; setTextColor(p.text)
                background = KeyLook.keyBackground(this@HelperBoardIme, p.sunk, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
                setOnClickListener { timedNotice("Hold $label to $caption", 4000); refreshSuggestions() }
                setOnLongClickListener { buzz(this); hold?.invoke(); true }
                contentDescription = caption
            }
            f.addView(v, FrameLayout.LayoutParams(btn, btn).apply { leftMargin = cornerX; topMargin = (top * hPx).toInt() })
            f.plain += v
        }
        corner("⇆", "use the other hand", 0.42f, {
            prefs.layoutStyle = if (left) com.herdofhelpers.helperboard.core.LayoutStyle.THUMB_RIGHT else com.herdofhelpers.helperboard.core.LayoutStyle.THUMB_LEFT
            render()
        })
        corner("⌨", "go back to the normal board", 0.6f, {
            prefs.layoutStyle = com.herdofhelpers.helperboard.core.LayoutStyle.COMPACT; render()
        })
        corner("🎙", "", 0.78f, null, Key("🎙", kind = KeyKind.MIC))
        f.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hPx)
        return f
    }

    /** The fan's three suggestion places show the first three chips of the (off-screen) suggestion strip. */
    private fun updateFanSlots() {
        val row = suggestionRow ?: return
        fanSlots.forEachIndexed { i, slot ->
            val c = row.getChildAt(i)
            slot.text = (c as? TextView)?.text ?: if (c != null) "🎙 …" else ""
        }
    }

    private fun sidewaysOfferRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(label("Sideways board:"))
        fun pick(text: String, style: com.herdofhelpers.helperboard.core.LayoutStyle?) = addView(chip(text, false) {
            sidewaysOffer = false
            if (style != null) prefs.layoutStyle = style
            render()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, KeyLook.dp(this@HelperBoardIme, 32)).apply {
            setMargins(KeyLook.dp(this@HelperBoardIme, 3), 0, KeyLook.dp(this@HelperBoardIme, 3), KeyLook.dp(this@HelperBoardIme, 4))
        })
        pick("Normal", null)
        pick("One thumb, right", com.herdofhelpers.helperboard.core.LayoutStyle.THUMB_RIGHT)
        pick("One thumb, left", com.herdofhelpers.helperboard.core.LayoutStyle.THUMB_LEFT)
    }

    /** With the fan up, only its strip takes touches; the app keeps the whole screen and shows beside it. */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val f = fanFrame ?: return notesFloat(outInsets)
        if (!f.isAttachedToWindow || f.height == 0) return
        val loc = IntArray(2); f.getLocationInWindow(loc)
        val bottom = loc[1] + f.height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(fanStrip.first, loc[1], fanStrip.second, bottom)
        outInsets.contentTopInsets = bottom
        outInsets.visibleTopInsets = bottom
    }

    /**
     * Notes above the suggestion strip come and go every few seconds. If they counted as keyboard, the app would
     * shrink and grow each time and the text box would jump around (raven575 12-10). So the app is told the keyboard
     * starts at the strip: notes float over the app for their few seconds, and stay tappable.
     */
    private fun notesFloat(outInsets: Insets) {
        val box = toastBox ?: return
        if (!box.isAttachedToWindow || box.visibility != View.VISIBLE || box.height == 0) return
        val loc = IntArray(2); box.getLocationInWindow(loc)
        val top = outInsets.visibleTopInsets
        val below = loc[1] + box.height
        if (below <= top) return
        val win = window?.window?.decorView ?: return
        outInsets.contentTopInsets = maxOf(outInsets.contentTopInsets, below)
        outInsets.visibleTopInsets = below
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(0, top, win.width, win.height)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        // The pad's keys glide from where they were before the turn. Android redraws once inside the turn while the
        // window is still the old size (Creative's build 172 check: ~70 ms of a cut-off pad, then a snap), so keep the
        // old boxes, hide that first drawing, and glide on the real one.
        glideFrom = HashMap(padBoxes)
        super.onConfigurationChanged(newConfig)
        root?.alpha = 0f
        // Folding, opening or turning the phone: redraw with the layout remembered for this screen.
        root?.post { root?.alpha = 1f; render(); glideFrom = null }
    }
    /** The pad's key boxes from before a turn (null when not turning). */
    private var glideFrom: Map<String, android.graphics.RectF>? = null

    /** The Layout Lab layout on screen now, if any (read once per render). */
    private var labNow: com.herdofhelpers.helperboard.core.LabLayout? = null

    /**
     * Hold 123 / ABC / #+= (raven575, 12-07): one pop-up with every page and ⚙ Settings, which sits first, right under
     * the thumb, so Settings is one hold-and-lift away. Slide to another choice and lift, as with any hold list.
     */
    private fun showModeMenu(tv: View, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        val here = when (mode) { Mode.ABC -> KeyKind.MODE_ABC; Mode.NUMBERS -> KeyKind.MODE_NUMBERS; Mode.SYMBOLS -> KeyKind.MODE_SYMBOLS
            Mode.TAKES -> KeyKind.MODE_TAKES; Mode.EMOJI -> KeyKind.MODE_EMOJI }
        val keys = Layouts.modeStrip(prefs.showEmoji, showSystemKeys = true).filter { it.kind != here }
            .sortedBy { if (it.kind == KeyKind.SETTINGS) 0 else 1 }
        val actions = LinkedHashMap<String, () -> Unit>()
        for (k in keys) actions[k.label] = { onKey(k) }
        // The three number pads live in this same hold list (Creative CRTV-0147: "options under the 123 button").
        val cls = padClass()
        for (kind in com.herdofhelpers.helperboard.core.NumberPads.offered(cls)) {
            val name = when (kind) { com.herdofhelpers.helperboard.core.PadKind.NUMBER -> "Number"
                com.herdofhelpers.helperboard.core.PadKind.ARROWS -> "Arrows"; com.herdofhelpers.helperboard.core.PadKind.COMBO -> "Combo" }
            val on = mode == Mode.NUMBERS && padShown == kind
            actions[(if (on) "✓" else "") + name] = { padNow = kind; mode = Mode.NUMBERS; render() }
        }
        hidePreview(); showAlternates(tv, actions.keys.toList(), p); altActions = actions; buzz(tv)
    }

    /**
     * Hold 🎙 (raven575 02:28 + 02:32 UTC 12-14): music while you talk, which mic, and ⚙ to the recording settings.
     * ✓ marks the current choices. Headset and wired mics are offered only while one is connected.
     */
    private fun showMicMenu(tv: View, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        val actions = LinkedHashMap<String, () -> Unit>()
        fun music(label: String, v: Int) { actions[(if (prefs.recMusic == v) "✓" else "") + label] = {
            prefs.recMusic = v; timedNotice("🎙 Music: $label from the next recording", 5000) } }
        fun mic(v: Int) { val l = MicChoice.label(v).substringBefore(' ') + if (v == MicChoice.AUTO) " auto" else " mic"
            actions[(if (prefs.recMic == v) "✓" else "") + l] = {
            prefs.recMic = v
            timedNotice("🎙 ${MicChoice.label(v)} from the next recording" +
                (if (v == MicChoice.BLUETOOTH_MIC) " (music pauses: a headset mic puts the headset in call mode)" else ""), 6000) } }
        actions["⚙"] = { startActivity(Intent(this, VaultActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(VaultActivity.EXTRA_OPEN, VaultActivity.VOICE_SETTINGS)) }
        music("⏸ pause", 0); music("🔉 lower", 1); music("🎵 keep", 2)
        mic(MicChoice.PHONE)
        if (prefs.recMic == MicChoice.BLUETOOTH_MIC || MicChoice.has(this, MicChoice.BLUETOOTH)) mic(MicChoice.BLUETOOTH_MIC)
        if (prefs.recMic == MicChoice.WIRED_MIC || MicChoice.has(this, MicChoice.WIRED)) mic(MicChoice.WIRED_MIC)
        mic(MicChoice.AUTO)
        hidePreview(); showAlternates(tv, actions.keys.toList(), p); altActions = actions; buzz(tv)
    }

    private fun suggestionBar(): View {
        val bar = suggestionBarInner()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        toastBox = box
        showToasts()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(bar, bar.layoutParams ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun suggestionBarInner(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        suggestionRow = row
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        val h = KeyLook.dp(this, prefs.stripHeightDp)
        // v2.2 layouts have no ↶ or 🎙 in the bottom row: they sit at the right end of this strip instead.
        // A Lab layout with its own ↶ and 🎙 (raven575's, by the space bar) leaves the strip whole for suggestions.
        // Any built-in layout with its own 🎙 or ↶ (Layer Wings has 🎙 by the space bar) doesn't repeat it up here either
        // (raven575 12-17: two mic buttons on Wings).
        val onBoard = (labNow?.rows ?: Layouts.forMode(mode, prefs.numberStyle, myRow = prefs.myRow(), multi = prefs.multiKeyItems,
            coder = prefs.coderKeys, style = prefs.layoutStyle)).flatten().map { it.kind }.toSet()
        val extras = listOf(Key("↶", kind = KeyKind.UNDO) to 40, Key("🎙", kind = KeyKind.MIC) to prefs.stripMicWidthDp).filter { it.first.kind !in onBoard }
        if (prefs.layoutStyle == com.herdofhelpers.helperboard.core.LayoutStyle.CLASSIC || mode != Mode.ABC || extras.isEmpty())
            return scroll.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
            addView(scroll, LinearLayout.LayoutParams(0, h, 1f))
            for ((k, w) in extras) {
                val lp = LinearLayout.LayoutParams(KeyLook.dp(this@HelperBoardIme, w), h).apply {
                    setMargins(KeyLook.dp(this@HelperBoardIme, 2), 0, KeyLook.dp(this@HelperBoardIme, 2), 0)
                }
                // 🎙 at the left end when set in the layout editor (raven575 03:20 UTC 12-19).
                if (k.kind == KeyKind.MIC && prefs.stripMicLeft) addView(keyView(k), 0, lp) else addView(keyView(k), lp)
            }
        }
    }

    private fun refreshSuggestions() {
        val row = suggestionRow ?: return
        suggestionAsk++  // any answer still being worked out is for an older word now
        fanEcho?.text = if (policy.isPrivate) "•••" else textBefore(40)
        row.removeAllViews()
        // While recording, the listening Buddy and the wave are always first and the same size, so they never move;
        // notes, checks and chips come and go to their right (raven575 12-13: a check bumped the wave and it jumped).
        if (recorder != null) {
            row.addView(buddyChip("listen_ears_glow", "Listening"))
            if (prefs.recWave) {
                val wave = waveView ?: VoiceWaveView(this) { recorder?.wave }.also { waveView = it }
                wave.color = KeyLook.palette(this, prefs).accent
                (wave.parent as? ViewGroup)?.removeView(wave)
                wave.setOnClickListener { if (live != null && !wentHidden) setHoldLive(!holdLive) }
                row.addView(wave, LinearLayout.LayoutParams(KeyLook.dp(this, 96), KeyLook.dp(this, 28)))
            }
        }
        addToastChip(row)
        // Working notes (re-reading, finishing) are a small icon pill; word guesses stay beside them (option B).
        val working = notice == WHISPER_READING || notice == FINISHING
        if (working && notice == WHISPER_READING) row.addView(buddyChip("reading_glass", "Re-reading your words"))
        else if (working) row.addView(chip(notice!!, false) {})
        else notice?.let { row.addView(chip(it, false) { val tap = noticeTap; notice = null; noticeTap = null; refreshSuggestions(); tap?.invoke() }); addSpellChips(row); return }
        if (recorder != null) {
            // Pause = words you say are kept back instead of typed, so the app stops scrolling to the box while you
            // read; tap again (or stop) to type them all at once.
            if (live != null && !wentHidden) row.addView(
                if (holdLive) chip("▶ Type held words", true) { setHoldLive(false) }
                else chip("⏸ Pause typing", false) { setHoldLive(true) })
            addSpellChips(row)
            return
        }
        if (sendPicking) {
            row.addView(chip("Send with:", true) {})
            SEND_WAYS.forEachIndexed { i, w -> row.addView(chip(w, false) { sendPicking = false; trySend(i, learn = true) }) }
            row.addView(chip("✕", false) { sendPicking = false; refreshSuggestions() })
            return
        }
        if (policy.isPrivate && !prefs.allowPrivateSaving) {
            row.addView(chip("🔒 Private box: nothing here is learned or saved", false) {}); return
        }
        if (addSpellChips(row)) return
        cursorWord?.let { (w, _, _) ->
            val choices = fixMemory[w.lowercase()] ?: emptyList()
            if (choices.isNotEmpty()) {
                row.addView(chip("✓ $w", true) { cursorWord = null; refreshSuggestions() })
                choices.forEach { c -> row.addView(chip(c, false) { swapCursorWord(c) }) }
                return
            }
        }
        lastFix?.let { (original, fixed) ->
            row.addView(chip("↶ $original", true) { undoFix() })
            row.addView(chip("✓ $fixed", false) { lastFix = null; refreshSuggestions() })
            return
        }
        lastSwiped?.let { swiped ->
            // The typed best guess comes first (lit), then the other choices; tapping one swaps it in.
            if (swipeAlternatives.isNotEmpty()) row.addView(chip("✓ $swiped", true) { if (logSwipes()) swipeLog.tappedGuess(); lastSwiped = null; swipeAlternatives = emptyList(); refreshSuggestions() })
            swipeAlternatives.forEachIndexed { i, alt -> row.addView(chip(alt, false) { replaceSwiped(swiped, alt, i + 1) }) }
            if (swipeAlternatives.isNotEmpty()) { addEmojiChips(row, textBefore(120)); return }
        }
        val before = textBefore(120)
        val word = PersonalDictionary.currentWord(before)
        val (prevWord, _) = com.herdofhelpers.helperboard.core.NextWords.context(before)
        if (word.isEmpty()) {
            learnPair(before)
            addTakeChip(row)
            addPasteChip(row)
            addEmojiChips(row, before)
            // Likely next words before you type (raven575 12-09): yours first, then everyday ones.
            if (!policy.isPrivate && wordsLang == "en" && (before.isEmpty() || before.last().isWhitespace()))
                for (g in nextWords.guess(prevWord, max = 4)) {
                    val shown = if (prevWord.isEmpty() || g == "i" || g.startsWith("i'")) g.replaceFirstChar { it.uppercase() } else g
                    row.addView(chip(shown, false) { insertNextWord(shown) })
                }
            return
        }
        val list = words
        val wantFix = prefs.autocorrect && autocorrectAllowed() && typed.toString() == word
        val english = wordsLang == "en"
        // Looking through 25,000 words takes too long to do between two key presses, so it happens off the main
        // thread; only the newest word's answer is shown (raven575, 11-22: fast typing froze).
        val ask = ++suggestionAsk
        suggester.execute {
            // Skip asks that are already out of date (typing moved on), so a slow word never holds up the newest one.
            if (ask != suggestionAsk) return@execute
            val found = runCatching {
                // With autocorrect on, show the fix that space would make, so it's never a surprise.
                val fix = if (wantFix && list != null)
                    Autocorrect.fix(word, list, known = { w -> dict.isKnown(w) }, english = english, splitSpace = prefs.offerMissedSpace)?.takeIf { it != word } else null
                // Words that usually follow the last one come first, narrowed by the letters typed so far.
                val follow = if (english) nextWords.guess(prevWord, word, max = 2) else emptyList()
                val picks = (follow.map { WordList.matchCase(word, it) } + dict.complete(word) + (list?.complete(word) ?: emptyList()).map { WordList.matchCase(word, it) })
                    .distinctBy { it.lowercase() }.take(4)
                val unknown = !dict.isKnown(word) && list?.isKnown(word) != true && word.length > 1
                // A missed space ("fora" -> "for a") is always offered first for an unknown word, even with autocorrect off.
                val split = if (prefs.offerMissedSpace && unknown && list != null && english) Autocorrect.missedSpace(word, word.lowercase(), list) else null
                Triple(fix, (listOfNotNull(split?.takeIf { it != fix }) + picks).take(4), unknown)
            }.getOrNull() ?: return@execute
            main.post {
                if (ask != suggestionAsk || suggestionRow !== row) return@post
                val (fix, picks, unknown) = found
                if (wantFix) fixReady = word to fix
                fix?.let { row.addView(chip("→ $it", true) { replaceCurrentWord(word, it) }) }
                addEmojiChips(row, before)
                for (s in picks) row.addView(chip(s, false) { replaceCurrentWord(word, s) })
                if (unknown) row.addView(chip("＋ save \"$word\"", false) {
                    dict.approve(word); prefs.saveDictionary(dict); refreshSuggestions()
                })
            }
        }
    }

    @Volatile private var suggestionAsk = 0
    private val PASTE_FRESH_MS = 120_000L

    private var nextWordsLoaded = -1L
    private var nextWordsNow: com.herdofhelpers.helperboard.core.NextWords? = null
    /** Reloaded when Settings cleared it, so a cleared list is never saved back. */
    private val nextWords: com.herdofhelpers.helperboard.core.NextWords
        get() {
            val stamp = prefs.nextWordsCleared
            if (nextWordsNow == null || stamp != nextWordsLoaded) {
                nextWordsLoaded = stamp; learnedSinceSave = 0
                nextWordsNow = com.herdofhelpers.helperboard.core.NextWords(prefs.nextWords)
            }
            return nextWordsNow!!
        }
    private var learnedAt = ""
    private var learnedSinceSave = 0

    /** After a word and a space: remember which word came after which (never in private boxes or with learning off). */
    private fun learnPair(before: String) {
        if (policy.isPrivate || !prefs.learnWords || !policy.learnWords || before.isEmpty() || !before.last().isWhitespace()) return
        val m = Regex("(?:([\\p{L}']+)([^\\p{L}']*))?([\\p{L}']+)[^\\p{L}'\\s]*\\s+$").find(before.takeLast(120)) ?: return
        val key = before.length.toString() + m.value
        if (key == learnedAt) return
        learnedAt = key
        val prev = if (m.groupValues[1].isEmpty() || m.groupValues[2].any { it in ".?!\n" }) "" else m.groupValues[1]
        nextWords.learn(prev, m.groupValues[3])
        if (++learnedSinceSave >= 10) { learnedSinceSave = 0; prefs.nextWords = nextWords.serialize() }
    }

    /** Types a guessed next word and a space; capital at a sentence start. */
    private fun insertNextWord(w: String) {
        val ic = currentInputConnection ?: return
        ic.commitText("$w ", 1); autoSpace = true
        updateAutoCap(); refresh()
    }

    /**
     * My-words chips after dictation (shown even beside a notice or while recording, raven575 12-01: they were hidden
     * and taught spellings seemed ignored). "Did you mean" also teaches: the phone's spelling is added to that word's
     * list in Settings, so next time it is fixed without asking.
     */
    private fun addSpellChips(row: LinearLayout): Boolean {
        if (teachPicking) {
            // Pick the word that came out wrong; Settings opens with it filled in, ready for your spelling.
            row.addView(chip("Which word?", true) {})
            for (w in teachWords.asReversed()) row.addView(chip(w, false) {
                teachPicking = false; teachWords = emptyList(); refreshSuggestions()
                startActivity(Intent(this, VaultActivity::class.java).putExtra(VaultActivity.EXTRA_TEACH, w)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            row.addView(chip("✕", false) { teachPicking = false; refreshSuggestions() })
            return true
        }
        if (spellNotes.isEmpty() && teachWords.isEmpty()) return false
        for (n in spellNotes) row.addView(chip(if (n.sure) "✓ ${n.now} · ↶ ${n.other}" else "Did you mean ${n.other}?", !n.sure) {
            swapRecentWord(n.now, n.other); spellNotes = spellNotes - n
            if (!n.sure) prefs.spellOnce = com.herdofhelpers.helperboard.core.SpellOnce.learn(prefs.spellOnce, n.now, n.other)
            refreshSuggestions()
        })
        // Says what it does (raven575 12-09: "I don't know what it's asking me to do").
        if (teachWords.isNotEmpty()) row.addView(chip("✏ Fix a word", false) { teachPicking = true; refreshSuggestions() })
        row.addView(chip("✕", false) { spellNotes = emptyList(); teachWords = emptyList(); refreshSuggestions() })
        return true
    }

    /** Words from the latest dictation, for the ✏ Teach chip (raven575 12-01: make teaching a spelling easier). */
    private var teachWords: List<String> = emptyList()
    private var teachPicking = false
    /** After dictation: words typed your way (tap to undo) and close ones to ask about (tap to use your spelling). */
    private data class SpellNote(val now: String, val other: String, val sure: Boolean)
    private var spellNotes: List<SpellNote> = emptyList()
    private var waveView: VoiceWaveView? = null
    /** The laughter model, loaded the first time it is needed and kept while the keyboard lives. */
    private var laughDetector: LaughDetector? = null
    /** The autocorrect answer for the word being typed, worked out in the background: (word, fix or null). */
    private var fixReady: Pair<String, String?>? = null
    private val suggester = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun takesDrawer(): View {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val recent = takes.all(recordingTake?.id).filter { it.trashedAtMs == null }.take(4)
        if (recent.isEmpty()) list.addView(label("No takes yet. Tap 🎙 to record one."))
        for (t in recent) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val text = t.text.ifEmpty { "(audio only, ${takes.seconds(t.id)} s)" }
            line.addView(label((if (t.kept) "✅ " else "") + text).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (t.text.isNotEmpty()) line.addView(chip("Paste", false) {
                currentInputConnection?.commitText(t.text, 1); takes.touch(t)
            })
            line.addView(chip(if (t.kept) "Kept" else "Keep", t.kept) { t.kept = !t.kept; takes.touch(t); render() })
            list.addView(line)
        }
        list.addView(chip("Open Take Vault", false) { openTakeVault() })
        return list
    }

    /** Two rows side by side with one tall key at the right that covers both (the big ⏎). */
    private fun tallBlock(top: List<Key>, bottom: List<Key>, tall: Key): View {
        val block = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(keyRow(top)); left.addView(keyRow(bottom))
        val leftWeight = maxOf(top.sumOf { it.weight.toDouble() }, bottom.sumOf { it.weight.toDouble() }).toFloat()
        block.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, leftWeight))
        val gap = KeyLook.dp(this, prefs.rowGapDp)
        block.addView(keyView(tall), LinearLayout.LayoutParams(0, KeyLook.dp(this, prefs.keyHeightDp) * 2 + gap, tall.weight).apply {
            setMargins(KeyLook.dp(this@HelperBoardIme, 2), gap / 2, KeyLook.dp(this@HelperBoardIme, 2), gap / 2)
        })
        return block
    }

    /** Compact's right column (v2.2): three rows of keys on the left, [top] over [bottom] beside them, 1.5 rows each. */
    private fun sideColumn(rows: List<List<Key>>, top: Key, bottom: Key): View {
        val block = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val units = com.herdofhelpers.helperboard.core.LabLayout::units
        val full = rows.maxOf { units(it) }
        rows.forEach { left.addView(keyRow(it, fullUnits = full)) }
        block.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, full))
        val gap = KeyLook.dp(this, prefs.rowGapDp)
        val each = (KeyLook.dp(this, prefs.keyHeightDp) * 3 + gap * 3) / 2 - gap
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (k in listOf(top, bottom)) col.addView(keyView(k), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, each).apply {
            setMargins(KeyLook.dp(this@HelperBoardIme, 2), gap / 2, KeyLook.dp(this@HelperBoardIme, 2), gap / 2)
        })
        block.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, top.weight))
        return block
    }

    // ---------- Emoji window ----------

    private var emojiGroup = EmojiGroup.FEELINGS
    /** Non-null while searching emoji: what has been typed into the search line. */
    private var emojiQuery: String? = null

    /** A big emoji window: search line, recent emoji, group tabs, and a scrolling grid (or the search results). */
    private fun emojiPanel(): View {
        val p = KeyLook.palette(this, prefs)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val q = emojiQuery
        top.addView(chip(if (q == null) "🔍 Search by name or feeling" else "🔍 $q▏", q != null) {
            if (emojiQuery == null) { emojiQuery = ""; render() }
        }, LinearLayout.LayoutParams(0, KeyLook.dp(this, 34), 1f))
        if (q != null) top.addView(chip("✕ Done", false) { emojiQuery = null; render() })
        panel.addView(top)

        if (q != null) {
            // Results in one scrolling line, so the letter keys fit underneath.
            val hits = EmojiBook.search(q)
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            if (q.isBlank()) line.addView(label("Type a name or a feeling, like happy, tired, love, dog"))
            else if (hits.isEmpty()) line.addView(label("No emoji for \"$q\" yet"))
            for (e in hits) line.addView(emojiCell(e.char, p))
            panel.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, KeyLook.dp(this, 52)))
            return panel
        }

        val recent = prefs.recentEmoji.take(prefs.recentEmojiCount)
        if (recent.isNotEmpty()) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            line.addView(label("Recent"))
            for (e in recent) line.addView(emojiCell(e, p))
            panel.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) })
        }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (g in EmojiGroup.entries) tabs.addView(chip("${g.icon} ${g.label}", g == emojiGroup) { emojiGroup = g; render() })
        panel.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        EmojiBook.inGroup(emojiGroup).chunked(8).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (e in chunk) row.addView(emojiCell(e.char, p), LinearLayout.LayoutParams(0, KeyLook.dp(this, 50), 1f))
            repeat(8 - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(row)
        }
        panel.addView(android.widget.ScrollView(this).apply { addView(grid) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, KeyLook.dp(this, prefs.keyHeightDp * 4)))
        return panel
    }

    private fun emojiCell(e: String, p: com.herdofhelpers.helperboard.core.HerdPalette) = TextView(this).apply {
        text = e; textSize = 26f; gravity = Gravity.CENTER
        val pad = KeyLook.dp(this@HelperBoardIme, 6); setPadding(pad, 0, pad, 0)
        minWidth = KeyLook.dp(this@HelperBoardIme, 44); minHeight = KeyLook.dp(this@HelperBoardIme, 48)
        setTextColor(p.text)
        setOnClickListener {
            currentInputConnection?.commitText(e, 1)
            // Recent emoji are remembered on the phone only, and never from private boxes.
            if (!policy.isPrivate) prefs.recentEmoji = Layouts.rememberEmoji(prefs.recentEmoji, e, EmojiBook.MAX_RECENT)
            if (emojiQuery == null) render()
        }
    }

    /** A closed outline through [pts] with each corner rounded by [r] (an L-shaped key). */
    private val ARC_KINDS = setOf(KeyKind.CHAR, KeyKind.MULTI, KeyKind.CAPS_LOCK, KeyKind.SHIFT, KeyKind.BACKSPACE,
        KeyKind.ENTER, KeyKind.TAB, KeyKind.UNDO)

    private fun roundedShape(pts: List<Pair<Float, Float>>, r: Float): android.graphics.Path {
        val path = android.graphics.Path()
        val n = pts.size
        fun toward(a: Pair<Float, Float>, b: Pair<Float, Float>): Pair<Float, Float> {
            val dx = b.first - a.first; val dy = b.second - a.second
            val len = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.001f)
            val d = minOf(r, len / 2)
            return (a.first + dx / len * d) to (a.second + dy / len * d)
        }
        for (i in 0 until n) {
            val prev = pts[(i + n - 1) % n]; val cur = pts[i]; val next = pts[(i + 1) % n]
            val a = toward(cur, prev); val b = toward(cur, next)
            if (i == 0) path.moveTo(a.first, a.second) else path.lineTo(a.first, a.second)
            path.quadTo(cur.first, cur.second, b.first, b.second)
        }
        path.close()
        return path
    }

    /** [rowDp] and [fullUnits] come from a Layout Lab layout: its row height, and the widest row so short rows end in space. */
    private fun keyRow(keys: List<Key>, rowDp: Int? = null, fullUnits: Float? = null): View {
        // Not lined up by text baseline: a key with smaller words (123) was pushed lower than its row (raven575 12-10).
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        val gap = KeyLook.dp(this, prefs.rowGapDp)
        val h = rowDp?.let { KeyLook.dp(this, it) - gap } ?: KeyLook.dp(this, prefs.keyHeightDp)
        fun space(w: Float) = row.addView(View(this), LinearLayout.LayoutParams(0, h, w))
        // Arc bends only the letter rows.
        val bend = arcing && keys.any { it.kind == KeyKind.CHAR && it.label.length == 1 && it.label[0].isLetter() }
        if (bend && !arcPadded) { arcPadded = true; row.setPadding(0, KeyLook.dp(this, arcDp), 0, 0) }
        for (k in keys) {
            if (k.gap > 0f) space(k.gap)
            val v = keyView(k)
            if (bend && (k.kind == KeyKind.CHAR || k.kind == KeyKind.MULTI || k.kind == KeyKind.CAPS_LOCK || k.kind == KeyKind.SHIFT)) arcViews += v
            row.addView(v, LinearLayout.LayoutParams(0, h, k.weight).apply {
                setMargins(KeyLook.dp(this@HelperBoardIme, 2), gap / 2, KeyLook.dp(this@HelperBoardIme, 2), gap / 2)
            })
        }
        val left = (fullUnits ?: 0f) - com.herdofhelpers.helperboard.core.LabLayout.units(keys)
        if (left > 0.01f) space(left)
        return row
    }

    /**
     * A Layout Lab board (raven575 16:29 UTC 12-06: keys can turn and be up to 3 rows tall). Rows are laid out by
     * [com.herdofhelpers.helperboard.core.LabLayout.place]: a tall key leaves an empty stand-in in its own row and a hole
     * in each row below, and once the rows are measured the real key is laid over them, from the top of the first to the
     * bottom of the last.
     */
    private fun labBoard(rows: List<List<Key>>, heightsDp: List<Int>, fullUnits: Float, bendAll: Boolean = false): View {
        val frame = FrameLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val gap = KeyLook.dp(this, prefs.rowGapDp)
        val side = KeyLook.dp(this, 2)
        val rowViews = ArrayList<LinearLayout>()
        class Tall(val r: Int, val key: Key, val view: KeyText, val own: View, val ownWeight: Float)
        val talls = ArrayList<Tall>()
        val nudged = ArrayList<Pair<View, Key>>()
        com.herdofhelpers.helperboard.core.LabLayout.place(rows).forEachIndexed { r, slots ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            val h = KeyLook.dp(this, heightsDp.getOrElse(r) { 48 }) - gap
            fun space(w: Float) = row.addView(View(this), LinearLayout.LayoutParams(0, h, w))
            // Arc bends every Lab row but the space row: the number row and ⌫ ⏎ follow the curve too (raven575, 12-07).
            val bend = arcing && (bendAll || rows[r].none { it.kind == KeyKind.SPACE })
            if (bend && !arcPadded) { arcPadded = true; row.setPadding(0, KeyLook.dp(this, arcDp), 0, 0) }
            for (sl in slots) {
                if (sl.space > 0f) space(sl.space)
                val k = sl.key
                val v: View = if (k != null && sl.owner == null) keyView(k).also {
                    if (bend && (bendAll || k.kind in ARC_KINDS)) arcViews += it
                    if (k.dx != 0f || k.dy != 0f) nudged += it to k
                } else View(this).also { stand ->
                    if (k != null) talls += Tall(r, k, (keyView(k) as KeyText).also { tv -> if (bend && (bendAll || k.kind in ARC_KINDS)) arcViews += tv }, stand, sl.weight)
                }
                row.addView(v, LinearLayout.LayoutParams(0, h, sl.weight).apply { setMargins(side, gap / 2, side, gap / 2) })
            }
            val left = fullUnits - com.herdofhelpers.helperboard.core.LabLayout.slots(slots)
            if (left > 0.01f) space(left)
            col.addView(row); rowViews += row
        }
        for (t in talls) frame.addView(t.view, FrameLayout.LayoutParams(0, 0))
        fun placeLabExtrasNow() {
            for ((v, k) in nudged) {
                val unit = (v.width + 2 * side) / k.weight
                v.translationX = k.dx * unit
                val dy = k.dy * ((v.parent as View).height); v.translationY = dy; baseShiftY[v] = dy
            }
            for (t in talls) {
                // The key's box: from its own stand-in across its full width, down through the rows it reaches.
                val k = t.key
                val ownRow = rowViews[t.r]
                val unit = (t.own.width + 2 * side) / t.ownWeight
                val span = kotlin.math.ceil(k.tall - 0.05f).toInt().coerceIn(1, 3)
                val cut = if (span > 1 && k.notchAt != null) k.notchW.coerceIn(0f, k.weight - 0.3f) else 0f
                val topCut = k.notchAt?.startsWith("t") == true; val leftCut = k.notchAt?.endsWith("l") == true
                val left = ownRow.left + t.own.left - (if (topCut && leftCut) cut * unit else 0f)
                val top = ownRow.top + t.own.top
                val lastI = (t.r + span - 1).coerceAtMost(rowViews.size - 1)
                val last = rowViews[lastI]
                val frac = (k.tall - (span - 1)).coerceIn(0.1f, 1f)
                val bottom = last.top + gap / 2 + if (lastI == t.r) t.own.height.toFloat() else frac * (last.height - gap)
                val w = (k.weight * unit - 2 * side).toInt(); val hgt = (bottom - top).toInt()
                t.view.layoutParams = FrameLayout.LayoutParams(w, hgt).apply { leftMargin = left.toInt(); topMargin = top }
                // Only once the rows have a size: a key 2 px tall can't be cut into an L (crash 05:15 UTC 12-07).
                if (cut > 0f && lastI > t.r && hgt > 4 && w > 4) {
                    // L shape: cut a corner away. A bottom cut runs under the first row; a top cut beside it.
                    // Depth: down to the row line unless the Lab sets one (n.h, rows). Every corner is rounded, the
                    // inside one too, so the cut looks made that way (raven575, 12-07).
                    val cw = cut * unit
                    val rowLine = if (topCut) (rowViews[t.r + 1].top + gap / 2 - top).toFloat() else hgt - t.own.height.toFloat()
                    // A cut n.h rows deep ends on a real row line (gaps counted), so a reverse-L ⏎'s foot starts where
                    // the space row starts and doesn't run up under the ⇧ (raven575 18:47 UTC 12-07).
                    val whole = k.notchH.toInt(); val part = k.notchH - whole
                    val deepLine = if (topCut && whole >= 1 && t.r + whole < rowViews.size)
                        (rowViews[t.r + whole].top + gap / 2 - top) + part * rowViews[t.r + whole].height else null
                    val dh = (deepLine ?: if (k.notchH > 0f) k.notchH * ownRow.height else rowLine).coerceIn(1f, maxOf(1f, hgt - 1f))
                    val wf = w.toFloat(); val hf = hgt.toFloat()
                    val pts = mutableListOf(0f to 0f, wf to 0f, wf to hf, 0f to hf)
                    val (ci, swap) = when (k.notchAt) {
                        "tl" -> 0 to listOf(0f to dh, cw to dh, cw to 0f)
                        "tr" -> 1 to listOf(wf - cw to 0f, wf - cw to dh, wf to dh)
                        "br" -> 2 to listOf(wf to hf - dh, wf - cw to hf - dh, wf - cw to hf)
                        else -> 3 to listOf(cw to hf, cw to hf - dh, 0f to hf - dh)
                    }
                    pts.removeAt(ci); pts.addAll(ci, swap)
                    val x0 = if (leftCut) 0f else wf - cw
                    t.view.notch = if (topCut) android.graphics.RectF(x0, 0f, x0 + cw, dh) else android.graphics.RectF(x0, hf - dh, x0 + cw, hf)
                    t.view.shape = roundedShape(pts, minOf(KeyLook.dp(this, 8).toFloat(), cw / 2, dh / 2))
                    t.view.invalidate() // redraw so the icon moves out of the cut into the L's corner
                }
                if (k.dx != 0f || k.dy != 0f) {
                    t.view.translationX = k.dx * unit
                    val dy = k.dy * ownRow.height; t.view.translationY = dy; baseShiftY[t.view] = dy
                }
            }
            // The tall keys were just placed: bend once they have been laid out where they now sit.
            if (arcing) frame.post { root?.let { applyArc(it) } }
        }
        // Placed once the rows really have their size, and again if it changes (fold, turn). A plain post ran before
        // the first layout, when every row was 0 tall (crash 05:15 UTC 12-07).
        if (talls.isNotEmpty() || nudged.isNotEmpty()) col.addOnLayoutChangeListener { _, l, tp, rt, bm, ol, ot, ort, obm ->
            if (rt - l > 0 && bm - tp > 0 && (rt - l != ort - ol || bm - tp != obm - ot)) col.post { runCatching { placeLabExtrasNow() }
                .onFailure { android.util.Log.w("HelperBoard", "lab keys not placed", it) } }
        }
        return frame
    }

    /** Recording time as m:ss, so a long take fits the 🎙 key (raven575 17:25 UTC 12-07). */
    private fun clock(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)

    private fun isStarKey(k: Key) = k.label.isBlank() || k.label.startsWith("✦")

    private fun labelFor(k: Key): String = when (k.kind) {
        KeyKind.CHAR -> shift.apply(k.label)
        KeyKind.SHIFT -> when (shift.state) { Shift.OFF -> "⇧"; Shift.ONCE -> "⬆"; Shift.LOCKED -> "⇪" }
        // Recording: just the time; the key turns red, and tapping it stops (raven575 12-09: "⏹ 0:02" ran off the key).
        // Recording draws Creative's look (RecKeyLook) in place of the label (raven575 12-10: the boxed timer looked broken).
        KeyKind.MIC -> "🎙"
        KeyKind.CAPS_LOCK -> if (shift.state == Shift.LOCKED) "⇪ ON" else k.label
        KeyKind.TAB -> "⇥"
        // ✦ only opens its list (raven575, 12-05): it never types on its own. A multi-key with its own label (the @ key:
        // @ .com ...) shows that label, types it on a tap and opens the list on a hold (raven575, 12-07).
        KeyKind.MULTI -> if (isStarKey(k)) "✦" else k.label
        else -> k.label
    }

    /** The 🎙 key draws Creative's look (HQ-0478 v7): ready mic, start, recording and stop, from the saved tuning. */
    private fun micLook(tv: KeyText, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        RecLook.load(this)
        tv.micKey = true; tv.readyFill = p.accent; tv.readyInk = p.onAccent; tv.recDark = p.dark
        tv.recSince = recStartedAt; tv.recStopAt = recStoppedAt; tv.recStopT = recStoppedT
    }

    private fun keyColors(k: Key, p: com.herdofhelpers.helperboard.core.HerdPalette): Pair<Int, Int> {
        val capsOn = (k.kind == KeyKind.SHIFT && shift.state != Shift.OFF) ||
            (k.kind == KeyKind.CAPS_LOCK && shift.state == Shift.LOCKED)
        return when {
            k.kind == KeyKind.MIC && recorder != null -> p.stop to p.onStop
            k.kind == KeyKind.MIC -> p.accent to p.onAccent
            capsOn -> p.good to p.onGood
            k.kind == KeyKind.MULTI -> p.soft to p.softInk // ✦ stands apart from the letters (raven575, 12-05)
            // ⏎ reads as one big button, not dark space next to ⇧ (raven575 12-09).
            k.kind == KeyKind.ENTER -> p.soft to p.softInk
            k.kind == KeyKind.CHAR || k.kind == KeyKind.SPACE -> p.surface to p.text
            else -> p.sunk to p.text
        }
    }

    /**
     * After a key press: change the letters (shift) and the suggestions in place. Rebuilding every key here is what
     * froze fast typing and dropped keys (raven575, 11-22): a thumb already down on an old key lost its press.
     */
    private fun refresh() {
        if (root == null) return
        val p = KeyLook.palette(this, prefs)
        for ((k, tv) in keyViews) {
            val label = labelFor(k)
            if (tv.text.toString() != label) tv.text = label
            if (k.kind == KeyKind.SHIFT || k.kind == KeyKind.CAPS_LOCK || k.kind == KeyKind.MIC) {
                val (c, ink) = keyColors(k, p)
                tv.setTextColor(ink)
                if (k.kind == KeyKind.MIC && tv is KeyText) { micLook(tv, p); tv.invalidate() }
                if (!tv.isPressed) tv.background = KeyLook.keyBackground(this, c, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
            }
        }
        suggestSoon()
    }

    // Asking the app for its text waits on that app. Doing it after every key press piled up while typing or
    // deleting fast in a long text and froze the keyboard (raven575, 12-01). Now the strip and Shift catch up once
    // the keys go quiet for a moment, so a burst of presses makes one ask, not one per key.
    private val suggestToken = Any()
    /** Recording's own timers (clock tick, snip-after-pause): stopping clears only these, so notes keep their timers. */
    private val recToken = Any()
    private val teachToken = Any()
    private val capsToken = Any()
    private fun suggestSoon() {
        main.removeCallbacksAndMessages(suggestToken)
        main.postAtTime({ refreshSuggestions() }, suggestToken, SystemClock.uptimeMillis() + 120)
    }
    private fun capsSoon() {
        main.removeCallbacksAndMessages(capsToken)
        main.postAtTime({ updateAutoCap(); refresh() }, capsToken, SystemClock.uptimeMillis() + 120)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun keyView(k: Key): TextView {
        val tv = KeyText(this)
        tv.face = face
        tv.text = labelFor(k)
        tv.gravity = Gravity.CENTER
        tv.textSize = if (k.label.lines().maxOf { it.length } > 2) 14f else 20f
        tv.typeface = KeyLook.typeface(prefs)
        if (k.turn != 0f) { tv.rotation = k.turn; baseTurn[tv] = k.turn }
        val p = KeyLook.palette(this, prefs)
        val (_, ink) = keyColors(k, p)
        keyViews += k to tv
        tv.setTextColor(ink)
        // A small mark in the corner shows what holding the key types (! over 1, ( over 9), so people know it's there.
        if (prefs.holdHints && (k.kind == KeyKind.CHAR) && emojiQuery == null) {
            tv.holdMark = Alternates.hint(k.label, k.hold); tv.hintColor = p.muted
        }
        if (prefs.holdHints && k.kind == KeyKind.UNDO) { tv.holdMark = "↷"; tv.hintColor = p.muted }
        if (prefs.holdHints && k.kind == KeyKind.MULTI && !isStarKey(k)) { tv.holdMark = k.items?.getOrNull(1); tv.hintColor = p.muted }
        tv.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
        if (k.kind == KeyKind.MIC) micLook(tv, p)
        tv.contentDescription = when (k.kind) {
            KeyKind.SPACE -> "space"; KeyKind.BACKSPACE -> "delete"; KeyKind.ENTER -> "enter"
            KeyKind.MIC -> "voice typing"; KeyKind.SHIFT -> "shift"; KeyKind.UNDO -> "undo"
            KeyKind.LEFT -> "cursor left"; KeyKind.RIGHT -> "cursor right"
            KeyKind.UP -> "cursor up"; KeyKind.DOWN -> "cursor down"; else -> k.label
        }
        val repeats = k.kind == KeyKind.BACKSPACE || k.kind == KeyKind.LEFT || k.kind == KeyKind.RIGHT || k.kind == KeyKind.UP || k.kind == KeyKind.DOWN
        if (k.kind == KeyKind.CHAR && k.label.length == 1 && k.label[0].isLetter()) letterViews[k.label[0].lowercaseChar()] = tv
        if (k.kind == KeyKind.SPACE) spaceView = tv
        val canSwipe = k.kind == KeyKind.CHAR && prefs.swipeTyping && emojiQuery == null && mode == Mode.ABC &&
            !(policy.isPrivate && !prefs.allowPrivateSaving)
        tv.setOnTouchListener { v, e ->
            lastKeyAt = SystemClock.uptimeMillis()
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                if (unplacedTake != null && k.kind != KeyKind.MIC) unplacedTake = null
                cursorWord = null
            }
            if (altOptions.isEmpty() && (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE)) {
                val here = IntArray(2); v.getLocationOnScreen(here); touchRawX = here[0] + e.x; touchRawY = here[1] + e.y
            }
            // After a hold, the choices bar is open: slide along it, lift to type the one under your finger.
            // A tap on ✦ opened the list: tap a choice in it, or touch any key to close it without typing.
            if (altOptions.isNotEmpty() && altTapMode) {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) hideAlternates()
                return@setOnTouchListener true
            }
            if (altOptions.isNotEmpty()) {
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> pickAlternate(e.rawX, e.rawY)
                    MotionEvent.ACTION_UP -> { v.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, edge = p.border); commitAlternate() }
                    MotionEvent.ACTION_CANCEL -> { v.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, edge = p.border); hideAlternates() }
                }
                return@setOnTouchListener true
            }
            // ⇧: tap = one capital; hold 1.8 s (a ring fills, then a click) = caps lock; a lock only turns off with a press
            // longer than 0.35 s, so a stray touch can't drop it (raven575 03:13 UTC 12-14).
            if (k.kind == KeyKind.SHIFT) { shiftTouch(v, e, p); return@setOnTouchListener true }
            if (k.kind == KeyKind.WING_NUM || k.kind == KeyKind.WING_NAV) { wingTouch(v, e, if (k.kind == KeyKind.WING_NUM) 1 else 2, k, p); return@setOnTouchListener true }
            // Swipe typing: once the finger travels more than half a key, this press is a swipe, not a tap.
            if (canSwipe) when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { swipeView = v; swipePath.clear(); swipePath.add(toScreen(v, e.x, e.y)); swiping = false }
                // With two thumbs down, the other key also gets "moves" when a thumb lands or lifts: only the key the
                // newest press started on can become a swipe.
                MotionEvent.ACTION_MOVE -> if (v === swipeView) {
                    // Every touch point since the last event, so the ink line is smooth even on fast swipes.
                    // Screen place = the key's place + the touch's place on the key. (Not rawX: with two thumbs down,
                    // Android can hand a key the other thumb's raw place, which looked like a swipe.)
                    // Mapped through the key's turn too (Arc, Split, the one-thumb fan).
                    for (h in 0 until e.historySize) swipePath.add(toScreen(v, e.getHistoricalX(h), e.getHistoricalY(h)))
                    val here = toScreen(v, e.x, e.y); val sx = here.x; val sy = here.y
                    swipePath.add(here)
                    if (swiping && prefs.swipeTrail) trail?.add(sx, sy)
                    if (!swiping) {
                        val dx = sx - swipePath[0].x; val dy = sy - swipePath[0].y
                        val moved = Math.hypot(dx.toDouble(), dy.toDouble()); val unit = if (fanFrame != null) minOf(v.width, v.height) else v.width
                        // A hold needs a still finger: once it starts to travel, the hold list can't open in the middle
                        // of a swipe (raven575 12-07: swipes after a word were sometimes missed).
                        if (moved > unit * 0.25) v.cancelLongPress()
                        if (moved > unit * 0.45) {
                            swiping = true; v.cancelLongPress(); v.isPressed = false; hidePreview()
                            if (testing) TypingTest.log.becameSwipe()
                            if (prefs.swipeTrail) trail?.let { t -> t.color = p.accent; t.clear(); swipePath.forEach { pt -> t.add(pt.x, pt.y) } }
                            v.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
                        }
                    }
                    if (swiping) return@setOnTouchListener true
                }
                MotionEvent.ACTION_UP -> if (swiping && v === swipeView) { swiping = false; trail?.lift(); finishSwipe(); return@setOnTouchListener true }
                MotionEvent.ACTION_CANCEL -> { swiping = false; trail?.lift() }
            }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, pressed = true, edge = p.border)
                    buzz(v)
                    if (testing && (k.kind == KeyKind.CHAR || k.kind == KeyKind.SPACE)) {
                        val at = inFrame(v)
                        TypingTest.log.down(if (k.kind == KeyKind.SPACE) "space" else k.output, e.eventTime, at[0] + e.x, at[1] + e.y)
                    }
                    if (k.kind == KeyKind.CHAR && prefs.keyPreview) showPreview(v, labelFor(k), p)
                    if (repeats) startRepeat(k)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.background = KeyLook.keyBackground(this, keyColors(k, p).first, prefs.bubble, gradient = prefs.keyGradient, edge = p.border)
                    hidePreview()
                    if (repeats) stopRepeat()
                }
            }
            repeats // repeating keys handle the whole press here; the rest go on to click and long-press
        }
        tv.setOnClickListener {
            if (k.kind == KeyKind.MULTI && isStarKey(k)) {
                val options = k.items ?: prefs.multiKeyItems
                if (options.isNotEmpty()) { showAlternates(tv, options, p); altTapMode = true; altPicked = -1; highlightAlternate(p) }
            }
            else onKey(k)
        }
        tv.setOnLongClickListener {
            when (k.kind) {
                KeyKind.SHIFT -> false // the 2 s hold timer locks it; letting go sooner counts as a tap
                // Hold ↶ to redo (raven575, 12-07).
                KeyKind.UNDO -> { redo(); buzz(tv); true }
                KeyKind.MODE_NUMBERS, KeyKind.MODE_ABC, KeyKind.MODE_SYMBOLS -> { showModeMenu(tv, p); true }
                KeyKind.SETTINGS -> { openSettings(); true }
                // Hold ⏎ to press the box's own Send (raven575 01:12 UTC 12-12: no reaching up for the app's send button,
                // or waiting for a note that covers it). A box with no Send of its own gets a new line, as before (v2.2).
                KeyKind.ENTER -> { holdEnter(); buzz(tv); true }
                // Hold 🎙 for recording choices (raven575 12-14): music, which mic, ⚙.
                KeyKind.MIC -> { showMicMenu(tv, p); true }
                KeyKind.CHAR, KeyKind.MULTI -> {
                    val upper = shift.state != Shift.OFF
                    val options = if (k.kind == KeyKind.MULTI) k.items ?: prefs.multiKeyItems
                        // A key's own hold list from the layout editor, in its order (raven575 03:20 UTC 12-19).
                        else k.items?.map { if (upper && it.length == 1) it.uppercase() else it } ?: Alternates.forKey(k.label, upper, k.hold)
                    if (options.isEmpty() || emojiQuery != null) false
                    else { hidePreview(); showAlternates(tv, options, p); buzz(tv); true }
                }
                KeyKind.SPACE -> {
                    (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                        .showInputMethodPicker(); true
                }
                else -> false
            }
        }
        if (k.kind == KeyKind.MIC) micLabel = tv
        return tv
    }

    private fun chip(text: String, active: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = 14f
        val pad = KeyLook.dp(this@HelperBoardIme, 10)
        setPadding(pad, 0, pad, 0)
        val p = KeyLook.palette(this@HelperBoardIme, prefs)
        setTextColor(if (active) p.onAccent else p.softInk)
        background = KeyLook.keyBackground(this@HelperBoardIme, if (active) p.accent else p.soft, 0, edge = p.border)
        minHeight = KeyLook.dp(this@HelperBoardIme, 30)
        setOnClickListener { lastKeyAt = SystemClock.uptimeMillis(); onClick() }
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text; textSize = 14f; setTextColor(KeyLook.palette(this@HelperBoardIme, prefs).text)
        val p = KeyLook.dp(this@HelperBoardIme, 6); setPadding(p, p, p, p)
    }

    // ---------- Keys ----------

    private val shiftHoldToken = Any()
    private var lastStartSig = 0
    private val SHIFT_LOCK_MS get() = prefs.shiftLockMs.toLong()
    private val SHIFT_UNLOCK_MS = 350L
    private var shiftActed = false
    private var shiftRamp: android.animation.ValueAnimator? = null

    private fun shiftTouch(v: View, e: MotionEvent, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        fun stopRamp() { shiftRamp?.cancel(); shiftRamp = null; v.foreground = null }
        fun click() {
            buzz(v)
            v.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                shiftActed = false
                main.removeCallbacksAndMessages(shiftHoldToken); stopRamp(); buzz(v)
                val locked = shift.state == Shift.LOCKED
                val wait = if (locked) SHIFT_UNLOCK_MS else SHIFT_LOCK_MS
                if (!locked) {
                    val ring = HoldRamp(p.accent, KeyLook.dp(this, 3).toFloat())
                    v.foreground = ring
                    // The ring starts after a short beat, so a plain tap never flashes it.
                    shiftRamp = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                        startDelay = 200; duration = (SHIFT_LOCK_MS - 200).coerceAtLeast(100)
                        addUpdateListener { ring.progress = it.animatedValue as Float }
                        start()
                    }
                }
                main.postAtTime({
                    shiftActed = true; stopRamp()
                    if (locked) shift.tap(SystemClock.uptimeMillis()) else shift.lock()
                    click(); refresh()
                }, shiftHoldToken, SystemClock.uptimeMillis() + wait)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacksAndMessages(shiftHoldToken); stopRamp()
                if (shiftActed || e.actionMasked == MotionEvent.ACTION_CANCEL) return
                if (shift.state == Shift.LOCKED) timedNotice("⇪ Caps lock is on: hold ⇧ a moment to turn it off", 3000)
                else { shift.tap(SystemClock.uptimeMillis()); refresh() }
            }
        }
    }

    /** Ctrl+Shift+Z: what most apps take as redo. */
    private fun redo() {
        val ic = currentInputConnection ?: return
        val t = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta))
    }

    private fun onKey(k: Key) {
        if (wingOpen != 0) wingUsed = true
        val ic = currentInputConnection ?: return
        val q = emojiQuery
        if (q != null) {
            when (k.kind) {
                KeyKind.CHAR -> { emojiQuery = q + k.output.lowercase(); render(); return }
                KeyKind.SPACE -> { emojiQuery = "$q "; render(); return }
                KeyKind.BACKSPACE -> { emojiQuery = q.dropLast(1); render(); return }
                KeyKind.ENTER -> { emojiQuery = null; render(); return }
                else -> {}
            }
        }
        when (k.kind) {
            KeyKind.MULTI -> { keptSwipe(); forgetWord(); if (!punctAfterAutoSpace(ic, k.output)) { ic.commitText(k.output, 1); autoSpace = false }; rerenderKeysIfShiftChanged() }
            KeyKind.CHAR -> {
                val out = shift.apply(k.output)
                keptSwipe()
                if (punctAfterAutoSpace(ic, out)) {
                    lastFix = null; swipeAlternatives = emptyList(); lastSwiped = null; typed.clear()
                    updateAutoCap(); refresh(); return
                }
                autoSpace = false
                // Right after a swipe: punctuation joins the word ("word."), but a letter or number starts the next
                // word, so a space goes first (raven575, 12-05).
                if (prefs.swipeSpaceBeforeLetter && lastSwiped != null && out.firstOrNull()?.isLetterOrDigit() == true) ic.commitText(" ", 1)
                lastFix = null; swipeAlternatives = emptyList(); lastSwiped = null; spellNotes = emptyList()
                teachWords = emptyList(); teachPicking = false
                if (out.length == 1 && (out[0].isLetter() || out[0] == '\'')) typed.append(out) else typed.clear()
                ic.commitText(out, 1)
                if (testing) TypingTest.log.typed(k.output, SystemClock.uptimeMillis())
                if (k.output.length == 1 && k.output[0].isLetter()) shift.afterLetter()
                rerenderKeysIfShiftChanged()
            }
            KeyKind.SPACE -> {
                autoSpace = false
                // A space is only a space, unless the user turned autocorrect on; then a clear slip is fixed and
                // one tap of ⌫ (or the ↶ chip) puts back exactly what was typed.
                offerWordBeforeCursor()
                autocorrectBeforeSpace(ic)
                swipeAlternatives = emptyList(); lastSwiped = null
                ic.commitText(" ", 1)
                if (testing) TypingTest.log.typed("space", SystemClock.uptimeMillis())
                updateAutoCap(); refresh()
            }
            KeyKind.BACKSPACE -> {
                autoSpace = false
                if (typed.isNotEmpty()) typed.setLength(typed.length - 1)
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); capsSoon()
            }
            KeyKind.ENTER -> {
                val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
                val multiLine = ((currentInputEditorInfo?.inputType ?: 0) and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                if (!multiLine && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    if (!sendAfterVoice { currentInputConnection?.finishComposingText(); currentInputConnection?.performEditorAction(action) })
                        ic.performEditorAction(action)
                } else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                updateAutoCap(); refresh()
            }
            KeyKind.SHIFT -> { shift.tap(SystemClock.uptimeMillis()); refresh() }
            KeyKind.CAPS_LOCK -> { if (shift.state == Shift.LOCKED) shift.tap(0) else shift.lock(); refresh() }
            KeyKind.LEFT -> arrowKey(KeyEvent.KEYCODE_DPAD_LEFT)
            KeyKind.RIGHT -> arrowKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            KeyKind.UP -> arrowKey(KeyEvent.KEYCODE_DPAD_UP)
            KeyKind.DOWN -> arrowKey(KeyEvent.KEYCODE_DPAD_DOWN)
            KeyKind.HOME -> arrowKey(KeyEvent.KEYCODE_MOVE_HOME)
            KeyKind.END -> arrowKey(KeyEvent.KEYCODE_MOVE_END)
            KeyKind.PAGE_UP -> sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_UP)
            KeyKind.PAGE_DOWN -> sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_DOWN)
            KeyKind.SELECT -> {
                wingSelect = !wingSelect
                keyViews.filter { it.first.kind == KeyKind.SELECT }.forEach { it.second.text = if (wingSelect) "◉" else "◎" }
            }
            KeyKind.WING_NUM, KeyKind.WING_NAV -> {}
            KeyKind.COPY -> ic.performContextMenuAction(android.R.id.copy)
            KeyKind.PASTE -> ic.performContextMenuAction(android.R.id.paste)
            KeyKind.CUT -> ic.performContextMenuAction(android.R.id.cut)
            KeyKind.SELECT_ALL -> ic.performContextMenuAction(android.R.id.selectAll)
            KeyKind.DELETE_FORWARD -> sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
            KeyKind.REDO -> redo()
            KeyKind.TAB -> sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
            KeyKind.UNDO -> {
                val t = SystemClock.uptimeMillis()
                ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON))
                ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON))
            }
            KeyKind.MIC -> if (recorder == null) startRecording() else stopRecording(insert = true)
            KeyKind.MODE_ABC -> { mode = Mode.ABC; render() }
            KeyKind.MODE_NUMBERS -> { mode = Mode.NUMBERS; render() }
            KeyKind.MODE_SYMBOLS -> { mode = Mode.SYMBOLS; render() }
            KeyKind.MODE_TAKES -> { mode = if (mode == Mode.TAKES) Mode.ABC else Mode.TAKES; render() }
            KeyKind.MODE_EMOJI -> { mode = if (mode == Mode.EMOJI) Mode.ABC else Mode.EMOJI; render() }
            KeyKind.SETTINGS -> openSettings()
            KeyKind.SWITCH_KEYBOARD -> (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showInputMethodPicker()
            KeyKind.HIDE -> requestHideSelf(0)
        }
    }

    /** Straight to Helper Board's own settings page, no hunting through the phone's keyboard menus. */
    private fun openSettings() {
        startActivity(Intent(this, VaultActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // Hold ⌫, ◀ or ▶ to keep going: first repeat after 0.4 s, then 20 a second; ⌫ moves up to whole words after 1.5 s.
    private var repeatCount = 0
    private val repeatToken = Any()
    private fun startRepeat(k: Key) {
        // Editing the emoji search line: one key press, no repeat (the line redraws on every change).
        if (emojiQuery != null && k.kind == KeyKind.BACKSPACE) { onKey(k); return }
        repeatCount = 0
        repeatOnce(k)
        main.postAtTime({ repeatLoop(k) }, repeatToken, SystemClock.uptimeMillis() + 400)
    }
    private fun repeatLoop(k: Key) {
        repeatCount++
        repeatOnce(k)
        val wordsNow = k.kind == KeyKind.BACKSPACE && repeatCount > 22
        main.postAtTime({ repeatLoop(k) }, repeatToken, SystemClock.uptimeMillis() + if (wordsNow) 160 else 50)
    }
    private fun repeatOnce(k: Key) {
        if (wingOpen != 0) wingUsed = true
        // No redraw while the key is held: redrawing would replace the key under the finger and end the hold.
        when (k.kind) {
            KeyKind.BACKSPACE -> when {
                repeatCount == 0 && undoFix() -> {}
                repeatCount == 0 && prefs.swipeBackspaceWord && deleteSwiped() -> {}
                repeatCount > 22 -> { forgetWord(); deleteWord(redraw = false) }
                else -> { if (typed.isNotEmpty()) typed.setLength(typed.length - 1); lastFix = null; sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }
            }
            KeyKind.LEFT -> { forgetWord(); arrowKey(KeyEvent.KEYCODE_DPAD_LEFT) }
            KeyKind.RIGHT -> arrowKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            KeyKind.UP -> arrowKey(KeyEvent.KEYCODE_DPAD_UP)
            KeyKind.DOWN -> arrowKey(KeyEvent.KEYCODE_DPAD_DOWN)
            else -> {}
        }
    }
    private fun stopRepeat() {
        main.removeCallbacksAndMessages(repeatToken)
        // Redraw after the touch is finished, never inside it. Rebuilding the keys while Android is still
        // handing out this touch is what crashed the keyboard after fast or held ⌫ presses (video 11-20, 0:38).
        main.post { updateAutoCap(); refresh() }
    }

    // ---------- Key preview: the letter pops up above your thumb ----------

    private fun showPreview(key: View, text: CharSequence, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        val b = preview ?: return
        val frame = b.parent as? View ?: return
        val k = IntArray(2); key.getLocationInWindow(k)
        val f = IntArray(2); frame.getLocationInWindow(f)
        val w = (key.width * 1.5f).toInt().coerceAtLeast(KeyLook.dp(this, 44))
        val h = (key.height * 1.6f).toInt()
        val x = (k[0] - f[0] + key.width / 2 - w / 2).coerceIn(0, (frame.width - w).coerceAtLeast(0))
        // Sit above the key; on the top rows it may cover the tabs, which is fine for a moment.
        val y = (k[1] - f[1] - h + key.height / 4).coerceAtLeast(0)
        b.text = text
        b.textSize = 30f
        b.setTextColor(p.text)
        b.background = KeyLook.keyBackground(this, p.surface, prefs.bubble, edge = p.accent, edgeDp = 2)
        b.layoutParams = FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y }
        b.visibility = View.VISIBLE
    }

    private fun hidePreview() { preview?.visibility = View.GONE }

    // ---------- Hold a key for more: capitals, accents, symbols, punctuation ----------

    /** True when ✦ was tapped (list stays open for a tap), false when a key is held (slide and lift). */
    private var altTapMode = false

    private fun showAlternates(key: View, options0: List<String>, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        // Keys on the right half lay their choices out right to left; swap open/close pairs first so « » and “ ”
        // still read in order (raven575 12-09: » showed before «).
        val k = IntArray(2); key.getLocationInWindow(k)
        val f = IntArray(2); ((altBar?.parent as? View) ?: key).getLocationInWindow(f)
        val frameW = (altBar?.parent as? View)?.width ?: 0
        // Menus of words (hold 🎙: "⏸ pause", "🎵 keep", "auto"...) open as a straight list: in the fan their labels
        // piled on top of each other in the corner (raven575 shot 00:45 UTC 12-19). Letters and marks keep the fan.
        val wordy = options0.any { it.codePointCount(0, it.length) > 4 }
        val keyLabel = (key as? TextView)?.text?.toString().orEmpty()
        if (prefs.holdCompass && !wordy && options0.size >= 2 && com.herdofhelpers.helperboard.core.CompassRing.fits(options0.size, prefs.fanShape(keyLabel.lowercase()))) {
            showCompass(key, options0, p); return
        }
        val options = if (k[0] - f[0] + key.width / 2 > frameW / 2) com.herdofhelpers.helperboard.core.Alternates.mirrorPairs(options0) else options0
        if (options.size > GRID_FROM) showAlternatesGrid(key, options, p) else showAlternatesRow(key, options, p)
    }

    /** Long lists (the 123 page's math key, ✦) open as a grid of straight rows and columns (raven575 17:25 UTC 12-07). */
    private val GRID_FROM = 6
    private var altCells: List<TextView> = emptyList()

    private fun showAlternatesGrid(key: View, options: List<String>, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        val bar = altBar ?: return
        val frame = bar.parent as? View ?: return
        bar.removeAllViews(); bar.orientation = LinearLayout.VERTICAL
        val measure = android.graphics.Paint().apply { textSize = 22f * resources.displayMetrics.scaledDensity }
        val gap = KeyLook.dp(this, 4); val pad = KeyLook.dp(this, 4)
        val cellW = maxOf(maxOf(key.width, KeyLook.dp(this, 44)), options.maxOf { measure.measureText(it).toInt() } + KeyLook.dp(this, 16))
        val cellH = maxOf(key.height, KeyLook.dp(this, 44))
        val fitCols = ((frame.width - pad * 2) / (cellW + gap)).coerceAtLeast(1)
        val cols = minOf(fitCols, kotlin.math.ceil(kotlin.math.sqrt(options.size * 1.6)).toInt().coerceAtLeast(2))
        val rows = (options.size + cols - 1) / cols
        val k = IntArray(2); key.getLocationInWindow(k)
        val f = IntArray(2); frame.getLocationInWindow(f)
        val keyCentre = k[0] - f[0] + key.width / 2
        val rightSide = keyCentre > frame.width / 2
        // The first choice sits in the bottom row, nearest the finger; the rest fill toward the middle, then upward.
        val cells = arrayOfNulls<TextView>(options.size)
        // Lines are added top first, so the first choices (fromBottom 0) end up in the bottom line, by the finger.
        // (Before 12-09 they were added bottom-line first and so drew at the top, away from the thumb.)
        for (r in 0 until rows) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until cols) {
                val fromBottom = rows - 1 - r
                val col = if (rightSide) cols - 1 - c else c
                val i = fromBottom * cols + col
                val cell = TextView(this).apply {
                    gravity = Gravity.CENTER; textSize = 22f; setTextColor(p.text); maxLines = 1
                    if (i < options.size) { text = options[i]; setOnClickListener { if (altTapMode) { altPicked = i; commitAlternate() } } }
                }
                if (i < options.size) cells[i] = cell
                line.addView(cell, LinearLayout.LayoutParams(cellW, cellH).apply { val g = gap / 2; setMargins(g, g, g, g) })
            }
            bar.addView(line)
        }
        bar.setPadding(pad, pad, pad, pad)
        val w = cols * (cellW + gap) + pad * 2
        val h = rows * (cellH + gap) + pad * 2
        val firstCol = if (rightSide) cols - 1 else 0
        val firstCentre = pad + firstCol * (cellW + gap) + gap / 2 + cellW / 2
        val x = (keyCentre - firstCentre).coerceIn(0, (frame.width - w).coerceAtLeast(0))
        val y = (k[1] - f[1] - h).coerceAtLeast(0)
        bar.background = KeyLook.keyBackground(this, p.surface, 0, edge = p.accent, edgeDp = 2)
        bar.layoutParams = FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y }
        bar.visibility = View.VISIBLE
        altCells = cells.map { it!! }
        altOptions = options
        altPicked = 0
        highlightAlternate(p)
    }

    private fun showAlternatesRow(key: View, options: List<String>, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        val bar = altBar ?: return
        bar.orientation = LinearLayout.HORIZONTAL
        val frame = bar.parent as? View ?: return
        bar.removeAllViews()
        // Each choice gets room for its whole text on one line (".com" was wrapping and ".org.net" ran together).
        val minW = maxOf(key.width, KeyLook.dp(this, 40))
        val measure = android.graphics.Paint().apply { textSize = 22f * resources.displayMetrics.scaledDensity }
        val widths = options.map { maxOf(minW, measure.measureText(it).toInt() + KeyLook.dp(this, 16)) }
        var used = KeyLook.dp(this, 8)
        val fits = options.withIndex().takeWhile { (i, _) -> used += widths[i]; used <= frame.width || i == 0 }.map { it.value }
        // The first choice (what a plain hold types) sits right under the finger, and the rest run toward the middle
        // of the keyboard: rightwards from keys on the left half, leftwards (reversed) from keys on the right half.
        val k = IntArray(2); key.getLocationInWindow(k)
        val f = IntArray(2); frame.getLocationInWindow(f)
        val keyCentre = k[0] - f[0] + key.width / 2
        val rightSide = keyCentre > frame.width / 2
        val shown = if (rightSide) fits.reversed() else fits
        val cellW = shown.map { widths[options.indexOf(it)] }
        val gap = KeyLook.dp(this, 4)
        for ((i, o) in shown.withIndex()) bar.addView(TextView(this).apply {
            text = o; gravity = Gravity.CENTER; textSize = 22f; setTextColor(p.text); maxLines = 1
            // Tapped-open lists (✦) take a tap on a choice; held-open lists are driven by the finger still on the key.
            setOnClickListener { if (altTapMode) { altPicked = i; commitAlternate() } }
        }, LinearLayout.LayoutParams(cellW[i], ViewGroup.LayoutParams.MATCH_PARENT).apply {
            val g = gap / 2; setMargins(g, g, g, g)
        })
        // Breathing room: a small gap between choices and inside the bar's edge (raven575, 12-05: pop-up spacing).
        val pad = KeyLook.dp(this, 4)
        bar.setPadding(pad, pad, pad, pad)
        val w = cellW.sum() + shown.size * gap + pad * 2
        val h = (key.height * 1.25f).toInt()
        val first = if (rightSide) shown.size - 1 else 0
        val firstCentre = pad + (0 until first).sumOf { cellW[it] + gap } + gap / 2 + cellW[first] / 2
        val x = (keyCentre - firstCentre).coerceIn(0, (frame.width - w).coerceAtLeast(0))
        val y = (k[1] - f[1] - h).coerceAtLeast(0)
        bar.background = KeyLook.keyBackground(this, p.surface, 0, edge = p.accent, edgeDp = 2)
        bar.layoutParams = FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y }
        bar.visibility = View.VISIBLE
        altOptions = shown
        altCells = (0 until bar.childCount).map { bar.getChildAt(it) as TextView }
        altPicked = first
        highlightAlternate(p)
    }

    /**
     * Compass ring: the same 8 directions on every key (1st up, 2nd up-right, 3rd up-left, ...). Slide that way and
     * lift; lifting in the small circle under your thumb cancels. Opened by a tap (✦): tap a slice.
     */
    private var compassPop: android.widget.PopupWindow? = null

    /**
     * Opens the ring's pop-up window: as wide as the keyboard, from the top of the screen down to the keyboard's
     * bottom, so a ring opened on a low key reaches up over the app instead of shrinking into the keys. It is the
     * keyboard's own window (no draw-over-other-apps needed) and goes away when the finger lifts. Touches pass
     * through it while a key is held; a tapped (✦) list takes taps.
     */
    private fun openCompassWindow(then: (IntArray, Float) -> Unit) {
        val ring = compass ?: return
        val frame = frameView ?: return
        if (!frame.isAttachedToWindow || frame.windowToken == null) return
        val f = IntArray(2); frame.getLocationOnScreen(f)
        val w = frame.width; val h = f[1] + frame.height
        val pop = compassPop ?: android.widget.PopupWindow(ring, w, h, false).apply {
            isClippingEnabled = false; setBackgroundDrawable(null); isTouchable = false
            inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED
        }.also { compassPop = it }
        pop.isTouchable = false
        if (pop.isShowing) pop.update(f[0], 0, w, h) else pop.showAtLocation(frame, Gravity.NO_GRAVITY, f[0], 0)
        // Where the window really landed decides the ring's place; nudge it once if Android placed it elsewhere.
        // The ring only uses the part that is on screen (down to the keyboard's bottom), wherever the window landed.
        fun fit(at: IntArray) = then(at, (h - at[1]).coerceAtMost(ring.height).toFloat())
        ring.post {
            val at = IntArray(2); ring.getLocationOnScreen(at)
            if ((at[1] != 0 || at[0] != f[0]) && pop.isShowing) {
                pop.update(f[0] - (at[0] - f[0]), -at[1], w, h)
                ring.post { val again = IntArray(2); ring.getLocationOnScreen(again); fit(again) }
            } else fit(at)
        }
    }

    private fun closeCompassWindow() { runCatching { compassPop?.dismiss() } }

    private fun showCompass(key: View, options: List<String>, p: com.herdofhelpers.helperboard.core.HerdPalette) {
        val ring = compass ?: return
        val k = IntArray(2); key.getLocationOnScreen(k)
        // Held: open under the finger. Tapped (✦ sets tap mode just after this): open over the key's centre.
        val fx = if (touchRawX in k[0].toFloat()..(k[0] + key.width).toFloat()) touchRawX else k[0] + key.width / 2f
        val fy = if (touchRawY in k[1].toFloat()..(k[1] + key.height).toFloat()) touchRawY else k[1] + key.height / 2f
        altBar?.visibility = View.GONE
        altCells = emptyList()
        altOptions = options
        altPicked = 0  // the primary choice is picked from the start (raven575 12-15)
        ring.onTap = null
        // The capital's slot sits 25 dp further out, so the thumb doesn't hide it (Creative v4.2); the primary
        // (first) choice 30 dp (raven575 12-15: a little further from the thumb).
        val label = (key as? TextView)?.text?.toString().orEmpty()
        val capital = options.indexOfFirst { it.length == 1 && it[0].isUpperCase() && it.equals(label, ignoreCase = true) }
        openCompassWindow { loc, fitH ->
            if (altOptions !== options) return@openCompassWindow
            val pushes = mutableMapOf(0 to KeyLook.dp(this, prefs.fanDefaultPushDp).toFloat())
            if (capital > 0) pushes[capital] = KeyLook.dp(this, prefs.fanCapitalPushDp).toFloat()
            // Choices a few points bigger than the keys' letters (keys use 20 sp). All adjustable in Settings > 🪭 Fan.
            val textPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, prefs.fanTextSp.toFloat(), resources.displayMetrics)
            ring.look = CompassView.Look(prefs.fanDim / 100f, prefs.fanGrowMs.toLong(), prefs.fanTraceMs.toLong(), prefs.fanRestPct / 100f, prefs.fanGlow)
            ring.shape = prefs.fanShape(label.lowercase()); ring.markRing = null
            // Small screen held upright = usually one thumb: use the hand set in Settings (Auto guesses by side).
            val hand = if (!prefs.screenName.startsWith("big") && !prefs.sideways) prefs.thumbHand else 0
            ring.show(options, key.height.toFloat(), fx - loc[0], fy - loc[1], p, pushes, textPx, fitH, hand)
            if (altTapMode) {
                compassPop?.let { it.isTouchable = true; it.update() }
                ring.onTap = { i -> if (i == null) hideAlternates() else { altPicked = i; commitAlternate() } }
            }
        }
    }

    private fun pickAlternate(rawX: Float, rawY: Float) {
        compass?.takeIf { it.visibility == View.VISIBLE }?.let { ring ->
            val loc = IntArray(2); ring.getLocationOnScreen(loc)
            // Still on the press point = the primary choice stays picked; an empty direction picks nothing.
            val i = if (ring.inDeadZone(rawX - loc[0], rawY - loc[1])) 0 else ring.pickAt(rawX - loc[0], rawY - loc[1]) ?: -1
            if (i != altPicked) { altPicked = i; ring.lit = i.takeIf { it >= 0 }; if (i >= 0) buzz(ring) }
            return
        }
        if (altOptions.isEmpty() || altCells.isEmpty()) return
        // The choice whose box is nearest the finger, across and up or down (grids have several rows).
        val loc = IntArray(2)
        var best = altPicked; var bestD = Float.MAX_VALUE
        for ((i, c) in altCells.withIndex()) {
            c.getLocationOnScreen(loc)
            val dx = when { rawX < loc[0] -> loc[0] - rawX; rawX > loc[0] + c.width -> rawX - loc[0] - c.width; else -> 0f }
            val dy = if (altCells.size > GRID_FROM) when { rawY < loc[1] -> loc[1] - rawY; rawY > loc[1] + c.height -> rawY - loc[1] - c.height; else -> 0f } else 0f
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = i }
        }
        if (best != altPicked) { altPicked = best; highlightAlternate(KeyLook.palette(this, prefs)) }
    }

    private fun highlightAlternate(p: com.herdofhelpers.helperboard.core.HerdPalette) {
        for ((i, c) in altCells.withIndex()) c.apply {
            val on = i == altPicked
            setTextColor(if (on) p.onAccent else p.text)
            background = if (on) KeyLook.keyBackground(this@HelperBoardIme, p.accent, 0, edge = p.accent) else null
        }
    }

    private fun commitAlternate() {
        val pick = altOptions.getOrNull(altPicked)
        val act = pick?.let { altActions?.get(it) }
        hideAlternates()
        if (pick == null) return
        if (act != null) { act(); return }
        keptSwipe()
        val ic = currentInputConnection
        if (ic != null && !punctAfterAutoSpace(ic, pick)) {
            // Right after a swipe, a held-up letter starts the next word, like a tapped one.
            if (prefs.swipeSpaceBeforeLetter && lastSwiped != null && pick.firstOrNull()?.isLetterOrDigit() == true) ic.commitText(" ", 1)
            ic.commitText(pick, 1)
            autoSpace = false
        }
        lastSwiped = null; swipeAlternatives = emptyList()
        if (pick.length == 1 && pick[0].isLetter()) shift.afterLetter()
        main.post { rerenderKeysIfShiftChanged() }
    }

    private fun hideAlternates() { altOptions = emptyList(); altActions = null; altTapMode = false; altBar?.visibility = View.GONE; compass?.hide(); closeCompassWindow() }
    /** When the open list is the page menu: what each choice does, instead of typing it. */
    private var altActions: Map<String, () -> Unit>? = null

    // ---------- Key buzz, strength set by the user ----------

    private fun buzz(v: View) {
        val strength = prefs.keyBuzzStrength
        if (strength <= 0) return
        val vib = getSystemService(android.os.Vibrator::class.java)
        if (vib == null || !vib.hasVibrator()) { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); return }
        val effect = if (vib.hasAmplitudeControl())
            android.os.VibrationEffect.createOneShot(18, (strength * 255 / 100).coerceIn(1, 255))
        else android.os.VibrationEffect.createOneShot((5 + strength * 25 / 100).toLong(), android.os.VibrationEffect.DEFAULT_AMPLITUDE)
        runCatching { vib.vibrate(effect) }
    }

    private var lastShiftDrawn = Shift.OFF
    private fun rerenderKeysIfShiftChanged() {
        lastShiftDrawn = shift.state; refresh()
    }

    private fun updateAutoCap() {
        val ic = currentInputConnection ?: return
        val caps = currentInputEditorInfo?.inputType?.let { ic.getCursorCapsMode(it) } ?: 0
        shift.setAutoCap(caps != 0)
        lastShiftDrawn = shift.state
    }

    private fun deleteWord(redraw: Boolean = true) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        val trimmed = before.trimEnd()
        val word = PersonalDictionary.currentWord(trimmed)
        val n = (before.length - trimmed.length) + word.length
        ic.deleteSurroundingText(if (n == 0) 1 else n, 0)
        if (redraw) { updateAutoCap(); refresh() }
    }

    // ---------- Word list, autocorrect, swipe ----------

    private fun loadWords() {
        val lang = if (prefs.language.startsWith("es")) "es" else "en"
        if (lang == wordsLang && words != null) return
        wordsLang = lang
        Thread {
            val list = runCatching { WordList(assets.open("words-$lang.txt").bufferedReader().readLines()) }.getOrNull()
            main.post {
                if (wordsLang == lang) {
                    words = list
                    // Clear out common words an older build asked about ("the", "of"...), so only real new words wait.
                    val common = list?.let { l -> dict.pending.filter { l.isKnown(it) } }.orEmpty()
                    if (common.isNotEmpty()) { common.forEach { dict.reject(it) }; Thread { runCatching { prefs.saveDictionary(dict) } }.start() }
                    refreshSuggestions()
                }
            }
        }.start()
    }

    /** Right after a swipe, typing on (a letter or a mark) keeps the guess in the swipe log. */
    private fun keptSwipe() { if (lastSwiped != null && logSwipes() && !swipeLog.awaitingRetype) swipeLog.kept("kept, typed on") }

    private fun forgetWord() { typed.clear(); lastFix = null; swipeAlternatives = emptyList(); lastSwiped = null }

    /** When a key or chip was last pressed: a cursor move long after that was you tapping into the text. */
    private var lastKeyAt = 0L

    /**
     * raven575 16:19 UTC 12-14: a send while you talk sent the phone's rough words. When ⏎ would send and voice is still
     * recording or being cleaned up, this stops the recording, waits for the clean-up (Whisper) to finish, then runs
     * [send]. Typing another key, leaving the box, or 40 s passing ends the wait (40 s sends anyway; raven575 16:41 UTC 12-14: longest seen ~28 s). False = no
     * wait needed, send now. Setting: "⏎ waits for my words to finish before sending" (on by default).
     */
    private val SEND_WAIT_MS = 40_000L
    private var waitingSend: (() -> Unit)? = null
    private fun voiceBusy() = recorder != null || rolling || notice == FINISHING || notice == WHISPER_READING || pendingFixes.isNotEmpty()
    private fun sendAfterVoice(send: () -> Unit): Boolean {
        if (!prefs.finishVoiceBeforeSend || waitingSend != null || !voiceBusy()) return false
        val ic = currentInputConnection; val keyAt = lastKeyAt; val began = SystemClock.uptimeMillis()
        waitingSend = send
        if (recorder != null) stopRecording(insert = true)
        timedNotice("✍ Finishing your words, then sending…", 4000)
        val check = object : Runnable { override fun run() {
            if (waitingSend !== send) return
            if (currentInputConnection !== ic || lastKeyAt != keyAt) { waitingSend = null; timedNotice("Send cancelled: you typed on.", 3000); return }
            val waited = SystemClock.uptimeMillis() - began
            if (voiceBusy() && waited < SEND_WAIT_MS) { main.postDelayed(this, 150); return }
            waitingSend = null
            if (waited >= SEND_WAIT_MS) timedNotice("Sent before the clean-up finished (it took over 40 s).", 5000)
            send(); updateAutoCap(); refresh()
        } }
        main.postDelayed(check, 300)
        return true
    }

    /**
     * Words the keyboard changed (autocorrect) or guessed (swipe), with what else it could have been, newest last.
     * Tap back into one of them and the strip offers those again (raven575 03:13 UTC 12-14). Never in private boxes.
     */
    private val fixMemory = LinkedHashMap<String, List<String>>()
    private fun rememberChoices(shown: String, others: List<String>) {
        if (policy.isPrivate || shown.isBlank()) return
        val o = others.filter { it.isNotBlank() && !it.equals(shown, ignoreCase = true) }.distinct().take(5)
        if (o.isEmpty()) return
        fixMemory.remove(shown.lowercase()); fixMemory[shown.lowercase()] = o
        while (fixMemory.size > 60) fixMemory.remove(fixMemory.keys.first())
    }
    /** The word the cursor sits in or at the end of, and how many of its letters are before / after the cursor. */
    private var cursorWord: Triple<String, Int, Int>? = null

    private fun cursorMoved() {
        // Typing in the middle of a word must not start a new word: no auto space, no swipe or fix carried over.
        forgetWord(); autoSpace = false; pendingSwipe = null; cursorWord = null
        val ic = currentInputConnection ?: return
        val b = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
        val a = ic.getTextAfterCursor(40, 0)?.toString() ?: ""
        val head = b.takeLastWhile { it.isLetterOrDigit() || it == '\'' }
        val tail = a.takeWhile { it.isLetterOrDigit() || it == '\'' }
        val w = head + tail
        if (w.isNotEmpty() && fixMemory.containsKey(w.lowercase())) cursorWord = Triple(w, head.length, tail.length)
        updateAutoCap(); refreshSuggestions()
    }

    private fun swapCursorWord(with: String) {
        val (w, before, after) = cursorWord ?: return
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit(); ic.deleteSurroundingText(before, after); ic.commitText(with, 1); ic.endBatchEdit()
        rememberChoices(with, listOf(w) + (fixMemory[w.lowercase()] ?: emptyList()))
        cursorWord = null; lastKeyAt = SystemClock.uptimeMillis()
        refreshSuggestions()
    }

    /** Never in password or private boxes, or web and email addresses (T2, T7). */
    private fun autocorrectAllowed() = !policy.isPrivate && !policy.isWebOrEmail

    private fun autocorrectBeforeSpace(ic: android.view.inputmethod.InputConnection) {
        val word = typed.toString(); typed.clear(); lastFix = null
        if (word.isEmpty()) confirmSwipe() else pendingSwipe = null
        if (logSwipes()) { if (swipeLog.awaitingRetype && word.isNotEmpty()) swipeLog.retyped(word) else if (!swipeLog.awaitingRetype) swipeLog.kept() }
        if (!prefs.autocorrect || !autocorrectAllowed() || word.isEmpty()) return
        val before = PersonalDictionary.currentWord(ic.getTextBeforeCursor(40, 0) ?: "")
        if (before != word) return // the word wasn't all typed by keys just now (dictation, paste, cursor moved)
        val list = words ?: return
        // The suggestion bar usually worked this out already, off the main thread; reuse it rather than look again.
        val ready = fixReady?.takeIf { it.first == word }
        val fix = (if (ready != null) ready.second
            else Autocorrect.fix(word, list, known = { dict.isKnown(it) }, english = wordsLang == "en", splitSpace = prefs.offerMissedSpace)) ?: return
        if (fix == word) return
        ic.deleteSurroundingText(word.length, 0)
        ic.commitText(fix, 1)
        lastFix = word to fix
        rememberChoices(fix, listOf(word))
    }

    /** ⌫ right after a fix puts back exactly what was typed (and drops the space the fix came with). */
    private fun undoFix(): Boolean {
        val (original, fixed) = lastFix ?: return false
        val ic = currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(fixed.length + 1, 0)?.toString() ?: return false
        lastFix = null
        if (before != "$fixed " && before != fixed) return false
        ic.deleteSurroundingText(before.length, 0)
        ic.commitText(original, 1)
        typed.clear()
        main.post { updateAutoCap(); refresh() }
        return true
    }

    /** The last swipe's path and keys, until we know which word it meant; teaches [Prefs.swipeOffset]. */
    private var pendingSwipe: Pair<List<Pt>, SwipeDecoder>? = null

    /** The last swipe's word stood (you went on typing): learn from it. */
    private fun confirmSwipe() { lastSwiped?.let { learnSwipe(it) }; pendingSwipe = null }

    /** Moves the learned touch offset a fifth of the way toward where this swipe landed. Never in private boxes. */
    private fun learnSwipe(word: String) {
        val (path, dec) = pendingSwipe ?: return
        pendingSwipe = null
        if (policy.isPrivate) return
        val o = dec.touchOffset(path, word) ?: return
        if (Math.abs(o.x) > 1f || Math.abs(o.y) > 1f) return // started or ended on another key on purpose: not a thumb habit
        val m = SwipeDecoder.MAX_OFFSET; val old = prefs.swipeOffset
        prefs.swipeOffset = Pt((old.x + (o.x - old.x) * 0.2f).coerceIn(-m, m), (old.y + (o.y - old.y) * 0.2f).coerceIn(-m, m))
    }

    private fun finishSwipe() {
        confirmSwipe()
        val list = words ?: return
        val path = ArrayList(swipePath)
        val centres = HashMap<Char, Pt>()
        var widths = 0f
        val loc = IntArray(2)
        for ((c, v) in letterViews) { centres[c] = centreOnScreen(v); widths += if (fanFrame != null) minOf(v.width, v.height) else v.width }
        if (centres.isEmpty()) return
        val keyWidth = widths / centres.size
        val caps = shift.state != com.herdofhelpers.helperboard.core.Shift.OFF
        // Caps lock = the whole swiped word in capitals; ⇧ once = just its first letter (raven575 17:20 UTC 12-18).
        val locked = shift.state == com.herdofhelpers.helperboard.core.Shift.LOCKED
        val taught = prefs.swipeTaught
        val offset = prefs.swipeOffset
        Thread {
            val began = SystemClock.uptimeMillis()
            val dec = SwipeDecoder(centres, keyWidth, list)
            val found = runCatching { dec.decode(path, max = 6, taught = taught, offset = offset, extra = dict.words) }.getOrDefault(emptyList())  // best word + 5 others to pick from (raven575 11-23)
            val ms = SystemClock.uptimeMillis() - began
            main.post {
                if (testing) TypingTest.log.swiped(found)
                val ic = currentInputConnection ?: return@post
                if (found.isEmpty()) { timedNotice("Swipe not recognised. Try again, or tap the letters.", 4000); refreshSuggestions(); return@post }
                fun style(w: String) = if (locked) w.uppercase() else if (caps) w.replaceFirstChar { it.uppercase() } else w
                val word = style(found[0])
                val before = ic.getTextBeforeCursor(1, 0)
                val gap = if (!before.isNullOrEmpty() && !before.last().isWhitespace()) " " else ""
                ic.commitText(gap + word, 1)
                typed.clear(); lastFix = null; autoSpace = false
                lastSwiped = word
                pendingSwipe = path to dec
                if (logSwipes()) frameView?.let { f ->
                    val o = IntArray(2); f.getLocationOnScreen(o)
                    val w = f.width.coerceAtLeast(1); val h = f.height.coerceAtLeast(1)
                    val rel = path.map { Pt((it.x - o[0]) / w, (it.y - o[1]) / h) }
                    if (swipeLog.awaitingRetype) swipeLog.retyped(found[0])
                    swipeLog.swiped(rel, w, h, prefs.layoutStyle.name, found[0], found.drop(1), ms)
                }
                swipeAlternatives = found.drop(1).map { style(it) }
                rememberChoices(word, swipeAlternatives)
                if (shift.state == com.herdofhelpers.helperboard.core.Shift.ONCE) shift.afterLetter()
                updateAutoCap(); refresh()
            }
        }.start()
    }

    /** Swaps the last whole-word [old] in the recent text for [new], keeping everything typed after it. */
    private fun swapRecentWord(old: String, new: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(400, 0)?.toString() ?: return
        val m = Regex("(?<![\\p{L}'])" + Regex.escape(old) + "(?![\\p{L}'])").findAll(before).lastOrNull() ?: return
        val tail = before.substring(m.range.first)
        ic.deleteSurroundingText(tail.length, 0)
        ic.commitText(new + tail.substring(old.length), 1)
    }

    /** ⌫ right after a swipe removes the whole swiped word (setting, on by default; raven575 12-05). */
    private fun deleteSwiped(): Boolean {
        val swiped = lastSwiped ?: return false
        val ic = currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(swiped.length + 1, 0)?.toString() ?: return false
        if (!before.endsWith(swiped)) return false
        ic.deleteSurroundingText(swiped.length, 0)
        if (logSwipes()) swipeLog.deleted()
        pendingSwipe = null
        lastSwiped = null; swipeAlternatives = emptyList(); typed.clear()
        main.post { updateAutoCap(); refresh() }
        return true
    }

    private fun replaceSwiped(swiped: String, with: String, choice: Int) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(swiped.length, 0)?.toString()
        if (before == swiped) {
            ic.deleteSurroundingText(swiped.length, 0); ic.commitText(with, 1); if (logSwipes()) swipeLog.picked(with, choice)
            rememberChoices(with, listOf(swiped) + swipeAlternatives)
            learnSwipe(with)
            // Remember the pick, so the same swipe offers this word first next time (never in private boxes).
            // A pick undoes the opposite one ("not" taught as "bit" and "bit" as "not" kept swapping, 12-07).
            if (!policy.isPrivate) {
                val s = swiped.lowercase(); val w = with.lowercase()
                prefs.swipeTaught = prefs.swipeTaught.filterNot { (k, v) -> k == s || (k == w && v == s) } + (s to w)
            }
        }
        // The picked word is now the swiped word: a letter typed next still starts a new word (raven575 12-08).
        lastSwiped = if (before == swiped) with else null; swipeAlternatives = emptyList()
        updateAutoCap(); refresh()
    }

    /**
     * True when the keyboard itself typed the space before the cursor (a picked suggestion, dictated words). Then
     * punctuation pulls that space in: "word ." becomes "word. " (raven575 12-08: a space she had to remove by hand).
     */
    private var autoSpace = false
    private val JOINS = ".,?!;:)"

    private fun punctAfterAutoSpace(ic: android.view.inputmethod.InputConnection, out: String): Boolean {
        if (!autoSpace || out.length != 1 || out[0] !in JOINS) return false
        if (ic.getTextBeforeCursor(1, 0)?.toString() != " ") { autoSpace = false; return false }
        ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText("$out ", 1); ic.endBatchEdit()
        forgetWord()
        return true   // the space after it is the keyboard's too, so "?!" still joins up
    }

    /**
     * Emoji whose name was just typed, swiped or spoken (raven575 12-14): a tap swaps those words for the emoji.
     * English names only, never in private boxes.
     */
    private fun addEmojiChips(row: LinearLayout, before: String) {
        if (!prefs.emojiSuggest || wordsLang != "en" || policy.isPrivate) return
        for (h in EmojiBook.forText(before)) row.addView(chip(h.emoji, false) {
            val ic = currentInputConnection ?: return@chip
            // Only if the text is still what the chip was made for.
            if (ic.getTextBeforeCursor(before.length, 0)?.toString() != before) { refreshSuggestions(); return@chip }
            ic.beginBatchEdit(); ic.deleteSurroundingText(h.replaceLen, 0); ic.commitText(h.emoji + " ", 1); ic.endBatchEdit()
            prefs.recentEmoji = Layouts.rememberEmoji(prefs.recentEmoji, h.emoji, EmojiBook.MAX_RECENT)
            lastSwiped = null; swipeAlternatives = emptyList(); typed.setLength(0); autoSpace = true
            updateAutoCap(); refresh(); refreshSuggestions()
        })
    }

    private fun replaceCurrentWord(word: String, with: String) {
        val ic = currentInputConnection ?: return
        ic.deleteSurroundingText(word.length, 0)
        ic.commitText("$with ", 1)
        autoSpace = true
        updateAutoCap(); refresh()
    }

    /** With learning on (opt-in), a finished word the dictionary doesn't know waits for the user's okay. */
    private fun offerWordBeforeCursor() {
        if (!prefs.learnWords || !policy.learnWords) return
        val word = PersonalDictionary.currentWord(currentInputConnection?.getTextBeforeCursor(40, 0) ?: "")
        // Only words the built-in list doesn't know ("the", "quick" were being offered, raven575 12-05), and never
        // before that list has loaded. Saved off the main thread, and only when the waiting list actually changed.
        val list = words ?: return
        if (word.length > 1 && !dict.isKnown(word) && !list.isKnown(word)) {
            val before = dict.serialize(); dict.offer(word); val after = dict.serialize()
            if (after != before) Thread { runCatching { prefs.saveDictionary(dict) } }.start()
        }
    }

    // ---------- Voice ----------

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            notice = "🎙 Allow the mic in the Helper Board app first (tap here to open it)"
            startActivity(Intent(this, VaultActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            refreshSuggestions(); return
        }
        val take = Take(id = takes.newId(), createdAtMs = System.currentTimeMillis(), language = prefs.language, build = AppBuild.name(this))
        val rec = TakeRecorder(this, takes.audio(take.id), prefs.useBluetoothMic, prefs.recMusic, prefs.recMic)
        if (policy.saveTakes) takes.save(take)
        rec.start()
        rec.error?.let { notice = "🎙 $it"; render(); return }
        recorder = rec; recordingTake = take; recStartedAt = SystemClock.uptimeMillis()
        // The screen stays on while you talk, and only then (raven575 12-11: it dimmed and timed out mid-take).
        window?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        wentHidden = false
        recBox = boxId(currentInputEditorInfo)
        if (prefs.floatingRecorder > 0) RecordingService.start(this)
        // Live voice: text appears while you talk; the whole take is still saved first, as always.
        val tr = Transcriber(this)
        holdLive = false; heldLive.setLength(0); deferBox = null; deferTake = null
        // Android 13+: the phone's offline engine types as you talk and Whisper tidies. Older (raven575 12-20, Android
        // 11 tablet): Whisper itself reads each part as you pause, then tidies the whole take at the end.
        val whisperLive = !tr.available() && Whisper.canRead(this, take.language, takes.audio(take.id))
        if (prefs.liveVoice && (tr.available() || whisperLive)) {
            liveInsert = true
            liveStartBefore = currentInputConnection?.getTextBeforeCursor(WHOLE, 0)?.toString()
            val laughWords = com.herdofhelpers.helperboard.core.LaughMarks.STYLES.getOrNull(prefs.laughStyle)?.second
            val laugh = laughWords?.let { w -> (laughDetector ?: LaughDetector(this).also { laughDetector = it })
                .also { it.threshold = com.herdofhelpers.helperboard.core.LaughMarks.threshold(prefs.laughEasy) } to w }
            if (!whisperLive) startRolling(take, liveStartBefore)
            val spellings = runCatching { com.herdofhelpers.helperboard.core.SpellOnce.parse(prefs.spellOnce).map { it.second }.distinct().take(40) }.getOrDefault(emptyList())
            val audioFile = takes.audio(take.id)
            val reader: ((LongRange, String?) -> String?)? = if (!whisperLive) null else { range, lead ->
                Whisper.read(this, audioFile, spellings, fromByte = range.first, toByte = range.last + 1, lead = lead) }
            live = LiveTranscriber(tr, takes.audio(take.id), take.language, { text, gapMs, range ->
                if (holdLive || holdWhileHidden() || deferBox != null) heldLive.append(if (heldLive.isEmpty()) "" else " ").append(text)
                else insertDictation(text, liveInsert, gapMs, hold = true) { seam -> rollAt(seam, gapMs) }
                rollUpTo = range.last + 1
                // No new words for 2.5 s: snip here and tidy it while you're quiet.
                val n = ++rollParts
                main.postAtTime({
                    if (rollParts == n && recorder != null) currentInputConnection?.getTextBeforeCursor(WHOLE, 0)?.toString()?.let { rollAt(it, SNIP_PAUSE_MS) }
                }, recToken, SystemClock.uptimeMillis() + SNIP_PAUSE_MS)
            }, laugh, reader).also { it.start() }
        }
        render()
        tick()
    }

    private fun tick() {
        val rec = recorder ?: return
        // The key draws its own ring and minutes (RecKeyLook); the time is still read out for screen readers.
        micLabel?.contentDescription = "recording, " + clock(rec.dataBytes.toLong() / 32_000) + ", tap to stop"
        main.postAtTime({ tick() }, recToken, SystemClock.uptimeMillis() + 250)
    }

    /**
     * The "." or "?" the engine put at the end of the last live part, held back: it is typed only if the next part
     * comes after a long pause, or when talking stops (raven575 12-05: "Team history to? If we've already?").
     */
    private var heldMark: Char? = null

    private fun flushHeldMark() {
        val m = heldMark ?: return
        heldMark = null
        val ic = currentInputConnection ?: return
        if (ic.getTextBeforeCursor(1, 0)?.toString() == " ") ic.deleteSurroundingText(1, 0)
        ic.commitText("$m ", 1)
        autoSpace = true
    }

    /** Dictated text starts a new word: add a space if it would run into the word before it. */
    private fun insertDictation(text: String, insert: Boolean, gapMs: Long = Long.MAX_VALUE, hold: Boolean = false,
                                onSeam: ((String) -> Unit)? = null) {
        if (!insert) { heldMark = null; return }
        if (heldMark != null) { if (gapMs >= com.herdofhelpers.helperboard.core.DictationJoin.SENTENCE_PAUSE_MS) flushHeldMark() else heldMark = null }
        forgetWord()
        val ic = currentInputConnection ?: return
        // Where the earlier words end and this part begins, for the as-you-go Whisper re-read.
        onSeam?.let { cb -> ic.getTextBeforeCursor(WHOLE, 0)?.toString()?.let(cb) }
        val before = ic.getTextBeforeCursor(60, 0) ?: ""
        // Each part arrives capitalised as if it began a sentence, and edges can repeat a word: tidy the seam.
        var clean = com.herdofhelpers.helperboard.core.DictationJoin.clean(text, before)
        if (clean.isEmpty()) return
        if (hold) { val (body, mark) = com.herdofhelpers.helperboard.core.DictationJoin.holdEnd(clean); clean = body; heldMark = mark }
        // Taught spellings ("say it, spell it once"): sure matches are typed your way, close ones are asked about.
        val spell = com.herdofhelpers.helperboard.core.SpellOnce(com.herdofhelpers.helperboard.core.SpellOnce.parse(prefs.spellOnce)).apply(clean) { w -> (words?.rankOf(w) ?: Int.MAX_VALUE) < WordList.CORE }
        clean = spell.text
        // Times and dates the way you like them (Settings, 🕐 Time and date; raven575 12-17).
        clean = com.herdofhelpers.helperboard.core.TimeFormat.apply(clean, prefs.timeStyle)
        clean = voiceCase(clean)
        if (!hold) clean = spokenLists(clean)
        val gap = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        ic.commitText(gap + clean + " ", 1)
        autoSpace = true
        if (!policy.isPrivate) teachWords = (teachWords + Regex("[\\p{L}']{2,}").findAll(clean).map { it.value })
            .distinctBy { it.lowercase() }.takeLast(10)
        // The Teach and "Did you mean" chips leave on their own 15 s after the LAST words unless you're picking
        // (raven575 12-09, 12-10: each new part now restarts the one timer instead of piling up checks that never matched).
        main.removeCallbacksAndMessages(teachToken)
        main.postAtTime({
            if (!teachPicking) { teachWords = emptyList(); spellNotes = emptyList(); refreshSuggestions() }
        }, teachToken, SystemClock.uptimeMillis() + 15_000)
        refreshSuggestions()
        if (spell.changed.isNotEmpty() || spell.askAbout.isNotEmpty()) {
            spellNotes = spell.changed.map { (heard, spelled) -> SpellNote(spelled, heard, sure = true) } +
                spell.askAbout.map { (heard, spelled) -> SpellNote(heard, spelled, sure = false) }
            refreshSuggestions()
        }
    }

    @Suppress("NAME_SHADOWING")
    private fun stopRecording(insert: Boolean) {
        val rec = recorder ?: return
        val insert0 = insert
        // After the keyboard hid mid-take, the held words go in only if the box the take started in is still the one
        // open; never into some other box (they stay in the Take Vault, with a note to find them).
        val hidden = wentHidden
        val insert = insert && (!hidden || sameBox())
        if (hidden && !insert && insert0) {
            deferBox = recBox; deferTake = recordingTake?.id; deferAt = SystemClock.uptimeMillis()
            timedNotice("📼 Your words go in when you open that box again (also in the Take Vault).", 12_000) { openTakeVault() }
        }
        wentHidden = false
        floater.hide(); RecordingService.stop(this)
        val take = recordingTake ?: return
        rec.stop()
        val now = SystemClock.uptimeMillis()
        if (recStartedAt > 0L) { recStoppedAt = now; recStoppedT = (now - recStartedAt) / 1000.0 }
        recorder = null; recordingTake = null; recStartedAt = 0L
        window?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Only recording's timers: clearing every timer here froze the note and Teach-chip timers, so they never left (12-10).
        main.removeCallbacksAndMessages(recToken)
        val audio = takes.audio(take.id)

        val lt = live
        if (lt != null) {
            live = null
            // Text already went in as you talked. Read the last part, then save the take's text. If live voice heard
            // nothing at all, fall back to reading the whole take.
            liveInsert = insert
            holdLive = false; if (deferBox == null) flushHeldLive()  // words held by Pause or while the keyboard was hidden
            notice = FINISHING
            if (policy.saveTakes) { take.status = Take.STATUS_TRANSCRIBING; takes.save(take) }
            lt.finish { text ->
                if (liveInsert) flushHeldMark() else heldMark = null
                if (text == null) { transcribeAndInsert(take, audio, insert, keep = policy.saveTakes); return@finish }
                if (policy.saveTakes) {
                    take.text = text; take.status = Take.STATUS_DONE; takes.save(take); takes.applyRetention(prefs)
                }
                notice = null
                if (lt.emptyParts > 0) timedNotice("🚫 ${lt.emptyParts}/${lt.parts} TXT ↻", 12_000) { openTakeVault() }
                // Whisper reads what the as-you-go re-reads haven't yet (the whole take if none ran) and swaps in its
                // words if you haven't typed since (12-08, 12-09).
                val finalFix = {
                    whisperFix(take, audio, keep = policy.saveTakes,
                        endBefore = if (liveInsert) currentInputConnection?.getTextBeforeCursor(WHOLE, 0)?.toString() else null)
                }
                if (rolling) afterRoll = finalFix else finalFix()
                render()
            }
            render()
            return
        }

        if (!policy.saveTakes) {
            // Private box: text only, and the audio is removed as soon as it has been read.
            transcribeAndInsert(take, audio, insert, keep = false)
        } else {
            take.status = Take.STATUS_TRANSCRIBING; takes.save(take)
            transcribeAndInsert(take, audio, insert, keep = true)
            takes.applyRetention(prefs)
        }
        render()
    }

    /** Live words held back while you scroll the app (tap the wave); typed together when you let go. */
    private var holdLive = false
    private val heldLive = StringBuilder()

    private fun setHoldLive(on: Boolean) {
        holdLive = on
        if (!on) flushHeldLive()
        refreshSuggestions()
    }

    private fun flushHeldLive() {
        val text = heldLive.toString().trim(); heldLive.setLength(0)
        if (text.isNotEmpty() && liveInsert) insertDictation(text, true, Long.MAX_VALUE, hold = true) { seam -> rollAt(seam, Long.MAX_VALUE) }
    }

    /** Text before the cursor when live voice started: the live words are everything typed after it. */
    private var liveStartBefore: String? = null
    private val WHOLE = 20_000
    private val WHISPER_READING = "📖 ✨…"
    private val FINISHING = "✍ …"

    /**
     * Live voice typed the phone engine's words as you talked. Now offline Whisper reads the whole take (it keeps the
     * sentence around each word) and, if nothing changed in the box since ([endBefore]), swaps its words in. If you
     * already typed on, your text is left alone and Whisper's words go to the Take Vault.
     */
    /** A take's place in the box: the text before it, and the text up to its end, while Whisper reads it. */
    private class PendingFix(var start: String, var end: String)
    private val pendingFixes = ArrayList<PendingFix>()

    private fun whisperFix(take: Take, audio: java.io.File, keep: Boolean, endBefore: String?) {
        // The as-you-go snips were only a first pass: now the whole take is read once more with all its context, so
        // punctuation across snips comes out right (raven575 12-09: snip fixes aren't permanent).
        val start = liveStartBefore; liveStartBefore = null
        stopRolling()
        if (!Whisper.canRead(this, take.language, audio)) { if (!keep) audio.delete(); return }
        val spellings = runCatching { com.herdofhelpers.helperboard.core.SpellOnce.parse(prefs.spellOnce).map { it.second }.distinct().take(40) }.getOrDefault(emptyList())
        val fix = if (start != null && endBefore != null && endBefore.startsWith(start)) PendingFix(start, endBefore).also { pendingFixes += it } else null
        // The words already in the box before this take go in as Whisper's lead-in, so its capitals and punctuation
        // carry on your message instead of starting fresh (raven575 17:20 UTC 12-18). Private boxes never do.
        val lead = fix?.start?.takeIf { !policy.isPrivate }?.takeLast(200)
        notice = WHISPER_READING; refreshSuggestions()
        Thread({
            val began = SystemClock.uptimeMillis()
            val text = Whisper.read(this, audio, spellings, lead = lead)
            val secs = "%.1f".format((SystemClock.uptimeMillis() - began) / 1000.0)
            main.post {
                pendingFixes.remove(fix)
                if (!keep) audio.delete()
                // The "re-reading" note always leaves once the read ends, whatever came of it (raven575 12-10).
                if (notice == WHISPER_READING) notice = null
                if (text == null) { Whisper.problem?.let { timedNotice("⚠ $it", 10_000) }; refreshSuggestions(); return@post }
                if (keep) { take.text = text; take.status = Take.STATUS_DONE; takes.save(take) }
                val ic = currentInputConnection
                val now = ic?.getTextBeforeCursor(WHOLE, 0)?.toString()
                // The box still holds the take's words unchanged: either nothing came after them, or only more was
                // added after (raven575 12-09: stop and start again right away; that take's fix used to be skipped).
                if (ic == null || fix == null || now == null || !now.startsWith(fix.end) || (now != fix.end && now.length >= WHOLE)) {
                    if (keep) timedNotice("✨ Words in Take Vault ↗", 8000) { openTakeVault() }
                    // The box was gone (keyboard hidden) or changed: offer the take as one tap next time (raven575 12-12).
                    if (keep && text.isNotBlank() && take.id != deferTake) unplacedTake = text
                    else notice = null
                    refreshSuggestions(); return@post
                }
                val start = fix.start; val end = fix.end
                val span = end.substring(start.length)
                var clean = com.herdofhelpers.helperboard.core.DictationJoin.clean(text, start.takeLast(60))
                clean = com.herdofhelpers.helperboard.core.SpellOnce(com.herdofhelpers.helperboard.core.SpellOnce.parse(prefs.spellOnce)).apply(clean) { w -> (words?.rankOf(w) ?: Int.MAX_VALUE) < WordList.CORE }.text
                clean = com.herdofhelpers.helperboard.core.TimeFormat.apply(clean, prefs.timeStyle)
                clean = voiceCase(clean, span.trimStart().firstOrNull()?.isUpperCase() ?: false)
                clean = spokenLists(clean)
                val gap = if (start.isNotEmpty() && !start.last().isWhitespace()) " " else ""
                val fixed = gap + clean + " "
                if (clean.isEmpty() || fixed.trim() == span.trim()) { notice = null; refreshSuggestions(); return@post }
                if (now == end) {
                    ic.beginBatchEdit(); ic.deleteSurroundingText(span.length, 0); ic.commitText(fixed, 1); ic.endBatchEdit()
                } else {
                    // Swap the earlier take's words in place, then put the cursor back where it was.
                    val cursor = now.length - span.length + fixed.length
                    ic.beginBatchEdit(); ic.setSelection(start.length, end.length); ic.commitText(fixed, 1); ic.setSelection(cursor, cursor); ic.endBatchEdit()
                }
                // Takes after this one (recording now, or waiting for Whisper) began after the old words: move them.
                fun moved(t: String) = if (t.startsWith(end)) start + fixed + t.substring(end.length) else t
                liveStartBefore = liveStartBefore?.let { moved(it) }
                for (p in pendingFixes) { p.start = moved(p.start); p.end = moved(p.end) }
                forgetWord()
                checkNotice(secs, 2500, final = true)
                updateAutoCap(); refresh()
            }
        }, "helper-board-whisper-fix").start()
    }

    // ── As-you-go Whisper (raven575 12-09: other voice keyboards re-read every few seconds, not only after stop) ──
    /** Where the not-yet-re-read words start in the box (moved along by other fixes, like any pending one). */
    private var rollFix: PendingFix? = null
    private var rollFromByte = 0L          // audio already re-read
    private var rollUpTo = 0L              // end of the newest part typed
    private val rollWords = StringBuilder() // Whisper's words so far, for the Take Vault and as the next lead-in
    private var rolling = false
    private var rollParts = 0
    private var afterRoll: (() -> Unit)? = null
    private var rollAudio: java.io.File? = null
    private val ROLL_MIN_BYTES = 32_000L          // at least about 1 s of talk in a snip
    /** A snip is cut at a silence this long (raven575 12-09: "between 2.5 and 4.5 seconds"). */
    private val SNIP_PAUSE_MS = 2_500L

    private fun startRolling(take: Take, startText: String?) {
        stopRolling()
        if (startText == null || !Whisper.canRead(this, take.language, takes.audio(take.id))) return
        rollFix = PendingFix(startText, "").also { pendingFixes += it }
        rollAudio = takes.audio(take.id); rollFromByte = 0L; rollUpTo = 0L; rollWords.clear()
    }

    private fun stopRolling() { rollFix?.let { pendingFixes.remove(it) }; rollFix = null }

    /** A new part is about to be typed after a pause of [gapMs]; [seam] is the box up to the words before it. */
    private fun rollAt(seam: String, gapMs: Long) {
        val roll = rollFix ?: return
        val audio = rollAudio ?: return
        if (holdWhileHidden() || rolling || gapMs < SNIP_PAUSE_MS || rollUpTo - rollFromByte < ROLL_MIN_BYTES || !seam.startsWith(roll.start)) return
        val from = rollFromByte; val to = rollUpTo
        val fix = PendingFix(roll.start, seam).also { pendingFixes += it }
        val sentenceEnds = true   // a 2.5 s silence ends the thought; the final read fixes it if not
        val spellings = runCatching { com.herdofhelpers.helperboard.core.SpellOnce.parse(prefs.spellOnce).map { it.second }.distinct().take(40) }.getOrDefault(emptyList())
        val lead = rollWords.toString().ifEmpty { null }
        rolling = true
        Thread({
            val began = SystemClock.uptimeMillis()
            val text = Whisper.read(this, audio, spellings, fromByte = from, toByte = to, lead = lead)
            val secs = "%.1f".format((SystemClock.uptimeMillis() - began) / 1000.0)
            main.post {
                rolling = false
                pendingFixes.remove(fix)
                val ok = text != null && rollFix === roll && swapIn(fix, text, keepEnd = sentenceEnds)
                if (ok) {
                    // Whisper ended the snip with its own mark, so the one held back from the phone's words goes.
                    if (currentInputConnection?.getTextBeforeCursor(WHOLE, 0)?.toString() == fix.end) heldMark = null
                    rollWords.append(if (rollWords.isEmpty()) "" else " ").append(text)
                    rollFromByte = to; roll.start = fix.end   // the next re-read starts after these words
                    checkNotice(secs, 2000, final = false)
                } else if (rollFix === roll) stopRolling()  // the words changed under it: leave them, and stop re-reading
                afterRoll?.let { afterRoll = null; it() }
            }
        }, "helper-board-whisper-roll").start()
    }

    /**
     * Swaps Whisper's [text] in for the words between [fix]'s start and end, if the box still holds them unchanged
     * (more may have been typed after). Afterwards [fix].end is where the new words end. False if the box changed.
     */
    private fun swapIn(fix: PendingFix, text: String, keepEnd: Boolean): Boolean {
        // Floating recorder (keyboard hidden): never touch the box, so the app doesn't scroll back to it while you
        // read elsewhere (raven575 12-13). The words are kept in the Take Vault.
        if (holdWhileHidden()) return false
        val ic = currentInputConnection ?: return false
        val now = ic.getTextBeforeCursor(WHOLE, 0)?.toString() ?: return false
        val start = fix.start; val end = fix.end
        if (!end.startsWith(start) || !now.startsWith(end) || (now != end && now.length >= WHOLE)) return false
        val span = end.substring(start.length)
        var clean = com.herdofhelpers.helperboard.core.DictationJoin.clean(text, start.takeLast(60))
        // Mid-sentence pause: Whisper's closing "." would be wrong, the next words carry on the sentence.
        if (!keepEnd) clean = com.herdofhelpers.helperboard.core.DictationJoin.holdEnd(clean).first
        clean = com.herdofhelpers.helperboard.core.SpellOnce(com.herdofhelpers.helperboard.core.SpellOnce.parse(prefs.spellOnce)).apply(clean) { w -> (words?.rankOf(w) ?: Int.MAX_VALUE) < WordList.CORE }.text
        clean = com.herdofhelpers.helperboard.core.TimeFormat.apply(clean, prefs.timeStyle)
        clean = voiceCase(clean, span.trimStart().firstOrNull()?.isUpperCase() ?: false)
        if (clean.isEmpty()) return false
        val gap = if (start.isNotEmpty() && !start.last().isWhitespace()) " " else ""
        val fixed = gap + clean + " "
        if (fixed.trim() != span.trim()) {
            if (now == end) {
                ic.beginBatchEdit(); ic.deleteSurroundingText(span.length, 0); ic.commitText(fixed, 1); ic.endBatchEdit()
            } else {
                val cursor = now.length - span.length + fixed.length
                ic.beginBatchEdit(); ic.setSelection(start.length, end.length); ic.commitText(fixed, 1); ic.setSelection(cursor, cursor); ic.endBatchEdit()
            }
            fun moved(t: String) = if (t.startsWith(end)) start + fixed + t.substring(end.length) else t
            liveStartBefore = liveStartBefore?.let { moved(it) }
            for (p in pendingFixes) if (p !== fix) { p.start = moved(p.start); p.end = moved(p.end) }
            forgetWord()
        }
        fix.end = start + fixed
        return true
    }

    private fun transcribeAndInsert(take: Take, audio: java.io.File, insert: Boolean, keep: Boolean) {
        notice = "✍ Making text from your take…"
        Transcriber(this).transcribe(audio, take.language) { text, reason ->
            if (keep) {
                take.text = text.orEmpty()
                take.status = if (text != null) Take.STATUS_DONE else Take.STATUS_SAVED
                takes.save(take)
            } else if (text != null) audio.delete()   // with no words, laughOnly listens first, then deletes it
            notice = when {
                text != null && reason != null -> "⚠ $reason"
                text != null && insert -> null
                text != null -> "✅ Text ready in the Take Vault"
                else -> "💾 $reason"
            }
            forgetWord()
            if (text != null) { insertDictation(text, insert); render() }
            else laughOnly(take, audio, insert, keep) { render() }
        }
    }

    /**
     * No words came back (raven575's 11-24 test: a laugh gave "engine code 7"). If laughter markers are on, listen to
     * the whole take for laughing and type the marker instead. Otherwise, or if no laugh is heard, the notice stays,
     * with the strongest laughing score so the setting can be tuned.
     */
    private fun laughOnly(take: Take, audio: java.io.File, insert: Boolean, keep: Boolean, then: () -> Unit) {
        fun finish() { if (!keep) audio.delete(); then() }
        val words = com.herdofhelpers.helperboard.core.LaughMarks.STYLES.getOrNull(prefs.laughStyle)?.second ?: return finish()
        val det = (laughDetector ?: LaughDetector(this).also { laughDetector = it }).also { it.threshold = com.herdofhelpers.helperboard.core.LaughMarks.threshold(prefs.laughEasy) }
        if (!det.available) { notice = "$notice (Laughter model not loaded: ${det.loadError})"; return finish() }
        Thread {
            val bytes = (audio.length() - com.herdofhelpers.helperboard.core.Wav.HEADER_BYTES).coerceAtLeast(0)
            val heard = runCatching { det.listen(audio, 0 until bytes) }.getOrDefault(emptyList())
            val mark = com.herdofhelpers.helperboard.core.LaughMarks.place("", heard, words.first, words.second)
            main.post {
                if (mark.isNotEmpty()) {
                    notice = null
                    if (keep && audio.exists()) { take.text = mark; take.status = Take.STATUS_DONE; takes.save(take) }
                    insertDictation(mark, insert)
                } else notice = "$notice No laughing heard either (strongest ${"%.2f".format(det.lastPeak)}, needs ${"%.2f".format(det.threshold)}, giggles ${"%.2f".format(det.threshold * com.herdofhelpers.helperboard.core.LaughMarks.GIGGLE_EASIER)}" +
                    (det.lastProblem?.let { "; $it" } ?: "") + ")."
                finish()
            }
        }.start()
    }

    // ---------- The keyboard test (Settings > 8): timing, dropped keys, where fingers land, and the robot ----------

    /** True while typing into the Settings test box. */
    private val testing get() = currentInputEditorInfo?.privateImeOptions?.contains(TypingTest.FIELD) == true

    private fun inFrame(v: View): IntArray {
        val a = IntArray(2); val f = IntArray(2)
        v.getLocationInWindow(a); frameView?.getLocationInWindow(f)
        return intArrayOf(a[0] - f[0], a[1] - f[1])
    }

    private fun keyBoxes(): Map<Char, com.herdofhelpers.helperboard.core.TypingLog.KeyBox> {
        val out = HashMap<Char, com.herdofhelpers.helperboard.core.TypingLog.KeyBox>()
        fun put(c: Char, v: View) { val at = inFrame(v); out[c] = com.herdofhelpers.helperboard.core.TypingLog.KeyBox(
            at[0] + v.width / 2f, at[1] + v.height / 2f, v.width.toFloat(), v.height.toFloat()) }
        letterViews.forEach { (c, v) -> put(c, v) }
        spaceView?.let { put(' ', it) }
        return out
    }

    private var stallWatch: android.view.Choreographer.FrameCallback? = null

    private fun startTypingTest() {
        main.postDelayed({ if (testing) TypingTest.keys = keyBoxes() }, 300)
        // A frame should come every 16 ms or so; the longest gap while testing is the longest freeze.
        if (stallWatch == null) {
            var last = 0L
            val cb = object : android.view.Choreographer.FrameCallback {
                override fun doFrame(nanos: Long) {
                    if (!testing) { stallWatch = null; return }
                    val ms = nanos / 1_000_000
                    if (last > 0) TypingTest.log.longestStallMs = maxOf(TypingTest.log.longestStallMs, ms - last - 16)
                    last = ms
                    android.view.Choreographer.getInstance().postFrameCallback(this)
                }
            }
            stallWatch = cb
            android.view.Choreographer.getInstance().postFrameCallback(cb)
        }
        // The Settings page starts the robot once this keyboard is up in the test box.
        TypingTest.startRobot = { sentence, gapMs ->
            val laidOut = (letterViews.values.firstOrNull()?.width ?: 0) > 0
            if (testing && laidOut && frameView != null) { runRobot(sentence, gapMs); true } else false
        }
    }

    /**
     * The robot: types [sentence] with two thumbs taking turns, one key every [gapMs] ms, each held 1.6 gaps so the
     * next thumb is already down before the last one lifts (that is how fast people type). Its touches go through
     * the same keys as a person's, so dropped keys and freezes show up exactly as they would on a phone.
     */
    private fun runRobot(sentence: String, gapMs: Int) {
        val frame = frameView ?: return
        android.util.Log.i("HBTEST", "keyboard: robot starts, ${letterViews.size} letter keys")
        TypingTest.log.clear()
        val boxes = keyBoxes().also { TypingTest.keys = it }
        data class Step(val at: Long, val down: Boolean, val id: Int, val x: Float, val y: Float)
        val start = SystemClock.uptimeMillis() + 300
        val steps = ArrayList<Step>()
        sentence.lowercase().forEachIndexed { i, c ->
            val b = boxes[c] ?: return@forEachIndexed
            val id = i % 2
            val t = start + i.toLong() * gapMs
            steps += Step(t, true, id, b.cx, b.cy); steps += Step(t + gapMs * 16L / 10, false, id, b.cx, b.cy)
        }
        steps.sortWith(compareBy<Step> { it.at }.thenBy { if (it.down) 1 else 0 })
        val active = java.util.TreeMap<Int, Pair<Float, Float>>()
        var downTime = 0L
        val token = Any()
        for (s in steps) main.postAtTime({
            if (s.down) active[s.id] = s.x to s.y
            if (active.size == 1 && s.down) downTime = s.at
            val ids = active.keys.toList()
            val index = ids.indexOf(s.id)
            val props = Array(ids.size) { MotionEvent.PointerProperties().apply { id = ids[it]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(ids.size) { MotionEvent.PointerCoords().apply { x = active[ids[it]]!!.first; y = active[ids[it]]!!.second; pressure = 1f; size = 1f } }
            val action = when {
                s.down && ids.size == 1 -> MotionEvent.ACTION_DOWN
                s.down -> MotionEvent.ACTION_POINTER_DOWN or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                ids.size == 1 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_POINTER_UP or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            }
            val ev = MotionEvent.obtain(downTime, s.at, action, ids.size, props, coords, 0, 0, 1f, 1f, 0, 0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            frame.dispatchTouchEvent(ev); ev.recycle()
            if (!s.down) active.remove(s.id)
        }, token, s.at)
        val end = (steps.lastOrNull()?.at ?: start) + 1500
        main.postAtTime({
            val r = TypingTest.log.report(sentence, boxes)
            val got = currentInputConnection?.getTextBeforeCursor(500, 0)?.toString().orEmpty()
            val boxOk = got.trim().equals(sentence, ignoreCase = true)
            TypingTest.robotResult = listOf("Robot typed \"$got\" (${if (boxOk) "matches" else "does NOT match"}).") + r.lines()
            android.util.Log.i("HBTEST", "robot gap_ms=$gapMs box_ok=$boxOk ${r.machineLine()}")
            r.lines().forEach { android.util.Log.i("HBTEST", it) }
        }, token, end)
    }
}
