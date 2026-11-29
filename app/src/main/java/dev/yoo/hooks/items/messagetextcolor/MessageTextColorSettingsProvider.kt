package dev.yoo.hooks.items.messagetextcolor

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MessageTextColorSettingsProvider : SimpleFeatureSettingsProvider(
    MessageTextColorFeature.ID,
    "消息文本颜色",
    "自定义聊天文本消息左右侧颜色",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
