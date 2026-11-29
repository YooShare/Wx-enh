package dev.yoo.hooks.items.customfriendavatar

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class CustomFriendAvatarSettingsProvider : SimpleFeatureSettingsProvider(
    CustomFriendAvatarFeature.ID,
    "自定义头像",
    "为指定好友或群聊设置仅本地显示的头像",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
