package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DictationListsTest {
    @Test fun spokenNumbersMakeANumberedList() {
        assertEquals("Today:\n1. Go to the store\n2. Walk the dog",
            DictationLists.format("Today number one go to the store number two walk the dog"))
        assertEquals("1. Milk\n2. Bread", DictationLists.format("Number 1, milk. Number 2, bread."))
        assertEquals("1. Milk\n2. Bread", DictationLists.format("1. milk 2. bread"))
    }

    @Test fun bulletsMakeABulletList() =
        assertEquals("Packing:\n• Socks\n• Charger",
            DictationLists.format("Packing bullet socks next bullet charger"))

    // raven575's own example, 12-09.
    @Test fun aCountedLeadInBecomesAList() =
        assertEquals("What if I had three things that I needed to do today?\n1. I need to go to the store\n" +
            "2. I need to take the dog to the park\n3. I need to pick up groceries\nThose are the three things.",
            DictationLists.format("What if I had three things that I needed to do today? I need to go to the store, " +
                "I need to take the dog to the park, and I need to pick up groceries. Those are the three things."))

    @Test fun ordinarySentencesStayAsTheyAre() {
        for (t in listOf("I'm number one at this.", "We have two things to do. Eat and sleep and rest.",
                "Call me at 5. Then 7.", "The bullet train was fast.", "Number two then number one."))
            assertEquals(t, DictationLists.format(t))
    }
}

class QuoteHoldTest {
    // raven575 12-09: « » next to the straight ", in reading order on both halves of the keyboard.
    @Test fun anglesSitNextToTheStraightQuote() =
        assertEquals(listOf("\"", "«", "»"), Alternates.forKey("'").take(3))

    @Test fun rightHalfListsKeepPairsInReadingOrder() {
        val shown = Alternates.mirrorPairs(Alternates.forKey("'")).take(4).reversed()   // right half draws right to left
        assertEquals(listOf("`", "«", "»", "\""), shown)
    }
}
