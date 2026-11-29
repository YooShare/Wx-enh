package dev.yoo.hooks.items.keywordnotify

import dev.yoo.event.Events
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog

class KeywordNotificationFeature : BaseFeature() {
    override fun featureId(): String = ID

    override fun name(): String = "关键词通知"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(KeywordNotificationSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        subscribe(Events.DexReady::class.java) {
            val observe = WeChatApis.message().observe()
            if (observe == null) {
                HLog.e("$TAG 消息观察 API 未就绪")
                return@subscribe
            }
            trackSubscription(observe.subscribe { message ->
                KeywordNotificationRuntime.handleMessage(context.hostContext(), message)
            })
        }
        subscribe(Events.MessageBlocked::class.java) { event ->
            KeywordNotificationRuntime.handleBlockedMessage(context.hostContext(), event)
        }
    }

    companion object {
        const val ID = "keyword_notification"
        private const val TAG = "[Yoo:KeywordNotification]"
    }
}
