package dev.yoo.hooks.items.textspeech

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class TextSpeechSettingsProvider : SimpleFeatureSettingsProvider(
    TextSpeechFeature.ID,
    "文字转语音播报",
    "自动播报允许名单内收到的文字或语音消息",
    FeatureSettingsProvider.CATEGORY_ENHANCE
)
