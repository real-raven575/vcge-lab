package com.herdofhelpers.helperlauncher

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.view.View
import android.widget.Toast
import com.herdofhelpers.helperlauncher.core.AppEntry
import com.herdofhelpers.helperlauncher.core.AppSearch

/**
 * The apps on this phone that can be opened, read through Android's own launcher service (LauncherApps). That is
 * the standard way for a home screen to list apps, and it needs no special permission. The list stays on the phone.
 */
class AppCatalog(private val context: Context, private val onChange: () -> Unit) {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val user: UserHandle = Process.myUserHandle()
    private var infos: Map<String, LauncherActivityInfo> = emptyMap()
    private val icons = HashMap<String, Drawable>()

    var apps: List<AppEntry> = emptyList()
        private set

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = changed()
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = changed()
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = changed()
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = changed()
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = changed()
    }

    init {
        launcher.registerCallback(callback, Handler(Looper.getMainLooper()))
        refresh()
    }

    private fun changed() { refresh(); onChange() }

    fun refresh() {
        val list = launcher.getActivityList(null, user).filter { it.componentName.packageName != context.packageName }
        infos = list.associateBy { "${it.componentName.packageName}/${it.componentName.className}" }
        apps = AppSearch.sorted(list.map { AppEntry(it.label.toString(), it.componentName.packageName, it.componentName.className) })
        icons.keys.retainAll(infos.keys)
    }

    val installedKeys: Set<String> get() = infos.keys

    fun find(key: String): AppEntry? = apps.firstOrNull { it.key == key }

    fun forPackage(pkg: String): AppEntry? = apps.firstOrNull { it.packageName == pkg }

    fun icon(entry: AppEntry): Drawable? =
        icons[entry.key] ?: infos[entry.key]?.getBadgedIcon(0)?.also { icons[entry.key] = it }

    fun launch(entry: AppEntry, from: View?) {
        val info = infos[entry.key]
        if (info == null) { toast("${entry.label} is no longer on this phone."); return }
        try {
            launcher.startMainActivity(info.componentName, user, bounds(from), null)
        } catch (e: Exception) {
            toast("${entry.label} did not open. Please try again.")
        }
    }

    fun openAppInfo(entry: AppEntry) {
        val info = infos[entry.key] ?: return
        runCatching { launcher.startAppDetailsActivity(info.componentName, user, null, null) }
    }

    fun close() = launcher.unregisterCallback(callback)

    private fun bounds(v: View?): Rect? = v?.let {
        val p = IntArray(2); it.getLocationOnScreen(p); Rect(p[0], p[1], p[0] + it.width, p[1] + it.height)
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
