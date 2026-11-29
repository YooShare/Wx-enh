package dev.yoo.hooks.items.keepalive

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class WeChatKeepAliveSettingsProvider : SimpleFeatureSettingsProvider(
    WeChatKeepAliveFeature.ID,
    "微信强保活",
    "前台服务、WakeLock 和 Root 白名单提高息屏存活率",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
