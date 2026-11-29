package dev.wxenh.feature.scan

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class FakeScanCameraSettingsProvider : SimpleFeatureSettingsProvider(
    FakeScanCameraFeature.ID,
    "模拟相机扫码",
    "让相册识别二维码按相机扫码来源处理",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
