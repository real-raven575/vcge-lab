package com.herdofhelpers.helperboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WingsTest {
    private fun units(r: List<Key>) = r.sumOf { (it.weight + it.gap).toDouble() }

    @Test fun lettersThenBottomRowWithBothWings() {
        val rows = Layouts.wings(myRow = emptyList())
        assertEquals(4, rows.size)
        assertTrue(rows.last().any { it.kind == KeyKind.WING_NUM } && rows.last().any { it.kind == KeyKind.WING_NAV })
        val letters = rows.dropLast(1).flatten().filter { it.kind == KeyKind.CHAR }.joinToString("") { it.label }
        assertTrue("qwertyuiopasdfghjklzxcvbnm".all { it in letters })
        assertEquals(10.0, units(rows.last()), 0.01)
        assertEquals(LayoutStyle.WINGS, LayoutStyle.WINGS.keys)
    }

    @Test fun padAndNavRowsAreEvenlyWide() {
        Layouts.wingPad().forEach { assertEquals(4.0, units(it), 0.01) }
        Layouts.wingNav().forEach { assertEquals(5.0, units(it), 0.01) }
        assertTrue(Layouts.wingPad().flatten().map { it.label }.containsAll(listOf("0", "1", "9", "+", "=")))
    }
}
