package dev.yoo.hooks.items.emojilimit

import dev.yoo.compat.DynamicFeatureContracts
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.dexkit.WxEnhFeatureLocator
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.SimpleFeatureSettingsProvider

class EmojiCollectionLimitFeature : BaseFeature() {
    @Volatile private var installed = false
    override fun featureId() = ID
    override fun name() = "扩展表情收藏上限"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(object : SimpleFeatureSettingsProvider(
            ID, name(), "将本机收藏上限提高到 5000", FeatureSettingsProvider.CATEGORY_PRACTICAL
        ) {})
    }

    override fun onFeatureInstall(context: FeatureContext) {
        DexInstallScheduler.schedule(ID, name()) { installLimitHook(context) }
    }

    override fun onFeatureDestroy(context: FeatureContext) { installed = false }

    @Synchronized
    private fun installLimitHook(context: FeatureContext): Boolean {
        if (installed) return true
        val method = WxEnhFeatureLocator.emojiLimit(context) ?: return false
        return try {
            val config = context.configStore()
            checkNotNull(HookRegistry.get().hook(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (config.getBoolean(ID, KEY_ENABLED, DEFAULT_ENABLED)) param.result = EXPANDED_LIMIT
                }
            })) { "收藏上限Hook没有返回句柄" }
            installed = true
            true
        } catch (failure: Throwable) {
            DynamicFeatureContracts.rethrowCancellation(failure)
            logError("收藏上限Hook安装失败: ${method.toGenericString()}", failure)
            false
        }
    }

    companion object {
        const val ID = "emoji_collection_limit"
        const val KEY_ENABLED = "enabled"
        const val DEFAULT_ENABLED = false
        private const val EXPANDED_LIMIT = 5000
    }
}
