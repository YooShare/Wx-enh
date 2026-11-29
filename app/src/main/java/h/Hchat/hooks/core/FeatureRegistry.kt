package h.Hchat.hooks.core

import h.Hchat.hooks.api.core.WechatApiFeature
import h.Hchat.hooks.items.antirecall.AntiRecallFeature
import h.Hchat.hooks.items.musicorder.QQMusicOrderFeature
import h.Hchat.hooks.items.moments.SnsAntiRecallFeature
import h.Hchat.hooks.items.settings.SettingsFeature

/** 微信 8.0.78 API102 专版：仅安装下列五项能力。 */
object FeatureRegistry {
    @JvmStatic
    fun createDefaultManager(): FeatureManager = FeatureManager()
        .register(SettingsFeature())
        .register(WechatApiFeature())
        .register(AntiRecallFeature())
        .register(QQMusicOrderFeature())
        .register(SnsAntiRecallFeature())
}
