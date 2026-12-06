package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LabLayoutTest {
    private val standard = javaClass.getResource("/lab-standard.json")!!.readText()

    @Test fun readsTheLabsOwnStandardLayout() {
        val lab = LabLayout.parse(standard).getOrThrow()
        assertEquals(6, lab.rows.size)
        assertEquals(KeyKind.BACKSPACE, lab.rows[1].last().kind)
        assertEquals(KeyKind.ENTER, lab.rows[3].last().kind)
        assertEquals("q", lab.rows[2][0].output)
        assertEquals(12.9f, lab.widest, 0.05f)
    }

    @Test fun saysWhyBadCodeCantBeUsed() {
        assertTrue(LabLayout.parse("hello").isFailure)
        val noEnter = standard.replace("\"ENTER\"", "\"UNDO\"")
        assertEquals("The layout needs a ⏎ key.", LabLayout.parse(noEnter).exceptionOrNull()?.message)
        val badKind = standard.replace("\"BACKSPACE\"", "\"HACK\"")
        assertTrue(LabLayout.parse(badKind).exceptionOrNull()!!.message!!.contains("doesn't know"))
    }

    @Test fun keepsGapsAndClampsSizes() {
        val t = """{"format":"helper-board-layout","version":1,"name":"t","rows":[{"h":200,"keys":[
            {"l":"a","o":"a","k":"CHAR","w":99,"g":1.5},{"l":"⌫","o":"","k":"BACKSPACE","w":1,"g":0},
            {"l":"⏎","o":"","k":"ENTER","w":1,"g":0},{"l":"space","o":"","k":"SPACE","w":4,"g":0}]}]}"""
        val lab = LabLayout.parse(t).getOrThrow()
        assertEquals(80, lab.heightsDp[0])
        assertEquals(6f, lab.rows[0][0].weight)
        assertEquals(1.5f, lab.rows[0][0].gap)
        assertEquals(" ", Key(" ").output)
    }

    @Test fun readsWhereTheLetterAndHoldMarkSit() {
        assertEquals(KeyFace(), LabLayout.parse(standard).getOrThrow().face)
        val moved = standard.replaceFirst("\"rows\"", "\"face\": {\"lx\": 0.1, \"ly\": 0.9, \"hx\": 0.2, \"hy\": 0.15},\n \"rows\"")
        assertEquals(KeyFace(0.1f, 0.35f, 0.2f, 0.15f), LabLayout.parse(moved).getOrThrow().face)
    }

    @Test fun aMultiKeyCarriesItsOwnItems() {
        val withItems = standard.replace("\"k\": \"MULTI\",", "\"k\": \"MULTI\", \"m\": [\"lol\", \"\", \"🙂\"],")
        val multi = LabLayout.parse(withItems).getOrThrow().rows.flatten().first { it.kind == KeyKind.MULTI }
        assertEquals(listOf("lol", "🙂"), multi.items)
        assertEquals("lol", multi.output)
    }

    @Test fun followsSettingsUnlessTheCodeNamesAStyle() {
        val lab = LabLayout.parse(standard).getOrThrow()
        assertEquals(null, lab.style)
        assertEquals(14, lab.bendDp)
        val arc = LabLayout.parse(standard.replaceFirst("{", "{\"style\":\"arc\",\"bend\":99,")).getOrThrow()
        assertEquals(LayoutStyle.ARC, arc.style)
        assertEquals(40, arc.bendDp)
        assertEquals(LayoutStyle.COMPACT, LabLayout.parse(standard.replaceFirst("{", "{\"style\":\"plain\",")).getOrThrow().style)
        assertTrue(LabLayout.parse(standard.replaceFirst("{", "{\"style\":\"wobbly\",")).isFailure)
    }

    @Test fun splitCutsEachRowNearTheMiddleOrWhereTold() {
        val t = """{"format":"helper-board-layout","version":1,"style":"split","tilt":5,"rows":[
            {"keys":[{"l":"q","o":"q","k":"CHAR"},{"l":"w","o":"w","k":"CHAR"},{"l":"e","o":"e","k":"CHAR","b":true},
              {"l":"r","o":"r","k":"CHAR"},{"l":"t","o":"t","k":"CHAR"}]},
            {"c":1,"keys":[{"l":"⌫","k":"BACKSPACE"},{"l":"⏎","k":"ENTER","g":1},{"l":"space","k":"SPACE","w":3}]}]}"""
        val lab = LabLayout.parse(t).getOrThrow()
        assertEquals(LayoutStyle.SPLIT, lab.style)
        assertEquals(5f, lab.tiltDeg)
        val (l, r) = lab.halves()
        assertEquals(listOf("q", "w", "e"), l[0].map { it.label })
        assertEquals(listOf("e", "r", "t"), r[0].map { it.label })
        assertEquals(listOf("⌫"), l[1].map { it.label })
        assertEquals(listOf("⏎", "space"), r[1].map { it.label })
        assertEquals(0f, r[1][0].gap)
    }

    @Test fun keysCanTurnAndStandTwoRowsTall() {
        val t = """{"format":"helper-board-layout","version":1,"rows":[
            {"keys":[{"l":"a","o":"a","k":"CHAR"},{"l":"⏎","k":"ENTER","w":1.5,"s":2,"t":-10},{"l":"b","o":"b","k":"CHAR","t":99}]},
            {"keys":[{"l":"c","o":"c","k":"CHAR"},{"l":"d","o":"d","k":"CHAR"},{"l":"⌫","k":"BACKSPACE"},{"l":"space","k":"SPACE","w":3}]}]}"""
        val lab = LabLayout.parse(t).getOrThrow()
        assertEquals(2, lab.rows[0][1].rows)
        assertEquals(-10f, lab.rows[0][1].turn)
        assertEquals(45f, lab.rows[0][2].turn)
        val placed = LabLayout.place(lab.rows)
        // Row 2 makes room for the tall ⏎ at 1..2.5 letters: c, then the hole, then d ⌫ space.
        assertEquals(listOf("c", null, "d", "⌫", "space"), placed[1].map { it.key?.label })
        assertEquals(0 to 1, placed[1][1].owner)
        assertEquals(0 to 1, placed[0][1].owner)
        assertEquals(1.5f, placed[1][1].weight)
        assertEquals(7.5f, lab.widest, 0.01f)
    }
}
