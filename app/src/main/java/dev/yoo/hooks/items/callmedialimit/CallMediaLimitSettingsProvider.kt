package dev.yoo.hooks.items.callmedialimit

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class CallMediaLimitSettingsProvider : SimpleFeatureSettingsProvider(
    CallMediaLimitFeature.ID,
    "移除通话媒体限制",
    "通话时播放语音和视频，并允许打开拍摄",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
