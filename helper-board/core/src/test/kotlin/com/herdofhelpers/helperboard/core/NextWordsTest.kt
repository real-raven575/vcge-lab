package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NextWordsTest {
    @Test fun guessesBeforeTypingThenNarrowsByLetters() {
        val n = NextWords()
        assertEquals(listOf("am", "think", "have"), n.guess("I"))
        assertEquals(listOf("think"), n.guess("I", "th", max = 3))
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

    @Test fun readsTheWordBeforeTheCursor() {
        assertEquals("going" to "", NextWords.context("I'm going "))
        assertEquals("to" to "th", NextWords.context("I want to th"))
        assertEquals("" to "", NextWords.context("Done. "))
        assertEquals("" to "We", NextWords.context("Done. We"))
    }
}
