package dev.wxenh.feature.antirecall

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class AntiRecallSettingsProvider : SimpleFeatureSettingsProvider(
    AntiRecallFeature.ID,
    "防撤回",
    "保留被撤回的消息",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
