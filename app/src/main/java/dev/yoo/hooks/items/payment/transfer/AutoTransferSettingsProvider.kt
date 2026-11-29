package dev.yoo.hooks.items.payment.transfer

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class AutoTransferSettingsProvider : SimpleFeatureSettingsProvider(
    AutoTransferFeature.ID,
    "自动收款",
    "自动领取微信转账",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
