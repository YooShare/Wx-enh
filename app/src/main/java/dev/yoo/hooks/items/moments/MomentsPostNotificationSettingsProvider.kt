package dev.yoo.hooks.items.moments

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MomentsPostNotificationSettingsProvider : SimpleFeatureSettingsProvider(
    MomentsPostNotificationFeature.ID,
    "朋友圈发布通知",
    "指定好友发布朋友圈时提醒",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
