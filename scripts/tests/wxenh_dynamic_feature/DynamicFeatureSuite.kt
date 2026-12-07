package dev.yoo.hooks.items.shortvideo

import dev.yoo.compat.DynamicFeatureContracts as Contract
import dev.yoo.compat.FinderDetailContract
import dev.yoo.compat.WeChatHostProfile
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.dexkit.WxEnhFeatureLocator as Locator
import dev.yoo.dexkit.WxEnhFinderDetailLocator as DetailLocator
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.test.HostSignals
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method
import java.util.concurrent.CancellationException

private var assertions = 0
private fun ensure(condition: Boolean, message: String) { assertions++; check(condition) { message } }
private fun m(owner: Class<*>, name: String): Method = owner.declaredMethods.single { it.name == name }
private fun add(bridge: DexKitBridge, method: Method, vararg anchors: String) =
    MethodData(method, *anchors).also { bridge.entries.add(it) }
private val bindAnchors = arrayOf("MicroMsg.ChattingDataAdapterV3", "_onBindViewHolder[", "msgInfo")
private val qbarAnchors = arrayOf("MicroMsg.QBarStringHandler", "key_offline_scan_show_tips")
private val snsAnchors = arrayOf("enableFlutterSNSPage", "com.tencent.mm.plugin.sns.router.SnsRouter")
private val uri = "/cgi-bin/micromsg-bin/findergetcommentdetail"
private fun reset() { DexMethodCache.reset(); HookRegistry.reset(); HostSignals.reset(); dev.yoo.utils.KavaReflector.blocked.clear() }

private fun addSwipe(bridge: DexKitBridge, owner: Class<*> = fixture.Chat::class.java) {
    val full = add(bridge, m(owner, "renamed"), *bindAnchors)
    full.invokes.add(MethodData(m(com.tencent.mm.view.recyclerview.WxRecyclerAdapter::class.java, "base")))
    val item = add(bridge, m(owner, "item"))
    add(bridge, m(owner, "getItem")).invokes.add(item)
}
private fun addQbar(bridge: DexKitBridge, name: String = "renamed") {
    val wrapper = MethodData(m(fixture.Handler::class.java, "wrapper"))
    wrapper.invokes.add(MethodData(m(fixture.Handler::class.java, "scene")))
    add(bridge, m(fixture.Handler::class.java, name), *qbarAnchors, Locator.QBAR_ROLE_LOG).callers.add(wrapper)
}
private fun addDetail(bridge: DexKitBridge, owner: Class<*> = fixture.Detail::class.java) {
    bridge.entries.add(MethodData(owner.declaredConstructors.single(), uri))
}
private fun validBridge(): DexKitBridge = DexKitBridge().also {
    addSwipe(it)
    addQbar(it)
    add(it, m(fixture.Emoji::class.java, "renamed"), "CustomEmojiMaxSize")
    add(it, m(fixture.Router::class.java, "renamed"), *snsAnchors)
    add(it, m(com.tencent.mm.pluginsdk.ui.chat.ChatFooter::class.java, "renamed"), "invalid quote msg id")
    addDetail(it)
}

private fun renamedAndNoise() {
    reset()
    val bridge = validBridge()
    // Same anchors alone are insufficient. All noise has a wrong ABI, static kind or evidenced inline marker.
    add(bridge, m(fixture.Chat::class.java, "item"), *bindAnchors)
    add(bridge, m(fixture.Handler::class.java, "noise"), *qbarAnchors)
    add(bridge, m(fixture.Emoji::class.java, "noise"), "CustomEmojiMaxSize")
    add(bridge, m(fixture.Router::class.java, "inlined"), *snsAnchors, "enableLikeCommentCount", "ImproveSnsConfig")
    add(bridge, m(com.tencent.mm.pluginsdk.ui.chat.ChatFooter::class.java, "noise"), "invalid quote msg id")
    bridge.entries.add(MethodData(fixture.ModernUnproven::class.java.declaredConstructors.single(), uri))
    val context = FeatureContext(bridge)
    val swipe = Locator.swipeBinding(context)
    ensure(swipe?.full?.name == "renamed", "renamed chat binder with base invoke accepted")
    ensure(swipe?.payload?.name == "payload", "same-holder inherited payload accepted")
    ensure(swipe?.item?.name == "item", "native getter selected through getItem invoke")
    ensure(swipe?.messageClass == fixture.Message::class.java, "ORM message class is inferred from typed getter")
    ensure(Locator.isMessage(fixture.Message::class.java), "complete message fields accepted")
    ensure(!Locator.isMessage(fixture.Extra::class.java), "unrelated reference is not native message")
    ensure(Locator.qbar(context, true)?.name == "renamed", "renamed QBar owner/callback/result and scanner-view class accepted")
    ensure(Locator.snsGate(context)?.name == "renamed", "singleton gate accepted and same-shape inline noise excluded")
    ensure(Locator.emojiLimit(context)?.name == "renamed", "renamed static int limit accepted")
    ensure(Locator.quote(context)?.name == "renamed", "renamed quote method accepted")
    val detail = DetailLocator.locate(context)
    ensure(detail?.constructor?.declaringClass == fixture.Detail::class.java, "URI legacy renamed owner accepted")
    ensure(detail?.callback?.name == "renamed", "legacy callback name discovered")
    ensure(detail?.contract?.usesCgi == false, "dynamic legacy never borrows 80 CGI transport")
    ensure(detail!!.contract.arguments(42, "n", 20, 7).contentEquals(arrayOf<Any?>(42L, "n", 20, 7)), "legacy arguments preserved")
    val queries = bridge.queries
    ensure(Locator.swipeBinding(context) != null && Locator.quote(context) != null && Locator.qbar(context, true) != null &&
        Locator.snsGate(context) != null && Locator.emojiLimit(context) != null && DetailLocator.locate(context) != null, "all capabilities restore")
    ensure(queries == bridge.queries, "valid descriptor caches perform no DexKit rescan")
    context.dexFinder().hostProfile = WeChatHostProfile.WX_8078
    ensure(Locator.swipeBinding(context) != null, "known profile does not reject matching cached dynamic evidence")
    context.dexFinder().hostProfile = null
    DexMethodCache.runtime = "host-v2-patch-and-loader"
    ensure(Locator.swipeBinding(context) != null && bridge.queries > queries, "runtime change rebuilds dynamic binding")
}

private fun zeroAndAmbiguity() {
    reset()
    val empty = FeatureContext(DexKitBridge())
    ensure(Locator.swipeBinding(empty) == null, "zero chat candidates")
    ensure(Locator.qbar(empty, true) == null, "zero QBar candidates")
    ensure(Locator.snsGate(empty) == null, "zero SNS candidates")
    ensure(Locator.emojiLimit(empty) == null, "zero emoji candidates")
    ensure(Locator.quote(empty) == null, "zero quote candidates")
    ensure(DetailLocator.locate(empty) == null, "zero Finder constructors")
    reset()
    val bridge = validBridge()
    addSwipe(bridge, fixture.OtherChat::class.java)
    addQbar(bridge, "alternate")
    add(bridge, m(fixture.Emoji::class.java, "alternate"), "CustomEmojiMaxSize")
    add(bridge, m(fixture.Router::class.java, "alternate"), *snsAnchors)
    add(bridge, m(com.tencent.mm.pluginsdk.ui.chat.ChatFooter::class.java, "alternate"), "invalid quote msg id")
    addDetail(bridge, fixture.OtherDetail::class.java)
    val context = FeatureContext(bridge)
    ensure(Locator.swipeBinding(context) == null, "multiple full binding capabilities skip")
    ensure(Locator.qbar(context, true) == null, "multiple QBar handlers skip")
    ensure(Locator.snsGate(context) == null, "multiple valid singleton gates skip")
    ensure(Locator.emojiLimit(context) == null, "multiple limit getters skip")
    ensure(Locator.quote(context) == null, "multiple quote methods skip")
    ensure(DetailLocator.locate(context) == null, "multiple URI request owners skip")
    ensure(DexMethodCache.saves == 0, "ambiguity stores no success descriptor")
    reset()
    val sibling = validBridge()
    add(sibling, m(fixture.Emoji::class.java, "alternate"), "CustomEmojiMaxSize")
    val independent = FeatureContext(sibling)
    ensure(Locator.emojiLimit(independent) == null, "one capability ambiguous")
    ensure(Locator.qbar(independent, true) != null && Locator.snsGate(independent) != null &&
        Locator.swipeBinding(independent) != null && Locator.quote(independent) != null && DetailLocator.locate(independent) != null,
        "unsupported capability does not block sibling features")
}

private fun invalidCacheEdgesAndCancellation() {
    reset()
    val bridge = validBridge()
    val context = FeatureContext(bridge)
    ensure(Locator.emojiLimit(context) != null, "prime limit cache")
    val queries = bridge.queries
    DexMethodCache.poison(m(fixture.Emoji::class.java, "noise"))
    ensure(Locator.emojiLimit(context)?.name == "renamed" && bridge.queries > queries, "cache return-type mismatch rebuilds")
    reset()
    val missingEdge = validBridge()
    missingEdge.entries.single { it.member == m(fixture.Chat::class.java, "getItem") }.invokes.clear()
    ensure(Locator.swipeBinding(FeatureContext(missingEdge)) == null, "missing getItem invoke cannot guess item by shape")
    reset()
    val missingBaseEdge = validBridge()
    missingBaseEdge.entries.single { it.member == m(fixture.Chat::class.java, "renamed") }.invokes.clear()
    ensure(Locator.swipeBinding(FeatureContext(missingBaseEdge)) == null, "missing base binder invoke rejected")
    reset()
    val missingCaller = validBridge()
    missingCaller.entries.single { it.member == m(fixture.Handler::class.java, "renamed") }.callers.clear()
    ensure(Locator.qbar(FeatureContext(missingCaller), true) == null, "QBar wrapper call edge required")
    reset()
    val cancelled = validBridge()
    cancelled.failure = CancellationException("fixture cancellation")
    var thrown = false
    try { Locator.emojiLimit(FeatureContext(cancelled)) } catch (_: CancellationException) { thrown = true }
    ensure(thrown && DexMethodCache.saves == 0, "locator cancellation propagates and saves nothing")
    thrown = false
    try { Contract.rethrowCancellation(java.lang.reflect.InvocationTargetException(CancellationException("nested"))) }
    catch (_: CancellationException) { thrown = true }
    ensure(thrown, "wrapped cancellation propagates")
}

private fun completeResolver() {
    reset()
    val bridge = validBridge()
    val context = FeatureContext(bridge)
    val resolver = FinderFeedDetailResolver.locate(context)
    ensure(resolver != null, "complete production resolver supports unknown legacy by URI")
    val found = resolver!!.resolve("77", "nonce", 20)
    ensure(found is com.tencent.mm.protocal.protobuf.FinderObject && found.id == 77L, "complete resolver receives matching synthetic response")
    ensure(HostSignals.networkCalls == 1 && HostSignals.cgiCalls == 0, "dynamic legacy uses existing network queue only")
    reset()
    val unproven = DexKitBridge()
    unproven.entries.add(MethodData(fixture.ModernUnproven::class.java.declaredConstructors.single(), uri))
    ensure(FinderFeedDetailResolver.locate(FeatureContext(unproven)) == null, "unknown nonlegacy constructor unsupported; no 80 mask applied")
    ensure(FinderDetailContract.forHost(null) == null, "unknown is never assigned an exact host contract")
    ensure(FinderDetailContract.forDynamicLegacy(fixture.Detail::class.java.declaredConstructors.single(),
        m(fixture.Detail::class.java, "renamed"), fixture.Extra::class.java) == null, "wrong NetScene inheritance rejected")
    reset()
    val retry = FeatureContext(validBridge())
    HookRegistry.returnHandle = false
    ensure(FinderFeedDetailResolver.locate(retry) == null, "null hook handle does not report installed")
    HookRegistry.returnHandle = true
    ensure(FinderFeedDetailResolver.locate(retry) != null, "failed hook remains retryable")
}

private fun verifiedFastPaths() {
    for (profile in listOf(WeChatHostProfile.WX_8078, WeChatHostProfile.WX_8080)) {
        reset()
        val bridge = DexKitBridge()
        val context = FeatureContext(bridge)
        context.dexFinder().hostProfile = profile
        val binding = Locator.swipeBinding(context)
        ensure(binding?.full?.name == profile.adapterBindMethodName, "verified full binder retained ${profile.versionName}")
        ensure(binding?.payload?.name == profile.adapterPayloadBindMethodName, "verified payload retained")
        ensure(binding?.item?.name == profile.adapterItemMethodName, "verified message getter retained")
        ensure(Locator.quote(context)?.name == profile.quoteMethodName, "verified quote fast path retained")
        ensure(Locator.qbar(context, true)?.declaringClass?.name == profile.qbarHandlerClassName, "verified QBar fast path retained")
        ensure(Locator.snsGate(context)?.declaringClass?.name == profile.snsRouterClassName, "verified SNS fast path retained")
        if (profile == WeChatHostProfile.WX_8080) ensure(Locator.emojiLimit(context)?.declaringClass?.name == "tr.a0", "verified 80 emoji fast path retained")
        val detail = FinderFeedDetailResolver.locate(context)
        ensure(detail != null, "verified Finder fast path retained")
        ensure(bridge.queries == 0, "verified fast paths avoid DexKit scans ${profile.versionName}")
        ensure(detail!!.resolve("81", "n", 20) is com.tencent.mm.protocal.protobuf.FinderObject, "verified Finder full resolver returns object")
    }
    reset()
    val bridge = validBridge()
    val context = FeatureContext(bridge)
    context.dexFinder().hostProfile = WeChatHostProfile.WX_8080
    dev.yoo.utils.KavaReflector.blocked.addAll(listOf("com.tencent.mm.ui.chatting.adapter.k", "ga5.i", "r84.v", "aj4.b", "tr.a0", "th2.g4"))
    ensure(Locator.swipeBinding(context)?.full?.declaringClass == fixture.Chat::class.java, "known binder fast miss falls back to anchored dynamic shape")
    ensure(Locator.quote(context)?.name == "renamed", "known quote fast miss falls back")
    ensure(Locator.qbar(context, true)?.name == "renamed", "known QBar fast miss falls back")
    ensure(Locator.snsGate(context)?.name == "renamed", "known SNS fast miss falls back")
    ensure(Locator.emojiLimit(context)?.name == "renamed", "known emoji fast miss falls back")
    ensure(FinderFeedDetailResolver.locate(context) != null, "known Finder fast miss falls back to URI legacy evidence")
}

fun main() {
    verifiedFastPaths()
    renamedAndNoise()
    zeroAndAmbiguity()
    invalidCacheEdgesAndCancellation()
    completeResolver()
    println("Complete production feature locators + Finder resolver: assertions=$assertions PASS (synthetic metadata only)")
}
