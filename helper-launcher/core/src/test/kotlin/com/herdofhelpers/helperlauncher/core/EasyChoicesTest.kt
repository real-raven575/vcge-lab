package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals

class EasyChoicesTest {
    @Test fun nothingSavedMeansDefault() = assertEquals(EasyChoices.DEFAULT, EasyChoices.decode(null))
    @Test fun emptySavedMeansEmpty() = assertEquals(emptyList(), EasyChoices.decode(""))
    @Test fun roundTrip() {
        val c = listOf(EasyChoice.EMAIL, EasyChoice.PHONE, EasyChoice.CALENDAR)
        assertEquals(c, EasyChoices.decode(EasyChoices.encode(c)))
    }
    @Test fun unknownNamesSkipped() = assertEquals(listOf(EasyChoice.PHONE), EasyChoices.decode("PHONE,SUDOKU_FROM_THE_FUTURE,PHONE"))
    @Test fun toggleOnAndOff() {
        val on = EasyChoices.toggle(listOf(EasyChoice.PHONE), EasyChoice.EMAIL)
        assertEquals(listOf(EasyChoice.PHONE, EasyChoice.EMAIL), on)
        assertEquals(listOf(EasyChoice.EMAIL), EasyChoices.toggle(on, EasyChoice.PHONE))
    }
    @Test fun toggleStopsAtMax() {
        val full = EasyChoice.entries.take(EasyChoices.MAX)
        assertEquals(full, EasyChoices.toggle(full, EasyChoice.entries.last()))
    }
    @Test fun columns() {
        assertEquals(1, EasyChoices.columns(2))
        assertEquals(2, EasyChoices.columns(3))
    }
    @Test fun everyChoiceHasEmojiAndTitle() = EasyChoice.entries.forEach {
        assertEquals(true, it.emoji.isNotBlank() && it.title.isNotBlank())
    }
}
