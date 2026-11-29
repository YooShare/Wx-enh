package dev.yoo.hooks.items.hotupdate

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class DisableHotUpdateSettingsProvider : SimpleFeatureSettingsProvider(
    DisableHotUpdateFeature.ID,
    "屏蔽热更新",
    "阻止微信加载和应用热更新补丁",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
