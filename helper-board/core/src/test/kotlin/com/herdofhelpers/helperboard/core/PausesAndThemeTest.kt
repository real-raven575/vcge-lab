package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Loudness per 30 ms frame: [quiet] frames at 50, talking at 3000. */
private fun take(vararg parts: Pair<Boolean, Int>): IntArray =
    parts.flatMap { (talk, ms) -> List(ms / Pauses.FRAME_MS) { if (talk) 3_000 else 50 } }.toIntArray()

class PausesTest {
    @Test fun aLongPauseSplitsATakeAndKeepsWhatCameAfter() {
        // The first phone test: talk, a long pause, then more talking that the speech engine dropped.
        val parts = Pauses.speechParts(take(true to 3_000, false to 4_000, true to 2_000))
        assertEquals(2, parts.size)
        val secondStart = (3_000 + 4_000) / Pauses.FRAME_MS
        assertTrue(secondStart in parts[1], "the words after the pause are in a part of their own")
    }

    @Test fun aShortPauseStaysInsideOnePart() {
        assertEquals(1, Pauses.speechParts(take(true to 2_000, false to 450, true to 2_000)).size)
    }

    @Test fun partsArePaddedSoFirstSoundsAreNotClipped() {
        val p = Pauses.speechParts(take(false to 2_000, true to 1_000, false to 2_000)).single()
        assertEquals(2_000 / Pauses.FRAME_MS - 300 / Pauses.FRAME_MS, p.first)
    }

    @Test fun silenceGivesNoParts() {
        assertTrue(Pauses.speechParts(take(false to 5_000)).isEmpty())
        assertTrue(Pauses.speechParts(IntArray(0)).isEmpty())
    }

    @Test fun noisyBackgroundRaisesTheBar() {
        // A loud car (2000) with speech well above it (9000): the car alone is not speech.
        val levels = IntArray(300) { if (it in 100..150) 9_000 else 2_000 }
        val p = Pauses.speechParts(levels).single()
        assertTrue(p.first in 85..100 && p.last in 150..165)
    }

    @Test fun longTalkingIsCutIntoPiecesThatCoverEverything() {
        val levels = take(true to 70_000)
        val parts = Pauses.speechParts(levels, maxPartMs = 25_000)
        assertTrue(parts.size >= 3)
        assertTrue(parts.all { it.last - it.first + 1 <= 25_000 / Pauses.FRAME_MS })
        assertEquals(0, parts.first().first); assertEquals(levels.lastIndex, parts.last().last)
        parts.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
    }

    @Test fun levelsReadLittleEndianPcm() {
        val pcm = ByteArray(Pauses.FRAME_BYTES * 2)
        for (i in Pauses.FRAME_BYTES until pcm.size step 2) { pcm[i] = 0xE8.toByte(); pcm[i + 1] = 0x03 } // 1000
        val l = Pauses.levels(pcm)
        assertEquals(0, l[0]); assertEquals(1_000, l[1])
        assertEquals(0L until Pauses.FRAME_BYTES.toLong(), Pauses.byteRange(0..0, 10_000))
    }
}

class HerdThemeTest {
    @Test fun everyLookAndColourVisionKeepsTextReadable() {
        for (look in HerdLook.values()) for (dark in listOf(true, false)) for (v in ColourVision.values()) {
            val p = HerdTheme.palette(look, v, dark)
            val where = "$look/${if (dark) "dark phone" else "light phone"}/$v"
            assertTrue(HerdTheme.contrast(p.text, p.surface) >= 4.5, "key text, $where")
            assertTrue(HerdTheme.contrast(p.onAccent, p.accent) >= 4.5, "mic and picked option, $where")
            assertTrue(HerdTheme.contrast(p.softInk, p.soft) >= 4.5, "suggestions, $where")
            assertTrue(HerdTheme.contrast(p.onStop, p.stop) >= 4.5, "recording key, $where")
            assertTrue(HerdTheme.contrast(p.onGood, p.good) >= 4.5, "caps on, $where")
        }
    }

    @Test fun colourVisionMovesGoAndStopApartLikeVcge() {
        val p = HerdTheme.palette(HerdLook.LIGHT, ColourVision.PROTAN)
        assertEquals(0xFF1D4ED8.toInt(), p.good); assertEquals(0xFFC2410C.toInt(), p.stop)
        assertEquals(HerdTheme.LIGHT, HerdTheme.palette(HerdLook.LIGHT, ColourVision.TYPICAL))
        assertEquals(HerdTheme.DARK, HerdTheme.palette(HerdLook.PHONE, ColourVision.TYPICAL, phoneIsDark = true))
    }
}

class SettingsKeyTest {
    @Test fun theModeStripHasASettingsKey() {
        assertTrue(Layouts.MODE_STRIP.any { it.kind == KeyKind.SETTINGS })
        assertTrue(Layouts.MODE_STRIP.any { it.kind == KeyKind.HIDE } && Layouts.MODE_STRIP.any { it.kind == KeyKind.SWITCH_KEYBOARD })
    }
}

class EmojiTest {
    @Test fun emojiTabCanBeHidden() {
        assertTrue(Layouts.modeStrip(true).any { it.kind == KeyKind.MODE_EMOJI })
        assertTrue(Layouts.modeStrip(false).none { it.kind == KeyKind.MODE_EMOJI })
    }

    @Test fun emojiPageKeepsTheSameBottomRowAndBigDeleteAndEnter() {
        val rows = Layouts.emoji()
        fun shape(r: List<Key>) = r.map { (if (it.kind == KeyKind.MODE_ABC) KeyKind.MODE_NUMBERS else it.kind) to it.weight }
        assertEquals(shape(Layouts.abc(NumberStyle.ROW).last()), shape(rows.last()))
        assertEquals(listOf(KeyKind.ENTER, KeyKind.BACKSPACE), rows.first().map { it.kind })
    }

    @Test fun emojiOfferedForTheWordsJustTyped() {
        assertEquals(EmojiHit("👍", 9), EmojiBook.forText("great thumbs up").first(), "a whole name, typed")
        assertEquals(EmojiHit("👍", 10), EmojiBook.forText("great thumbs up ").first(), "after a space (swiped or spoken)")
        assertEquals("🐘", EmojiBook.forText("an elephant").first().emoji)
        val happy = EmojiBook.forText("so happy ")
        assertTrue(happy.size == 2 && happy.all { it.replaceLen == 6 }, "a search word, at most two")
        assertTrue(EmojiBook.forText("the").isEmpty() && EmojiBook.forText("tears of").isEmpty(), "small words never")
        assertTrue(EmojiBook.forText("happ").isEmpty(), "a part of a word never")
        assertTrue(EmojiBook.forText("happy  ").isEmpty() && EmojiBook.forText("happy.").isEmpty() && EmojiBook.forText("").isEmpty())
    }

    @Test fun searchFindsEmojiByNameOrFeeling() {
        assertEquals("🐘", EmojiBook.search("elephant").first().char)
        val happy = EmojiBook.search("happy").map { it.char }
        assertTrue("😀" in happy && "😊" in happy)
        assertTrue("😴" in EmojiBook.search("tired").map { it.char })
        assertTrue("😢" in EmojiBook.search("sa").map { it.char }, "a partly typed word still finds it")
        assertTrue(EmojiBook.search("love heart").all { it.matches("love heart") })
        assertTrue(EmojiBook.search("").isEmpty() && EmojiBook.search("zzqx").isEmpty())
    }

    @Test fun namesComeBeforeFeelings() {
        val r = EmojiBook.search("heart")
        assertTrue(r.first().name.contains("heart"))
    }

    @Test fun everyGroupHasEmojiAndNoneRepeat() {
        for (g in EmojiGroup.entries) assertTrue(EmojiBook.inGroup(g).size >= 25, "$g")
        assertEquals(EmojiBook.ALL.size, EmojiBook.ALL.map { it.char }.toSet().size)
    }

    @Test fun recentEmojiAreNewestFirstWithoutRepeats() {
        var r = emptyList<String>()
        for (e in listOf("👍", "🐘", "👍")) r = Layouts.rememberEmoji(r, e)
        assertEquals(listOf("👍", "🐘"), r)
        assertEquals(8, (1..20).fold(emptyList<String>()) { acc, i -> Layouts.rememberEmoji(acc, "$i") }.size)
        assertEquals(12, (1..20).fold(emptyList<String>()) { acc, i -> Layouts.rememberEmoji(acc, "$i", 12) }.size)
    }
}

class KeyPlacesTest {
    @Test fun backspaceIsTopRightOnEveryPageAndWiderThanALetter() {
        for (n in NumberStyle.entries) for (m in Mode.entries) {
            val rows = Layouts.forMode(m, n, myRow = emptyList())
            val bs = rows.flatten().filter { it.kind == KeyKind.BACKSPACE }
            assertEquals(1, bs.size, "$m/$n")
            assertTrue(bs.single().weight in 1.2f..1.7f)
            if (m != Mode.EMOJI) assertEquals(KeyKind.BACKSPACE, rows.first().last().kind, "top right, $m/$n")
        }
    }

    @Test fun enterIsMiddleRightWithShiftUnderIt() {
        for (n in NumberStyle.entries) {
            val layout = Layouts.abc(n, myRow = emptyList())
            val i = layout.indexOfFirst { r -> r.any { it.kind == KeyKind.ENTER } }
            assertEquals(KeyKind.ENTER, layout[i].last().kind)
            assertTrue(layout[i].any { it.output == "a" }, "on the a row")
            assertEquals(KeyKind.SHIFT, layout[i + 1].last().kind, "a ⇧ under ⏎")
            assertEquals(KeyKind.SHIFT, layout[i + 1].first().kind, "and a ⇧ on the left")
            assertTrue(layout.flatten().count { it.kind == KeyKind.ENTER } == 1)
        }
    }

    @Test fun numbersHoldTheirComputerKeyboardSymbols() {
        val want = mapOf("1" to "!", "2" to "@", "3" to "#", "4" to "$", "5" to "%", "6" to "^", "7" to "&", "8" to "*", "9" to "(", "0" to ")")
        for ((k, v) in want) { assertEquals(v, Alternates.forKey(k).first(), k); assertEquals(v, Alternates.hint(k)) }
        // v2.2 (CRTV-0118): letters show their hold too; a holds @.
        assertEquals("@", Alternates.hint("a")); assertEquals("1", Alternates.hint("q")); assertEquals("?", Alternates.hint("m"))
        assertTrue("\\" in Alternates.forKey("/"))
    }

    @Test fun coderKeysAreAnOption() {
        assertTrue(Layouts.abc(NumberStyle.ROW).flatten().none { it.output == "\\" })
        assertTrue(Layouts.abc(NumberStyle.ROW, coder = true).flatten().any { it.output == "\\" })
    }

    @Test fun switchAndHideKeysAreOffByDefault() {
        assertTrue(Layouts.modeStrip(true).none { it.kind == KeyKind.HIDE || it.kind == KeyKind.SWITCH_KEYBOARD })
        assertTrue(Layouts.modeStrip(true, showSystemKeys = true).any { it.kind == KeyKind.HIDE })
    }

    @Test fun punctuationIsAmongTheLettersNotInItsOwnRow() {
        val layout = Layouts.abc(NumberStyle.ROW)
        for (p in listOf(",", ".", "'", "?")) {
            val row = layout.first { r -> r.any { it.output == p } }
            assertTrue(row.count { it.output.length == 1 && it.output[0].isLetter() } >= 7, "$p sits with letters")
            assertTrue(row.first { it.output == p }.weight in 1f..1.3f, "$p is about letter-sized")
        }
    }

    @Test fun everyModeHasAnEnter() {
        for (n in NumberStyle.entries) for (m in Mode.entries) {
            assertTrue(Layouts.forMode(m, n).flatten().any { it.kind == KeyKind.ENTER }, "$m")
        }
    }
}

class Build15Test {
    private fun units(row: List<Key>) = row.sumOf { it.weight.toDouble() }

    @Test fun letterRowsAreTheSameWidthSoLettersMatch() {
        for (style in listOf(NumberStyle.ROW, NumberStyle.OFF)) {
            val rows = Layouts.abc(style)
            val q = rows.first { it.any { k -> k.label == "q" } }
            val a = rows.first { it.any { k -> k.label == "a" } }
            val z = rows.first { it.any { k -> k.label == "z" } }
            assertEquals(Layouts.LETTER_ROW_UNITS.toDouble(), units(q), 0.01, "q row, $style")
            assertEquals(Layouts.LETTER_ROW_UNITS.toDouble(), units(a), 0.01, "a row, $style")
            assertEquals(Layouts.LETTER_ROW_UNITS.toDouble(), units(z), 0.01, "z row, $style")
        }
    }

    @Test fun holdingAKeyOffersCapitalsAccentsAndPunctuation() {
        val e = Alternates.forKey("e")
        // v2.2 (CRTV-0118): the q row holds its number first, then accents, then the other case.
        assertEquals("3", e.first()); assertTrue("é" in e && "E" in e)
        assertTrue("e" in Alternates.forKey("E", upper = true))
        assertTrue("É" in Alternates.forKey("E", upper = true))
        // ? and ! kept apart (T9): ? holds ¿ ¡ only; . holds ? … ! with ? first.
        assertTrue("!" !in Alternates.forKey("?") && "¿" in Alternates.forKey("?"))
        assertEquals(listOf("?", "…", "!"), Alternates.forKey(".").take(3))
        assertTrue("ñ" in Alternates.forKey("n"))
        assertTrue(Alternates.forKey("space").isEmpty())
    }

    @Test fun holdOrderIsSecondaryThenCapitalThenAccents() {
        // raven575, 12-07: secondary under the thumb, then the capital, then the accents.
        assertEquals(listOf("!", "N", "ñ"), Alternates.forKey("n").take(3))
        assertEquals(listOf("@", "A"), Alternates.forKey("a").take(2))
        // A Layout Lab hold wins; "" = no secondary, so the capital comes first.
        assertEquals(listOf("~", "N"), Alternates.forKey("n", hold = "~").take(2))
        assertEquals("H", Alternates.forKey("h", hold = "").first())
        assertEquals("~", Alternates.hint("n", "~")); assertEquals(null, Alternates.hint("n", ""))
        // + holds = first.
        assertEquals("=", Alternates.forKey("+").first()); assertEquals("=", Alternates.hint("+"))
    }

    @Test fun digitOnlyBoxesOpenOnTheNumberPad() {
        assertTrue(FieldPolicy.wantsNumberPad(0x02))          // number
        assertTrue(FieldPolicy.wantsNumberPad(0x12))          // number PIN / password
        assertTrue(FieldPolicy.wantsNumberPad(0x03))          // phone
        assertTrue(FieldPolicy.wantsNumberPad(0x04))          // date / time
        assertTrue(FieldPolicy.wantsNumberPad(0x14))          // date only
        assertFalse(FieldPolicy.wantsNumberPad(0x01))         // plain text
        assertFalse(FieldPolicy.wantsNumberPad(0x81))         // text password
        assertFalse(FieldPolicy.wantsNumberPad(0))            // no type given
    }

    @Test fun numberPadCanBePhoneOrTenKey() {
        assertEquals(listOf("1", "2", "3"), Layouts.numbers(PadLayout.PHONE)[0].take(3).map { it.label })
        assertEquals(listOf("7", "8", "9"), Layouts.numbers(PadLayout.TEN_KEY)[0].take(3).map { it.label })
    }

    @Test fun myColoursStayReadableAtEverySliderPosition() {
        for (h in 0 until 360 step 30) for (s in 0..100 step 25) for (b in 0..100 step 10) {
            val p = HerdTheme.custom(CustomColours(h, s, b))
            val where = "hue $h strength $s brightness $b"
            assertTrue(HerdTheme.contrast(p.text, p.surface) >= 4.5, "key text, $where")
            assertTrue(HerdTheme.contrast(p.text, p.sunk) >= 4.5, "function key text, $where")
            assertTrue(HerdTheme.contrast(p.onAccent, p.accent) >= 4.5, "mic, $where")
            assertTrue(HerdTheme.contrast(p.softInk, p.soft) >= 4.5, "suggestions, $where")
        }
    }
}

class WordsTest {
    private val en = WordList(java.io.File("../app/src/main/assets/words-en.txt").readLines())

    @Test fun autocorrectFixesClearSlipsOnly() {
        assertEquals("the", Autocorrect.fix("teh", en))
        assertEquals("The", Autocorrect.fix("Teh", en))
        assertEquals("hello", Autocorrect.fix("hrllo", en)) // r sits next to e
        assertEquals("don't", Autocorrect.fix("dont", en))
        assertEquals("I'm", Autocorrect.fix("im", en))
        assertEquals("won't", Autocorrect.fix("wont", en))
        assertEquals("can't", Autocorrect.fix("cant", en))
        assertNull(Autocorrect.fix("well", en), "a real word is never turned into a contraction")
        assertEquals("I", Autocorrect.fix("i", en))
        assertNull(Autocorrect.fix("hello", en), "known words are left alone")
        assertNull(Autocorrect.fix("vcge", en, known = { it == "vcge" }), "the user's own words are left alone")
        assertNull(Autocorrect.fix("x7", en), "codes with numbers are left alone")
    }

    @Test fun autocorrectOnAnUnknownNameIsQuick() {
        Autocorrect.fix("warmup", en)
        val t = System.nanoTime()
        repeat(5) { Autocorrect.fix("Zyxqvane", en) }
        val ms = (System.nanoTime() - t) / 5_000_000
        assertTrue(ms < 150, "one unknown word took $ms ms (the 12-05 freeze was a regex compiled per letter)")
    }

    @Test fun missedSpaceSplitsIntoTwoCommonWords() {
        assertEquals("for a", Autocorrect.fix("fora", en))
        assertEquals("see you", Autocorrect.fix("seeyou", en))
        assertEquals("In the", Autocorrect.fix("Inthe", en))
        assertNull(Autocorrect.missedSpace("zzqx", "zzqx", en))
    }

    @Test fun swipeFindsTheWordAlongItsKeys() {
        // A simple key grid: letter rows 100 px apart, keys 100 px wide, offsets like a phone keyboard.
        val keys = HashMap<Char, Pt>()
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 25f, "zxcvbnm" to 75f).forEachIndexed { r, (row, off) ->
            row.forEachIndexed { c, ch -> keys[ch] = Pt(off + c * 100f + 50f, r * 100f + 50f) }
        }
        val d = SwipeDecoder(keys, 100f, en)
        fun swipe(word: String): List<Pt> {
            // Wobble the finger a little around each key.
            val pts = ArrayList<Pt>()
            word.forEachIndexed { i, ch -> val k = keys[ch]!!; pts.add(Pt(k.x + (if (i % 2 == 0) 18f else -15f), k.y + 12f)) }
            return pts
        }
        for (w in listOf("hello", "keyboard", "the", "world", "thanks")) {
            val got = d.decode(swipe(w))
            assertTrue(w in got.take(2), "$w -> $got")
        }
        // A word from My words that isn't among the common ones can be swiped too (12-09: silo came out solo).
        val mine = d.decode(swipe("silo"), extra = listOf("silo"))
        assertTrue("silo" in mine.take(2), "silo -> $mine")
    }

    @Test fun swipeEndingShortPicksTheCommonWordUnlessTaught() {
        val keys = HashMap<Char, Pt>()
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 25f, "zxcvbnm" to 75f).forEachIndexed { r, (row, off) ->
            row.forEachIndexed { c, ch -> keys[ch] = Pt(off + c * 100f + 50f, r * 100f + 50f) }
        }
        val d = SwipeDecoder(keys, 100f, en)
        // raven575 12-05: a-n-d with the end landing between s and d, a bit nearer s.
        val a = keys['a']!!; val n = keys['n']!!; val s = keys['s']!!; val dd = keys['d']!!
        val path = listOf(a, Pt((a.x + n.x) / 2, (a.y + n.y) / 2), n, Pt((n.x + s.x) / 2, (n.y + s.y) / 2), Pt(s.x + 40f, s.y))
        assertEquals("and", d.decode(path, max = 6).first())
        // Once you picked another word for that guess, it comes first while it still fits.
        val alt = d.decode(path, max = 6)[1]
        assertEquals(alt, d.decode(path, max = 6, taught = mapOf("and" to alt)).first())
        assertTrue(dd.x > 0)
    }

    @Test fun everydayWordsBeatRareOnesUnlessTheSwipeSitsOnTheRareKeys() {
        val keys = HashMap<Char, Pt>()
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 25f, "zxcvbnm" to 75f).forEachIndexed { r, (row, off) ->
            row.forEachIndexed { c, ch -> keys[ch] = Pt(off + c * 100f + 50f, r * 100f + 50f) }
        }
        val d = SwipeDecoder(keys, 100f, en)
        val a = keys['a']!!; val s = keys['s']!!; val n = keys['n']!!; val m = keys['m']!!; val dd = keys['d']!!
        // raven575 12-13: a sloppy "and" (starting between a and s, ending between s and d, dipping to n/m) came out "sms".
        val sloppy = listOf(Pt((a.x + s.x) / 2, a.y), Pt((n.x + m.x) / 2, n.y), Pt((s.x + dd.x) / 2, s.y))
        assertEquals("and", d.decode(sloppy, max = 6).first(), "${d.decode(sloppy, max = 6)}")
        // Started and ended right on s, through m: that one is meant, it stays first if it is a word at all.
        val onKeys = d.decode(listOf(s, m, s), max = 6)
        assertTrue(onKeys.first() != "and" || "sms" !in onKeys, "$onKeys")
    }

    @Test fun aTaughtWordOnlyWinsWhenTheSwipeFitsIt() {
        val keys = HashMap<Char, Pt>()
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 25f, "zxcvbnm" to 75f).forEachIndexed { r, (row, off) ->
            row.forEachIndexed { c, ch -> keys[ch] = Pt(off + c * 100f + 50f, r * 100f + 50f) }
        }
        val d = SwipeDecoder(keys, 100f, en)
        // raven575 12-07: "not" taught as "bit" and "bit" taught as "not" kept swapping. A swipe from the middle of n
        // is "not", whatever was taught.
        val n = keys['n']!!; val o = keys['o']!!; val t = keys['t']!!
        val path = listOf(n, Pt((n.x + o.x) / 2, (n.y + o.y) / 2), o, Pt((o.x + t.x) / 2, o.y), t)
        assertEquals("not", d.decode(path, max = 6, taught = mapOf("not" to "bit")).first())
    }

    @Test fun swipeChoicesPutTheTwinFirstAndSkipRareShortWords() {
        val keys = HashMap<Char, Pt>()
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 25f, "zxcvbnm" to 75f).forEachIndexed { r, (row, off) ->
            row.forEachIndexed { c, ch -> keys[ch] = Pt(off + c * 100f + 50f, r * 100f + 50f) }
        }
        val d = SwipeDecoder(keys, 100f, en)
        val w = keys['w']!!; val e = keys['e']!!; val l = keys['l']!!; val r = keys['r']!!
        // 12-11 log: "We'll" and "We're" came 2nd or 3rd, behind "el" and "ere".
        val well = d.decode(listOf(w, e, l), max = 6)
        if ("well" in well && "we'll" in well) assertEquals(1, kotlin.math.abs(well.indexOf("well") - well.indexOf("we'll")), "$well")
        val were = d.decode(listOf(w, e, r, e), max = 6)
        if ("were" in were && "we're" in were) assertEquals(1, kotlin.math.abs(were.indexOf("were") - were.indexOf("we're")), "$were")
        // 12-11 log: "to" came 4th behind "tip", "tp" and "tpp" when the swipe ran past o.
        val t = keys['t']!!; val o = keys['o']!!
        val to = d.decode(listOf(t, o, Pt(o.x + 80f, o.y)), max = 6)
        for (junk in listOf("tp", "tpp")) assertTrue(junk !in to.drop(1), "$to")
        assertTrue("to" in to.take(4), "$to")
        // Once "to" was picked over the guess, it wins even when the swipe ran most of the way to p.
        assertEquals("to", d.decode(listOf(t, o, Pt(o.x + 80f, o.y)), max = 6, taught = mapOf(to.first() to "to")).first())
    }

    @Test fun aLearnedTouchOffsetMovesTheSwipeBackOntoItsKeys() {
        val keys = HashMap<Char, Pt>()
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 25f, "zxcvbnm" to 75f).forEachIndexed { r, (row, off) ->
            row.forEachIndexed { c, ch -> keys[ch] = Pt(off + c * 100f + 50f, r * 100f + 50f) }
        }
        val d = SwipeDecoder(keys, 100f, en)
        // A thumb that lands 0.35 of a key low and right on every letter of "see".
        val path = "see".map { keys[it]!! }.map { Pt(it.x + 35f, it.y + 35f) }
        val off = d.touchOffset(path, "see")!!
        assertEquals(0.35f, off.x, 0.01f); assertEquals(0.35f, off.y, 0.01f)
        assertEquals("see", d.decode(path, max = 6, offset = off).first())
        assertEquals(null, d.touchOffset(path, "é"))
    }

    @Test fun wordListSuggestsCommonWordsFirst() {
        assertEquals("the", en.words.first())
        assertTrue(en.complete("hel").contains("help"))
    }
}

class LiveVoiceTest {
    private fun take(vararg spans: Pair<Int, Boolean>) = spans.flatMap { (frames, loud) -> List(frames) { if (loud) 4000 else 50 } }.toIntArray()

    @Test fun aPartIsReadyOnceAPauseFollowsIt() {
        // 1.5 s talking, 0.9 s quiet, then still talking: only the first part is finished.
        val levels = take(50 to true, 30 to false, 40 to true)
        val ready = Pauses.finishedParts(levels, from = 0)
        assertEquals(1, ready.size)
        assertTrue(ready[0].last < 80)
        // When recording stops, the rest counts too, starting after what was already sent.
        val rest = Pauses.finishedParts(levels, from = ready[0].last + 1, final = true)
        assertEquals(1, rest.size); assertTrue(rest[0].first > ready[0].last)
    }

    @Test fun nothingIsReadyWhileStillTalking() {
        assertTrue(Pauses.finishedParts(take(10 to false, 60 to true), from = 0).isEmpty())
    }

    // raven575 12-01: live text should show in about 2 s, not wait up to 6 s.
    @Test fun aHalfSecondPauseFinishesAPart() {
        val ready = Pauses.finishedParts(take(true to 1_500, false to 600), from = 0)
        assertEquals(1, ready.size)
    }

    @Test fun nonstopTalkIsReadyWithinThreeSeconds() {
        val ready = Pauses.finishedParts(take(true to 4_000), from = 0)
        assertTrue(ready.isNotEmpty() && ready[0].last - ready[0].first + 1 <= 3_000 / Pauses.FRAME_MS)
    }

    // Creative v2.2 (CRTV-0118, 12-04): Compact and More keys rows all line up, with or without Spanish ñ.
    @Test fun compactAndMoreKeysRowsLineUp() {
        for (es in listOf(false, true)) {
            val c = Layouts.compact(NumberStyle.ROW, myRow = emptyList(), spanish = es)
            val side = c.first { r -> r.any { it.rows == 3 } }.last()
            val i = c.indexOfFirst { r -> r.any { it.rows == 3 } }
            for ((n, r) in c.withIndex()) {
                val w = LabLayout.units(r) + if (n in i + 1..i + 2) side.weight else 0f
                assertEquals(12.9, w.toDouble(), 0.01, "compact row $n es=$es")
            }
            assertEquals(KeyKind.ENTER, side.below?.kind)
            for ((n, r) in Layouts.more(NumberStyle.ROW, myRow = emptyList(), spanish = es).withIndex())
                assertEquals(14.9, LabLayout.units(r).toDouble(), 0.01, "more row $n es=$es")
            assertEquals(es, c.flatten().any { it.label == "ñ" })
        }
        assertEquals(LayoutStyle.COMPACT, LayoutStyle.values().first())
    }

    @Test fun splitHalvesAreEvenAndShareTheMiddleKeys() {
        for (es in listOf(false, true)) {
            val (l, r) = Layouts.split(NumberStyle.ROW, spanish = es)
            assertEquals(l.size, r.size)
            for (half in listOf(l, r)) for ((n, row) in half.withIndex())
                assertEquals(6.8, LabLayout.units(row).toDouble(), 0.01, "split row $n es=$es")
            for (mid in listOf("5", "6", "t", "y", "g", "h", "b"))
                assertTrue(l.flatten().any { it.label == mid } && r.flatten().any { it.label == mid }, "$mid on both halves")
        }
        assertEquals(LayoutStyle.COMPACT, LayoutStyle.ARC.keys)
    }
}

class NumberPadsTest {
    @Test fun eachScreenGetsRaven575sPick() {
        assertEquals("small", NumberPads.sizeClass(360, false))
        assertEquals("medium", NumberPads.sizeClass(700, false))
        assertEquals("large", NumberPads.sizeClass(900, false))
        assertEquals("tv", NumberPads.sizeClass(960, true))
        assertEquals(PadKind.NUMBER, NumberPads.defaultFor("small"))
        assertEquals(PadKind.COMBO, NumberPads.defaultFor("medium"))
        assertEquals(PadKind.COMBO, NumberPads.defaultFor("large"))
        assertEquals(PadKind.NUMBER, NumberPads.defaultFor("tv"))
    }

    @Test fun comboNeverOnSmallScreens() {
        assertFalse(PadKind.COMBO in NumberPads.offered("small"))
        assertEquals(PadKind.NUMBER, NumberPads.pick(PadKind.COMBO, "small"))
        assertEquals(PadKind.ARROWS, NumberPads.pick(PadKind.ARROWS, "small"))
        assertEquals(PadKind.COMBO, NumberPads.pick(null, "large"))
    }

    @Test fun padKeysDoTheirJobs() {
        assertEquals(KeyKind.COPY, NumberPads.key("copy", "Copy").kind)
        assertEquals(KeyKind.DELETE_FORWARD, NumberPads.key("del", "⌦").kind)
        assertEquals("-", NumberPads.key("minus", "−").output)
        assertEquals("7", NumberPads.key("d7", "7").output)
        assertEquals("d1", NumberPads.phoneRowSwap("d7"))
    }
}
