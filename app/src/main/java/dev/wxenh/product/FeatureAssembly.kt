package dev.wxenh.product

import dev.yoo.hooks.api.core.WechatApiFeature
import dev.yoo.hooks.core.FeatureManager
import dev.wxenh.feature.antirecall.AntiRecallFeature
import dev.wxenh.feature.scan.FakeScanCameraFeature
import dev.wxenh.feature.input.InputHintFeature
import dev.yoo.hooks.items.moments.RemoveMomentsAdsFeature
import dev.yoo.hooks.items.moments.SnsAntiRecallFeature
import dev.wxenh.feature.music.QQMusicOrderFeature
import dev.wxenh.feature.terminate.QuickTerminateFeature
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskFeature
import dev.yoo.hooks.items.script.ScriptPluginFeature
import dev.yoo.hooks.items.settings.SettingsFeature
import dev.wxenh.feature.gesture.SwipeQuoteFeature

/** Product assembly is separate from compatibility APIs and retained host adapters. */
object FeatureAssembly {
    @JvmStatic
    fun create(): FeatureManager = FeatureManager()
        .register(SettingsFeature())
        .register(WechatApiFeature())
        .register(AntiRecallFeature())
        .register(QQMusicOrderFeature())
        .register(SnsAntiRecallFeature())
        .register(ScheduledTaskFeature())
        .register(QuickTerminateFeature())
        .register(ScriptPluginFeature())
        .register(SwipeQuoteFeature())
        .register(RemoveMomentsAdsFeature())
        .register(InputHintFeature())
        .register(FakeScanCameraFeature())
}
