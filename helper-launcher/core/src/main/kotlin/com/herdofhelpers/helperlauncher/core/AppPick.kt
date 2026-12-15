package com.herdofhelpers.helperlauncher.core

/** One app that can do a job (take a photo, dial...), as the phone lists it. */
data class AppOption(val packageName: String, val builtIn: Boolean)

/**
 * When an Easy button's job has more than one app and the person never picked a default, Android shows a
 * "Complete action using" list. An Easy button should just open one app, so pick for them: the phone's own
 * built-in app first (the one the phone came with), else the first one listed. The person can still change it by
 * setting a default in the phone's settings; a real default always wins.
 */
object AppPick {
    /** The system's own "choose an app" screen: not a real app, so never treat it as the default. */
    const val CHOOSER = "android"

    fun pick(defaultPackage: String?, options: List<AppOption>): String? {
        if (defaultPackage != null && defaultPackage != CHOOSER && options.any { it.packageName == defaultPackage }) {
            return defaultPackage
        }
        val real = options.filter { it.packageName != CHOOSER }
        return (real.firstOrNull { it.builtIn } ?: real.firstOrNull())?.packageName
    }
}
