package dev.yoo.ui

import dev.yoo.product.FeatureCatalog
import dev.yoo.ui.FeatureSettingsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contracts for the production homepage index, independent of Compose and Android. */
class HomeFeatureIndexTest {
    private class Provider(
        private val idValue: String,
        private val titleValue: String = "功能标题",
        private val subtitleValue: String = "功能摘要"
    ) : FeatureSettingsProvider {
        override fun featureId() = idValue
        override fun title() = titleValue
        override fun subtitle() = subtitleValue
    }

    private fun catalogProviders(): List<FeatureSettingsProvider> =
        FeatureCatalog.visibleIds().map { Provider(it) }

    private fun ids(sections: List<HomeFeatureSection>): List<String> =
        sections.flatMap { section -> section.providers.map { it.featureId() } }

    private val canonicalIds = listOf(
        listOf(FeatureCatalog.ANTI_RECALL, FeatureCatalog.INPUT_HINT,
            FeatureCatalog.GESTURES, FeatureCatalog.TYPING_REPORT_BLOCK),
        listOf(FeatureCatalog.SNS_ANTI_RECALL, FeatureCatalog.MOMENTS_ADS),
        listOf(FeatureCatalog.MUSIC, FeatureCatalog.SCHEDULE, FeatureCatalog.LOCAL_PLUGINS),
        listOf(FeatureCatalog.EMOJI_SAVE, FeatureCatalog.TERMINATE, FeatureCatalog.SCAN_CAMERA,
            FeatureCatalog.CALL_MEDIA_LIMIT, FeatureCatalog.PROFILE_ID)
    )

    @Test
    fun completeCatalogKeepsFourteenFeaturesInClassifiedSections() {
        val sections = HomeFeatureIndex.sections(catalogProviders())
        assertEquals(listOf(4, 2, 3, 5), sections.map { it.providers.size })
        assertEquals(14, ids(sections).size)
        assertEquals(FeatureCatalog.visibleIds().toSet(), ids(sections).toSet())
    }

    @Test
    fun sectionKeysAndTitlesRemainStableAndClassified() {
        val sections = HomeFeatureIndex.sections(catalogProviders())
        assertEquals(listOf("chat", "moments", "tools", "enhance"), sections.map { it.key })
        assertEquals(listOf("聊天", "朋友圈", "工具与扩展", "增强"), sections.map { it.title })
    }

    @Test
    fun canonicalOrderIsIndependentOfProviderInputOrder() {
        val sections = HomeFeatureIndex.sections(catalogProviders().reversed())
        assertEquals(canonicalIds, sections.map { section -> section.providers.map { it.featureId() } })
    }

    @Test
    fun providersOutsideTheShippedCatalogAreExcluded() {
        val sections = HomeFeatureIndex.sections(
            listOf(Provider("legacy_agent")) + catalogProviders() + Provider("future_feature")
        )
        assertEquals(canonicalIds.flatten(), ids(sections))
    }

    @Test
    fun emptyProviderInputProducesEmptySections() {
        assertTrue(HomeFeatureIndex.sections(emptyList()).isEmpty())
    }

    @Test
    fun emptyGroupsAreOmittedAndRemainingGroupsKeepCanonicalOrder() {
        val sections = HomeFeatureIndex.sections(listOf(
            Provider(FeatureCatalog.LOCAL_PLUGINS),
            Provider(FeatureCatalog.INPUT_HINT)
        ))
        assertEquals(listOf("chat", "tools"), sections.map { it.key })
        assertEquals(listOf(FeatureCatalog.INPUT_HINT, FeatureCatalog.LOCAL_PLUGINS), ids(sections))
    }

    @Test
    fun blankAndWhitespaceQueriesKeepAllFeatures() {
        val providers = catalogProviders()
        val baseline = HomeFeatureIndex.sections(providers)
        assertEquals(baseline, HomeFeatureIndex.sections(providers, ""))
        assertEquals(baseline, HomeFeatureIndex.sections(providers, " \t\n "))
    }

    @Test
    fun queryIsTrimmedAndTitleMatchingIgnoresCase() {
        val provider = Provider(FeatureCatalog.MUSIC, titleValue = "PiPeLiNe")
        val sections = HomeFeatureIndex.sections(listOf(provider), " \tPIPEline\n ")
        assertEquals(listOf(FeatureCatalog.MUSIC), ids(sections))
        assertSame(provider, sections.single().providers.single())
    }

    @Test
    fun groupTitleMatchesEveryFeatureInThatGroup() {
        val sections = HomeFeatureIndex.sections(catalogProviders(), "朋友圈")
        assertEquals(listOf("moments"), sections.map { it.key })
        assertEquals(canonicalIds[1], ids(sections))
    }

    @Test
    fun enhanceGroupTitleMatchesEveryFeatureInThatGroup() {
        val sections = HomeFeatureIndex.sections(catalogProviders(), "增强")
        assertEquals(listOf("enhance"), sections.map { it.key })
        assertEquals(canonicalIds[3], ids(sections))
    }

    @Test
    fun providerTitleSupportsSubstringMatching() {
        val sections = HomeFeatureIndex.sections(listOf(
            Provider(FeatureCatalog.MUSIC, titleValue = "月光点歌"),
            Provider(FeatureCatalog.INPUT_HINT, titleValue = "输入提示")
        ), "光点")
        assertEquals(listOf(FeatureCatalog.MUSIC), ids(sections))
    }

    @Test
    fun providerSubtitleIsSearchableIgnoringCase() {
        val sections = HomeFeatureIndex.sections(listOf(
            Provider(FeatureCatalog.SCHEDULE, subtitleValue = "Detailed Signals"),
            Provider(FeatureCatalog.INPUT_HINT)
        ), "dEtAiLeD")
        assertEquals(listOf(FeatureCatalog.SCHEDULE), ids(sections))
    }

    @Test
    fun stableFeatureIdIsSearchableIgnoringCase() {
        val sections = HomeFeatureIndex.sections(catalogProviders(), "INPUT_HINT")
        assertEquals(listOf(FeatureCatalog.INPUT_HINT), ids(sections))
    }

    @Test
    fun extraTermsReceiveFeatureIdsAndCanMatchAliases() {
        val providers = listOf(Provider(FeatureCatalog.GESTURES), Provider(FeatureCatalog.SCAN_CAMERA))
        val visited = mutableListOf<String>()
        val sections = HomeFeatureIndex.sections(providers, " swipe ALIAS ") { id ->
            visited += id
            if (id == FeatureCatalog.GESTURES) listOf("Swipe Alias", "滑动手势") else emptyList()
        }
        assertEquals(listOf(FeatureCatalog.GESTURES), ids(sections))
        assertEquals(listOf(FeatureCatalog.GESTURES, FeatureCatalog.SCAN_CAMERA), visited)
    }

    @Test
    fun unmatchedQueryProducesEmptySections() {
        assertTrue(HomeFeatureIndex.sections(catalogProviders(), "unmatched-unique-query").isEmpty())
    }

    @Test
    fun resultRetainsOriginalProviderObjects() {
        val providers = catalogProviders()
        val originals = providers.associateBy { it.featureId() }
        val sections = HomeFeatureIndex.sections(providers)
        sections.flatMap { it.providers }.forEach { provider ->
            assertSame(originals.getValue(provider.featureId()), provider)
        }
    }

    @Test
    fun groupingAndFilteringLeaveTheInputListUnchanged() {
        val providers = catalogProviders().reversed().toMutableList()
        providers.add(0, Provider("legacy_agent"))
        val snapshot = providers.toList()
        HomeFeatureIndex.sections(providers)
        HomeFeatureIndex.sections(providers, "朋友圈")
        HomeFeatureIndex.sections(providers, "unmatched-unique-query")
        assertEquals(snapshot.size, providers.size)
        snapshot.forEachIndexed { index, provider -> assertSame(provider, providers[index]) }
    }
}
