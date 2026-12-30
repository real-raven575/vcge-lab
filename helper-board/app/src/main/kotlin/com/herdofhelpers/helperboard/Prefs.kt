package com.herdofhelpers.helperboard

import com.herdofhelpers.helperboard.core.Pt
import android.content.Context
import com.herdofhelpers.helperboard.core.ColourVision
import com.herdofhelpers.helperboard.core.HerdLook
import com.herdofhelpers.helperboard.core.NumberStyle
import com.herdofhelpers.helperboard.core.PersonalDictionary
import com.herdofhelpers.helperboard.core.RetentionSettings
import java.io.File

/**
 * Every setting lives on the phone only, in the app's private storage.
 * Defaults = raven575's own phone settings (screenshots 13:27 UTC 2026-11-22, "set those as the default for now"),
 * including autocorrect, word learning and Bluetooth mic ON; and private-box saving ON (13:34 UTC 11-22) for testing. Revisit ALL defaults before beta.
 */
class Prefs(context: Context) {
    private val app = context.applicationContext
    private val sp = app.getSharedPreferences("helper_board", Context.MODE_PRIVATE)

    var numberStyle: NumberStyle
        get() = runCatching { NumberStyle.valueOf(sp.getString("numberStyle", "ROW")!!) }.getOrDefault(NumberStyle.ROW)
        set(v) = sp.edit().putString("numberStyle", v.name).apply()

    var keyHeightDp: Int
        get() = sp.getInt("keyHeightDp", 42)
        set(v) = sp.edit().putInt("keyHeightDp", v).apply()

    var rowGapDp: Int
        get() = sp.getInt("rowGapDp", 2)
        set(v) = sp.edit().putInt("rowGapDp", v).apply()

    var language: String
        get() = sp.getString("language", "en-US")!!
        set(v) = sp.edit().putString("language", v).apply()

    /** Word learning (asks before saving each word). */
    var learnWords: Boolean
        get() = sp.getBoolean("learnWords", true)
        set(v) = sp.edit().putBoolean("learnWords", v).apply()

    /** Saving words or takes typed in password and private boxes. ON for testing (raven575 13:34 UTC 11-22); revisit before beta. */
    var allowPrivateSaving: Boolean
        get() = sp.getBoolean("allowPrivateSaving", true)
        set(v) = sp.edit().putBoolean("allowPrivateSaving", v).apply()

    /** A short buzz on every key press, so you feel each contact (raven575 video, 11-20). 0 = off, 100 = strongest. */
    var keyBuzzStrength: Int
        get() = sp.getInt("keyBuzzStrength", 50)
        set(v) = sp.edit().putInt("keyBuzzStrength", v).apply()

    /**
     * Letter page layout (Creative v2.2, 12-04), remembered PER SCREEN (raven575, 12-05): a fold's small and big
     * screens, and upright vs sideways, each keep their own choice. Read and set for the screen in use right now.
     */
    var layoutStyle: com.herdofhelpers.helperboard.core.LayoutStyle
        get() {
            val c = app.resources.configuration
            val big = screenName.startsWith("big")
            if (big && !seenBig) seenBig = true
            return styleFor(big, c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
        }
        set(v) = sp.edit().putString(screenKey(), v.name).apply()

    /** A big screen (fold inside, tablet) has been seen on this phone, so Settings shows its tabs. */
    var seenBig: Boolean
        get() = sp.getBoolean("seenBig", false)
        set(v) = sp.edit().putBoolean("seenBig", v).apply()

    private fun styleKey(big: Boolean, sideways: Boolean) =
        "layoutStyle." + (if (big) "big_screen" else "small_screen") + "." + (if (sideways) "sideways" else "upright")

    /** Sideways keeps its own layout (on), or uses the upright one (off); one-thumb is sideways-only either way. */
    fun sidewaysOwn(big: Boolean): Boolean = sp.getBoolean("sidewaysOwn." + (if (big) "big" else "small"), true)
    fun setSidewaysOwn(big: Boolean, v: Boolean) = sp.edit().putBoolean("sidewaysOwn." + (if (big) "big" else "small"), v).apply()

    /** The layout picked for any screen and way round, whichever screen is in use now (Settings' tabs). */
    fun styleFor(big: Boolean, sideways: Boolean, own: Boolean = true): com.herdofhelpers.helperboard.core.LayoutStyle = runCatching {
        if (sideways && own && !sidewaysOwn(big)) return styleFor(big, false)
        com.herdofhelpers.helperboard.core.LayoutStyle.valueOf(sp.getString(styleKey(big, sideways), null) ?: sp.getString("layoutStyle", "COMPACT")!!)
    }.getOrDefault(com.herdofhelpers.helperboard.core.LayoutStyle.COMPACT)
    fun setStyleFor(big: Boolean, sideways: Boolean, v: com.herdofhelpers.helperboard.core.LayoutStyle) =
        sp.edit().putString(styleKey(big, sideways), v.name).apply()

    /** True on a wide screen (a fold's inner screen, a tablet, or a phone turned sideways past 600 dp). */
    val wideScreen: Boolean get() = app.resources.configuration.screenWidthDp >= 600

    /** Which screen this is, in words, for Settings: "small screen, upright", "big screen, sideways"... */
    val screenName: String get() {
        val c = app.resources.configuration
        val big = c.smallestScreenWidthDp >= 600 || (c.screenWidthDp >= 600 && c.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE)
        return (if (big) "big screen" else "small screen") + ", " +
            (if (c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) "sideways" else "upright")
    }

    private fun screenKey() = "layoutStyle." + screenName.replace(", ", ".").replace(" ", "_")

    /** This screen size's layout when upright or when sideways, whichever way the phone is held now (Settings). */
    fun layoutFor(sideways: Boolean): com.herdofhelpers.helperboard.core.LayoutStyle = runCatching {
        com.herdofhelpers.helperboard.core.LayoutStyle.valueOf(sp.getString(sizeKey(sideways), null) ?: sp.getString("layoutStyle", "COMPACT")!!)
    }.getOrDefault(com.herdofhelpers.helperboard.core.LayoutStyle.COMPACT)
    fun setLayoutFor(sideways: Boolean, v: com.herdofhelpers.helperboard.core.LayoutStyle) = sp.edit().putString(sizeKey(sideways), v.name).apply()
    private fun sizeKey(sideways: Boolean) = "layoutStyle." + screenName.substringBefore(",").replace(" ", "_") + "." + (if (sideways) "sideways" else "upright")
    val sideways: Boolean get() = app.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    /** One-thumb fan (CRTV-0119): how far each touch moves outward before the key is found (thumbs land short). */
    var fanReachDp: Int
        get() = sp.getInt("fanReachDp", 10)
        set(v) = sp.edit().putInt("fanReachDp", v).apply()
    /** Sideways boards' angle (raven575 23:09 UTC 12-15): Split halves' tilt, and the one-thumb fan's turn round the thumb. */
    var splitTiltDeg: Int
        get() = sp.getInt("splitTiltDeg", 8)
        set(v) = sp.edit().putInt("splitTiltDeg", v).apply()
    /** One-thumb fan placing (raven575 02:35 UTC 12-16): a true turn round the thumb, size, and moves in dp. */
    var thumbTurnDeg: Int
        get() = sp.getInt("thumbTurn2", 0)
        set(v) = sp.edit().putInt("thumbTurn2", v).apply()
    var thumbSizePct: Int
        get() = sp.getInt("thumbSizePct", 100)
        set(v) = sp.edit().putInt("thumbSizePct", v).apply()
    var thumbMoveXDp: Int
        get() = sp.getInt("thumbMoveXDp", 0)
        set(v) = sp.edit().putInt("thumbMoveXDp", v).apply()
    var thumbMoveYDp: Int
        get() = sp.getInt("thumbMoveYDp", 0)
        set(v) = sp.edit().putInt("thumbMoveYDp", v).apply()
    /** Which thumb types on the small screen held upright: 0 = guess by the key's side, 1 = right, 2 = left. */
    var thumbHand: Int
        get() = sp.getInt("thumbHand", 0)
        set(v) = sp.edit().putInt("thumbHand", v).apply()
    /** Layer Wings: how much of the width a wing covers, how fast it moves, and Fade over instead of Reshuffle. */
    var wingWidthPct: Int
        get() = sp.getInt("wingWidthPct", 60)
        set(v) = sp.edit().putInt("wingWidthPct", v).apply()
    var wingMs: Int
        get() = sp.getInt("wingMs", 380)
        set(v) = sp.edit().putInt("wingMs", v).apply()
    var wingFade: Boolean
        get() = sp.getBoolean("wingFade", false)
        set(v) = sp.edit().putBoolean("wingFade", v).apply()
    /** How spoken times and dates are written (raven575 18:21 UTC 12-17). */
    var timeStyle: com.herdofhelpers.helperboard.core.TimeStyle
        get() = com.herdofhelpers.helperboard.core.TimeStyle.decode(sp.getString("timeStyle", null))
        set(v) = sp.edit().putString("timeStyle", v.encode()).apply()
    /** The @ .com caps pad row above the letters: off by default, an extra row to turn on (raven575 18:19 UTC 12-17). */
    var topRow: Boolean
        get() = sp.getBoolean("topRow", false)
        set(v) = sp.edit().putBoolean("topRow", v).apply()
    fun myRow(): List<com.herdofhelpers.helperboard.core.Key> =
        if (topRow) com.herdofhelpers.helperboard.core.Layouts.DEFAULT_MY_ROW else emptyList()
    /** Letters on the fan's keys stay level as the keys turn (on), or turn with their keys (off). */
    var fanLettersUpright: Boolean
        get() = sp.getBoolean("fanLettersUpright", true)
        set(v) = sp.edit().putBoolean("fanLettersUpright", v).apply()

    /**
     * Swipe picks you taught (raven575 12-05: "assume the most common word, unless taught otherwise"): first guess
     * -> the word you tapped instead, one "guess=picked" per line, newest last, up to 300.
     */
    var swipeTaught: Map<String, String>
        get() = (sp.getString("swipeTaught", "") ?: "").lines().mapNotNull { l -> l.split('=').takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0] to it[1] } }.toMap()
        set(v) = sp.edit().putString("swipeTaught", v.entries.toList().takeLast(300).joinToString("\n") { "${it.key}=${it.value}" }).apply()

    /** Where this person's thumb lands on a swipe compared with the letter's middle, in key widths (learned). */
    var swipeOffset: Pt
        get() = Pt(sp.getFloat("swipeOffX", 0f), sp.getFloat("swipeOffY", 0f))
        set(v) = sp.edit().putFloat("swipeOffX", v.x).putFloat("swipeOffY", v.y).apply()

    /** The one-time "Sideways board: Normal / One thumb right / left" chip was shown. */
    var sidewaysAsked: Boolean
        get() = sp.getBoolean("sidewaysAsked", false)
        set(v) = sp.edit().putBoolean("sidewaysAsked", v).apply()

    var padLayout: com.herdofhelpers.helperboard.core.PadLayout
        get() = runCatching { com.herdofhelpers.helperboard.core.PadLayout.valueOf(sp.getString("padLayout", "TEN_KEY")!!) }
            .getOrDefault(com.herdofhelpers.helperboard.core.PadLayout.TEN_KEY)
        set(v) = sp.edit().putString("padLayout", v.name).apply()

    /** What the ✦ multi-key types: tap = the first item, hold = all of them. Stored one per line (older builds: spaces). */
    var multiKeyItems: List<String>
        get() = sp.getString("multiKeyItems", null)
            ?.let { if ('\n' in it) it.split('\n') else it.split(' ') }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
            ?: com.herdofhelpers.helperboard.core.Layouts.DEFAULT_MULTI
        set(v) = sp.edit().putString("multiKeyItems", v.joinToString("\n")).apply()

    /** Laughter markers style (index into core LaughMarks.STYLES), or -1 for off. On by default (raven575, 11-24). */
    /** Settings "How easily laughs are caught", 1..10 (core LaughMarks.threshold); 7 catches chuckles (raven575 12-11). */
    var laughEasy: Int
        get() = sp.getInt("laughEasy", com.herdofhelpers.helperboard.core.LaughMarks.EASINESS_DEFAULT)
        set(v) = sp.edit().putInt("laughEasy", v).apply()
    var laughStyle: Int
        get() = sp.getInt("laughStyle", 0)
        set(v) = sp.edit().putInt("laughStyle", v).apply()

    /** "Say it, spell it once": lines "sounds like = spelled" (core SpellOnce). Stays on the phone with My words. */
    /** 🎙 recording look tuning (RecLook), key=value lines; empty = the saved defaults. */
    var recLook: String
        get() = sp.getString("recLook", "") ?: ""
        set(v) = sp.edit().putString("recLook", v).apply()

    var spellOnce: String
        get() = sp.getString("spellOnce", "") ?: ""
        set(v) = sp.edit().putString("spellOnce", v).apply()

    /** Which word you type after which (core NextWords), learned on this phone only. Never from private boxes. */
    var nextWords: String
        get() = sp.getString("nextWords", "") ?: ""
        set(v) = sp.edit().putString("nextWords", v).apply()

    /** When "Forget my next-word guesses" was last pressed, so the keyboard drops its copy too. */
    var nextWordsCleared: Long
        get() = sp.getLong("nextWordsCleared", 0L)
        set(v) = sp.edit().putLong("nextWordsCleared", v).apply()

    /** How long the crayon status animations take, in percent of Creative's timing (50 = twice as fast, 200 = half speed). */
    var statusAnimPercent: Int
        get() = sp.getInt("statusAnimPercent", 100)
        set(v) = sp.edit().putInt("statusAnimPercent", v.coerceIn(50, 200)).apply()

    /** When the last update pack was actually read by the app it was saved to (ms); the next pack sends only newer things. */
    var lastPackAt: Long
        get() = sp.getLong("lastPackAt", 0L)
        set(v) = sp.edit().putLong("lastPackAt", v).apply()

    /** Autocorrect (testers T2, T7 wanted it off; on for now by raven575). Never on dictation, passwords or addresses. */
    var autocorrect: Boolean
        get() = sp.getBoolean("autocorrect", true)
        set(v) = sp.edit().putBoolean("autocorrect", v).apply()

    /** The 🌐 and ⌄ keys: off, since most phones show them under the keyboard already (raven575, 11-21). */
    var showSystemKeys: Boolean
        get() = sp.getBoolean("showSystemKeys", false)
        set(v) = sp.edit().putBoolean("showSystemKeys", v).apply()
    /** An extra row of ` ~ \ | { } [ ] < > _ = for SSH, PowerShell and code. */
    var coderKeys: Boolean
        get() = sp.getBoolean("coderKeys", false)
        set(v) = sp.edit().putBoolean("coderKeys", v).apply()
    /** Small marks in key corners showing what a hold types (! over 1, ( over 9...). */
    /** Hold lists open as a compass ring (on) or the older straight list (off). */
    // 🪭 Fan settings (raven575 23:07 UTC 12-15: its own Settings category, every value adjustable).
    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun put(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    /** Background darkness, % black. */
    var fanDim: Int get() = int("fanDim", 42); set(v) = put("fanDim", v)
    /** How long the background takes to grow out from the thumb, ms. */
    var fanGrowMs: Int get() = int("fanGrowMs", 850); set(v) = put("fanGrowMs", v)
    /** Choice text size, sp (keys are 20). */
    var fanTextSp: Int get() = int("fanTextSp", 24); set(v) = put("fanTextSp", v)
    /** How far the default (first) choice sits out from the thumb, dp. */
    var fanDefaultPushDp: Int get() = int("fanDefaultPushDp", 30); set(v) = put("fanDefaultPushDp", v)
    /** How far the capital sits out from the thumb, dp. */
    var fanCapitalPushDp: Int get() = int("fanCapitalPushDp", 25); set(v) = put("fanCapitalPushDp", v)
    /** How long each light line takes to draw, ms. */
    var fanTraceMs: Int get() = int("fanTraceMs", 560); set(v) = put("fanTraceMs", v)
    /** Line brightness once drawn, %. */
    var fanRestPct: Int get() = int("fanRestPct", 28); set(v) = put("fanRestPct", v)
    /** Highlight colour: 0 = amber (dark) / theme (light), 1 cyan, 2 pink, 3 theme accent. */
    var fanGlow: Int get() = int("fanGlow", 0); set(v) = put("fanGlow", v)
    /** Top strip (suggestions, 🎙): its height, the 🎙's width there, and which end the 🎙 sits at (raven575 03:20 UTC 12-19). */
    var stripHeightDp: Int get() = int("stripHeightDp", 30); set(v) = put("stripHeightDp", v)
    var stripMicWidthDp: Int get() = int("stripMicWidthDp", 64); set(v) = put("stripMicWidthDp", v)
    var stripMicLeft: Boolean get() = sp.getBoolean("stripMicLeft", false); set(v) = sp.edit().putBoolean("stripMicLeft", v).apply()
    /**
     * The fan's rings (choices per ring, distance out, depth, angles), set in the layout editor (raven575 00:47 UTC
     * 12-19). Each key can have its own ("fanShape.key.<label>"); otherwise every key uses "fanShape".
     */
    fun fanShape(key: String? = null): com.herdofhelpers.helperboard.core.CompassRing.FanShape =
        com.herdofhelpers.helperboard.core.CompassRing.FanShape.decode(
            key?.let { sp.getString("fanShape.key.$it", null) } ?: sp.getString("fanShape", null))
    fun hasOwnFan(key: String) = sp.contains("fanShape.key.$key")
    /** The saved text for one fan (null = none), for the editor's ↶. */
    fun fanShapeRaw(key: String?): String? = sp.getString(if (key == null) "fanShape" else "fanShape.key.$key", null)
    fun setFanShapeRaw(key: String?, v: String?) {
        val k = if (key == null) "fanShape" else "fanShape.key.$key"
        sp.edit().apply { if (v == null) remove(k) else putString(k, v) }.apply()
    }
    fun setFanShape(key: String?, shape: com.herdofhelpers.helperboard.core.CompassRing.FanShape?) {
        val k = if (key == null) "fanShape" else "fanShape.key.$key"
        sp.edit().apply { if (shape == null) remove(k) else putString(k, shape.encode()) }.apply()
    }
    var holdCompass: Boolean
        get() = sp.getBoolean("holdCompass", true)
        set(v) = sp.edit().putBoolean("holdCompass", v).apply()

    var holdHints: Boolean
        get() = sp.getBoolean("holdHints", true)
        set(v) = sp.edit().putBoolean("holdHints", v).apply()
    var swipeTrail: Boolean
        get() = sp.getBoolean("swipeTrail", true)
        set(v) = sp.edit().putBoolean("swipeTrail", v).apply()

    /**
     * When the keyboard hides mid-take (raven575 12-11): 0 = stop recording (the old way); 1-3 = keep recording and
     * float the recording key over other apps (small, keyboard-size, big). Default keyboard-size.
     */
    var floatingRecorder: Int
        get() = sp.getInt("floatingRecorder", 2)
        set(v) = sp.edit().putInt("floatingRecorder", v).apply()
    /** Where the floating recording key was last dragged to (px; -1 = bottom left). */
    var floatX: Int
        get() = sp.getInt("floatX", -1)
        set(v) = sp.edit().putInt("floatX", v).apply()
    var floatY: Int
        get() = sp.getInt("floatY", -1)
        set(v) = sp.edit().putInt("floatY", v).apply()

    /** Live voice: words appear while you talk (offline), instead of after you stop. */
    /** Keyboard hidden mid-take: keep typing words into the same box as you talk (true), or hold them until you stop. */
    /** How long to hold ⇧ for caps lock, in ms (raven575 12-15: 1.8 s was too long; adjustable). */
    var shiftLockMs: Int
        get() = sp.getInt("shiftLockMs", 1000)
        set(v) = sp.edit().putInt("shiftLockMs", v.coerceIn(300, 3000)).apply()
    /** Offer an emoji in the strip when its name is typed, swiped or spoken (raven575 22:37 UTC 12-14). */
    var emojiSuggest: Boolean
        get() = sp.getBoolean("emojiSuggest", true)
        set(v) = sp.edit().putBoolean("emojiSuggest", v).apply()
    /** ⏎ (tap or hold) that sends waits until the voice clean-up has finished (raven575 16:19 UTC 12-14). */
    var finishVoiceBeforeSend: Boolean
        get() = sp.getBoolean("finishVoiceBeforeSend", true)
        set(v) = sp.edit().putBoolean("finishVoiceBeforeSend", v).apply()

    var hiddenTypeLive: Boolean
        get() = sp.getBoolean("hiddenTypeLive", true)
        set(v) = sp.edit().putBoolean("hiddenTypeLive", v).apply()

    /** The voice wave beside the listening Buddy while recording (raven575 12-13: an option to turn it off). */
    var recWave: Boolean
        get() = sp.getBoolean("recWave", true)
        set(v) = sp.edit().putBoolean("recWave", v).apply()

    var liveVoice: Boolean
        get() = sp.getBoolean("liveVoice", true)
        set(v) = sp.edit().putBoolean("liveVoice", v).apply()

    /** Beta: log swipes (path, guess, right word) on the phone for tuning. On by default (raven575, 12-05). */
    /** Number pads v3: the pad 123 opens per screen size ("small", "medium"/"large" = big, "tv"); unset = raven575's picks. */
    fun defaultPad(sizeClass: String): com.herdofhelpers.helperboard.core.PadKind {
        val k = padKey(sizeClass)
        return sp.getString(k, null)?.let { n -> com.herdofhelpers.helperboard.core.PadKind.values().firstOrNull { it.name == n } }
            ?.takeIf { it in com.herdofhelpers.helperboard.core.NumberPads.offered(sizeClass) }
            ?: com.herdofhelpers.helperboard.core.NumberPads.defaultFor(sizeClass)
    }
    fun setDefaultPad(sizeClass: String, pad: com.herdofhelpers.helperboard.core.PadKind) = sp.edit().putString(padKey(sizeClass), pad.name).apply()
    private fun padKey(sizeClass: String) = "defaultPad." + when (sizeClass) { "small" -> "small"; "tv" -> "tv"; else -> "big" }

    /** Settings page: false = Basic (the everyday settings, new installs), true = Advanced (all of them). CRTV-0148. */
    var settingsAdvanced: Boolean
        get() = sp.getBoolean("settingsAdvanced", false)
        set(v) = sp.edit().putBoolean("settingsAdvanced", v).apply()

    var swipeLog: Boolean
        get() = sp.getBoolean("swipeLog", true)
        set(v) = sp.edit().putBoolean("swipeLog", v).apply()

    /** After a swipe, a tapped letter or number gets a space first (raven575, 12-05). Punctuation always joins. */
    var swipeSpaceBeforeLetter: Boolean
        get() = sp.getBoolean("swipeSpaceBeforeLetter", true)
        set(v) = sp.edit().putBoolean("swipeSpaceBeforeLetter", v).apply()

    /** Offer "for a" when "fora" is typed (a missed space), first in the suggestion bar. */
    var offerMissedSpace: Boolean
        get() = sp.getBoolean("offerMissedSpace", true)
        set(v) = sp.edit().putBoolean("offerMissedSpace", v).apply()

    /** ⌫ right after a swipe deletes the whole swiped word (true, default) or one letter (false). */
    var swipeBackspaceWord: Boolean
        get() = sp.getBoolean("swipeBackspaceWord", true)
        set(v) = sp.edit().putBoolean("swipeBackspaceWord", v).apply()

    var swipeTyping: Boolean
        get() = sp.getBoolean("swipeTyping", true)
        set(v) = sp.edit().putBoolean("swipeTyping", v).apply()

    /** "My colours": the three sliders, and keys shaded top to bottom. */
    var customColours: com.herdofhelpers.helperboard.core.CustomColours
        get() = com.herdofhelpers.helperboard.core.CustomColours(
            sp.getInt("customHue", 175), sp.getInt("customStrength", 45), sp.getInt("customBrightness", 10))
        set(v) = sp.edit().putInt("customHue", v.hue).putInt("customStrength", v.strength)
            .putInt("customBrightness", v.brightness).apply()
    var keyGradient: Boolean
        get() = sp.getBoolean("keyGradient", false)
        set(v) = sp.edit().putBoolean("keyGradient", v).apply()

    /** The letter pops up above your thumb so you can see which key you pressed. */
    var keyPreview: Boolean
        get() = sp.getBoolean("keyPreview", true)
        set(v) = sp.edit().putBoolean("keyPreview", v).apply()

    /** Which microphone voice typing uses: phone or Bluetooth (tester T5). */
    /**
     * Music while you talk (raven575 12-14): 0 pause it (best sound), 1 lower it, 2 keep it playing. With 1 and 2 the
     * phone's own mic is used, because a Bluetooth headset's mic turns its music into call sound ("tin can").
     */
    var recMusic: Int
        get() = sp.getInt("recMusic", 0)
        set(v) = sp.edit().putInt("recMusic", v).apply()

    /** 0 auto, 1 phone, 2 Bluetooth headset, 3 wired or USB (MicChoice). */
    var recMic: Int
        get() = sp.getInt("recMic", 0)
        set(v) = sp.edit().putInt("recMic", v).apply()

    var useBluetoothMic: Boolean
        get() = sp.getBoolean("useBluetoothMic", true)
        set(v) = sp.edit().putBoolean("useBluetoothMic", v).apply()

    var keepDays: Int
        get() = sp.getInt("keepDays", 7)
        set(v) = sp.edit().putInt("keepDays", v).apply()

    var trashDays: Int
        get() = sp.getInt("trashDays", 14)
        set(v) = sp.edit().putInt("trashDays", v).apply()

    /** Storage limit for takes in MB; 0 = no limit. */
    var storageCapMb: Int
        get() = sp.getInt("storageCapMb", 331)
        set(v) = sp.edit().putInt("storageCapMb", v).apply()

    val retention: RetentionSettings
        get() = RetentionSettings(
            keepDays = keepDays,
            trashDays = trashDays,
            storageCapBytes = storageCapMb.takeIf { it > 0 }?.let { it * 1_048_576L },
        )

    // Theme
    var themeOpacity: Int  // 0..100
        get() = sp.getInt("themeOpacity", 70)
        set(v) = sp.edit().putInt("themeOpacity", v).apply()
    var themeTint: String  // NONE, ACCENT, GOOD, WARN, STOP: Herd colours only
        get() = sp.getString("themeTintName", "NONE")!!
        set(v) = sp.edit().putString("themeTintName", v).apply()
    var themeTile: Boolean
        get() = sp.getBoolean("themeTile", false)
        set(v) = sp.edit().putBoolean("themeTile", v).apply()
    var themeAlign: String  // TOP, CENTER, BOTTOM
        get() = sp.getString("themeAlign", "CENTER")!!
        set(v) = sp.edit().putString("themeAlign", v).apply()
    /** Herd Dark, Herd Light, or match the phone (first phone test: Herd theming only). */
    var herdLook: HerdLook
        get() = runCatching { HerdLook.valueOf(sp.getString("herdLook", "PHONE")!!) }.getOrDefault(HerdLook.PHONE)
        set(v) = sp.edit().putString("herdLook", v.name).apply()
    /** Colour vision, the same choices as vCGE. */
    var colourVision: ColourVision
        get() = runCatching { ColourVision.valueOf(sp.getString("colourVision", "TYPICAL")!!) }.getOrDefault(ColourVision.TYPICAL)
        set(v) = sp.edit().putString("colourVision", v.name).apply()
    var bubble: Int  // 0..100 bevel strength
        get() = sp.getInt("bubble", 60)
        set(v) = sp.edit().putInt("bubble", v).apply()
    var keyFont: String  // DEFAULT, SERIF, MONO, BOLD
        get() = sp.getString("keyFont", "MONO")!!
        set(v) = sp.edit().putString("keyFont", v).apply()

    /** The 😀 tab on the mode strip (on by default). */
    var showEmoji: Boolean
        get() = sp.getBoolean("showEmoji", true)
        set(v) = sp.edit().putBoolean("showEmoji", v).apply()
    /** Up to 8 recently used emoji, newest first, kept on the phone only. */
    var recentEmoji: List<String>
        get() = sp.getString("recentEmoji", "")!!.split(" ").filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("recentEmoji", v.joinToString(" ")).apply()

    /** How many recent emoji show at the top of the emoji window: 4 to 12 (raven575, 11-20). */
    var recentEmojiCount: Int
        get() = sp.getInt("recentEmojiCount", com.herdofhelpers.helperboard.core.EmojiBook.DEFAULT_RECENT)
        set(v) = sp.edit().putInt("recentEmojiCount", v).apply()

    /** Layout Lab code the user pasted in; empty = the standard keys. Used on the ABC page only. */
    /**
     * Layout Lab code for THIS screen size (raven575, 12-07: a small-screen layout and a big-screen one). The small and
     * big screens each keep their own; a phone that only ever had one code (before 12-07) uses it on both.
     */
    var labLayout: String
        get() = labFor(screenName.startsWith("big"), sideways)
        set(v) = setLabFor(screenName.startsWith("big"), sideways, v)
    /** Puts the same Lab code on both screen sizes. */
    fun setLabLayoutEverywhere(v: String) = sp.edit().putString("labLayout.small_screen", v).putString("labLayout.big_screen", v).apply()
    /** The own (Lab) layout of the small or big screen, "" = none: the picked style is used. */
    fun labFor(big: Boolean): String = sp.getString("labLayout." + (if (big) "big_screen" else "small_screen"), null) ?: sp.getString("labLayout", "")!!
    fun setLabFor(big: Boolean, v: String) = sp.edit().putString("labLayout." + (if (big) "big_screen" else "small_screen"), v).apply()
    /**
     * Sideways keeps its own pick (raven575 15:29 UTC 12-30: small sideways "not saving the change"; a saved design
     * was shared by upright and sideways, and the one-thumb fan beat it). Key "labLayout.<size>.sideways"; "" there
     * means "no design sideways". Never set, or sideways following upright, = the upright one.
     */
    fun labFor(big: Boolean, sideways: Boolean): String {
        if (!sideways || !sidewaysOwn(big)) return labFor(big)
        return sp.getString(sideKey(big), null) ?: labFor(big)
    }
    fun setLabFor(big: Boolean, sideways: Boolean, v: String) =
        if (sideways && sidewaysOwn(big)) sp.edit().putString(sideKey(big), v).apply() else setLabFor(big, v)
    private fun sideKey(big: Boolean) = "labLayout." + (if (big) "big_screen" else "small_screen") + ".sideways"
    /**
     * Every design saved in the layout editor, newest first, never replaced (raven575 19:58 UTC 12-18: a design was
     * lost when the one saved layout per screen was replaced). Key "myDesign.<time>.<small|big>" = the layout file text.
     * Settings exports carry them, since they are ordinary settings.
     */
    data class MyDesign(val key: String, val at: Long, val big: Boolean, val code: String)
    fun myDesigns(): List<MyDesign> = sp.all.mapNotNull { (k, v) ->
        if (!k.startsWith("myDesign.")) return@mapNotNull null
        val parts = k.split('.')
        val at = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        MyDesign(k, at, parts.getOrNull(2) == "big", v as? String ?: return@mapNotNull null)
    }.sortedByDescending { it.at }
    /** Keeps [code] in the list (unless the newest one for that screen is the same) and returns its key. */
    fun addMyDesign(big: Boolean, code: String): String {
        myDesigns().firstOrNull { it.big == big }?.takeIf { it.code.trim() == code.trim() }?.let { return it.key }
        val key = "myDesign.${System.currentTimeMillis()}." + if (big) "big" else "small"
        sp.edit().putString(key, code).commit()
        return key
    }
    fun removeMyDesign(key: String) { if (key.startsWith("myDesign.")) sp.edit().remove(key).apply() }


    val themePhoto: File get() = File(app.filesDir, "theme-photo")

    /**
     * Beta only (raven575 12-05: "a settings export ... a file that doesn't get removed when it uninstalls"; take out
     * before shipping): every setting plus the word list, as one JSON text the person saves where they like.
     * Takes and the keyboard photo are not in it.
     */
    fun exportText(): String {
        val o = org.json.JSONObject()
        val values = org.json.JSONObject()
        for ((k, v) in sp.all) values.put(k, when (v) {
            is Boolean -> org.json.JSONObject().put("b", v)
            is Int -> org.json.JSONObject().put("i", v)
            is Long -> org.json.JSONObject().put("l", v)
            is Float -> org.json.JSONObject().put("f", v.toDouble())
            is Set<*> -> org.json.JSONObject().put("set", org.json.JSONArray(v.map { it.toString() }))
            else -> org.json.JSONObject().put("s", v.toString())
        })
        o.put("format", "helper-board-settings").put("version", 1).put("build", AppBuild.name(app)).put("settings", values)
        if (dictFile.exists()) o.put("dictionary", dictFile.readText())
        return o.toString(1)
    }

    /** Puts back what [exportText] saved, replacing today's settings. Returns how many settings were read. */
    fun importText(text: String): Int {
        val o = org.json.JSONObject(text)
        require(o.optString("format") == "helper-board-settings") { "This isn't a Helper Board settings file." }
        val values = o.getJSONObject("settings")
        val e = sp.edit().clear()
        for (k in values.keys()) {
            val v = values.getJSONObject(k)
            when {
                v.has("b") -> e.putBoolean(k, v.getBoolean("b"))
                v.has("i") -> e.putInt(k, v.getInt("i"))
                v.has("l") -> e.putLong(k, v.getLong("l"))
                v.has("f") -> e.putFloat(k, v.getDouble("f").toFloat())
                v.has("set") -> e.putStringSet(k, v.getJSONArray("set").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
                else -> e.putString(k, v.optString("s"))
            }
        }
        e.apply()
        if (o.has("dictionary")) dictFile.writeText(o.getString("dictionary"))
        return values.length()
    }

    // Personal dictionary, kept as a small text file in private storage.
    private val dictFile: File get() = File(app.filesDir, "dictionary.txt")
    fun loadDictionary(): PersonalDictionary =
        if (dictFile.exists()) PersonalDictionary.parse(dictFile.readText()) else PersonalDictionary()
    fun saveDictionary(d: PersonalDictionary) { dictFile.writeText(d.serialize()) }
}
