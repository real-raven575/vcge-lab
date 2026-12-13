package com.herdofhelpers.helperlauncher

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ScrollView
import com.herdofhelpers.helperlauncher.core.EasyChoice
import com.herdofhelpers.helperlauncher.core.EasyChoices

/**
 * "What do you want on your home screen?" (raven575 12-11). Tap to add or take off; the preview at the top shows
 * the Easy home screen as it will look. Only jobs an app on this phone can do are offered as available.
 */
class EasyPickerActivity : Activity() {
    private lateinit var store: Store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        render()
    }

    private fun render() {
        val picks = store.easy
        val page = Ui.vertical(this, 18)
        page.addView(Ui.text(this, "What do you want on your home screen?", 26f, bold = true))
        page.addView(Ui.text(this, "Tap to add. Tap again to take it off. Up to ${EasyChoices.MAX} big buttons.", 17f).apply {
            setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 10))
        })

        // Live preview of the Easy home screen.
        page.addView(Ui.text(this, "Preview", 18f, bold = true))
        val preview = GridLayout(this).apply { columnCount = EasyChoices.columns(picks.size) }
        if (picks.isEmpty()) page.addView(Ui.text(this, "(nothing yet)", 16f))
        picks.forEachIndexed { i, c ->
            preview.addView(Ui.text(this, "${c.emoji} ${c.title}", 16f, bold = true).apply {
                gravity = Gravity.CENTER
                minHeight = Ui.dp(context, 48)
                background = Ui.round(Ui.TILE_COLOURS[i % Ui.TILE_COLOURS.size], Ui.dp(context, 12).toFloat())
            }, Ui.cell(this, marginDp = 4))
        }
        page.addView(preview, Ui.wide(this, 0))

        page.addView(Ui.text(this, "Choices", 18f, bold = true).apply { setPadding(0, Ui.dp(context, 16), 0, 0) })
        EasyChoice.entries.forEach { c -> page.addView(choiceButton(c, c in picks), Ui.wide(this, 4)) }

        page.addView(Ui.button(this, "Done", Ui.TILE_COLOURS[2]) { finish() }, Ui.wide(this, 12))
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.NAVY); addView(page) })
    }

    private fun choiceButton(c: EasyChoice, on: Boolean): View {
        val here = EasyResolver.resolve(this, c) != null
        val label = buildString {
            append(if (on) "✓  " else "     ")
            append("${c.emoji}  ${c.title}")
            if (!here) append("  (no app for this yet)")
        }
        return Ui.button(this, label, if (on) Ui.BLUE else 0x33FFFFFF) {
            if (!here && !on) return@button
            val before = store.easy
            val after = EasyChoices.toggle(before, c)
            if (after == before && !on) android.widget.Toast.makeText(this, "The home screen is full. Take one off first.", android.widget.Toast.LENGTH_LONG).show()
            store.changeEasy(after)
            render()
        }.apply { gravity = Gravity.CENTER_VERTICAL or Gravity.START; alpha = if (here || on) 1f else 0.5f }
    }
}
