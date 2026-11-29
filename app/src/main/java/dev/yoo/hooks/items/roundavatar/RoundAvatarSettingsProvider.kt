package dev.yoo.hooks.items.roundavatar

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class RoundAvatarSettingsProvider : SimpleFeatureSettingsProvider(
    RoundAvatarFeature.ID,
    "圆角头像",
    "统一设置微信头像的圆角弧度",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
