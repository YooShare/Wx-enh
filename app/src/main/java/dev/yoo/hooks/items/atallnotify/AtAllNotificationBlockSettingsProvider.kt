package dev.yoo.hooks.items.atallnotify

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class AtAllNotificationBlockSettingsProvider : SimpleFeatureSettingsProvider(
    AtAllNotificationBlockFeature.ID,
    "屏蔽艾特所有人",
    "按选择的群聊拦截艾特所有人通知",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
