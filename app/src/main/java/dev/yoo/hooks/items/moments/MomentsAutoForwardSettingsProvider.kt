package dev.yoo.hooks.items.moments

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MomentsAutoForwardSettingsProvider : SimpleFeatureSettingsProvider(
    MomentsAutoForwardFeature.ID,
    "朋友圈自动转发",
    "按好友和内容规则静默转发朋友圈",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
