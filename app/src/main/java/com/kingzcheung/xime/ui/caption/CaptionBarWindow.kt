package com.kingzcheung.xime.ui.caption

import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager

/**
 * Window placement of the subtitle bar over other apps, shared by the call caption service (its
 * accessibility window) and the playback capture service (an ordinary overlay window).
 *
 * Floating over a landscape video the bar is about seven tenths of the screen wide and centred
 * (悬浮字幕, 11-20), so it covers less of the picture; portrait and the call bar stay full width.
 */
internal object CaptionBarWindow {
    private const val LANDSCAPE_SHARE = .7f

    fun params(context: Context, type: Int, floating: Boolean): WindowManager.LayoutParams {
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt()
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(if (floating) 80f else 120f) // above the call buttons / the navigation bar
            horizontalMargin = 0.03f
            if (floating) fit(context, this)
        }
    }

    /** Width for the current orientation; returns whether it changed (then call updateViewLayout). */
    fun fit(context: Context, params: WindowManager.LayoutParams): Boolean {
        if (params.width == WindowManager.LayoutParams.WRAP_CONTENT) return false // the quiet pill keeps its size
        val (width, margin) = widthFor(context)
        if (params.width == width) return false
        params.width = width
        params.horizontalMargin = margin
        return true
    }

    /**
     * Nothing playing (悬浮字幕): the bar becomes a small pill at the bottom right, and the window shrinks
     * with it, so the rest of the row is the app's again (a wide see-through window still eats touches).
     */
    fun compact(context: Context, params: WindowManager.LayoutParams, on: Boolean) {
        if (on) {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.gravity = Gravity.BOTTOM or Gravity.END
            params.horizontalMargin = 0f
            params.x = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, context.resources.displayMetrics).toInt()
        } else {
            val (width, margin) = widthFor(context)
            params.width = width
            params.horizontalMargin = margin
            params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            params.x = 0
        }
    }

    private fun widthFor(context: Context): Pair<Int, Float> {
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return if (landscape) (context.resources.displayMetrics.widthPixels * LANDSCAPE_SHARE).toInt() to 0f
            else WindowManager.LayoutParams.MATCH_PARENT to 0.03f
    }
}
