package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeLayoutTest {
    private val l = HomeLayout(listOf("a/A", "b/B", "c/C"))

    @Test fun addAppendsOnce() {
        assertEquals(listOf("a/A", "b/B", "c/C", "d/D"), l.add("d/D").keys)
        assertEquals(l, l.add("b/B"))
        assertEquals(l, l.add(" "))
    }
    @Test fun addRefusesWhenFull() {
        val full = HomeLayout((1..HomeLayout.MAX).map { "p$it/A" })
        assertEquals(full, full.add("new/A"))
    }
    @Test fun removeDrops() = assertEquals(listOf("a/A", "c/C"), l.remove("b/B").keys)
    @Test fun moveEarlierAndLater() {
        assertEquals(listOf("b/B", "a/A", "c/C"), l.move("b/B", -1).keys)
        assertEquals(listOf("a/A", "c/C", "b/B"), l.move("b/B", 1).keys)
    }
    @Test fun moveStaysAtEnds() {
        assertEquals(l, l.move("a/A", -1))
        assertEquals(l, l.move("c/C", 5))
        assertEquals(l, l.move("zz/Z", 1))
    }
    @Test fun pruneDropsUninstalled() = assertEquals(listOf("a/A", "c/C"), l.prune(setOf("a/A", "c/C", "x/X")).keys)
    @Test fun encodeDecodeRoundTrip() = assertEquals(l, HomeLayout.decode(l.encode()))
    @Test fun decodeIsForgiving() {
        assertTrue(HomeLayout.decode(null).keys.isEmpty())
        assertEquals(listOf("a/A", "b/B"), HomeLayout.decode("a/A||b/B| a/A ").keys)
    }
}
