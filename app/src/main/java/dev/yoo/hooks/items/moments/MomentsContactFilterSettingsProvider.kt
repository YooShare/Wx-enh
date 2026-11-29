package dev.yoo.hooks.items.moments

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MomentsContactFilterSettingsProvider : SimpleFeatureSettingsProvider(
    MomentsContactFilterFeature.ID,
    "朋友圈过滤",
    "按好友范围过滤朋友圈内容",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
