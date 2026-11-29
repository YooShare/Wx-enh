package dev.yoo.hooks.items.yooextra

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class GroupMemberHistorySettingsProvider : SimpleFeatureSettingsProvider(
    FEATURE_ID,
    "历史发言记录",
    "在群成员资料页查看历史发言记录",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
) {
    companion object {
        const val FEATURE_ID = "yoo_group_member_history"
    }
}
