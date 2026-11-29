package dev.yoo.ui

/** Pixel geometry independent from Compose: content never includes the header/action overlay. */
internal object PageViewportPolicy {
    data class Geometry(
        val header: Int,
        val bottom: Int,
        val actionLimit: Int,
        val actionLift: Int,
        val contentBottom: Int,
        val contentHeight: Int
    )

    fun measure(height: Int, header: Int, bottom: Int, actions: Int, hasActions: Boolean,
                desiredLift: Int, minimumContent: Int): Geometry {
        val page = height.coerceAtLeast(0)
        val top = header.coerceIn(0, page)
        val safeBottom = bottom.coerceIn(0, page - top)
        val available = page - top - safeBottom
        val minBody = minimumContent.coerceAtLeast(0).coerceAtMost(available / 2)
        val lift = if (hasActions) desiredLift.coerceAtLeast(0).coerceAtMost(available / 4) else 0
        val limit = if (hasActions) (available - minBody - lift).coerceAtLeast(0) else 0
        val measuredActions = if (hasActions) actions.coerceIn(0, limit) else 0
        val reserve = if (measuredActions > 0) measuredActions + lift else 0
        return Geometry(top, safeBottom, limit, if (measuredActions > 0) lift else 0,
            safeBottom + reserve, available - reserve)
    }
}
