package dev.yoo.hooks.items.tablet

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class WeChatTabletSettingsProvider : SimpleFeatureSettingsProvider(
    WeChatTabletFeature.ID,
    "平板模式",
    "伪装平板登录微信",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
