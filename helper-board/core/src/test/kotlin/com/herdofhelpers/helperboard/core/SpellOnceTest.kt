package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpellOnceTest {
    // Made-up names only.
    private val s = SpellOnce(SpellOnce.parse("Alex = Aleks\nKasha = Kajsa\nnot a pair"))

    @Test fun parsesLines() = assertEquals(listOf("Alex" to "Aleks", "Kasha" to "Kajsa"), SpellOnce.parse("Alex = Aleks\nKasha = Kajsa\nnot a pair"))

    @Test fun sureMatchIsSpelledTheTaughtWay() {
        val r = s.apply("email alex about the bill")
        assertEquals("email Aleks about the bill", r.text)
        assertEquals(listOf("alex" to "Aleks"), r.changed)
        assertEquals("send it to Kajsa", s.apply("send it to Kasha").text)
        assertEquals("ask Aleks", s.apply("ask Alecks").text)            // sounds the same
    }

    @Test fun nearMatchAsksInsteadOfChanging() {
        assertEquals("call Kajsa later", s.apply("call Kosha later").text)   // same sounds, other vowels: fixed
        val r = s.apply("call Kaja later")                               // one sound apart: asks
        assertEquals("call Kaja later", r.text)
        assertTrue(r.changed.isEmpty())
        assertEquals(listOf("Kaja" to "Kajsa"), r.askAbout)
    }

    @Test fun everydayWordsAreLeftAlone() {
        val r = s.apply("the cat sat on a mat and we laughed")
        assertEquals("the cat sat on a mat and we laughed", r.text)
        assertTrue(r.changed.isEmpty() && r.askAbout.isEmpty(), r.toString())
    }

    @Test fun commaListsAndLearning() {
        assertEquals(listOf("Alex" to "Aleks", "Alix" to "Aleks"), SpellOnce.parse("Alex, Alix = Aleks"))
        assertEquals("Alex, Kaja = Aleks", SpellOnce.learn("Alex = Aleks", "Kaja", "Aleks"))
        assertEquals("Alex = Aleks", SpellOnce.learn("Alex = Aleks", "alex", "Aleks"))   // already there
    }

    @Test fun soundKeysAgree() {
        assertEquals(SpellOnce.soundKey("Alex"), SpellOnce.soundKey("Aleks"))
        assertTrue(SpellOnce.oneApart("ABC", "ABD") && SpellOnce.oneApart("AB", "ABC") && !SpellOnce.oneApart("AB", "ABCD"))
    }

    // raven575 12-01: teaching should be easy: a form with Add and 🗑, and a Teach chip after dictation.
    @Test fun formAddReplacesAndDeletes() {
        var list = SpellOnce.teach("", "Alex", "Aleks")
        list = SpellOnce.teach(list, "Alix", "Aleks")
        assertEquals("Alex, Alix = Aleks", list)
        list = SpellOnce.teach(list, "alex", "Alecks")
        assertEquals(listOf("Alix" to "Aleks", "alex" to "Alecks"), SpellOnce.parse(list))
        assertEquals(listOf("alex" to "Alecks"), SpellOnce.parse(SpellOnce.forget(list, "Alix")))
        assertEquals(list, SpellOnce.teach(list, "  ", "x"))
    }

    // raven575 12-09: a taught name kept being offered on everyday words. Words from the keyboard's word list are
    // changed only when they are the taught word itself, and never asked about.
    @Test fun commonWordsNeverGetASoundMatch() {
        val common = setOf("case", "comes", "cars", "coming", "up")
        val r = s.apply("in case it comes up", common::contains)
        assertEquals("in case it comes up", r.text)
        assertTrue(r.changed.isEmpty() && r.askAbout.isEmpty(), r.toString())
        assertEquals("send it to Kajsa", s.apply("send it to Kasha", common::contains).text)
        assertEquals(listOf("Kaja" to "Kajsa"), s.apply("call Kaja", common::contains).askAbout)
    }
}
