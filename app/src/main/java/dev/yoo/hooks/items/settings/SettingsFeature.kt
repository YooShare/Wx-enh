package dev.yoo.hooks.items.settings

import dev.yoo.crash.CrashReportSettingsProvider
import dev.yoo.dexkit.SettingsDexFinder
import dev.yoo.hooks.api.ui.SettingsInjector
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.Feature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.items.quickread.QuickMarkReadRuntime
import dev.wxenh.feature.terminate.QuickTerminateRuntime
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.utils.HLog

/**
 * 微信内设置入口注入功能。
 */
class SettingsFeature : Feature {
    override fun featureId(): String = ID

    override fun name(): String = "设置入口"

    @Throws(Throwable::class)
    override fun onInit(context: FeatureContext) {
        // This build keeps its sole entry in WeChat's native Settings page.
    }

    @Throws(Throwable::class)
    override fun install(context: FeatureContext) {
        DexInstallScheduler.runDexKitTask {
            installSettingsHook(context)
        }
    }

    private fun installSettingsHook(context: FeatureContext) {
        try {
            val settingsDexFinder = SettingsDexFinder(
                context.dexKitBridge(),
                context.hostClassLoader(),
                context.hostContext()
            )
            val entrySettings = SettingsEntrySettings(context.hostContext())
            // Install the shared plus-menu hook once; only QuickTerminate is exposed.
            settingsDexFinder.resolveAll(true)

            val injector = SettingsInjector(
                context.hostContext(),
                context.hostClassLoader(),
                settingsDexFinder,
                entrySettings
            )
            injector.hookSettings()
        } catch (e: Throwable) {
            HLog.e("[Yoo:Settings] 设置入口安装失败", e)
        }
    }

    companion object {
        const val ID = "settings"
    }
}

class SettingsEntryProvider : FeatureSettingsProvider {
    override fun featureId(): String = SettingsFeature.ID

    override fun title(): String = "入口设置"

    override fun subtitle(): String = "控制加号菜单和长按加号入口"

    override fun category(): String = FeatureSettingsProvider.CATEGORY_PRACTICAL
}

class PluginAgentEntryProvider : FeatureSettingsProvider {
    override fun featureId(): String = ID

    override fun title(): String = "插件 Agent 入口"

    override fun subtitle(): String = "控制右上角加号菜单中的 Agent 入口"

    override fun category(): String = FeatureSettingsProvider.CATEGORY_PRACTICAL

    companion object {
        const val ID = "plugin_agent_entry"
    }
}
