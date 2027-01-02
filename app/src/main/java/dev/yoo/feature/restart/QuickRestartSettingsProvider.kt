package dev.yoo.feature.restart

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class QuickRestartSettingsProvider : SimpleFeatureSettingsProvider(
    QuickRestartFeature.ID,
    "快捷重启",
    "从微信右上角加号菜单调用微信原生重启；首次开启后需先重启微信一次",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
