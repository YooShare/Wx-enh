package dev.yoo.hooks.items.yooextra

internal data class RecalledBadgeBounds(val left: Int, val top: Int, val width: Int, val height: Int, val below: Boolean)

/** Row-relative placement: sent recalls stay left of the bubble; received recalls use side/below. */
internal object RecalledBadgePlacement {
    fun place(
        rowWidth: Int,
        rowHeight: Int,
        targetLeft: Int,
        targetTop: Int,
        targetWidth: Int,
        targetHeight: Int,
        badgeWidth: Int,
        badgeHeight: Int,
        gap: Int,
        isSelf: Boolean,
        belowAnchorBottom: Int = targetTop + targetHeight
    ): RecalledBadgeBounds? {
        if (rowWidth <= 0 || rowHeight <= 0 || targetWidth <= 0 || targetHeight <= 0 ||
            badgeWidth <= 0 || badgeHeight <= 0
        ) return null
        val width = badgeWidth.coerceAtMost(rowWidth)
        val height = badgeHeight.coerceAtMost(rowHeight)
        val right = targetLeft + targetWidth
        val targetBottom = targetTop + targetHeight
        val below = !isSelf && right + width + 2 * gap > rowWidth
        val x = when {
            isSelf -> targetLeft - width - gap
            below -> right - width
            else -> right + gap
        }
        val y = if (below) maxOf(targetBottom, belowAnchorBottom) + gap else targetBottom - height
        return RecalledBadgeBounds(
            x.coerceIn(0, (rowWidth - width).coerceAtLeast(0)),
            y.coerceIn(0, (rowHeight - height).coerceAtLeast(0)),
            width,
            height,
            below
        )
    }
}
