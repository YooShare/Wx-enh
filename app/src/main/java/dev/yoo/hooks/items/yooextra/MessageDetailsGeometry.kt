package dev.yoo.hooks.items.yooextra

/** Runtime geometry only. Preference values and the settings page's reset values stay unchanged. */
internal object MessageDetailsGeometry {
    data class Margins(val left: Int, val top: Int, val right: Int, val bottom: Int)

    // Stored defaults (8, 0, 8, 0) now render like the previous (4, -6, 6, 2) style.
    fun margins(left: Int, top: Int, right: Int, bottom: Int) =
        Margins(left - 4, top - 6, right - 2, bottom + 2)

    fun contentHeightLimit(oldLimitPx: Int, screenHeightPx: Int): Int =
        (minOf(oldLimitPx, (screenHeightPx * 0.78f).toInt()) * 2 / 3).coerceAtLeast(1)

    fun searchContentHeight(contentHeightPx: Int, searchPanelHeightPx: Int): Int =
        (contentHeightPx - searchPanelHeightPx).coerceIn(1, contentHeightPx.coerceAtLeast(1))
}
