package dev.yoo.feature.scan

import dev.yoo.hooks.items.fakescancamera.FakeScanCameraSettings
import dev.yoo.compat.DynamicFeatureContracts
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.dexkit.WxEnhFeatureLocator
import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.HLog

class FakeScanCameraFeature : BaseFeature() {
    private var hooker: FakeScanCameraHooker? = null

    override fun featureId(): String = ID
    override fun name(): String = "模拟相机扫码"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(FakeScanCameraSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        hooker = FakeScanCameraHooker(context)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) { scheduleInstall() }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        hooker = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name(), priority = -100) { hooker?.install() == true }
    }

    companion object { const val ID = "fake_scan_camera" }
}

private class FakeScanCameraHooker(private val context: FeatureContext) {
    private val prefs = YooStorage.preferences(context.hostContext(), FakeScanCameraSettings.PREFS_NAME)
    @Volatile private var installed = false

    @Synchronized
    fun install(): Boolean {
        if (installed) return true
        val method = WxEnhFeatureLocator.qbar(context, allowDexSearch = true) ?: return false
        return try {
            checkNotNull(HookRegistry.get().hook(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (prefs.getBoolean(FakeScanCameraSettings.KEY_ENABLE, FakeScanCameraSettings.DEFAULT_ENABLE)) {
                        dev.yoo.scan.ScanSourcePolicy.patch(param.args)
                    }
                }
            })) { "QBar Hook没有返回句柄" }
            installed = true
            true
        } catch (failure: Throwable) {
            DynamicFeatureContracts.rethrowCancellation(failure)
            HLog.e("[Yoo:ScanCamera] 安装 QBar Hook 失败: ${method.toGenericString()}", failure)
            false
        }
    }
}
