package dev.yoo.hooks.items.editmsg

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class EditMessageSettingsProvider : SimpleFeatureSettingsProvider(
    EditMessageFeature.ID,
    "修改聊天记录",
    "长按文字、引用或转账消息后修改本地聊天记录",
    FeatureSettingsProvider.CATEGORY_ENTERTAINMENT
)
