package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeClockAndColumnsTest {
    @Test fun greetings() {
        assertEquals("Good morning", HomeClock.greeting(5))
        assertEquals("Good afternoon", HomeClock.greeting(12))
        assertEquals("Good evening", HomeClock.greeting(21))
        assertEquals("Good night", HomeClock.greeting(23))
        assertEquals("Good night", HomeClock.greeting(0))
    }
    @Test fun columnsStayInRange() {
        assertEquals(HomeColumns.MIN, HomeColumns.step(HomeColumns.MIN, -1))
        assertEquals(HomeColumns.MAX, HomeColumns.step(HomeColumns.MAX, 1))
        assertEquals(5, HomeColumns.step(4, 1))
        assertEquals(HomeColumns.MAX, HomeColumns.clamp(99))
    }
}
