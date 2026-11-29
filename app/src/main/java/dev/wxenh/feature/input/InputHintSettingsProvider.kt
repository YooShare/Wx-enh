package dev.wxenh.feature.input

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class InputHintSettingsProvider : SimpleFeatureSettingsProvider(
    InputHintFeature.ID,
    "输入框提示",
    "自定义聊天输入框没有文字时显示的提示内容",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
