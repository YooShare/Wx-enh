package h.Hchat.hooks.core

import h.Hchat.hooks.api.core.WechatApiFeature
import h.Hchat.hooks.items.antirecall.AntiRecallFeature
import h.Hchat.hooks.items.musicorder.QQMusicOrderFeature
import h.Hchat.hooks.items.moments.SnsAntiRecallFeature
import h.Hchat.hooks.items.settings.SettingsFeature
import h.Hchat.hooks.items.scheduledtask.ScheduledTaskFeature
import h.Hchat.hooks.items.quickterminate.QuickTerminateFeature
import h.Hchat.hooks.items.script.ScriptPluginFeature

/** Wx-enh: scoped WeChat 8.0.78 components and the six requested user-facing features. */
object FeatureRegistry {
    @JvmStatic
    fun createDefaultManager(): FeatureManager = FeatureManager()
        .register(SettingsFeature())
        .register(WechatApiFeature())
        .register(AntiRecallFeature())
        .register(QQMusicOrderFeature())
        .register(SnsAntiRecallFeature())
        .register(ScheduledTaskFeature())
        .register(QuickTerminateFeature())
        .register(ScriptPluginFeature())
}
