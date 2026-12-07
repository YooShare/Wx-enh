package dev.yoo.hooks.items.settings

import dev.yoo.dexkit.SettingsDexFinder
import dev.yoo.hooks.api.ui.SettingsInjector
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.Feature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.utils.HLog
import java.util.concurrent.CancellationException

/**
 * 微信 8.0.78 (3180) 设置页右上角原生 Wx-enh 文字入口；保留快捷终止加号 Hook。
 */
class SettingsFeature : Feature {
    override fun featureId(): String = ID

    override fun name(): String = "设置入口"

    @Throws(Throwable::class)
    override fun onInit(context: FeatureContext) {
        // This build keeps its sole entry in WeChat's native Settings page.
    }

    private var topBarGeneration = -1L
    private var plusGeneration = -1L

    @Throws(Throwable::class)
    override fun install(context: FeatureContext) {
        // Settings must be ready before its UI is first constructed: try directly through
        // the same serial gate first. Only failed parts join the bounded retry queue.
        DexInstallScheduler.runDexKitTask {
            installOrSchedule(context, topBar = true)
            installOrSchedule(context, topBar = false)
        }
    }

    private fun installOrSchedule(context: FeatureContext, topBar: Boolean) {
        val key = if (topBar) "$ID.topbar" else "$ID.plus"
        if (installPart(context, topBar)) {
            DexInstallScheduler.markInstalled(key)
        } else {
            DexInstallScheduler.schedule(
                key = key,
                label = if (topBar) "设置顶栏" else "快捷终止加号菜单",
                stage = DexInstallScheduler.Stage.BRIDGE,
                priority = if (topBar) -100 else -90
            ) { installPart(context, topBar) }
        }
    }

    private fun installPart(context: FeatureContext, topBar: Boolean): Boolean {
        val generation = HookRegistry.get().installationGeneration()
        if ((if (topBar) topBarGeneration else plusGeneration) == generation) return true
        return try {
            val finder = SettingsDexFinder(
                context.dexKitBridge(), context.hostClassLoader(), context.hostContext()
            )
            val resolved = if (topBar) finder.resolveCore() else finder.resolvePlusMenu()
            if (!resolved) return false // Finder records the missing/ambiguous contract.
            val injector = SettingsInjector(
                context.hostContext(), context.hostClassLoader(), finder,
                SettingsEntrySettings(context.hostContext())
            )
            val installed = if (topBar) injector.hookSettingsTopBar() else injector.hookPlusMenu()
            if (installed) {
                if (topBar) topBarGeneration = generation else plusGeneration = generation
            }
            installed
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) {
            HLog.e("[Yoo:Settings] ${if (topBar) "顶栏" else "加号菜单"}安装失败，等待独立补装", e)
            false
        }
    }

    override fun onDestroy(context: FeatureContext) {
        topBarGeneration = -1L
        plusGeneration = -1L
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
