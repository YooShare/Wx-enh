package dev.yoo.hooks.items.payment.gift

import dev.yoo.ui.FeatureSettingsProvider

class GiftSettingsProvider : FeatureSettingsProvider {
    override fun featureId(): String = AutoGiftFeature.ID

    override fun title(): String = "自动抢礼物"

    override fun subtitle(): String = "自动抢礼物"

    override fun category(): String = FeatureSettingsProvider.CATEGORY_PRACTICAL
}
