package dev.yoo.feature.music

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class QQMusicOrderSettingsProvider : SimpleFeatureSettingsProvider(
    QQMusicOrderFeature.ID,
    "QQ点歌",
    "搜索 QQ 音乐并发送卡片或歌曲语音，可同时发送并切换 type=3/type=76 卡片格式",
    FeatureSettingsProvider.CATEGORY_ENTERTAINMENT
)
