package dev.yoo.hooks.items.moments

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class SnsAntiRecallSettingsProvider : SimpleFeatureSettingsProvider(
    SnsAntiRecallFeature.ID,
    "朋友圈防撤回",
    "已缓存的朋友圈在对方删除或限制可见范围后继续显示",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
