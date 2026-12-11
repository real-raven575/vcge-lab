package com.herdofhelpers.helperlauncher.core

import kotlin.test.Test
import kotlin.test.assertEquals

class AppSearchTest {
    private fun app(label: String, pkg: String = "p." + label.lowercase().replace(' ', '.')) = AppEntry(label, pkg, "$pkg.Main")
    private val apps = listOf(app("Maps"), app("Google Maps", "g.maps"), app("Camera"), app("Café Menu"), app("messages"), app("3D Card"))

    @Test fun foldIgnoresCaseAccentsAndSpaces() = assertEquals("cafe menu", AppSearch.fold("  Café   MENU "))
    @Test fun sortedIsAToZIgnoringCase() =
        assertEquals(listOf("3D Card", "Café Menu", "Camera", "Google Maps", "Maps", "messages"), AppSearch.sorted(apps).map { it.label })
    @Test fun startsWithBeatsWordStartBeatsContains() =
        assertEquals(listOf("Maps", "Google Maps"), AppSearch.search(apps, "map").map { it.label })
    @Test fun accentFreeQueryFindsAccentedName() = assertEquals(listOf("Café Menu"), AppSearch.search(apps, "cafe").map { it.label })
    @Test fun wordStartsFindMultiWordNames() = assertEquals(1, AppSearch.score("Google Maps", "go ma"))
    @Test fun noMatchIsZero() = assertEquals(0, AppSearch.score("Camera", "zebra"))
    @Test fun emptyQueryListsEverything() = assertEquals(apps.size, AppSearch.search(apps, "  ").size)
    @Test fun containsMatchRanksLow() = assertEquals(1, AppSearch.score("Camera", "mer"))
    @Test fun sectionLetters() {
        assertEquals("C", AppSearch.section("café"))
        assertEquals("#", AppSearch.section("3D Card"))
        assertEquals("#", AppSearch.section(""))
    }
    @Test fun equalNamesKeepFixedOrder() {
        val two = listOf(app("Notes", "z.notes"), app("Notes", "a.notes"))
        assertEquals(listOf("a.notes", "z.notes"), AppSearch.sorted(two).map { it.packageName })
    }
}
