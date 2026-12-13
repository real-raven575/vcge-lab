package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PermissionListTest {
    @Test fun noInternetMeansOffline() = assertTrue(PermissionList.offline(listOf("android.permission.VIBRATE")))
    @Test fun internetMeansNotOffline() = assertFalse(PermissionList.offline(listOf(PermissionList.INTERNET)))
    @Test fun emptyListIsOffline() = assertTrue(PermissionList.offline(emptyList()))

    @Test fun knownNamesGetPlainWords() {
        val l = PermissionList.lines(listOf("android.permission.READ_CALL_LOG"), setOf("android.permission.READ_CALL_LOG"))
        assertEquals("See who called you", l.single().plain)
        assertTrue(l.single().granted)
    }

    @Test fun unknownNamesAreShownNotHidden() =
        assertEquals("Foo bar", PermissionList.plainFor("com.example.permission.FOO_BAR"))

    @Test fun linesAreSortedAndDeduped() {
        val l = PermissionList.lines(listOf("android.permission.VIBRATE", "android.permission.CAMERA", "android.permission.CAMERA"), emptySet())
        assertEquals(listOf("Use the camera", "Vibrate the phone"), l.map { it.plain })
        assertTrue(l.none { it.granted })
    }
}
