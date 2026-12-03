package com.example.oktalab

import android.util.TypedValue
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Android 15+ (targetSdk 35+) draws the activity edge-to-edge, so the content
 * ScrollView would start under the status bar and the AppCompat action bar.
 *
 * Opt the window into edge-to-edge consistently (including pre-35 APIs) and
 * pad [root] by the system bars, display cutout, IME, and action-bar height.
 */
fun AppCompatActivity.padContentBelowSystemBars(root: View) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val actionBarSize = TypedValue().let { tv ->
        if (theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, tv, true)) {
            TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
        } else {
            0
        }
    }
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, windowInsets ->
        val bars = windowInsets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
        v.setPadding(
            bars.left,
            bars.top + actionBarSize,
            bars.right,
            maxOf(bars.bottom, ime.bottom),
        )
        windowInsets
    }
    ViewCompat.requestApplyInsets(root)
}
