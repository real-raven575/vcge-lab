package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class TesterLogTest {
    private val t = 1_797_295_212_000L // 2026-12-15 00:40:12 UTC

    @Test fun lineHasUtcStampKindAndText() {
        assertEquals("2026-12-15 00:40:12Z | tap | Easy button Camera: opened", TesterLog.line(t, "tap", "Easy button Camera: opened"))
    }

    @Test fun cleanKeepsOneLineAndNoColumnMarks() {
        assertEquals("a b c d", TesterLog.clean("a\nb | c\t\r\nd"))
        assertFalse(TesterLog.line(t, "x", "one\ntwo").contains('\n'))
    }

    @Test fun cleanCutsLongText() {
        val c = TesterLog.clean("x".repeat(1000))
        assertEquals(TesterLog.MAX_TEXT, c.length)
        assertTrue(c.endsWith("…"))
    }

    @Test fun emptyKindBecomesNote() {
        assertTrue(TesterLog.line(t, " ", "hi").contains("| note | hi"))
    }

    @Test fun appendKeepsNewest() {
        var l = emptyList<String>()
        repeat(5) { l = TesterLog.append(l, "L$it", keep = 3) }
        assertEquals(listOf("L2", "L3", "L4"), l)
    }

    @Test fun fileNameSortsByUtcTime() {
        assertEquals("helper-launcher-log-20261215-0040Z.txt", TesterLog.fileName(t))
    }

    @Test fun reportHasHeaderProblemsAndDiary() {
        val r = TesterLog.report(t, "0.1 (12)", "14", "maker model", true, listOf("Crashed at ..."), listOf("line 1", "line 2"))
        assertTrue(r.startsWith("Helper Launcher tester log\n"))
        assertTrue(r.contains("Internet permission: none (cannot go online)"))
        assertTrue(r.contains("== Crashes and freezes (1) ==\nCrashed at ...\n-----"))
        assertTrue(r.contains("== What happened (2 lines, oldest first) ==\nline 1\nline 2\n"))
    }

    @Test fun reportSaysNoneWhenEmpty() {
        val r = TesterLog.report(t, "b", "a", "d", false, emptyList(), emptyList())
        assertTrue(r.contains("Internet permission: PRESENT"))
        assertTrue(r.contains("None.") && r.contains("Nothing yet."))
    }
}
