package com.herdofhelpers.helperlauncher

import android.content.Context
import com.herdofhelpers.helperlauncher.core.ChangeLog
import com.herdofhelpers.helperlauncher.core.EasyApps
import com.herdofhelpers.helperlauncher.core.EasyChoice
import com.herdofhelpers.helperlauncher.core.EasyChoices
import com.herdofhelpers.helperlauncher.core.HomeColumns
import com.herdofhelpers.helperlauncher.core.HomeLayout
import com.herdofhelpers.helperlauncher.core.IconTheme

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

    /** Which app each Easy button opens, where the person picked one ("package/activity"). */
    val easyApps: Map<EasyChoice, String> get() = EasyApps.decode(prefs.getString(KEY_EASY_APPS, null))

    /** Easy buttons whose "which app?" question was already asked (first tap asks once, raven575 12-16). */
    fun asked(choice: EasyChoice): Boolean = choice.name in (prefs.getString(KEY_ASKED, null) ?: "").split(',')
    fun markAsked(choice: EasyChoice) {
        val now = (prefs.getString(KEY_ASKED, null) ?: "").split(',').filter { it.isNotEmpty() }.toSet() + choice.name
        prefs.edit().putString(KEY_ASKED, now.sorted().joinToString(",")).apply()
    }

    /** Which button pictures the Easy home screen shows (Creative's set, raven575's pick 12-15). */
    val iconTheme: IconTheme get() = IconTheme.decode(prefs.getString(KEY_ICONS, null))

    /** Every settings change, so one tap can put it back (project tree step 1.2). On the phone only. */
    val log: ChangeLog get() = ChangeLog.decode(prefs.getString(KEY_LOG, null))

    private fun raw(key: String): String = prefs.all[key]?.toString() ?: ""

    private fun setRaw(key: String, value: String) {
        val e = prefs.edit()
        when {
            value.isEmpty() -> e.remove(key)
            key == KEY_COLUMNS -> e.putInt(key, HomeColumns.clamp(value.toIntOrNull() ?: HomeColumns.DEFAULT))
            else -> e.putString(key, value)
        }
        e.apply()
    }

    /** Changes one setting and writes it in the log with what it was before. */
    private fun changeTo(key: String, label: String, value: String) {
        val before = raw(key)
        setRaw(key, value)
        val l = log
        if (l.record(System.currentTimeMillis(), key, label, before, raw(key)) != null) { saveLog(l); LogBook.note("setting", "Changed: $label") }
    }

    /** Puts one logged change back. Returns false when it was already undone. */
    fun undo(id: Long): Boolean {
        val l = log
        val u = l.undo(id, System.currentTimeMillis()) ?: return false
        setRaw(u.key, u.after)
        saveLog(l)
        LogBook.note("setting", u.label)
        return true
    }

    fun changeMode(m: Mode) = changeTo(KEY_MODE, "Home screen style", m.name)
    fun changeColumns(n: Int) = changeTo(KEY_COLUMNS, "Apps in each row", HomeColumns.clamp(n).toString())
    fun changeEasy(v: List<EasyChoice>) = changeTo(KEY_EASY, "Easy home buttons", EasyChoices.encode(v))
    fun changeHome(v: HomeLayout) = changeTo(KEY_HOME, "Apps on the home screen", v.encode())
    fun changeEasyApp(choice: EasyChoice, key: String?) =
        changeTo(KEY_EASY_APPS, "App for ${'$'}{choice.title}", EasyApps.encode(EasyApps.with(easyApps, choice, key)))
    fun changeIconTheme(t: IconTheme) = changeTo(KEY_ICONS, "Button pictures", t.id)

    private fun saveLog(l: ChangeLog) { prefs.edit().putString(KEY_LOG, l.encode()).apply() }

    private companion object {
        const val KEY_LOG = "change_log"
        const val KEY_MODE = "mode"
        const val KEY_COLUMNS = "columns"
        const val KEY_HOME = "home"
        const val KEY_EASY = "easy"
        const val KEY_ICONS = "icon_theme"
        const val KEY_EASY_APPS = "easy_apps"
        const val KEY_ASKED = "easy_apps_asked"
    }
}
