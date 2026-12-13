package com.herdofhelpers.helperlauncher

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.herdofhelpers.helperlauncher.core.PermissionLine
import com.herdofhelpers.helperlauncher.core.PermissionList

/** Reads this app's own permission list from Android, the same list the phone's Settings shows. */
object Permissions {
    private fun info(c: Context): PackageInfo? = runCatching {
        @Suppress("DEPRECATION")
        c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS)
    }.getOrNull()

    fun requested(c: Context): List<String> = info(c)?.requestedPermissions?.toList().orEmpty()

    fun lines(c: Context): List<PermissionLine> {
        val p = info(c)
        val names = p?.requestedPermissions?.toList().orEmpty()
        val flags = p?.requestedPermissionsFlags
        val granted = names.filterIndexed { i, _ ->
            (flags?.getOrNull(i) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
        }.toSet()
        return PermissionList.lines(names, granted)
    }

    fun offline(c: Context): Boolean = PermissionList.offline(requested(c))
}
