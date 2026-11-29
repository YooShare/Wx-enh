package dev.yoo.hooks.items.chattime

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class ChatTimeStyleSettingsProvider : SimpleFeatureSettingsProvider(
    ChatTimeStyleFeature.ID,
    "会话时间样式",
    "自定义或隐藏聊天记录中的微信时间",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
