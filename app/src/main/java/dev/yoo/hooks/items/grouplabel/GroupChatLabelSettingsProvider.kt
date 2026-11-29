package dev.yoo.hooks.items.grouplabel

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class GroupChatLabelSettingsProvider : SimpleFeatureSettingsProvider(
    GroupChatLabelFeature.ID,
    "群聊标签",
    "分类管理群聊，在名单选择器中按标签批量选择",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
