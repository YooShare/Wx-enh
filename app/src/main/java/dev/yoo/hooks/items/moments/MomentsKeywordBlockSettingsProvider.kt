package dev.yoo.hooks.items.moments

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MomentsKeywordBlockSettingsProvider : SimpleFeatureSettingsProvider(
    MomentsKeywordBlockFeature.ID,
    "朋友圈关键词屏蔽",
    "隐藏正文命中关键词的朋友圈",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
