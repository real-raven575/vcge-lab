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
}
