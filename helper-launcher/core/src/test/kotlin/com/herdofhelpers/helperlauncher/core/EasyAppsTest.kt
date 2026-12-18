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

    @Test fun shortListKeepsOnlyAppsForTheButton() {
        val all = listOf(
            AppEntry("Gallery", "g", "G"), AppEntry("Google Photos", "gp", "P"), AppEntry("Amazon Photos", "ap", "A"),
            AppEntry("AccuWeather", "w", "W"), AppEntry("Affirm", "f", "F"),
        )
        // "g" says it does the gallery job; the two photo apps match by name; the rest are left for "All apps".
        assertEquals(listOf("Amazon Photos", "Gallery", "Google Photos"),
            EasyApps.shortList(all, setOf("g"), EasyChoice.PHOTOS).map { it.label })
    }

    @Test fun everyButtonHasNameWords() {
        EasyChoice.entries.forEach { assert(EasyApps.words(it).isNotEmpty()) { "no words for $it" } }
    }
}
