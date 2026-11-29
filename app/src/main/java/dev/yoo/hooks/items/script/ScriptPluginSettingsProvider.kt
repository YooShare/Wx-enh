package dev.yoo.hooks.items.script

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class ScriptPluginSettingsProvider : SimpleFeatureSettingsProvider(
    ScriptPluginFeature.ID,
    "本地插件",
    "导入、启停、编辑与管理本地脚本",
    FeatureSettingsProvider.CATEGORY_ENHANCE
)
