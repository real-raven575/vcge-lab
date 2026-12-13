package com.herdofhelpers.helperboard

import android.content.Context

/**
 * The build this phone is running ("0.1.123-proto"), stamped on everything the update pack sends (raven575 12-13:
 * every log should say which version it came from, since a pack is made just before installing the next build).
 */
object AppBuild {
    @Volatile private var cached: String? = null
    fun name(c: Context): String = cached ?: (runCatching {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName
    }.getOrNull() ?: "unknown").also { cached = it }
    /** Short form for file names: "b123" from "0.1.123-proto". */
    fun tag(c: Context): String = "b" + name(c).substringBefore('-').substringAfterLast('.')
}
