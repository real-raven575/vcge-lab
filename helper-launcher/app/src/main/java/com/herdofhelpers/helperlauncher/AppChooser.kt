package com.herdofhelpers.helperlauncher

import android.app.Activity
import android.app.AlertDialog
import com.herdofhelpers.helperlauncher.core.AppEntry
import com.herdofhelpers.helperlauncher.core.AppSearch
import com.herdofhelpers.helperlauncher.core.EasyChoice

/**
 * "Which app should this button open?" (raven575 12-16). One list: the phone's own default for this job always
 * at the top, then every app A to Z. Apps that say they do the job are marked ★; all apps are listed, because some
 * (a photos app that is not the phone's gallery, for one) do not tell Android which job they do.
 * [onPick] gets "package/activity", or null for the system default. Cancel calls nothing.
 */
object AppChooser {
    fun show(activity: Activity, apps: List<AppEntry>, choice: EasyChoice, onPick: (String?) -> Unit) {
        val fits = EasyResolver.jobPackages(activity, choice)
        val defaultPkg = EasyResolver.packageFor(activity, choice)
        val defaultName = defaultPkg?.let { p -> apps.firstOrNull { it.packageName == p }?.label }
        val list = AppSearch.sorted(apps)
        val names = listOf("⭐ System default" + (defaultName?.let { " ($it)" } ?: "")) +
            list.map { (if (it.packageName in fits) "★ " else "") + it.label }
        AlertDialog.Builder(activity)
            .setTitle("${choice.emoji}  Which app should ${choice.title} open?")
            .setItems(names.toTypedArray()) { _, i -> onPick(if (i == 0) null else list[i - 1].key) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
