package com.example.oktalab

import android.util.TypedValue
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Android 15+ (targetSdk 35+) already draws the activity edge-to-edge, so the
 * content ScrollView would start under the status bar and the AppCompat action
 * bar. Pad [root] by the system bars, display cutout, IME, and action-bar height.
 * This does not change window flags (see padContentBelowSystemBars).
 */
fun AppCompatActivity.padContentBelowSystemBars(root: View) {
    // Do not call WindowCompat.setDecorFitsSystemWindows here. On targetSdk 35+ the
    // platform already draws edge-to-edge; changing the flag after setContentView can
    // relayout the Activity and interrupt Custom Tab / redirect sign-in.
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
