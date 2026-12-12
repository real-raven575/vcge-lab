package com.herdofhelpers.helperlauncher

import android.content.Context
import com.herdofhelpers.helperlauncher.core.EasyChoice
import com.herdofhelpers.helperlauncher.core.EasyChoices
import com.herdofhelpers.helperlauncher.core.HomeColumns
import com.herdofhelpers.helperlauncher.core.HomeLayout

/** Everything Helper Launcher remembers, kept on the phone only (app-private settings, never backed up). */
class Store(context: Context) {
    enum class Mode { EASY, FULL }

    private val prefs = context.getSharedPreferences("helper_launcher", Context.MODE_PRIVATE)

    /** No mode saved yet = the person has not chosen Easy or Full, so the welcome screen shows. */
    val firstRun: Boolean get() = !prefs.contains(KEY_MODE)

    var mode: Mode
        get() = runCatching { Mode.valueOf(prefs.getString(KEY_MODE, null) ?: "") }.getOrDefault(Mode.FULL)
        set(v) { prefs.edit().putString(KEY_MODE, v.name).apply() }

    var columns: Int
        get() = HomeColumns.clamp(prefs.getInt(KEY_COLUMNS, HomeColumns.DEFAULT))
        set(v) { prefs.edit().putInt(KEY_COLUMNS, HomeColumns.clamp(v)).apply() }

    var home: HomeLayout
        get() = HomeLayout.decode(prefs.getString(KEY_HOME, null))
        set(v) { prefs.edit().putString(KEY_HOME, v.encode()).apply() }

    var easy: List<EasyChoice>
        get() = EasyChoices.decode(prefs.getString(KEY_EASY, null))
        set(v) { prefs.edit().putString(KEY_EASY, EasyChoices.encode(v)).apply() }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_COLUMNS = "columns"
        const val KEY_HOME = "home"
        const val KEY_EASY = "easy"
    }
}
