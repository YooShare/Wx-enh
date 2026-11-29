package dev.yoo.hooks.items.voicepreview

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class VoicePreviewSettingsProvider : SimpleFeatureSettingsProvider(
    VoicePreviewFeature.ID,
    "语音消息预览",
    "长按聊天语音查看时长并播放",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
