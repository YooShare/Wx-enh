package dev.yoo.hooks.items.yooextra

import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext

/** 独立接入已有消息详情实现；不安装 YooExtra 的群历史、红包或网页扩展。 */
class MessageDetailsFeature : BaseFeature() {
    private var hooker: MessageDetailsHooks? = null

    override fun featureId(): String = ID
    override fun name(): String = "消息显示时间"

    override fun onFeatureInit(context: FeatureContext) {
        YooExtraSettings.migrateMessageDetailsPreferences(context.hostContext())
        registerSettingsProvider(MessageDetailsSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        hooker = createMessageDetailsHooks(context, ::logError)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) { scheduleInstall() }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        hooker?.destroy()
        hooker = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) { hooker?.installMessageDetails() == true }
        DexInstallScheduler.schedule("$ID:record_types", "聊天记录消息类型") {
            hooker?.installForwardedRecordTypes() == true
        }
    }

    companion object {
        const val ID = MessageDetailsSettingsProvider.FEATURE_ID
    }
}

/** The dedicated feature cannot call the aggregate install() entry point. */
internal interface MessageDetailsHooks {
    fun installMessageDetails(): Boolean
    fun installForwardedRecordTypes(): Boolean
    fun destroy()
}
