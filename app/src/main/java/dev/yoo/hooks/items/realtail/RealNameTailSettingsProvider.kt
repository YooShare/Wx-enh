package dev.yoo.hooks.items.realtail

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class RealNameTailSettingsProvider : SimpleFeatureSettingsProvider(
    RealNameTailFeature.ID,
    "实名尾字",
    "群聊里自动补查并显示实名尾字",
    FeatureSettingsProvider.CATEGORY_ENTERTAINMENT
)
