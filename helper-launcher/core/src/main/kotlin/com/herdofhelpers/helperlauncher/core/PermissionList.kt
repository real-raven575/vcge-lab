package com.herdofhelpers.helperlauncher.core

/**
 * Step 1.1 of the project tree (Vault's idea): a plain "What this app can see" page. Each permission the app asks
 * for gets one plain line. Nothing touching contacts, calls or voice ships before this page exists.
 */
data class PermissionLine(val name: String, val plain: String, val granted: Boolean)

object PermissionList {
    const val INTERNET = "android.permission.INTERNET"

    /** Plain words for the permissions a home screen or its add-ons are likely to ask for. */
    private val PLAIN = mapOf(
        INTERNET to "Go online",
        "android.permission.READ_CONTACTS" to "See your contacts",
        "android.permission.WRITE_CONTACTS" to "Change your contacts",
        "android.permission.READ_CALL_LOG" to "See who called you",
        "android.permission.CALL_PHONE" to "Start a phone call",
        "android.permission.READ_PHONE_STATE" to "See if a call is happening",
        "android.permission.CAMERA" to "Use the camera",
        "android.permission.RECORD_AUDIO" to "Use the microphone",
        "android.permission.POST_NOTIFICATIONS" to "Show notifications",
        "android.permission.SET_WALLPAPER" to "Change the wallpaper",
        "android.permission.VIBRATE" to "Vibrate the phone",
        "android.permission.QUERY_ALL_PACKAGES" to "See every app on the phone",
    )

    /** One line per permission; unknown names keep their short name so nothing is hidden. Sorted by plain words. */
    fun lines(requested: List<String>, granted: Set<String>): List<PermissionLine> =
        requested.distinct().map { n -> PermissionLine(n, plainFor(n), n in granted) }.sortedBy { it.plain.lowercase() }

    fun plainFor(name: String): String = PLAIN[name] ?: name.substringAfterLast('.').replace('_', ' ').lowercase()
        .replaceFirstChar { it.uppercase() }

    /** The offline badge may only show when the app has not asked to go online at all. */
    fun offline(requested: List<String>): Boolean = INTERNET !in requested
}
