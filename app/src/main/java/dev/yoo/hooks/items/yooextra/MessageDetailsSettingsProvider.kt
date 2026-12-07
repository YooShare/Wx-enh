package dev.yoo.hooks.items.yooextra

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class MessageDetailsSettingsProvider : SimpleFeatureSettingsProvider(
    FEATURE_ID,
    "消息显示时间",
    "消息内容下方显示时间、类型，支持点击查看详情与四方向间距",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
) {
    companion object {
        const val FEATURE_ID = "yoo_message_time"
    }
}
