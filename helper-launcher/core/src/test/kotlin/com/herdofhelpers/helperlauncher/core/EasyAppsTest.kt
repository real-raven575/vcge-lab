package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals

class EasyAppsTest {
    private val photos = "com.example.photos/.Main"

    @Test fun roundTrip() {
        val m = mapOf(EasyChoice.PHOTOS to photos, EasyChoice.CAMERA to "com.example.cam/.Shot")
        assertEquals(m, EasyApps.decode(EasyApps.encode(m)))
    }

    @Test fun badTextIsIgnored() {
        assertEquals(emptyMap(), EasyApps.decode(null))
        assertEquals(emptyMap(), EasyApps.decode("NOPE=a/b;PHOTOS=nokey;=x/y;PHOTOS"))
        assertEquals(mapOf(EasyChoice.PHOTOS to photos), EasyApps.decode("garbage;PHOTOS=$photos"))
    }

    @Test fun clearingLetsThePhonePick() {
        val m = EasyApps.with(emptyMap(), EasyChoice.PHOTOS, photos)
        assertEquals(photos, m[EasyChoice.PHOTOS])
        assertEquals(emptyMap(), EasyApps.with(m, EasyChoice.PHOTOS, null))
    }

    @Test fun appsForTheJobComeFirst() {
        val a = AppEntry("Alpha", "a", "A"); val g = AppEntry("Gallery", "g", "G"); val p = AppEntry("Pics", "p", "P")
        assertEquals(listOf(g, p, a), EasyApps.ordered(listOf(a, g, p), setOf("g", "p")))
    }
}
