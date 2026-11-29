package dev.yoo.hooks.items.moments

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class OriginalMomentsUploadSettingsProvider : SimpleFeatureSettingsProvider(
    OriginalMomentsUploadFeature.ID,
    "朋友圈原图上传",
    "发布朋友圈图片和视频时尽量保留原始文件",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
