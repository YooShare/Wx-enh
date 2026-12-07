package fixture

import dev.yoo.compat.DynamicFeatureContracts as Contract
import dev.yoo.compat.WeChatHostProfile
import dev.yoo.dexkit.DexMethodCache as Cache
import dev.yoo.dexkit.WxEnhFeatureLocator as Locator
import dev.yoo.event.Events
import dev.yoo.feature.scan.FakeScanCameraFeature
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.scan.ScanSourcePolicy
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method
import java.util.concurrent.CancellationException

private var assertions = 0
private var cases = 0
private fun ensure(value: Boolean, message: String) { assertions++; check(value) { message } }
private fun m(owner: Class<*>, name: String): Method = owner.declaredMethods.single { it.name == name }
private val sampleOwners = listOf(r84.v::class.java, xc4.v::class.java)
private const val observedRoleLog = "[handleCode-dealQBarString] info ： dealQBarString %s, " +
    "scanUIScene: %d, source:%d, codeType: %s, codeVersion: %s, getA8KeyScene: %d, " +
    "processOfflineScan: %b, networkStatus: %d, isFromScanUI: %b"
private val anchors = arrayOf("MicroMsg.QBarStringHandler", "key_offline_scan_show_tips", observedRoleLog)
private fun reset() {
    Cache.reset(); HookRegistry.reset(); BaseFeature.reset(); YooStorage.enabled = null
    dev.yoo.utils.KavaReflector.blocked.clear(); SchedulerProbe.calls = 0
    DexInstallScheduler.schedules = 0; DexInstallScheduler.lastSuccess = false
}
private fun case(name: String, action: () -> Unit) { reset(); action(); cases++; println("PASS $name") }
private fun add(bridge: DexKitBridge, owner: Class<*> = Handler::class.java, name: String = "g",
                wrapperName: String? = "h", mapperOwner: Class<*> = owner, mapperName: String? = "z",
                strings: Array<String> = anchors): MethodData {
    val body = MethodData(m(owner, name), *strings)
    if (wrapperName != null) {
        val wrapper = MethodData(m(owner, wrapperName))
        wrapper.invokes.add(body)
        if (mapperName != null) wrapper.invokes.add(MethodData(m(mapperOwner, mapperName)))
        body.callers.add(wrapper)
    }
    bridge.entries.add(body)
    return body
}
private fun arguments(source: Any? = 1, scene: Any? = 34, scanUi: Any? = 91): Array<Any?> =
    arrayOf(android.app.Activity(), "native-result", scanUi, source, scene, "QR_CODE", 7, 8,
        Callback(), com.tencent.mm.plugin.scanner.view.RenamedView(), android.os.Bundle(), true,
        -1, false, com.tencent.qbar.ScanIdentifyReportInfo(), Result())

private fun contracts() {
    case("both_apk_16_slot_structures_and_actual_12_slot_wrappers") {
        ensure(Locator.QBAR_ROLE_LOG == observedRoleLog, "production role log equals both observed APK strings")
        for (owner in sampleOwners + Handler::class.java) {
            val body = m(owner, "g")
            ensure(Contract.qbar(body), "full 80/81 and renamed shapes")
            ensure(Contract.qbarWrapper(m(owner, "h"), body), "12-argument wrapper typed against body")
            ensure(Contract.qbarSourceSceneMapper(m(owner, "z"), body), "instance I->I mapper")
            ensure(!Contract.qbarWrapper(m(owner, "fake15"), body), "15 integer caller is not evidence")
            ensure(!Contract.qbarWrapper(m(owner, "wrongCallback"), body), "wrong callback identity rejected")
            for (name in listOf("staticNoise", "nativeNoise", "wrongReturn", "unproven15", "shifted15", "wrongSource")) {
                ensure(!Contract.qbar(m(owner, name)), "unverified layout or method kind rejected: $name")
            }
            ensure(!Contract.qbarSourceSceneMapper(m(owner, "staticMapper"), body), "static mapper rejected")
            ensure(!Contract.qbarSourceSceneMapper(m(owner, "wrongMapper"), body), "wrong mapper result rejected")
            ensure(!Contract.qbarSourceSceneMapper(m(OtherHandler::class.java, "z"), body), "other owner mapper rejected")
        }
        ensure(!Contract.qbarWrapper(m(OtherHandler::class.java, "h"), m(Handler::class.java, "g")), "other owner wrapper rejected")
    }
    case("evidenced_wrapper_forwarding_fixture_preserves_prefix_roles") {
        // Executed synthetic Java forwarding follows the observed DEX. It does not execute APK bytecode.
        for (owner in sampleOwners) {
            val receiver = owner.getDeclaredConstructor().newInstance()
            val body = m(owner, "g")
            val callback = body.parameterTypes[8].getDeclaredConstructor().newInstance()
            val view = body.parameterTypes[9].getDeclaredConstructor().newInstance()
            val activity = android.app.Activity(); val bundle = android.os.Bundle()
            for ((source, scene) in listOf(1 to 34, 0 to 4, 3 to 42, 4 to 30)) {
                val values = arrayOf(activity, "result", source, "code", 7, 8, callback, view, bundle, true, -1, false)
                m(owner, "h").invoke(receiver, *values)
                val out = owner.getField("lastArgs").get(receiver) as Array<*>
                ensure(out.size == 16 && out[2] == 0 && out[3] == source && out[4] == scene, "observed 12->16 source mapping")
                ensure(out[0] === activity && out[8] === callback && out[9] === view && out[10] === bundle, "forwarded host references")
                ensure(out[11] == true && out[12] == -1 && out[13] == false && out[14] == null && out[15] == null, "booleans and trailing nulls")
            }
        }
    }
}

private fun location() {
    case("unknown_80_81_and_renamed_owners_share_one_dynamic_contract") {
        for (owner in sampleOwners + Handler::class.java) {
            Cache.reset()
            val bridge = DexKitBridge(); add(bridge, owner)
            val context = FeatureContext(bridge)
            ensure(context.dexFinder().hostProfile == null, "no version allowlist assigned")
            ensure(Locator.qbar(context, true) == m(owner, "g"), "dynamic structure selected for $owner")
            ensure(bridge.queries == 1 && Cache.saves == 1 && SchedulerProbe.depth == 0, "one serialized successful search")
        }
    }
    case("renamed_method_is_discovered_without_g_or_h_name_rules") {
        val bridge = DexKitBridge(); add(bridge, name = "alternate", wrapperName = "renamedWrapper", mapperName = "renamedMapper")
        ensure(Locator.qbar(FeatureContext(bridge), true) == m(Handler::class.java, "alternate"), "dynamic main name is independent")
    }
    case("verified_80_fast_path_and_dynamic_fallback") {
        val empty = DexKitBridge(); val known = FeatureContext(empty)
        known.dexFinder().hostProfile = WeChatHostProfile.WX_8080
        ensure(Locator.qbar(known, true) == m(r84.v::class.java, "g"), "80 exact body retained")
        ensure(empty.queries == 0, "known fast path avoids DexKit")
        Cache.reset(); dev.yoo.utils.KavaReflector.blocked.add("r84.v")
        val bridge = DexKitBridge(); add(bridge, xc4.v::class.java)
        val context = FeatureContext(bridge); context.dexFinder().hostProfile = WeChatHostProfile.WX_8080
        ensure(Locator.qbar(context, true) == m(xc4.v::class.java, "g"), "failed exact owner falls back to shared evidence")
        ensure(bridge.queries == 1, "fallback scans once")
    }
    case("exact_business_and_role_anchors_required") {
        for (strings in listOf(arrayOf(anchors[0], anchors[1]), arrayOf(anchors[0], anchors[1], Locator.QBAR_ROLE_LOG + " "),
            arrayOf("prefix" + anchors[0], anchors[1], anchors[2]), arrayOf(anchors[0], anchors[1] + "suffix", anchors[2]))) {
            Cache.reset(); val bridge = DexKitBridge(); add(bridge, strings = strings)
            ensure(Locator.qbar(FeatureContext(bridge), true) == null && Cache.saves == 0, "inexact or missing evidence rejected")
        }
    }
    case("wrapper_and_mapper_edges_fail_closed") {
        for ((wrapper, mapper, mapperOwner) in listOf(Triple(null, "z", Handler::class.java), Triple("fake15", "z", Handler::class.java),
            Triple("wrongCallback", "z", Handler::class.java), Triple("h", null, Handler::class.java),
            Triple("h", "staticMapper", Handler::class.java), Triple("h", "wrongMapper", Handler::class.java),
            Triple("h", "z", OtherHandler::class.java))) {
            Cache.reset(); val bridge = DexKitBridge(); add(bridge, wrapperName = wrapper, mapperName = mapper, mapperOwner = mapperOwner)
            ensure(Locator.qbar(FeatureContext(bridge), true) == null && Cache.saves == 0, "incomplete wrapper/mapper rejected")
        }
    }
    case("15_slot_main_wrong_16_shape_and_method_kinds_rejected") {
        for (name in listOf("unproven15", "shifted15", "wrongSource", "staticNoise", "nativeNoise", "wrongReturn")) {
            Cache.reset(); val bridge = DexKitBridge(); add(bridge, name = name)
            ensure(Locator.qbar(FeatureContext(bridge), true) == null && Cache.saves == 0, "unsupported candidate: $name")
        }
    }
    case("zero_and_multiple_candidates_do_not_choose_first") {
        val bridge = DexKitBridge(); val context = FeatureContext(bridge)
        ensure(Locator.qbar(context, true) == null && Cache.saves == 0, "zero does not cache success")
        add(bridge); add(bridge, OtherHandler::class.java)
        ensure(Locator.qbar(context, true) == null && Cache.saves == 0, "two main handlers fail closed")
        bridge.entries.removeAt(1)
        ensure(Locator.qbar(context, true) != null, "failure can recover once evidence becomes unique")
    }
    case("same_candidate_duplicate_metadata_is_not_false_ambiguity") {
        val bridge = DexKitBridge(); val body = add(bridge); bridge.entries.add(body)
        ensure(Locator.qbar(FeatureContext(bridge), true) == body.member, "same method identity deduplicated")
    }
}

private fun caches() {
    case("v2_cache_restores_without_search_or_bridge") {
        val bridge = DexKitBridge(); add(bridge); val context = FeatureContext(bridge)
        ensure(Locator.qbar(context, true) != null, "cold location succeeds")
        bridge.entries.clear(); bridge.failure = IllegalStateException("warm path must not query")
        ensure(Locator.qbar(context, false) == m(Handler::class.java, "g"), "warm cache can restore without search")
        ensure(Locator.qbar(context, true) != null && bridge.queries == 1, "warm path stays query-free")
        ensure(Cache.values.keys.single().contains("Yoo_wxenh_qbar_wxenh-qbar-contract-v2|"), "new namespace")
        ensure(Cache.values.keys.single().endsWith("|wxenh-qbar-contract-v2|method_v2"), "new key schema and descriptor name")
    }
    case("old_15_caller_schema_is_never_reused") {
        val bridge = DexKitBridge(); val context = FeatureContext(bridge)
        val runtime = Cache.runtimeKey(context.hostContext(), context.hostClassLoader())
        Cache.values[Cache.key("Yoo_wxenh_qbar_wxenh-feature-shapes-v1", "$runtime|wxenh-feature-shapes-v1", "method_v1")] = m(Handler::class.java, "g")
        ensure(Locator.qbar(context, false) == null && bridge.queries == 0, "valid old descriptor cannot authorize new contract")
        ensure(Locator.qbar(context, true) == null && Cache.saves == 0, "empty new evidence cannot borrow old success")
        add(bridge)
        ensure(Locator.qbar(context, true) != null && Cache.saves == 1, "new complete evidence replaces old contract")
    }
    case("malformed_v2_descriptor_rebuilds_and_search_disallowed_stays_closed") {
        val bridge = DexKitBridge(); add(bridge); val context = FeatureContext(bridge)
        ensure(Locator.qbar(context, true) != null, "prime valid cache")
        val key = Cache.values.keys.single(); Cache.values[key] = m(Handler::class.java, "unproven15")
        ensure(Locator.qbar(context, false) == null && Cache.values.isEmpty(), "invalid cache cleared without search")
        ensure(Locator.qbar(context, true) == m(Handler::class.java, "g") && bridge.queries == 2, "invalid cache cold recovery")
    }
    case("runtime_version_patch_and_loader_partition_qbar_cache") {
        val bridge = DexKitBridge(); add(bridge); val context = FeatureContext(bridge)
        ensure(Locator.qbar(context, true) != null, "prime")
        Cache.runtime = "com.tencent.mm|8.0.80|3220|apk80|patch0"
        ensure(Locator.qbar(context, true) != null && bridge.queries == 2, "80/81 same code must not share runtime key")
        Cache.runtime += "|patch1"
        ensure(Locator.qbar(context, true) != null && bridge.queries == 3, "patch identity miss rebuilds")
        val loader = object : ClassLoader(context.hostClassLoader()) {}
        ensure(Locator.qbar(FeatureContext(bridge, loader), true) != null && bridge.queries == 4, "loader key miss rebuilds")
    }
    case("missing_runtime_fingerprint_never_persists_success") {
        val bridge = DexKitBridge(); add(bridge); val context = FeatureContext(bridge); Cache.runtime = ""
        ensure(Locator.qbar(context, true) != null && Locator.qbar(context, true) != null, "live evidence may resolve")
        ensure(bridge.queries == 2 && Cache.values.isEmpty(), "no persistent cache without identity")
    }
    case("cancellation_propagates_without_success_cache") {
        val bridge = DexKitBridge(); bridge.failure = CancellationException("test interruption")
        var thrown = false
        try { Locator.qbar(FeatureContext(bridge), true) } catch (_: CancellationException) { thrown = true }
        ensure(thrown && Cache.values.isEmpty(), "cancellation is not unsupported capability")
    }
}

private fun policyAndFeature() {
    case("only_existing_source_pairs_change_two_parameters_and_are_idempotent") {
        for ((source, scene) in listOf(1 to 34, 4 to 37)) {
            val args = arguments(source, scene); val before = args.clone()
            ensure(ScanSourcePolicy.patch(args), "existing policy pair rewritten")
            ensure(args[3] == 0 && args[4] == 4 && args[2] == 91, "camera pair and scanUIScene preserved")
            for (i in args.indices) if (i != 3 && i != 4) ensure(args[i] === before[i], "unrelated arg $i preserved by identity")
            val once = args.clone()
            ensure(!ScanSourcePolicy.patch(args) && args.contentEquals(once), "second rewrite is a no-op")
        }
    }
    case("native_camera_other_sources_and_unverified_15_slots_remain_unchanged") {
        for ((source, scene) in listOf(0 to 4, 1 to 4, 4 to 34, 1 to 37, 3 to 42, 4 to 30, 9 to 99)) {
            val args = arguments(source, scene); val before = args.clone()
            ensure(!ScanSourcePolicy.patch(args) && args.contentEquals(before), "unrelated source/scene unchanged")
        }
        ensure(!ScanSourcePolicy.patch(null), "null rejected")
        for (length in listOf(0, 4, 5, 12, 15, 17)) {
            val args = arrayOfNulls<Any>(length)
            if (length > 4) {args[2] = 1; args[3] = 34; args[4] = 34}
            val before = args.clone()
            ensure(!ScanSourcePolicy.patch(args) && args.contentEquals(before), "array length cannot choose indexes")
        }
        for (slot in listOf(2, 3, 4)) for (bad in listOf(null, "1", 1L, 1.0, true)) {
            val args = arguments(); args[slot] = bad; val before = args.clone()
            ensure(!ScanSourcePolicy.patch(args) && args.contentEquals(before), "no numeric coercion for slot $slot")
        }
    }
    case("actual_feature_hook_obeys_setting_and_preserves_native_arguments") {
        val bridge = DexKitBridge(); add(bridge, xc4.v::class.java)
        val feature = FakeScanCameraFeature(); val context = FeatureContext(bridge)
        feature.onFeatureInstall(context)
        ensure(DexInstallScheduler.lastSuccess && HookRegistry.method == m(xc4.v::class.java, "g"), "actual feature installs main body")
        val disabled = arguments(); val before = disabled.clone(); HookRegistry.callback.fire(disabled)
        ensure(disabled.contentEquals(before), "default disabled passes native call untouched")
        YooStorage.enabled = true
        val enabled = arguments(); val enabledBefore = enabled.clone(); HookRegistry.callback.fire(enabled)
        ensure(enabled[3] == 0 && enabled[4] == 4, "enabled invokes actual source policy")
        for (i in enabled.indices) if (i != 3 && i != 4) ensure(enabled[i] === enabledBefore[i], "native field $i retained")
        YooStorage.enabled = false
        val off = arguments(4, 37); val offBefore = off.clone(); HookRegistry.callback.fire(off)
        ensure(off.contentEquals(offBefore), "live setting off passes through")
        BaseFeature.emit(Events.DexReady())
        ensure(HookRegistry.calls == 1 && bridge.queries == 1, "repeated readiness neither hooks twice nor rescans")
    }
    case("actual_feature_does_not_hook_unsupported_or_ambiguous_main") {
        for (mode in listOf("15", "ambiguous", "empty")) {
            reset(); val bridge = DexKitBridge()
            if (mode == "15") add(bridge, name = "unproven15")
            if (mode == "ambiguous") {add(bridge); add(bridge, OtherHandler::class.java)}
            FakeScanCameraFeature().onFeatureInstall(FeatureContext(bridge))
            ensure(!DexInstallScheduler.lastSuccess && HookRegistry.calls == 0, "no native hook without complete unique evidence")
        }
    }
    case("null_hook_handle_remains_retryable_without_rescan") {
        val bridge = DexKitBridge(); add(bridge); HookRegistry.returnHandle = false
        FakeScanCameraFeature().onFeatureInstall(FeatureContext(bridge))
        ensure(!DexInstallScheduler.lastSuccess && HookRegistry.callback == null, "missing handle not reported installed")
        HookRegistry.returnHandle = true; BaseFeature.emit(Events.DexReady())
        ensure(DexInstallScheduler.lastSuccess && HookRegistry.callback != null && HookRegistry.calls == 2, "readiness retries failed hook")
        ensure(bridge.queries == 1, "retry restores cached method")
    }
}

fun main() {
    contracts(); location(); caches(); policyAndFeature()
    println("SCAN_DYNAMIC_V2_RESULT={\"status\":\"PASS\",\"cases\":$cases,\"assertions\":$assertions}")
}
