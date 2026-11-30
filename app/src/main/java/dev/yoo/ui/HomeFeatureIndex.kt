package dev.yoo.ui

import dev.yoo.product.FeatureCatalog
import dev.yoo.ui.FeatureSettingsProvider

/** Stable, icon-free homepage grouping shared with the inline filter. */
internal data class HomeFeatureSection(
    val key: String,
    val title: String,
    val providers: List<FeatureSettingsProvider>
)

internal object HomeFeatureIndex {
    private data class Spec(val key: String, val title: String, val ids: List<String>)
    private val specs = listOf(
        Spec("chat", "聊天与消息", listOf(FeatureCatalog.ANTI_RECALL, FeatureCatalog.MUSIC,
            FeatureCatalog.SCHEDULE, FeatureCatalog.GESTURES, FeatureCatalog.INPUT_HINT,
            FeatureCatalog.TYPING_REPORT_BLOCK, FeatureCatalog.EMOJI_SAVE)),
        Spec("moments", "朋友圈", listOf(FeatureCatalog.SNS_ANTI_RECALL, FeatureCatalog.MOMENTS_ADS)),
        Spec("tools", "工具与扩展", listOf(FeatureCatalog.TERMINATE, FeatureCatalog.SCAN_CAMERA,
            FeatureCatalog.LOCAL_PLUGINS)),
        Spec("calls", "通话与媒体", listOf(FeatureCatalog.CALL_MEDIA_LIMIT)),
        Spec("profile", "资料页", listOf(FeatureCatalog.PROFILE_ID))
    )

    fun sections(
        providers: List<FeatureSettingsProvider>,
        query: String = "",
        extraTerms: (String) -> List<String> = { emptyList() }
    ): List<HomeFeatureSection> {
        val indexed = providers.associateBy { it.featureId() }
        val keyword = query.trim()
        return specs.mapNotNull { spec ->
            val matching = spec.ids.mapNotNull { indexed[it] }.filter { provider ->
                keyword.isEmpty() || sequenceOf(spec.title, provider.featureId(), provider.title(), provider.subtitle())
                    .plus(extraTerms(provider.featureId()).asSequence())
                    .any { it.contains(keyword, ignoreCase = true) }
            }
            matching.takeIf { it.isNotEmpty() }?.let { HomeFeatureSection(spec.key, spec.title, it) }
        }
    }
}
