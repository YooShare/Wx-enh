package dev.yoo.hooks.items.linkparse

import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class LinkParseFeature : BaseFeature() {
    private var runtime: LinkParseRuntime? = null
    override fun featureId() = ID
    override fun name() = "链接解析"
    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(LinkParseSettingsProvider())
    }
    override fun onFeatureInstall(context: FeatureContext) {
        runtime = LinkParseRuntime(context).also { it.install { subscription -> trackSubscription(subscription) } }
    }
    override fun onFeatureDestroy(context: FeatureContext) {
        runtime?.destroy()
        runtime = null
    }
    companion object { const val ID = "link_parse" }
}

private class LinkParseSettingsProvider : SimpleFeatureSettingsProvider(
    LinkParseFeature.ID, "链接解析", "识别抖音、小红书公开作品链接", FeatureSettingsProvider.CATEGORY_PRACTICAL
)
