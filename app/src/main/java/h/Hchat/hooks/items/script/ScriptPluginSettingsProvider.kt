package h.Hchat.hooks.items.script

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class ScriptPluginSettingsProvider : SimpleFeatureSettingsProvider(
    ScriptPluginFeature.ID,
    "本地插件",
    "导入、启停、编辑与管理本地脚本",
    FeatureSettingsProvider.CATEGORY_ENHANCE
)
