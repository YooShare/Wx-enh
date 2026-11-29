package dev.yoo.hooks.items.forwardlimit

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class RemoveForwardLimitSettingsProvider : SimpleFeatureSettingsProvider(
    RemoveForwardLimitFeature.ID,
    "移除转发限制",
    "允许微信原生转发选择超过 9 个会话",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
