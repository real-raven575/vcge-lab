package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChangeLogTest {
    @Test fun sameValueIsNotRecorded() = assertNull(ChangeLog().record(1, "mode", "Style", "EASY", "EASY"))

    @Test fun undoAddsALineAndSwapsValues() {
        val log = ChangeLog()
        val c = log.record(1, "columns", "Apps across", "4", "5")!!
        val u = log.undo(c.id, 2)!!
        assertEquals("4", u.after)
        assertEquals("5", u.before)
        assertEquals(c.id, u.undoOf)
        assertEquals(2, log.entries.size) // nothing deleted
    }

    @Test fun cannotUndoTwice() {
        val log = ChangeLog()
        val c = log.record(1, "mode", "Style", "FULL", "EASY")!!
        log.undo(c.id, 2)
        assertFalse(log.canUndo(c.id))
        assertNull(log.undo(c.id, 3))
    }

    @Test fun anUndoCanItselfBeUndone() {
        val log = ChangeLog()
        val c = log.record(1, "mode", "Style", "FULL", "EASY")!!
        val u = log.undo(c.id, 2)!!
        assertTrue(log.canUndo(u.id))
        assertEquals("EASY", log.undo(u.id, 3)!!.after)
    }

    @Test fun recentIsNewestFirst() {
        val log = ChangeLog()
        log.record(1, "a", "A", "1", "2"); log.record(2, "b", "B", "1", "2")
        assertEquals(listOf("b", "a"), log.recent(5).map { it.key })
    }

    @Test fun keepsOnlyTheNewestMax() {
        val log = ChangeLog()
        repeat(ChangeLog.MAX + 5) { log.record(it.toLong(), "k", "K", "$it", "${it + 1}") }
        assertEquals(ChangeLog.MAX, log.entries.size)
        assertEquals((ChangeLog.MAX + 5).toLong(), log.entries.last().id)
    }

    @Test fun encodeDecodeRoundTripsTabsAndNewlines() {
        val log = ChangeLog()
        val c = log.record(7, "easy", "Easy\tbuttons\nlist", "PHONE,MESSAGES", "PHONE")!!
        log.undo(c.id, 8)
        val back = ChangeLog.decode(log.encode())
        assertEquals(log.entries, back.entries)
    }

    @Test fun badLinesAreSkipped() {
        assertEquals(0, ChangeLog.decode("junk\nmore junk").entries.size)
        assertEquals(0, ChangeLog.decode(null).entries.size)
    }
}
