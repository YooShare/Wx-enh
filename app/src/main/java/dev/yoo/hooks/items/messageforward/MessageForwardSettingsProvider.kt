package dev.yoo.hooks.items.messageforward

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MessageForwardSettingsProvider : SimpleFeatureSettingsProvider(
    MessageForwardFeature.ID,
    "转发",
    "从消息、收藏和朋友圈菜单使用转发功能",
    FeatureSettingsProvider.CATEGORY_ENHANCE
)
