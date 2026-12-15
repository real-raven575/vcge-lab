package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals

class IconThemeTest {
    @Test fun defaultIsTheCrayonMix() = assertEquals(IconTheme.COMBO, IconTheme.DEFAULT)

    @Test fun decodeFallsBackToDefault() {
        assertEquals(IconTheme.COMBO, IconTheme.decode(null))
        assertEquals(IconTheme.COMBO, IconTheme.decode("gone"))
        assertEquals(IconTheme.PLAIN_COLOUR, IconTheme.decode("plaincolour"))
    }

    @Test fun artNamesMatchThePack() {
        assertEquals("people", IconTheme.art(EasyChoice.CONTACTS))
        assertEquals("alarm", IconTheme.art(EasyChoice.CLOCK))
        assertEquals("settings", IconTheme.art(EasyChoice.SETTINGS))
        assertEquals("ic_easy_keycap_phone", IconTheme.drawableName(IconTheme.KEYCAP, EasyChoice.PHONE))
    }

    /** Every theme x every button has a drawable in the app (catches a missing or misnamed art file). */
    @Test fun everyButtonHasArtInEveryTheme() {
        val res = java.io.File("../app/src/main/res/drawable")
        val missing = IconTheme.entries.flatMap { t -> EasyChoice.entries.map { IconTheme.drawableName(t, it) } }
            .filter { !java.io.File(res, "$it.xml").exists() }
        assertEquals(emptyList(), missing)
    }
}
