package com.herdofhelpers.helperlauncher

import android.app.Activity
import android.app.AlertDialog
import com.herdofhelpers.helperlauncher.core.AppEntry
import com.herdofhelpers.helperlauncher.core.EasyApps
import com.herdofhelpers.helperlauncher.core.EasyChoice

/**
 * "Which app should this button open?" (raven575 12-16). Short list first: the apps that say they do the job
 * (marked ★), then "Let the phone pick", then "Another app…" for the full list, because some apps (a photos app
 * that is not the phone's gallery, for one) do not tell Android which job they do.
 * [onPick] gets "package/activity", or null for "let the phone pick". Cancel calls nothing.
 */
object AppChooser {
    fun show(activity: Activity, apps: List<AppEntry>, choice: EasyChoice, onPick: (String?) -> Unit) {
        val fits = EasyResolver.jobPackages(activity, choice)
        val short = apps.filter { it.packageName in fits }
        val names = short.map { "★ ${it.label}" } + listOf("Let the phone pick", "Another app…")
        AlertDialog.Builder(activity)
            .setTitle("${choice.emoji}  Which app should ${choice.title} open?")
            .setItems(names.toTypedArray()) { _, i ->
                when {
                    i < short.size -> onPick(short[i].key)
                    i == short.size -> onPick(null)
                    else -> showAll(activity, EasyApps.ordered(apps, fits), fits, choice, onPick)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAll(activity: Activity, list: List<AppEntry>, fits: Set<String>, choice: EasyChoice, onPick: (String?) -> Unit) {
        val names = list.map { (if (it.packageName in fits) "★ " else "") + it.label }
        AlertDialog.Builder(activity)
            .setTitle("${choice.title}: all apps")
            .setItems(names.toTypedArray()) { _, i -> onPick(list[i].key) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
