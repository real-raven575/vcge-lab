package com.herdofhelpers.helperlauncher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Small helpers so every screen is built the same way, in code, with no layout library. */
object Ui {
    // Herd colours: one blue, one support navy, sharp accents for tiles.
    const val BLUE = 0xFF0A5CFF.toInt()
    const val NAVY = 0xFF0B1433.toInt()
    const val SCRIM = 0x990B1433.toInt() // see-through navy over the wallpaper, so white text always reads
    val TILE_COLOURS = intArrayOf(0xFFE6261F.toInt(), 0xFF0A5CFF.toInt(), 0xFF00A05A.toInt(), 0xFF7A3FD1.toInt(),
        0xFFD9480F.toInt(), 0xFF0B7A8C.toInt(), 0xFFB5179E.toInt(), 0xFF3D5A80.toInt())

    fun dp(c: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()

    fun round(colour: Int, radiusPx: Float) = GradientDrawable().apply { setColor(colour); cornerRadius = radiusPx }

    fun text(c: Context, s: CharSequence, sp: Float, bold: Boolean = false, colour: Int = Color.WHITE) =
        TextView(c).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(colour)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    /** A clear button at least 48dp tall, easy to hit. */
    fun button(c: Context, label: String, colour: Int = BLUE, onClick: (View) -> Unit) = Button(c).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        minHeight = dp(c, 52)
        background = round(colour, dp(c, 14).toFloat())
        setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8))
        setOnClickListener(onClick)
    }

    /** True when this phone's Home button opens Helper Launcher. */
    fun isMyHome(c: Context): Boolean = c.packageManager.resolveActivity(
        android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME),
        android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
    )?.activityInfo?.packageName == c.packageName

    /** A scrolling page that stays below the status bar and above the gesture bar (Android 15 draws edge to edge). */
    fun page(c: Context, content: View) = android.widget.ScrollView(c).apply {
        isFillViewport = true
        fitsSystemWindows = true
        setBackgroundColor(NAVY)
        addView(content)
    }

    fun vertical(c: Context, padDp: Int = 0) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(c, padDp); setPadding(p, p, p, p)
    }

    fun row(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    /** Layout params for an equal-width grid cell; [span] cells wide. */
    fun cell(c: Context, span: Int = 1, marginDp: Int = 6) = GridLayout.LayoutParams(
        GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, span, 1f)
    ).apply { width = 0; val m = dp(c, marginDp); setMargins(m, m, m, m) }

    fun weighted(c: Context, marginDp: Int = 4) =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            val m = dp(c, marginDp); setMargins(m, m, m, m)
        }

    fun wide(c: Context, marginDp: Int = 4) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            val m = dp(c, marginDp); setMargins(m, m, m, m)
        }

    /** Cream badge behind every Easy button picture, so all five sets read on any tile colour. */
    const val BADGE = 0xFFFFF6DC.toInt()

    /**
     * One Easy button picture from the chosen set (drawable ic_easy_<set>_<button>), on a round cream badge.
     * Falls back to the button's emoji if the picture is missing, so a button is never blank.
     */
    fun easyIcon(c: Context, theme: com.herdofhelpers.helperlauncher.core.IconTheme,
                 choice: com.herdofhelpers.helperlauncher.core.EasyChoice, sizeDp: Int): View {
        val name = com.herdofhelpers.helperlauncher.core.IconTheme.drawableName(theme, choice)
        @Suppress("DiscouragedApi") // names come from a fixed, tested list (IconThemeTest)
        val id = c.resources.getIdentifier(name, "drawable", c.packageName)
        if (id == 0) return text(c, choice.emoji, sizeDp * 0.6f).apply { gravity = android.view.Gravity.CENTER }
        val pad = dp(c, sizeDp) / 7
        return android.widget.ImageView(c).apply {
            setImageResource(id)
            background = round(BADGE, dp(c, sizeDp) / 2f)
            setPadding(pad, pad, pad, pad)
            contentDescription = null // the tile's title already says what it is
            layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL }
        }
    }
}
