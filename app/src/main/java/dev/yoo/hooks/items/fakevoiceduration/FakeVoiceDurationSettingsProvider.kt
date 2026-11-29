package dev.yoo.hooks.items.fakevoiceduration

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class FakeVoiceDurationSettingsProvider : SimpleFeatureSettingsProvider(
    FakeVoiceDurationFeature.ID,
    "伪造语音时长",
    "自定义微信显示的语音时长",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
