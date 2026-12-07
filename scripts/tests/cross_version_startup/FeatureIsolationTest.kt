package dev.yoo.tests

import dev.yoo.dexkit.SettingsDexFinder
import dev.yoo.hooks.api.ui.SettingsInjector
import dev.yoo.hooks.core.*
import dev.yoo.hooks.items.settings.SettingsFeature
import java.util.concurrent.CancellationException

private var checks = 0
private fun verify(condition: Boolean, reason: String) {
    checks++
    check(condition) { reason }
}
private inline fun cancelled(reason: String, action: () -> Unit) {
    var propagated = false
    try { action() } catch (_: CancellationException) { propagated = true }
    verify(propagated, reason)
}
private open class Probe(private val id: String) : Feature {
    var initialized = 0
    var installed = 0
    var notified = 0
    var destroyed = 0
    var phase = ""
    var error: Throwable = IllegalStateException("injected feature failure")
    override fun featureId(): String { if (phase == "id") throw error; return id }
    override fun name(): String { if (phase == "name") throw error; return id }
    override fun onInit(context: FeatureContext) { initialized++; if (phase == "init") throw error }
    override fun isEnabled(context: FeatureContext): Boolean { if (phase == "enabled") throw error; return phase != "disabled" }
    override fun install(context: FeatureContext) { installed++; if (phase == "install") throw error }
    override fun onConfigChanged(context: FeatureContext, key: String?) { notified++; if (phase == "notify") throw error }
    override fun onDestroy(context: FeatureContext) { destroyed++; if (phase == "destroy") throw error }
}
private fun resetSettings() {
    DexInstallScheduler.reset()
    SettingsDexFinder.reset()
    SettingsInjector.reset()
}

fun main() {
    val context = FeatureContext()
    DexInstallScheduler.reset()
    val initFailure = Probe("init").apply { phase = "init" }
    val configFailure = Probe("config").apply { phase = "enabled" }
    val disabled = Probe("disabled").apply { phase = "disabled" }
    val hookFailure = Probe("hook").apply { phase = "install" }
    val identityFailure = Probe("identity")
    val healthy = Probe("healthy")
    val manager = FeatureManager()
    listOf(initFailure, configFailure, disabled, hookFailure, identityFailure, healthy).forEach(manager::register)
    manager.installAll(context)
    verify(initFailure.installed == 0, "onInit failure skipped")
    verify(configFailure.installed == 0, "throwing enable check must not default to enabled")
    verify(disabled.installed == 0, "disabled feature skipped")
    verify(hookFailure !in manager.installedFeatures(), "failed installation not recorded installed")
    verify(healthy.installed == 1 && identityFailure.installed == 1, "later independent features install")
    verify(DexInstallScheduler.ready == 1, "bridge readiness still published after ordinary feature failure")
    identityFailure.phase = "id"
    manager.notifyConfigChanged(context, "healthy", "enabled")
    verify(healthy.notified == 1 && identityFailure.notified == 0, "featureId exception isolated during targeted config notification")
    healthy.phase = "notify"
    manager.notifyConfigChanged(context, null, "enabled")
    verify(identityFailure.notified == 1 && healthy.notified == 2, "broadcast notification remains independent")

    for (phase in listOf("name", "init", "enabled", "install")) {
        DexInstallScheduler.reset()
        val cancel = Probe("cancel").apply { this.phase = phase; error = CancellationException(phase) }
        val later = Probe("later")
        cancelled("$phase cancellation propagates") { FeatureManager().register(cancel).register(later).installAll(context) }
        verify(later.installed == 0 && DexInstallScheduler.ready == 0, "cancellation does not continue installation or announce readiness")
    }
    for (phase in listOf("id", "notify", "destroy")) {
        val cancel = Probe("cancel")
        val local = FeatureManager().register(cancel)
        local.installAll(context)
        cancel.phase = phase
        cancel.error = CancellationException(phase)
        cancelled("$phase cancellation propagates") {
            if (phase == "destroy") local.destroyAll(context) else local.notifyConfigChanged(context, "cancel", "key")
        }
    }

    resetSettings()
    var settings = SettingsFeature()
    SettingsDexFinder.coreReady = false
    settings.install(context)
    verify(SettingsInjector.coreCalls == 0 && SettingsInjector.plusCalls == 1, "core miss does not suppress early plus installation")
    verify("settings.topbar" in DexInstallScheduler.tasks && "settings.plus" in DexInstallScheduler.installed, "only failed part queued; plus success recorded")
    verify(DexInstallScheduler.tasks.getValue("settings.topbar").stage == DexInstallScheduler.Stage.BRIDGE, "retry uses existing scheduler readiness")
    SettingsDexFinder.coreReady = true
    SettingsInjector.coreOk = false
    verify(!DexInstallScheduler.retry("settings.topbar") && "settings.topbar" !in DexInstallScheduler.installed, "hook false is not recorded installed")
    SettingsInjector.coreOk = true
    verify(DexInstallScheduler.retry("settings.topbar"), "core later recovers")
    val calls = SettingsInjector.coreCalls
    verify(DexInstallScheduler.retry("settings.topbar") && SettingsInjector.coreCalls == calls, "successful generation does not duplicate hooks")
    verify(SettingsInjector.plusCalls == 1, "core retry does not reinstall successful plus")
    settings.onDestroy(context)
    HookRegistry.get().unhookAll()
    settings.install(context)
    verify(SettingsInjector.coreCalls == calls + 1 && SettingsInjector.plusCalls == 2, "new installation generation reinstalls both independent parts")

    resetSettings()
    settings = SettingsFeature()
    SettingsInjector.plusOk = false
    settings.install(context)
    verify("settings.topbar" in DexInstallScheduler.installed && "settings.plus" in DexInstallScheduler.tasks, "plus hook failure does not suppress topbar")
    verify("settings.plus" !in DexInstallScheduler.installed, "failed plus hook never marked installed")

    resetSettings()
    settings = SettingsFeature()
    SettingsDexFinder.coreError = IllegalStateException("broken core dex")
    settings.install(context)
    verify(SettingsInjector.plusCalls == 1 && "settings.topbar" in DexInstallScheduler.tasks, "core exception isolated and eligible for bounded retry")
    resetSettings()
    SettingsDexFinder.coreError = CancellationException("unloaded generation")
    cancelled("settings cancellation propagates") { SettingsFeature().install(context) }
    verify(SettingsInjector.plusCalls == 0 && DexInstallScheduler.tasks.isEmpty(), "cancelled settings install cannot register new work")
    println("FeatureIsolationTest: PASS $checks assertions (real manager/settings coordinator; synthetic lifecycle/scheduler fixtures)")
}
