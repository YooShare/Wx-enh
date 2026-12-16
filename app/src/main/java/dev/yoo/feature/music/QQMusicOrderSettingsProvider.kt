package dev.yoo.feature.music

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class QQMusicOrderSettingsProvider : SimpleFeatureSettingsProvider(
    QQMusicOrderFeature.ID,
    "QQ点歌",
    "列表选歌并发送 QQ 音乐卡片或歌曲语音",
    FeatureSettingsProvider.CATEGORY_ENTERTAINMENT
)
