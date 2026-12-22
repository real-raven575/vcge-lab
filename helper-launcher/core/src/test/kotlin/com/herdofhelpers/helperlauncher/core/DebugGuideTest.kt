package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DebugGuideTest {
    @Test fun android11AndUpGoesWireless() {
        assertTrue(DebugGuide.wireless(30)); assertTrue(DebugGuide.wireless(35))
        assertTrue(DebugGuide.steps(30).any { it.title.contains("Wireless debugging") })
        assertTrue(DebugGuide.steps(30).none { it.text.contains("USB cable") })
    }

    @Test fun olderPhonesNeedACable() {
        assertFalse(DebugGuide.wireless(29)); assertFalse(DebugGuide.wireless(26))
        assertTrue(DebugGuide.steps(29).any { it.text.contains("USB cable") })
        assertTrue(DebugGuide.steps(26).none { it.title.contains("Wireless") })
    }

    @Test fun firstStepAlwaysOpensAboutPhone() {
        listOf(26, 29, 30, 35).forEach { assertEquals(DebugGuide.Opens.ABOUT_PHONE, DebugGuide.steps(it).first().opens) }
    }

    @Test fun turningOffIsAlwaysExplainedAndEndsWithDeveloperOptionsOff() {
        listOf(26, 30).forEach { sdk ->
            val off = DebugGuide.offSteps(sdk)
            assertTrue(off.any { it.text.contains("Revoke USB debugging authorizations") })
            assertEquals("Turn off Developer options", off.last().title)
        }
        assertTrue(DebugGuide.offSteps(30).any { it.text.contains("Forget") })
        assertTrue(DebugGuide.offSteps(29).none { it.title.contains("Wireless") })
    }

    @Test fun warningSaysWorstCaseAndHowToStop() {
        assertTrue(DebugGuide.WARNING.contains("almost anything"))
        assertTrue(DebugGuide.WARNING.contains("Turn it off again"))
    }
}
