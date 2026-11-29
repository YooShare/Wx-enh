package dev.wxenh.ui

import dev.wxenh.product.FeatureCatalog

/** Presentation routes only: feature registration and preference IDs remain unchanged. */
internal object FeatureUiPolicy {
    private val directSwitchIds = setOf(
        FeatureCatalog.MOMENTS_ADS, FeatureCatalog.TERMINATE, FeatureCatalog.SCAN_CAMERA
    )

    fun hasDetails(featureId: String): Boolean =
        FeatureCatalog.contains(featureId) && featureId !in directSwitchIds

    fun detailHint(featureId: String): String? = if (hasDetails(featureId)) "单击" else null
}
