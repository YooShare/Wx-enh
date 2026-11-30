package dev.yoo.feature.scan


import dev.yoo.hooks.items.fakescancamera.FakeScanCameraSettings
import android.app.Activity
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.HLog
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class FakeScanCameraFeature : BaseFeature() {
    private var hooker: FakeScanCameraHooker? = null

    override fun featureId(): String = ID

    override fun name(): String = "模拟相机扫码"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(FakeScanCameraSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        hooker = FakeScanCameraHooker(context)
        if (hooker?.install(allowDexSearch = false) != true) {
            scheduleInstall()
        }
        subscribe(Events.DexReady::class.java) {
            scheduleInstall()
        }
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name(), priority = -100) {
            hooker?.install(allowDexSearch = true) == true
        }
    }

    companion object {
        const val ID = "fake_scan_camera"
    }
}

private class FakeScanCameraHooker(
    private val context: FeatureContext
) {
    private val prefs = YooStorage.preferences(context.hostContext(), FakeScanCameraSettings.PREFS_NAME)
    private val methodPrefs = DexMethodCache.prefs(context.hostContext(), "Yoo_fake_scan_camera_method_cache")

    @Volatile
    private var qbarStringHandlerInstalled = false

    @Synchronized
    fun install(allowDexSearch: Boolean): Boolean {
        if (qbarStringHandlerInstalled) return true
        var installedAny = false
        locateQBarStringHandlerMethods(allowDexSearch).forEach { method ->
            try {
                HookRegistry.get().hook(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!isEnabled()) return
                        dev.yoo.scan.ScanSourcePolicy.patch(param.args)
                    }
                })
                qbarStringHandlerInstalled = true
                installedAny = true
            } catch (e: Throwable) {
                HLog.e("$TAG 安装 QBarStringHandler Hook 失败: ${e.message}", e)
            }
        }
        return installedAny || qbarStringHandlerInstalled
    }

    private fun locateQBarStringHandlerMethods(allowDexSearch: Boolean): List<Method> {
        val methodCacheKey = methodCacheKey()
        DexMethodCache.loadList(methodPrefs, methodCacheKey, context.hostClassLoader(), CACHE_QBAR_STRING_HANDLER_METHODS)
            .filter { isQBarStringHandlerMethod(it) }
            .takeIf { it.isNotEmpty() }
            ?.let { return it }
        if (!allowDexSearch) return emptyList()
        val methods = findMethodsByExactStrings("MicroMsg.QBarStringHandler", "key_offline_scan_show_tips")
            .filter { isQBarStringHandlerMethod(it) }
            .distinctBy { it.toGenericString() }
        if (methods.isNotEmpty()) {
            DexMethodCache.saveList(methodPrefs, methodCacheKey, CACHE_QBAR_STRING_HANDLER_METHODS, methods)
        } else {
            DexMethodCache.clear(methodPrefs, methodCacheKey, CACHE_QBAR_STRING_HANDLER_METHODS)
        }
        return methods
    }

    private fun methodCacheKey(): String {
        return DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
            .takeIf { it.isNotBlank() }
            ?.let { "$it|$CACHE_SCHEMA" }
            .orEmpty()
    }

    private fun findMethodsByExactStrings(vararg strings: String): List<Method> {
        return runCatching {
            context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(
                        MethodMatcher().apply {
                            usingEqStrings(*strings)
                        }
                    )
                }
            ).mapNotNull { it.getMethodInstance(context.hostClassLoader()) }
        }.getOrElse {
            HLog.e("$TAG 精确定位 QBarStringHandler 失败(${strings.joinToString()}): ${it.message}", it)
            emptyList()
        }
    }

    private fun isQBarStringHandlerMethod(method: Method): Boolean {
        val types = method.parameterTypes
        val profile = context.dexFinder().hostProfile ?: return false
        // Check this version's complete native contract, including cache restoration.
        return method.declaringClass.name == profile.qbarHandlerClassName &&
            !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.name == "g" && method.returnType == java.lang.Void.TYPE && types.size == 16 &&
            types[0] == Activity::class.java &&
            types[1] == String::class.java &&
            types[2] == Int::class.javaPrimitiveType &&
            types[3] == Int::class.javaPrimitiveType &&
            types[4] == Int::class.javaPrimitiveType &&
            types[5] == String::class.java &&
            types[6] == Int::class.javaPrimitiveType &&
            types[7] == Int::class.javaPrimitiveType &&
            types[8].name == profile.qbarCallbackClassName &&
            types[9].name == "com.tencent.mm.plugin.scanner.view.s" &&
            types[10] == android.os.Bundle::class.java &&
            types[11] == Boolean::class.javaPrimitiveType &&
            types[12] == Int::class.javaPrimitiveType &&
            types[13] == Boolean::class.javaPrimitiveType &&
            types[14].name == "com.tencent.qbar.ScanIdentifyReportInfo" &&
            types[15].name == profile.qbarResultClassName
    }

    private fun isEnabled(): Boolean {
        return prefs.getBoolean(FakeScanCameraSettings.KEY_ENABLE, FakeScanCameraSettings.DEFAULT_ENABLE)
    }

    companion object {
        private const val TAG = "[Yoo:ScanCamera]"
        private const val CACHE_SCHEMA = "wxenh_qbar16_source_contract_v2"
        private const val CACHE_QBAR_STRING_HANDLER_METHODS = "qbar_string_handler_methods"
    }
}
