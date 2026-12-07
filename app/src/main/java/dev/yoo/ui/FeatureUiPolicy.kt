package dev.yoo.ui

import dev.yoo.product.FeatureCatalog

/** Presentation routes only: feature registration and preference IDs remain unchanged. */
internal object FeatureUiPolicy {
    private val directSwitchIds = setOf(
        FeatureCatalog.MOMENTS_ADS, FeatureCatalog.TERMINATE, FeatureCatalog.SCAN_CAMERA,
        FeatureCatalog.TYPING_REPORT_BLOCK, FeatureCatalog.EMOJI_SAVE,
        FeatureCatalog.CALL_MEDIA_LIMIT, FeatureCatalog.PROFILE_ID, FeatureCatalog.STATUS_TEXT_LIMIT
    )

    fun hasDetails(featureId: String): Boolean =
        FeatureCatalog.contains(featureId) && featureId !in directSwitchIds

    fun detailHint(featureId: String): String? = if (hasDetails(featureId)) "单击" else null
}
