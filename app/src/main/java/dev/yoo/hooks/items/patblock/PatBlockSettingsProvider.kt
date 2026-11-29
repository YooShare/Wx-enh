package dev.yoo.hooks.items.patblock

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class PatBlockSettingsProvider : SimpleFeatureSettingsProvider(
    PatBlockFeature.ID,
    "禁止拍一拍",
    "双击聊天头像时不发送拍一拍",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
