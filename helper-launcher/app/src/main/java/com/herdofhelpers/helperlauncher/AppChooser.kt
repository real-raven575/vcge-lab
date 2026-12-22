package com.herdofhelpers.helperlauncher

import android.app.Activity
import android.app.AlertDialog
import com.herdofhelpers.helperlauncher.core.AppEntry
import com.herdofhelpers.helperlauncher.core.AppSearch
import com.herdofhelpers.helperlauncher.core.EasyApps
import com.herdofhelpers.helperlauncher.core.EasyChoice

/**
 * "Which app should this button open?" (raven575 12-16, 12-17). Short list: the phone's own default for this job
 * always at the top, then only apps that fit the button, A to Z, then "All apps…" at the bottom for anything else.
 * [onPick] gets "package/activity", or null for the system default. Cancel calls nothing.
 */
object AppChooser {
    fun show(activity: Activity, apps: List<AppEntry>, choice: EasyChoice, onPick: (String?) -> Unit) {
        val fits = EasyResolver.jobPackages(activity, choice)
        val defaultPkg = EasyResolver.packageFor(activity, choice)
        val short = EasyApps.shortList(apps, fits, choice)
        val names = listOf(defaultLabel(apps, defaultPkg)) + short.map { it.label } + listOf("▦  All apps…")
        AlertDialog.Builder(activity)
            .setTitle("${choice.emoji}  Which app should ${choice.title} open?")
            .setItems(names.toTypedArray()) { _, i ->
                when {
                    i == 0 -> onPick(null)
                    i <= short.size -> onPick(short[i - 1].key)
                    else -> showAll(activity, apps, defaultPkg, choice, onPick)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAll(activity: Activity, apps: List<AppEntry>, defaultPkg: String?, choice: EasyChoice, onPick: (String?) -> Unit) {
        val list = AppSearch.sorted(apps)
        val names = listOf(defaultLabel(apps, defaultPkg)) + list.map { it.label }
        AlertDialog.Builder(activity)
            .setTitle("${choice.emoji}  ${choice.title}: all apps")
            .setItems(names.toTypedArray()) { _, i -> onPick(if (i == 0) null else list[i - 1].key) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun defaultLabel(apps: List<AppEntry>, defaultPkg: String?): String =
        "⭐ System default" + (defaultPkg?.let { p -> apps.firstOrNull { it.packageName == p }?.label }?.let { " ($it)" } ?: "")
}
