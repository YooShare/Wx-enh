package dev.wxenh.product

import h.Hchat.hooks.api.core.WechatApiFeature
import h.Hchat.hooks.core.FeatureManager
import dev.wxenh.feature.antirecall.AntiRecallFeature
import dev.wxenh.feature.scan.FakeScanCameraFeature
import dev.wxenh.feature.input.InputHintFeature
import h.Hchat.hooks.items.moments.RemoveMomentsAdsFeature
import h.Hchat.hooks.items.moments.SnsAntiRecallFeature
import dev.wxenh.feature.music.QQMusicOrderFeature
import dev.wxenh.feature.terminate.QuickTerminateFeature
import h.Hchat.hooks.items.scheduledtask.ScheduledTaskFeature
import h.Hchat.hooks.items.script.ScriptPluginFeature
import h.Hchat.hooks.items.settings.SettingsFeature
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
