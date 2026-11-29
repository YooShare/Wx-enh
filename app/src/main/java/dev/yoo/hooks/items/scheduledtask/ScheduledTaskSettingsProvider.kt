package dev.yoo.hooks.items.scheduledtask

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class ScheduledTaskSettingsProvider : SimpleFeatureSettingsProvider(
    ScheduledTaskFeature.ID,
    "定时任务",
    "按计划时间发送聊天消息，支持多内容、多时刻与重复计划",
    FeatureSettingsProvider.CATEGORY_ENHANCE
)
