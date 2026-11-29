package dev.yoo.hooks.items.miniprogramvideoad

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class SkipMiniProgramVideoAdsSettingsProvider : SimpleFeatureSettingsProvider(
    SkipMiniProgramVideoAdsFeature.ID,
    "跳过小程序视频广告",
    "自动跳过小程序视频广告",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
