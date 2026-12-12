package com.herdofhelpers.helperlauncher.core

/**
 * The apps pinned to the Full home screen, in order. Kept as a plain list of app keys so it saves as one line
 * of text and survives an app being removed (missing apps are skipped when shown, and dropped by [prune]).
 */
data class HomeLayout(val keys: List<String> = emptyList()) {

    fun contains(key: String) = key in keys

    /** Adds at the end; an app already on the home screen is not added twice. Full screens refuse ([MAX]). */
    fun add(key: String): HomeLayout =
        if (key in keys || keys.size >= MAX || key.isBlank()) this else HomeLayout(keys + key)

    fun remove(key: String): HomeLayout = HomeLayout(keys - key)

    /** Moves one place earlier (-1) or later (+1); stays put at either end. */
    fun move(key: String, by: Int): HomeLayout {
        val from = keys.indexOf(key)
        if (from < 0) return this
        val to = (from + by).coerceIn(0, keys.size - 1)
        if (to == from) return this
        val list = keys.toMutableList()
        list.removeAt(from)
        list.add(to, key)
        return HomeLayout(list)
    }

    /** Drops apps that are no longer on the phone. */
    fun prune(installed: Set<String>): HomeLayout = HomeLayout(keys.filter { it in installed })

    /** One line, keys joined by "|" (a character Android package and class names never use). */
    fun encode(): String = keys.joinToString(SEP)

    companion object {
        const val MAX = 40
        private const val SEP = "|"

        fun decode(text: String?): HomeLayout =
            HomeLayout(text.orEmpty().split(SEP).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX))
    }
}
