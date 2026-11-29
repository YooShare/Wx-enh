package dev.yoo.hooks.items.payment.fakebalance

import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class FakeWalletBalanceSettingsProvider : SimpleFeatureSettingsProvider(
    FakeWalletBalanceFeature.ID,
    "伪造零钱",
    "自定义零钱、零钱通和经营账户显示",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
