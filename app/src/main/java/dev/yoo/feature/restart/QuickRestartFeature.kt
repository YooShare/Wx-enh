package dev.yoo.feature.restart

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.items.quickterminate.QuickTerminateSettings
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Field
import java.lang.reflect.Method

class QuickRestartFeature : BaseFeature() {
    override fun featureId(): String = ID

    override fun name(): String = "快捷重启"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(QuickRestartSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        if (!QuickRestartRuntime.isEnabled(context.hostContext())) return
        DexInstallScheduler.schedule(ID, name()) { QuickRestartRuntime.resolve(context) }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        QuickRestartRuntime.clear()
    }

    companion object {
        // Preserve the old feature identity and preference namespace for upgrades.
        const val ID = "quick_terminate"
    }
}

object QuickRestartRuntime {
    private const val TAG = "[Yoo:QuickRestart]"
    private const val HELPER_ACTIVITY = "com.tencent.mm.process.KillProcessHelperActivity"
    private const val CACHE_PREFS = "Yoo_quick_restart_dex_cache"
    private const val CACHE_ENTRY = "native_restart.v1"
    private const val CACHE_SCHEMA = "quick-restart-native-v1"

    private data class RestartEntry(val method: Method, val companion: Field)

    @Volatile private var restartEntry: RestartEntry? = null

    @JvmStatic
    fun isEnabled(context: Context?): Boolean {
        if (context == null) return false
        return YooStorage.preferences(context, QuickTerminateSettings.PREFS_NAME)
            .getBoolean(QuickTerminateSettings.KEY_ENABLE, QuickTerminateSettings.DEFAULT_ENABLE)
    }

    internal fun resolve(context: FeatureContext): Boolean {
        return try {
            val host = context.hostContext()
            val loader = context.hostClassLoader()
            val runtimeKey = DexMethodCache.runtimeKey(host, loader, CACHE_SCHEMA)
            if (runtimeKey.isBlank()) return false
            val prefs = DexMethodCache.prefs(host, CACHE_PREFS)
            val helper = KavaReflector.loadClass(HELPER_ACTIVITY, loader) ?: run {
                HLog.e("$TAG 微信原生重启助手类未找到")
                return false
            }

            DexMethodCache.load(prefs, runtimeKey, loader, CACHE_ENTRY)
                ?.let { cached -> entryFor(helper, cached) }
                ?.let { cached ->
                    restartEntry = cached
                    return true
                }
            restartEntry = null
            DexMethodCache.clear(prefs, runtimeKey, CACHE_ENTRY)

            val matches = context.dexKitBridge().findMethod(
                FindMethod().matcher(
                    MethodMatcher().apply {
                        usingEqStrings("MicroMsg.KillProcessHelperActivity", "killAllProcessAndRestartLauncher")
                        paramTypes("android.content.Context", "boolean")
                        returnType("void")
                    }
                )
            ).mapNotNull { result -> result.getMethodInstance(loader) }
                .distinct()
            val method = matches.singleOrNull() ?: run {
                HLog.e("$TAG 微信原生重启入口未唯一命中：count=${matches.size}")
                return false
            }
            val entry = entryFor(helper, method) ?: run {
                HLog.e("$TAG 微信原生重启入口签名或 companion 校验失败")
                return false
            }
            DexMethodCache.save(prefs, runtimeKey, CACHE_ENTRY, entry.method)
            restartEntry = entry
            true
        } catch (failure: Throwable) {
            DexInstallScheduler.rethrowIfCancelled(failure)
            restartEntry = null
            HLog.e("$TAG 微信原生重启入口定位失败", failure)
            false
        }
    }

    internal fun clear() {
        restartEntry = null
    }

    private fun entryFor(helper: Class<*>, method: Method): RestartEntry? {
        if (KavaReflector.isStatic(method) || method.returnType != Void.TYPE ||
            !method.parameterTypes.contentEquals(
                arrayOf(Context::class.java, Boolean::class.javaPrimitiveType)
            )
        ) return null
        val companion = KavaReflector.declaredFields(helper).singleOrNull {
            KavaReflector.isStatic(it) && it.type == method.declaringClass
        } ?: return null
        return RestartEntry(method, companion)
    }

    @JvmStatic
    fun restart(context: Context) {
        if (!isEnabled(context)) return
        val entry = restartEntry
        if (entry == null) {
            HLog.e("$TAG 微信原生重启入口未就绪；首次开启后请重启微信再使用")
            Toast.makeText(context, "快捷重启入口未就绪，请重启微信后再试", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            var activityContext = context
            while (activityContext is ContextWrapper && activityContext !is Activity) {
                activityContext = activityContext.baseContext
            }
            val activity = (activityContext as? Activity)?.takeIf {
                !it.isFinishing && !it.isDestroyed
            } ?: WeChatApis.currentActivity()?.currentActivity()
            check(activity != null && !activity.isFinishing && !activity.isDestroyed) {
                "找不到微信前台页面"
            }
            val receiver = checkNotNull(KavaReflector.readField(entry.companion, null as Any?)) {
                "微信重启 companion 尚未初始化"
            }
            // false skips the helper's optional confirmation prompt; WeChat owns the restart flow.
            KavaReflector.invokeOrThrow(entry.method, receiver, activity, false)
        } catch (failure: Exception) {
            HLog.e("$TAG 调用微信原生重启失败：${entry.method.toGenericString()}", failure)
            Toast.makeText(context, "快捷重启失败，请查看日志", Toast.LENGTH_SHORT).show()
        }
    }
}
