package dev.yoo.hooks.items.messageaffix

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MessageAffixSettingsProvider : SimpleFeatureSettingsProvider(
    MessageAffixFeature.ID,
    "发送文本格式",
    "自定义聊天文字消息的发送格式",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
