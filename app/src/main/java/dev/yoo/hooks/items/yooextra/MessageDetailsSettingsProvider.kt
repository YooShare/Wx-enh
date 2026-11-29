package dev.yoo.hooks.items.yooextra

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MessageDetailsSettingsProvider : SimpleFeatureSettingsProvider(
    FEATURE_ID,
    "消息显示时间",
    "固定头像上方显示时间、类型等详情，支持四方向间距调整",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
) {
    companion object {
        const val FEATURE_ID = "yoo_message_time"
    }
}
