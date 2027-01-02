package dev.yoo.hooks.items.yooextra

import dev.yoo.hooks.items.chattime.ChatTimeStyleRuntime
import dev.yoo.hooks.items.chattime.ChatTimeStyleSettings
import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.preferences.YooStorage

/** 安装消息时间、详情点击和转发记录消息类型。 */
class MessageDetailsFeature : BaseFeature() {
    private var hooker: MessageDetailsHooks? = null
    private var chatTimeRuntime: ChatTimeStyleRuntime? = null

    override fun featureId(): String = ID
    override fun name(): String = "消息显示时间"

    override fun onFeatureInit(context: FeatureContext) {
        YooExtraSettings.migrateMessageDetailsPreferences(context.hostContext())
        migrateLegacyChatTimeEnable(context)
        registerSettingsProvider(MessageDetailsSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        chatTimeRuntime?.destroy()
        val timeRuntime = ChatTimeStyleRuntime(context)
        chatTimeRuntime = timeRuntime
        hooker = createMessageDetailsHooks(context, ::logError)
        scheduleChatTimeInstall(timeRuntime)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) {
            scheduleInstall()
            scheduleChatTimeInstall(timeRuntime)
        }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        hooker?.destroy()
        hooker = null
        chatTimeRuntime?.destroy()
        chatTimeRuntime = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) { hooker?.installMessageDetails() == true }
        DexInstallScheduler.schedule("$ID:record_types", "聊天记录消息类型") {
            hooker?.installForwardedRecordTypes() == true
        }
    }

    private fun scheduleChatTimeInstall(runtime: ChatTimeStyleRuntime) {
        if (!runtime.isActive()) return
        DexInstallScheduler.schedule(runtime.schedulerKey, "会话时间样式") { runtime.install() }
    }

    private fun migrateLegacyChatTimeEnable(context: FeatureContext) {
        val prefs = YooStorage.preferences(context.hostContext(), ChatTimeStyleSettings.PREFS_NAME)
        val legacyEnabled = context.configStore().getGlobalBoolean(
            ChatTimeStyleSettings.LEGACY_FEATURE_ID + "_enabled", true
        )
        ChatTimeStyleSettings.migrateLegacyGlobalEnable(prefs, legacyEnabled)
    }

    companion object {
        const val ID = MessageDetailsSettingsProvider.FEATURE_ID
    }
}

/** Lifecycle owned by the assembled message-details feature. */
internal interface MessageDetailsHooks {
    fun installMessageDetails(): Boolean
    fun installForwardedRecordTypes(): Boolean
    fun destroy()
}
