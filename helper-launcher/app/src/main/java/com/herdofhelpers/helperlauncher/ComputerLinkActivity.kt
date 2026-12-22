package com.herdofhelpers.helperlauncher

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.herdofhelpers.helperlauncher.core.DebugGuide

/**
 * Settings > Connect a computer (raven575 12-22): a guided page so a helper's computer can reach this phone for a
 * speed-up or repair tool. Android does not let an app switch developer mode or debugging on, so each step opens the
 * right Android screen and says what to tap. Helper Launcher itself stays offline: it only opens Android's own
 * screens and never talks to the computer.
 */
class ComputerLinkActivity : Activity() {
    override fun onResume() {
        super.onResume()
        LogBook.note("screen", "Connect a computer opened")
        val sdk = Build.VERSION.SDK_INT
        val page = Ui.vertical(this, 18)
        page.setBackgroundColor(Ui.NAVY)
        page.addView(Ui.text(this, "🔌 Connect a computer", 28f, bold = true))
        page.addView(Ui.text(this, "For a helper who wants to run a speed-up or repair tool from their computer. " +
            if (DebugGuide.wireless(sdk)) "This phone can do it over Wi-Fi (no cable)." else "This phone needs a USB cable.", 17f),
            Ui.wide(this, 6))
        page.addView(Ui.text(this, "⚠️ ${DebugGuide.WARNING}", 17f, bold = true).apply {
            background = Ui.round(Ui.TILE_COLOURS[0], Ui.dp(context, 12).toFloat())
            val p = Ui.dp(context, 12); setPadding(p, p, p, p)
        }, Ui.wide(this, 10))

        DebugGuide.steps(sdk).forEach { addStep(page, it) }
        page.addView(Ui.text(this, "When the work is done: turn it off", 22f, bold = true).apply {
            setPadding(0, Ui.dp(context, 20), 0, 0)
        })
        DebugGuide.offSteps(sdk).forEach { addStep(page, it) }
        page.addView(Ui.text(this, "Helper Launcher never connects to the computer itself and still has no internet " +
            "access. These buttons only open Android's own screens.", 15f), Ui.wide(this, 14))
        setContentView(Ui.page(this, page))
    }

    private fun addStep(page: android.widget.LinearLayout, s: DebugGuide.Step) {
        page.addView(Ui.text(this, s.title, 20f, bold = true).apply { setPadding(0, Ui.dp(context, 14), 0, 0) })
        page.addView(Ui.text(this, s.text, 17f), Ui.wide(this, 4))
        val (label, action) = when (s.opens) {
            DebugGuide.Opens.ABOUT_PHONE -> "Open About phone" to Settings.ACTION_DEVICE_INFO_SETTINGS
            DebugGuide.Opens.DEVELOPER_OPTIONS -> "Open Developer options" to Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            DebugGuide.Opens.NONE -> return
        }
        page.addView(Ui.button(this, label, Ui.BLUE) { open(action) }, Ui.wide(this, 4))
    }

    private fun open(action: String) {
        runCatching { startActivity(Intent(action)) }.onFailure {
            // Some phones hide Developer options until step 1 is done; About phone is the safe fallback.
            runCatching { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }.onFailure {
                android.widget.Toast.makeText(this, "This phone did not open that screen. Open the phone's Settings and search for it.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}
