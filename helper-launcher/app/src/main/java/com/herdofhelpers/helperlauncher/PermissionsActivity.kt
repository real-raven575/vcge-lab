package com.herdofhelpers.helperlauncher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.ScrollView

/**
 * "What this app can see" (project tree step 1.1, Vault's spec): every permission in one plain line, a badge that
 * proves there is no internet permission, and a button to the phone's own switches for this app.
 */
class PermissionsActivity : Activity() {
    override fun onResume() { super.onResume(); render() } // the person may have changed a switch and come back

    private fun render() {
        val page = Ui.vertical(this, 18)
        page.setBackgroundColor(Ui.NAVY)
        page.addView(Ui.text(this, "What this app can see", 28f, bold = true))

        val offline = Permissions.offline(this)
        page.addView(Ui.text(this,
            if (offline) "✅ No internet: Helper Launcher cannot go online. Nothing you do here leaves this phone."
            else "⚠️ This build can go online. That breaks the Helper Launcher rule; please tell your helper.",
            18f, bold = true).apply {
            background = Ui.round(if (offline) Ui.TILE_COLOURS[2] else Ui.TILE_COLOURS[0], Ui.dp(context, 12).toFloat())
            val p = Ui.dp(context, 12); setPadding(p, p, p, p)
        }, Ui.wide(this, 8))

        val lines = Permissions.lines(this)
        if (lines.isEmpty()) {
            page.addView(Ui.text(this, "Helper Launcher asks for nothing else.", 18f), Ui.wide(this, 8))
        } else {
            page.addView(Ui.text(this, "It asks to:", 20f, bold = true).apply { setPadding(0, Ui.dp(context, 12), 0, 0) })
            lines.forEach { l ->
                val mark = if (l.granted) "✔ Allowed" else "✖ Not allowed"
                page.addView(Ui.text(this, "• ${l.plain}  ($mark)", 18f).apply {
                    contentDescription = "${l.plain}. $mark."
                }, Ui.wide(this, 4))
            }
        }

        page.addView(Ui.button(this, "Change these on the phone's own settings page") {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        }, Ui.wide(this, 12))
        setContentView(ScrollView(this).apply { isFillViewport = true; setBackgroundColor(Ui.NAVY); addView(page) })
    }
}
