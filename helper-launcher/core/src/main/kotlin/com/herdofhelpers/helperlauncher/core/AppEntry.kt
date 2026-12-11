package com.herdofhelpers.helperlauncher.core

/**
 * One app the home screen can open. [key] is "package/activity", the same id Android uses for a launcher
 * activity, so it stays the same across restarts and is what the home layout saves.
 */
data class AppEntry(val label: String, val packageName: String, val activityName: String) {
    val key: String get() = "$packageName/$activityName"
}
