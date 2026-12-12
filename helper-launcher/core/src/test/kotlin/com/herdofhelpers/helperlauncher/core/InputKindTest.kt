package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals

class InputKindTest {
    @Test fun touchPhoneShowsTouch() = assertEquals(InputKind.TOUCH, InputKind.choose(hasTouchscreen = true, mouseUsed = false))
    @Test fun mouseInUseShowsMouse() = assertEquals(InputKind.MOUSE, InputKind.choose(hasTouchscreen = true, mouseUsed = true))
    @Test fun noTouchScreenShowsMouse() = assertEquals(InputKind.MOUSE, InputKind.choose(hasTouchscreen = false, mouseUsed = false))
}
