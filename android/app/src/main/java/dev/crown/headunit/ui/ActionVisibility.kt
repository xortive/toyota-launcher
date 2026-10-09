package dev.crown.headunit.ui

import android.view.View

/** Hide unavailable actions without shifting fixed dashboard control positions. */
var View.actionAvailable: Boolean
    get() = isEnabled
    set(available) {
        isEnabled = available
        visibility = if (available) View.VISIBLE else View.INVISIBLE
    }

/** Settings lists collapse unavailable rows so supported controls stay together. */
fun View.showAction(available: Boolean) {
    isEnabled = available
    visibility = if (available) View.VISIBLE else View.GONE
}

fun android.view.ViewGroup.childrenAvailableExcept(excluded: View): Boolean =
    (0 until childCount).any { getChildAt(it) !== excluded && getChildAt(it).visibility == View.VISIBLE }
