package dev.yoo.hooks.items.yooextra

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup

/** Selects a message-sized tap target when a holder's reported main view is row-wide. */
internal object MessageDetailsAnchorSelection {
    fun horizontalMain(
        reportedMain: View?,
        clickArea: View?,
        parent: ViewGroup,
        inset: Int
    ): View? {
        val main = reportedMain?.takeIf {
            it.visibility != View.GONE && MessageDetailsLayout.within(it, parent)
        } ?: return null
        val mainIsMessageSized = hasMessageSizedBounds(main, parent, inset)
        if (main === clickArea) return main.takeIf { mainIsMessageSized }

        val boundedClickArea = clickArea?.takeIf {
            it !== main && it.visibility != View.GONE &&
                MessageDetailsLayout.within(it, parent) &&
                hasMessageSizedBounds(it, parent, inset)
        }
        return if (!mainIsMessageSized && boundedClickArea != null) boundedClickArea else main
    }

    fun hasMessageSizedBounds(view: View, parent: ViewGroup, inset: Int): Boolean {
        if (view.width <= 0 || parent.width <= 0 || !MessageDetailsLayout.within(view, parent)) return false
        val bounds = Rect(0, 0, view.width, view.height)
        parent.offsetDescendantRectToMyCoords(view, bounds)
        return bounds.width() < parent.width - parent.paddingLeft - parent.paddingRight - inset ||
            bounds.left > parent.paddingLeft + inset ||
            bounds.right < parent.width - parent.paddingRight - inset
    }
}
