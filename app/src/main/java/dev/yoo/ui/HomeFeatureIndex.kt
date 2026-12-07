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
        Spec("chat", "聊天", listOf(FeatureCatalog.ANTI_RECALL, FeatureCatalog.INPUT_HINT,
            FeatureCatalog.GESTURES, FeatureCatalog.TYPING_REPORT_BLOCK,
            FeatureCatalog.MESSAGE_TIME, FeatureCatalog.CHAT_TIME_STYLE, FeatureCatalog.GAME_EMOJI)),
        Spec("moments", "朋友圈", listOf(FeatureCatalog.SNS_ANTI_RECALL, FeatureCatalog.MOMENTS_ADS)),
        Spec("tools", "工具与扩展", listOf(FeatureCatalog.MUSIC, FeatureCatalog.SCHEDULE,
            FeatureCatalog.LOCAL_PLUGINS)),
        Spec("enhance", "增强", listOf(FeatureCatalog.EMOJI_SAVE, FeatureCatalog.TERMINATE,
            FeatureCatalog.SCAN_CAMERA, FeatureCatalog.CALL_MEDIA_LIMIT, FeatureCatalog.PROFILE_ID,
            FeatureCatalog.STATUS_TEXT_LIMIT))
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
