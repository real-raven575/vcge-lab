package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DictationJoinTest {
    @Test fun dropsWhisperLoops() {
        val x = "we finish the icons and then please make a list of every picture you drew"
        assertEquals("okay after $x so we can sort them", DictationJoin.dropLoops("okay after $x the $x so we can sort them"))
        assertEquals("okay after $x so", DictationJoin.dropLoops("okay after $x $x so"))
        assertEquals("let's do let's do more", DictationJoin.dropLoops("let's do let's do more"))
        assertEquals("one two three four five six seven", DictationJoin.dropLoops("one two three four five six seven"))
    }

    @Test fun rebuildsRaven575sExample() {
        // The parts as the recognizer sent them, one per pause.
        val parts = listOf("Also I put the", "The What's that gift", "Coupon", "Whatever the free",
            "That we made", "I put those in the corn box", "Uh one after another")
        var text = ""
        for (p in parts) { val c = DictationJoin.clean(p, text); if (c.isNotEmpty()) text = if (text.isEmpty()) c else "$text $c" }
        assertEquals("Also I put the what's that gift coupon whatever the free that we made I put those in the corn box one after another", text)
    }

    @Test fun keepsCapitalAfterSentenceEndAndForNames() {
        assertEquals("Then we go", DictationJoin.clean("Then we go", "That's done."))
        assertEquals("NASA called", DictationJoin.clean("NASA called", "and then"))
        assertEquals("I'm here", DictationJoin.clean("I'm here", "so"))
        assertEquals("Hello", DictationJoin.clean("Hello", ""))
    }

    @Test fun fillersCanStay() {
        assertEquals("uh okay", DictationJoin.clean("Uh okay", "well", dropFillers = false))
        assertEquals("", DictationJoin.clean("Um", "well"))
    }
}

class DictationSeamTest {
    @Test fun shortPausesDoNotEndSentences() {
        // raven575's 11:04 take, as the engine gave it part by part.
        val parts = listOf("We are going to have time." to 0L, "From." to 600L, "About 6 p.m." to 500L, "Until." to 700L,
            "8 to 8, 15 p.m." to 600L, "Tonight." to 500L, "Get as many important." to 800L, "Server things done as we possibly can." to 600L)
        kotlin.test.assertEquals("We are going to have time from about 6 p.m. until 8 to 8:15 p.m. tonight get as many important server things done as we possibly can.",
            DictationJoin.joinParts(parts))
    }

    @Test fun questionMarksAtPausesAreHeldToo() {
        val parts = listOf("Please check with." to 0L, "Team history to?" to 500L, "If we've already?" to 500L, "Had a full?" to 500L, "Backup of the photos." to 500L)
        kotlin.test.assertEquals("Please check with team history to if we've already had a full backup of the photos.", DictationJoin.joinParts(parts))
    }

    @Test fun longPauseKeepsTheSentenceEnd() {
        kotlin.test.assertEquals("I love that. Yes, thank you.", DictationJoin.joinParts(listOf("I love that." to 0L, "Yes, thank you." to 1500L)))
    }

    @Test fun holdEndKeepsAbbreviationsAndBangs() {
        kotlin.test.assertEquals("at 6 p.m." to null, DictationJoin.holdEnd("at 6 p.m."))
        kotlin.test.assertEquals("wow!" to null, DictationJoin.holdEnd("wow!"))
        kotlin.test.assertEquals("ready" to '?', DictationJoin.holdEnd("ready?"))
    }

    @Test fun spokenTimesGetAColon() {
        kotlin.test.assertEquals("until 8:15 p.m. tonight", DictationJoin.times("until 8, 15 p.m. tonight"))
        kotlin.test.assertEquals("at 10:30 am", DictationJoin.times("at 10 30 am"))
        kotlin.test.assertEquals("8, 150 people", DictationJoin.times("8, 150 people"))
    }
}
