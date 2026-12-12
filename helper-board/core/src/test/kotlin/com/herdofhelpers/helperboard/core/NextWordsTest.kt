package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NextWordsTest {
    @Test fun guessesBeforeTypingThenNarrowsByLetters() {
        val n = NextWords()
        assertEquals(listOf("am", "think", "have"), n.guess("I"))
        // Known pairs lead; sentence-shape guesses (12-12) may follow, all still starting with the letters typed.
        val th = n.guess("I", "th", max = 3)
        assertEquals("think", th.first())
        assertTrue(th.all { it.startsWith("th") })
        assertEquals("I", n.guess("").first().let { if (it == "i") "I" else it })
    }

    @Test fun yourOwnWordsComeFirstAndSurviveSaving() {
        val n = NextWords()
        repeat(3) { n.learn("feed", "the") }; n.learn("feed", "Max")
        val back = NextWords(n.serialize())
        assertEquals(listOf("the", "max"), back.guess("feed", max = 2))
        assertTrue(back.guess("feed", "m").first() == "max")
    }

    @Test fun fallsBackToCommonWords() =
        assertEquals(listOf("silo", "silos"), NextWords().guess("grain", "si", fallback = listOf("silo", "silos")))

    @Test fun guessesFromSentenceShapeWhenNoPairIsKnown() {
        val n = NextWords()
        assertEquals("are", n.guess("they").first())
        assertEquals("the", n.guess("from").first())
        assertTrue(n.guess("their").contains("best"))
        assertEquals(3, n.guess("zebra").size)
    }

    @Test fun readsTheWordBeforeTheCursor() {
        assertEquals("going" to "", NextWords.context("I'm going "))
        assertEquals("to" to "th", NextWords.context("I want to th"))
        assertEquals("" to "", NextWords.context("Done. "))
        assertEquals("" to "We", NextWords.context("Done. We"))
    }
}

class PastePreviewTest {
    @Test fun showsOnlyTheFirstFewWords() {
        assertEquals("“Hello there”", PastePreview.of("Hello   there"))
        assertEquals("“Meet at the shop…”", PastePreview.of("Meet at the shop on Fifth at noon"))
        assertTrue(PastePreview.of("x".repeat(40)).length <= 21)
    }
}

class PasteTagTest {
    @Test fun shrinksAndTags() {
        assertEquals("“Meet at the…”", PastePreview.words("Meet at the shop on Fifth"))
        assertEquals(" · 3 lines", PastePreview.tag("a\nb\nc"))
        assertEquals(" · number", PastePreview.tag("555 0100"))
        assertEquals(" · all", PastePreview.tag("hello there"))
    }
}
