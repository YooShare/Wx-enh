package dev.yoo.hooks.items.yooextra

/** Runtime geometry only. Preference values and the settings page's reset values stay unchanged. */
internal object MessageDetailsGeometry {
    data class Margins(val left: Int, val top: Int, val right: Int, val bottom: Int)

    // Preserve the 4.0.7 raw default offset for top=0. Positive values cancel the fixed
    // 2dp gap instead, so the saved top adjustment still reaches the rendered label.
    // Font sizing and the initial bottom-height reservation remain unchanged.
    fun margins(left: Int, top: Int, right: Int, bottom: Int) =
        Margins(left - 2, if (top > 0) top - 2 else top - 18, right - 2, bottom - 4)

    fun contentHeightLimit(oldLimitPx: Int, screenHeightPx: Int): Int =
        (minOf(oldLimitPx, (screenHeightPx * 0.78f).toInt()) * 2 / 3).coerceAtLeast(1)

    fun searchContentHeight(contentHeightPx: Int, searchPanelHeightPx: Int): Int =
        (contentHeightPx - searchPanelHeightPx).coerceIn(1, contentHeightPx.coerceAtLeast(1))
}
