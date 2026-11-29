package dev.yoo.hooks.items.autoreply

import dev.yoo.event.Events
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.items.script.ScriptNewFriendHook
import dev.yoo.utils.HLog

class AutoReplyFeature : BaseFeature() {
    override fun featureId(): String = ID

    override fun name(): String = "自动回复"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(AutoReplySettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        subscribe(Events.DexReady::class.java) {
            val observe = WeChatApis.message().observe()
            if (observe == null) {
                HLog.e("$TAG 消息观察 API 未就绪")
            } else {
                trackSubscription(observe.subscribe { message ->
                    AutoReplyRuntime.handleMessage(context.hostContext(), message)
                })
            }
            ScriptNewFriendHook.install(context)
            trackSubscription(ScriptNewFriendHook.subscribe { event ->
                AutoReplyRuntime.handleNewFriend(context.hostContext(), event.wxid, event.ticket, event.scene)
            })
        }
    }

    companion object {
        const val ID = "auto_reply"
        private const val TAG = "[Yoo:AutoReply]"
    }
}
