package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutEditTest {
    private fun k(c: String, w: Float = 1f, locked: Boolean = false, gap: Float = 0f) = Key(c, c, w, gap = gap, locked = locked)
    // A layout needs ⌫ ⏎ space only when read from a file; the editor works on any rows.
    private fun lay(vararg rows: List<Key>) = LabLayout("t", rows.toList(), rows.map { 48 })
    private fun labels(l: LabLayout, r: Int) = l.rows[r].joinToString("") { it.label }

    @Test fun everyBuiltInDesignWritesAndReadsBackTheSame() {
        val dir = java.io.File("../app/src/main/assets/designs")
        for (f in dir.listFiles { x -> x.name.endsWith(".hblayout.json") }!!) {
            val a = LabLayout.parse(f.readText()).getOrThrow()
            val b = LabLayout.parse(LayoutEdit.toJson(a)).getOrThrow()
            assertEquals(a, b, f.name)
        }
    }

    @Test fun lockAndOddTextSurviveTheFile() {
        val wings = LabLayout.parse(java.io.File("../app/src/main/assets/designs/arc-wings-v1.hblayout.json").readText()).getOrThrow()
        val locked = LayoutEdit.toggleLock(wings, 0, 1).copy(name = "My \"best\" \\ one")
        val back = LabLayout.parse(LayoutEdit.toJson(locked)).getOrThrow()
        assertTrue(back.rows[0][1].locked)
        assertEquals("My \"best\" \\ one", back.name)
    }

    @Test fun moveWithinARowAndAcrossRows() {
        val l = lay(listOf(k("a"), k("b"), k("c"), k("d")), listOf(k("x"), k("y")))
        assertEquals("bcad", labels(LayoutEdit.move(l, 0, 0, 0, 3), 0))
        assertEquals("dabc", labels(LayoutEdit.move(l, 0, 3, 0, 0), 0))
        val across = LayoutEdit.move(l, 0, 1, 1, 1)
        assertEquals("acd", labels(across, 0)); assertEquals("xby", labels(across, 1))
        // Dropping a key on its own place changes nothing.
        assertEquals(l, LayoutEdit.move(l, 0, 1, 0, 2))
    }

    @Test fun lockedKeysDoNotMoveOrChange() {
        val l = lay(listOf(k("a"), k("b", locked = true), k("c")), listOf(k("x")))
        assertEquals(l, LayoutEdit.move(l, 0, 1, 0, 0))
        assertEquals(l, LayoutEdit.editKey(l, 0, 1) { it.copy(weight = 3f) })
        assertEquals(1f, LayoutEdit.editRow(l, 0) { it.copy(weight = 2f) }.rows[0][1].weight)
        // The last key of a row stays, so no row is left empty.
        assertEquals(l, LayoutEdit.move(l, 1, 0, 0, 0))
    }

    @Test fun lockedKeyKeepsItsPlaceWhenAKeyComesIn() {
        val l = lay(listOf(k("a"), k("b"), k("L", locked = true), k("c")), listOf(k("x"), k("y")))
        val start = LayoutEdit.boxes(l).first { it.row == 0 && it.index == 2 }.x
        val m = LayoutEdit.move(l, 1, 0, 0, 0)
        assertEquals("xabLc", labels(m, 0))
        val after = LayoutEdit.boxes(m).first { it.row == 0 && it.index == 3 }.x
        assertEquals(start, after, 0.02f)
        // The room came from the keys before it.
        assertTrue(m.rows[0].take(3).all { it.weight < 1f })
    }

    @Test fun lockedKeyKeepsItsPlaceWhenAKeyLeaves() {
        val l = lay(listOf(k("a"), k("b"), k("L", locked = true)), listOf(k("x")))
        val m = LayoutEdit.move(l, 0, 0, 1, 1)
        assertEquals("bL", labels(m, 0))
        assertEquals(1f, m.rows[0][1].gap, 0.001f)
        assertEquals(2f, LayoutEdit.boxes(m).first { it.row == 0 && it.index == 1 }.x, 0.001f)
    }

    @Test fun hitFindsKeysAndDropFindsThePlace() {
        val l = lay(listOf(k("a"), k("b", 2f), k("c")), listOf(k("x"), k("y")))
        assertEquals(1, LayoutEdit.hit(l, 2.5f, 10f)?.index)
        assertEquals(1, LayoutEdit.hit(l, 1.2f, 60f)?.index)
        assertEquals(1, LayoutEdit.rowAt(l, 50f))
        assertEquals(0, LayoutEdit.dropIndex(l, 0, 0.2f))
        assertEquals(2, LayoutEdit.dropIndex(l, 0, 2.5f))
        assertEquals(3, LayoutEdit.dropIndex(l, 0, 9f))
    }

    @Test fun lKeyCutIsNotPartOfTheKey() {
        val enter = Key("⏎", "⏎", 2f, KeyKind.ENTER, tall = 2f, notchAt = "bl", notchW = 1f)
        val l = lay(listOf(k("a"), enter), listOf(k("x"), k("y")))
        val b = LayoutEdit.boxes(l).first { it.row == 0 && it.index == 1 }
        assertEquals(96f, b.h)
        assertNotNull(LayoutEdit.notch(l, b))
        assertEquals(1, LayoutEdit.hit(l, 2.5f, 70f)?.index)      // the foot
        assertEquals(1 to 1, LayoutEdit.hit(l, 1.5f, 70f)?.let { it.row to it.index })   // y, under the cut
        assertNull(LayoutEdit.notch(l, LayoutEdit.boxes(l).first()))
    }

    @Test fun rowHeightAndSizesStayInRange() {
        val l = lay(listOf(k("a")), listOf(k("x")))
        assertEquals(80, LayoutEdit.rowHeight(l, 0, 200).heightsDp[0])
        assertEquals(0.5f, LayoutEdit.editKey(l, 0, 0) { it.copy(weight = 0.1f) }.rows[0][0].weight)
    }

    @Test fun addAndRemoveKeys() {
        val sp = Key("space", " ", 4f, KeyKind.SPACE)
        val l = lay(listOf(k("a"), k("b", locked = true), k("c")), listOf(sp, Key("⌫", kind = KeyKind.BACKSPACE), Key("⏎", kind = KeyKind.ENTER)))
        val added = assertNotNull(LayoutEdit.addKey(l, 0, 1, k("x")))
        assertEquals("axbc", labels(added, 0))
        // The locked b stays where it was (starts at 1): the keys before it shrink to make room.
        assertEquals(1f, added.rows[0].take(2).sumOf { (it.gap + it.weight).toDouble() }.toFloat() + added.rows[0][2].gap, 0.01f)
        assertEquals("ac", labels(assertNotNull(LayoutEdit.removeKey(l, 0, 1).first ?: LayoutEdit.removeKey(LayoutEdit.toggleLock(l, 0, 1), 0, 1).first), 0))
        assertNull(LayoutEdit.removeKey(l, 0, 1).first, "locked keys can't go")
        assertNull(LayoutEdit.removeKey(l, 1, 0).first, "the only space bar can't go")
        assertEquals("ab", labels(assertNotNull(LayoutEdit.removeKey(l, 0, 2).first), 0))
    }

    @Test fun letterKeyKeepsItsOwnHoldList() {
        val sp = Key("space", " ", 4f, KeyKind.SPACE)
        val l = lay(listOf(k("e").copy(items = listOf("3", "é", "E"))), listOf(sp, Key("⌫", kind = KeyKind.BACKSPACE), Key("⏎", kind = KeyKind.ENTER)))
        val back = LabLayout.parse(LayoutEdit.toJson(l)).getOrThrow()
        assertEquals(listOf("3", "é", "E"), back.rows[0][0].items)
        assertEquals("e", back.rows[0][0].output, "a tap still types the letter")
    }
}
