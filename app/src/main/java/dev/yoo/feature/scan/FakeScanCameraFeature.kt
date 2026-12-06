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
import dev.yoo.utils.KavaReflector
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

    override fun onFeatureDestroy(context: FeatureContext) {
        hooker?.destroy()
        hooker = null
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

    @Volatile private var qbarStringHandlerInstalled = false
    @Volatile private var active = true
    private var handlerUnhook: XC_MethodHook.Unhook? = null

    @Synchronized
    fun destroy() {
        active = false
        runCatching { HookRegistry.get().unhook(handlerUnhook) }
        handlerUnhook = null
        qbarStringHandlerInstalled = false
    }

    @Synchronized
    fun install(allowDexSearch: Boolean): Boolean {
        if (!active) return false
        if (qbarStringHandlerInstalled && handlerUnhook != null) return true
        val method = locateQBarStringHandlerMethods(allowDexSearch).singleOrNull() ?: return false
        return try {
            handlerUnhook = checkNotNull(HookRegistry.get().hook(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!active || !isEnabled()) return
                    dev.yoo.scan.ScanSourcePolicy.patch(param.args)
                }
            })) { "QBarStringHandler Hook未返回句柄" }
            qbarStringHandlerInstalled = true
            true
        } catch (e: Throwable) {
            HLog.e("$TAG 安装 QBarStringHandler Hook 失败: ${method.toGenericString()}", e)
            false
        }
    }

    private fun locateQBarStringHandlerMethods(allowDexSearch: Boolean): List<Method> {
        val methodCacheKey = methodCacheKey().takeIf { it.isNotBlank() } ?: return emptyList()
        val cached = DexMethodCache.loadList(
            methodPrefs, methodCacheKey, context.hostClassLoader(), CACHE_QBAR_STRING_HANDLER_METHODS
        ).distinct()
        val storedCount = methodPrefs.getString(CACHE_QBAR_STRING_HANDLER_METHODS, "")
            .orEmpty().lineSequence().count { it.isNotBlank() }
        if (storedCount == 1 && cached.size == 1 && cached.all(::isQBarStringHandlerMethod)) return cached
        DexMethodCache.clear(methodPrefs, methodCacheKey, CACHE_QBAR_STRING_HANDLER_METHODS)
        if (!allowDexSearch) return emptyList()
        val methods = findMethodsByExactStrings("MicroMsg.QBarStringHandler", "key_offline_scan_show_tips")
            .filter { isQBarStringHandlerMethod(it) }
            .filter { context.dexFinder().hostProfile != null || hasDynamicQBarRoleEvidence(it) }
            .distinct()
        if (methods.size != 1) {
            if (methods.size > 1) HLog.e("$TAG QBarStringHandler存在歧义: ${methods.size}")
            return emptyList()
        }
        DexMethodCache.saveList(methodPrefs, methodCacheKey, CACHE_QBAR_STRING_HANDLER_METHODS, methods)
        return methods
    }

    private fun methodCacheKey(): String {
        if (!DexMethodCache.ensureSchema(methodPrefs, CACHE_SCHEMA)) return ""
        return DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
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
            ).mapNotNull { data ->
                runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }
        }.getOrElse {
            HLog.e("$TAG 精确定位 QBarStringHandler 失败(${strings.joinToString()}): ${it.message}", it)
            emptyList()
        }
    }

    private fun isQBarStringHandlerMethod(method: Method): Boolean {
        val types = method.parameterTypes
        val profile = context.dexFinder().hostProfile
        if (profile == null) return isDynamicQBar16Contract(method)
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

    private fun isDynamicQBar16Contract(method: Method): Boolean {
        val types = method.parameterTypes
        if (method.declaringClass.isInterface || Modifier.isStatic(method.modifiers) ||
            Modifier.isAbstract(method.modifiers) || method.isBridge ||
            method.returnType != Void.TYPE || types.size != 16
        ) return false
        // This is the complete known 16-argument shape, not a param-count heuristic.
        // No complete 15-argument tail contract is present in our verified samples.
        if (types[0] != Activity::class.java || types[1] != String::class.java ||
            types[2] != Integer.TYPE || types[3] != Integer.TYPE || types[4] != Integer.TYPE ||
            types[5] != String::class.java || types[6] != Integer.TYPE || types[7] != Integer.TYPE ||
            types[9].name != "com.tencent.mm.plugin.scanner.view.s" ||
            types[10] != android.os.Bundle::class.java || types[11] != java.lang.Boolean.TYPE ||
            types[12] != Integer.TYPE || types[13] != java.lang.Boolean.TYPE ||
            types[14].name != "com.tencent.qbar.ScanIdentifyReportInfo"
        ) return false
        val callbackMethods = methodsRecursive(types[8]).filter(::isQBarCallbackMethod)
        if (callbackMethods.isEmpty()) return false
        val resultType = types[15]
        if (resultType.isPrimitive || resultType.isArray || resultType == Any::class.java) return false
        val resultMethods = methodsRecursive(resultType)
        return resultMethods.any { it.name == "parseFrom" && it.parameterTypes.contentEquals(arrayOf(ByteArray::class.java)) } &&
            resultMethods.any { it.name == "toByteArray" && it.parameterTypes.isEmpty() && it.returnType == ByteArray::class.java }
    }

    private fun isQBarCallbackMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE &&
            types.size == 2 && types[0] == Integer.TYPE && types[1] == android.os.Bundle::class.java
    }

    private fun hasDynamicQBarRoleEvidence(method: Method): Boolean {
        return runCatching {
            val data = context.dexKitBridge().getMethodData(method) ?: return@runCatching false
            // Keep the known scanUIScene/source/getA8KeyScene role log as well as
            // the exact double anchor. Signature length alone cannot prove roles.
            val roleLog = data.usingStrings.any { text ->
                text.contains("scanUIScene: %d, source:%d") && text.contains("getA8KeyScene: %d")
            }
            roleLog && data.invokes.any { invoke ->
                val callback = runCatching { invoke.getMethodInstance(context.hostClassLoader()) }.getOrNull()
                callback != null && callback.declaringClass.isAssignableFrom(method.parameterTypes[8]) &&
                    isQBarCallbackMethod(callback)
            }
        }.getOrElse {
            HLog.e("$TAG 校验QBar参数角色失败: ${method.toGenericString()}", it)
            false
        }
    }

    private fun methodsRecursive(clazz: Class<*>): List<Method> {
        val methods = ArrayList<Method>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            methods.addAll(KavaReflector.declaredMethods(current))
            current = current.superclass
        }
        return methods.distinctBy { it.name to it.parameterTypes.toList() }
    }

    private fun isEnabled(): Boolean {
        return prefs.getBoolean(FakeScanCameraSettings.KEY_ENABLE, FakeScanCameraSettings.DEFAULT_ENABLE)
    }

    companion object {
        private const val TAG = "[Yoo:ScanCamera]"
        private const val CACHE_SCHEMA = "qbar16-dynamic-role-contract-v1"
        private const val CACHE_QBAR_STRING_HANDLER_METHODS = "qbar_string_handler_methods"
    }
}
