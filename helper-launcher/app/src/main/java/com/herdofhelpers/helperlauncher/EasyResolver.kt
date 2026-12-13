package com.herdofhelpers.helperlauncher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.herdofhelpers.helperlauncher.core.AppOption
import com.herdofhelpers.helperlauncher.core.AppPick
import com.herdofhelpers.helperlauncher.core.EasyChoice

/**
 * Finds which app on this phone does the job an Easy button names ("Email", "Phone"...). Uses Android's standard
 * app kinds, so it works with whatever email or phone app the person already has.
 */
object EasyResolver {
    /** What to open, or null when no app on this phone does that job. */
    fun resolve(context: Context, choice: EasyChoice): Intent? {
        val pm = context.packageManager
        val action = actionIntent(choice)
        if (action != null) {
            val options = pm.queryIntentActivities(action, PackageManager.MATCH_DEFAULT_ONLY).map {
                AppOption(it.activityInfo.packageName, it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0)
            }
            val default = pm.resolveActivity(action, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            // More than one app and no default = Android's "Complete action using" list; open one app instead.
            val pkg = AppPick.pick(default, options) ?: return null
            return action.setPackage(pkg).newTask()
        }
        val category = category(choice) ?: return null
        val query = Intent(Intent.ACTION_MAIN).addCategory(category)
        val found = pm.queryIntentActivities(query, 0).firstOrNull() ?: return null
        val pkg = found.activityInfo.packageName
        return (pm.getLaunchIntentForPackage(pkg) ?: query.setPackage(pkg)).newTask()
    }

    private fun actionIntent(choice: EasyChoice): Intent? = when (choice) {
        EasyChoice.PHONE -> Intent(Intent.ACTION_DIAL)
        EasyChoice.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        EasyChoice.CLOCK -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
        EasyChoice.SETTINGS -> Intent(Settings.ACTION_SETTINGS)
        else -> null
    }

    private fun category(choice: EasyChoice): String? = when (choice) {
        EasyChoice.MESSAGES -> Intent.CATEGORY_APP_MESSAGING
        EasyChoice.CONTACTS -> Intent.CATEGORY_APP_CONTACTS
        EasyChoice.EMAIL -> Intent.CATEGORY_APP_EMAIL
        EasyChoice.CALENDAR -> Intent.CATEGORY_APP_CALENDAR
        EasyChoice.PHOTOS -> Intent.CATEGORY_APP_GALLERY
        EasyChoice.MAPS -> Intent.CATEGORY_APP_MAPS
        EasyChoice.MUSIC -> Intent.CATEGORY_APP_MUSIC
        EasyChoice.WEB -> Intent.CATEGORY_APP_BROWSER
        else -> null
    }

    /** The package that does this job, used to pin a starting set of apps on a new Full home screen. */
    fun packageFor(context: Context, choice: EasyChoice): String? {
        val intent = resolve(context, choice) ?: return null
        return intent.`package` ?: intent.component?.packageName
            ?: context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                ?.takeIf { it != AppPick.CHOOSER } // the system's "choose an app" screen, not a real app
    }

    private fun Intent.newTask(): Intent = addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
