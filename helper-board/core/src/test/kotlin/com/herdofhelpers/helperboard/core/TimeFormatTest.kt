package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TimeFormatTest {
    private val s = "Tomorrow at 11.30 a.m. Then lunch."

    @Test fun twelveHourStyles() {
        assertEquals("Tomorrow at 11:30 AM. Then lunch.", TimeFormat.apply(s, TimeStyle()))
        assertEquals("Tomorrow at 11:30 a.m. Then lunch.", TimeFormat.apply(s, TimeStyle(ampm = "a.m.")))
        assertEquals("Tomorrow at 11:30am. Then lunch.", TimeFormat.apply(s, TimeStyle(ampm = "am", ampmSpace = false)))
        assertEquals("Meet at 09.05 PM.", TimeFormat.apply("Meet at 9:05 p.m.", TimeStyle(sep = ".", lead = true)))
    }

    @Test fun twentyFourAndMilitary() {
        assertEquals("Tomorrow at 11:30. Then lunch.", TimeFormat.apply(s, TimeStyle(clock = 24)))
        assertEquals("Call at 21:05 today", TimeFormat.apply("Call at 9:05 pm today", TimeStyle(clock = 24)))
        assertEquals("Call at 2105 today", TimeFormat.apply("Call at 9:05 pm today", TimeStyle(clock = 0)))
        assertEquals("Up at 0000.", TimeFormat.apply("Up at 12 a.m.", TimeStyle(clock = 0)))
        assertEquals("Open 7 AM to 5 PM.", TimeFormat.apply("Open 7 a.m. to 5 p.m.", TimeStyle()))
    }

    @Test fun leavesNumbersAlone() {
        assertEquals("It costs 3.50 now and 5 a day", TimeFormat.apply("It costs 3.50 now and 5 a day", TimeStyle(clock = 24)))
        assertEquals("version 1.2.3", TimeFormat.apply("version 1.2.3", TimeStyle(dateOrder = "YMD")))
    }

    @Test fun dates() {
        assertEquals("on 2026-12-17", TimeFormat.apply("on 12/17/2026", TimeStyle(dateOrder = "YMD", dateSep = "-")))
        assertEquals("on 17.12.2026", TimeFormat.apply("on 12/17/2026", TimeStyle(dateOrder = "DMY", dateSep = ".")))
        assertEquals("on 12/17/2026", TimeFormat.apply("on 12/17/2026", TimeStyle()))
    }

    @Test fun roundTrip() {
        val st = TimeStyle(".", true, 24, "a.m.", false, "DMY", "-")
        assertEquals(st, TimeStyle.decode(st.encode()))
    }
}

class VoiceContextTest {
    @Test fun boxDecidesCapital() {
        assertEquals("Then we left.", DictationJoin.clean("then we left.", "We ate. "))
        assertEquals("then we left.", DictationJoin.clean("Then we left.", "We ate and "))
        assertEquals("Hello there", DictationJoin.clean("hello there", ""))
    }
}

class BuiltInDesignsTest {
    @Test fun everyBuiltInDesignLoads() {
        val dir = java.io.File("../app/src/main/assets/designs")
        val files = dir.listFiles { f -> f.name.endsWith(".hblayout.json") }!!.toList()
        assertEquals(true, files.size >= 3)
        for (f in files) {
            val lab = LabLayout.parse(f.readText()).getOrThrow()
            assertEquals(true, lab.rows.isNotEmpty(), f.name)
        }
        val wings = LabLayout.parse(java.io.File(dir, "arc-wings-v1.hblayout.json").readText()).getOrThrow()
        assertEquals(listOf(50, 50, 50, 48), wings.heightsDp)
        assertEquals(true, wings.rows.flatten().any { it.kind == KeyKind.WING_NUM })
        assertEquals(false, wings.rows.flatten().any { it.kind == KeyKind.MIC })
    }
}
