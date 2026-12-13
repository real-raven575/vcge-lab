package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppPickTest {
    private val builtIn = AppOption("com.phone.camera", builtIn = true)
    private val extraA = AppOption("com.extra.cama", builtIn = false)
    private val extraB = AppOption("com.extra.camb", builtIn = false)

    @Test fun realDefaultWins() = assertEquals("com.extra.camb", AppPick.pick("com.extra.camb", listOf(builtIn, extraA, extraB)))

    @Test fun chooserMeansNoDefaultSoBuiltInIsPicked() =
        assertEquals("com.phone.camera", AppPick.pick(AppPick.CHOOSER, listOf(extraA, builtIn, extraB)))

    @Test fun noBuiltInTakesFirstListed() = assertEquals("com.extra.cama", AppPick.pick(null, listOf(extraA, extraB)))

    @Test fun chooserIsNeverPickedFromTheList() =
        assertEquals("com.extra.cama", AppPick.pick(null, listOf(AppOption(AppPick.CHOOSER, true), extraA)))

    @Test fun defaultNotInListIsIgnored() = assertEquals("com.phone.camera", AppPick.pick("gone.app", listOf(builtIn)))

    @Test fun nothingToPick() = assertNull(AppPick.pick(AppPick.CHOOSER, emptyList()))
}
