package dev.wxenh.product

import h.Hchat.hooks.api.core.WechatApiFeature
import h.Hchat.hooks.core.FeatureManager
import h.Hchat.hooks.items.antirecall.AntiRecallFeature
import h.Hchat.hooks.items.fakescancamera.FakeScanCameraFeature
import h.Hchat.hooks.items.inputhint.InputHintFeature
import h.Hchat.hooks.items.moments.RemoveMomentsAdsFeature
import h.Hchat.hooks.items.moments.SnsAntiRecallFeature
import h.Hchat.hooks.items.musicorder.QQMusicOrderFeature
import h.Hchat.hooks.items.quickterminate.QuickTerminateFeature
import h.Hchat.hooks.items.scheduledtask.ScheduledTaskFeature
import h.Hchat.hooks.items.script.ScriptPluginFeature
import h.Hchat.hooks.items.settings.SettingsFeature
import h.Hchat.hooks.items.swipequote.SwipeQuoteFeature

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
