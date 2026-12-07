package dev.yoo.product

import dev.yoo.hooks.api.core.WechatApiFeature
import dev.yoo.hooks.core.FeatureManager
import dev.yoo.feature.antirecall.AntiRecallFeature
import dev.yoo.feature.scan.FakeScanCameraFeature
import dev.yoo.feature.input.InputHintFeature
import dev.yoo.hooks.items.moments.RemoveMomentsAdsFeature
import dev.yoo.hooks.items.moments.SnsAntiRecallFeature
import dev.yoo.feature.music.QQMusicOrderFeature
import dev.yoo.feature.terminate.QuickTerminateFeature
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskFeature
import dev.yoo.hooks.items.script.ScriptPluginFeature
import dev.yoo.hooks.items.settings.SettingsFeature
import dev.yoo.feature.gesture.SwipeQuoteFeature
import dev.yoo.hooks.items.typingreport.TypingReportBlockFeature
import dev.yoo.hooks.items.callmedialimit.CallMediaLimitFeature
import dev.yoo.hooks.items.emojisave.EmojiSaveFeature
import dev.yoo.hooks.items.profileid.ProfileIdFeature
import dev.yoo.hooks.items.gameemoji.GameEmojiFeature
import dev.yoo.hooks.items.chattime.ChatTimeStyleFeature
import dev.yoo.hooks.items.statuslimit.StatusTextLimitFeature
import dev.yoo.hooks.items.yooextra.MessageDetailsFeature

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
        .register(TypingReportBlockFeature())
        .register(CallMediaLimitFeature())
        .register(EmojiSaveFeature())
        .register(ProfileIdFeature())
        .register(GameEmojiFeature())
        .register(MessageDetailsFeature())
        .register(ChatTimeStyleFeature())
        .register(StatusTextLimitFeature())
}
