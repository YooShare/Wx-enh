package dev.yoo.dexkit

import dev.yoo.compat.DynamicFeatureContracts as Contract
import dev.yoo.compat.WeChatHostProfile
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Field
import java.lang.reflect.Method

/** Feature-scoped evidence, independent of the shared DexFinder snapshot and host version allowlist. */
object WxEnhFeatureLocator {
    private const val SCHEMA = "wxenh-feature-shapes-v1"
    private const val BASE_ADAPTER = "com.tencent.mm.view.recyclerview.WxRecyclerAdapter"
    private const val FOOTER = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"

    data class SwipeBinding(val full: Method, val payload: Method, val item: Method, val bridge: Method) {
        val messageClass: Class<*> get() = item.returnType
    }

    fun swipeBinding(context: FeatureContext): SwipeBinding? = serial {
        val prefs = prefs(context, "swipe")
        val key = key(context)
        val cached = DexMethodCache.loadList(prefs, key, context.hostClassLoader(), "binding_v1")
        if (cached.size == 4) {
            val binding = SwipeBinding(cached[0], cached[1], cached[2], cached[3])
            if (validBinding(binding)) return@serial binding
        }
        DexMethodCache.clear(prefs, key, "binding_v1")
        // Verified 78/80 ABI is still the first, reflection-only path.
        val profile = context.dexFinder().hostProfile
        val exactOwner = KavaReflector.loadClass("com.tencent.mm.ui.chatting.adapter.k", context.hostClassLoader())
        val exact = if (profile != null && exactOwner != null) exactBinding(context, exactOwner, profile) else null
        val binding = exact ?: run {
            val candidates = search(context, false, "MicroMsg.ChattingDataAdapterV3", "_onBindViewHolder[", "msgInfo")
                .mapNotNull { data ->
                    val full = method(context, data) ?: return@mapNotNull null
                    if (!Contract.fullBind(full, fields(full.parameterTypes.firstOrNull()))) return@mapNotNull null
                    // Existing evidence: the concrete chat binder delegates to its WxRecyclerAdapter base binder.
                    if (data.invokes.none { invoked ->
                            method(context, invoked)?.let { parent ->
                                Contract.instance(parent) && parent.declaringClass.name == BASE_ADAPTER &&
                                    parent.returnType == Void.TYPE && parent.parameterTypes.contentEquals(full.parameterTypes)
                            } == true
                        }) return@mapNotNull null
                    val payload = Contract.unique(hierarchyMethods(full.declaringClass).filter { Contract.payloadBind(it, full) })
                        ?: return@mapNotNull null
                    val bridges = KavaReflector.declaredMethods(full.declaringClass).filter { candidate ->
                        candidate.name == "getItem" && Contract.instance(candidate) && candidate.returnType == Any::class.java &&
                            candidate.parameterTypes.contentEquals(arrayOf(Integer.TYPE))
                    }
                    val bridge = Contract.unique(bridges) ?: return@mapNotNull null
                    val item = Contract.unique(context.dexKitBridge().getMethodData(bridge)?.invokes.orEmpty()
                        .mapNotNull { method(context, it) }.filter { Contract.itemGetter(it, full, fields(it.returnType)) })
                        ?: return@mapNotNull null
                    SwipeBinding(full, payload, item, bridge).takeIf(::validBinding)
                }.distinctBy { it.full.toGenericString() }
            unique("聊天完整/局部绑定与消息读取", candidates)
        }
        if (binding != null) DexMethodCache.saveList(prefs, key, "binding_v1", listOf(binding.full, binding.payload, binding.item, binding.bridge))
        binding
    }

    private fun exactBinding(context: FeatureContext, owner: Class<*>, p: WeChatHostProfile): SwipeBinding? {
        val loader = context.hostClassLoader()
        val holder = KavaReflector.loadClass(p.adapterHolderClassName, loader) ?: return null
        val base = KavaReflector.loadClass(BASE_ADAPTER, loader) ?: return null
        val full = KavaReflector.findMethod(owner, p.adapterBindMethodName, holder, Integer.TYPE) ?: return null
        val payload = KavaReflector.findMethod(base, p.adapterPayloadBindMethodName, holder, Integer.TYPE, List::class.java) ?: return null
        val item = KavaReflector.findMethod(owner, p.adapterItemMethodName, Integer.TYPE)
            ?.takeIf { it.returnType.name == p.messageClassName } ?: return null
        val bridge = KavaReflector.findMethod(owner, "getItem", Integer.TYPE) ?: return null
        return SwipeBinding(full, payload, item, bridge).takeIf(::validBinding)
    }

    private fun validBinding(b: SwipeBinding): Boolean =
        Contract.fullBind(b.full, fields(b.full.parameterTypes.firstOrNull())) && Contract.payloadBind(b.payload, b.full) &&
            Contract.itemGetter(b.item, b.full, fields(b.item.returnType)) && Contract.itemBridge(b.bridge, b.item)

    fun quote(context: FeatureContext): Method? = cachedMethod(context, "quote", Contract::quote) {
        val p = context.dexFinder().hostProfile
        val owner = KavaReflector.loadClass(FOOTER, context.hostClassLoader())
        val extra = p?.let { KavaReflector.loadClass(it.quoteExtraClassName, context.hostClassLoader()) }
        val exact = if (p != null && owner != null && extra != null)
            KavaReflector.findMethod(owner, p.quoteMethodName, String::class.java, java.lang.Long.TYPE, extra)?.takeIf(Contract::quote)
        else null
        exact ?: unique("原生引用", search(context, false, "invalid quote msg id")
            .mapNotNull { method(context, it) }.filter(Contract::quote))
    }

    // The 80/81 bytecode establishes the same source roles and 12 -> 16 wrapper ABI.
    // This namespace intentionally cannot restore descriptors saved under the former 15-caller rule.
    private const val QBAR_SCHEMA = "wxenh-qbar-contract-v2"
    const val QBAR_ROLE_LOG = "[handleCode-dealQBarString] info ： dealQBarString %s, " +
        "scanUIScene: %d, source:%d, codeType: %s, codeVersion: %s, getA8KeyScene: %d, " +
        "processOfflineScan: %b, networkStatus: %d, isFromScanUI: %b"

    fun qbar(context: FeatureContext, allowDexSearch: Boolean): Method? = serial {
        val prefs = DexMethodCache.prefs(context.hostContext(), "Yoo_wxenh_qbar_$QBAR_SCHEMA")
        val key = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
            .takeIf { it.isNotBlank() }?.let { "$it|$QBAR_SCHEMA" }.orEmpty()
        DexMethodCache.load(prefs, key, context.hostClassLoader(), "method_v2")?.takeIf(Contract::qbar)
            ?.let { return@serial it }
        DexMethodCache.clear(prefs, key, "method_v2")
        if (!allowDexSearch) return@serial null
        val p = context.dexFinder().hostProfile
        val owner = p?.let { KavaReflector.loadClass(it.qbarHandlerClassName, context.hostClassLoader()) }
        val exact = if (p != null && owner != null) Contract.unique(KavaReflector.declaredMethods(owner).filter { m ->
            Contract.qbar(m) && m.name == "g" && m.parameterTypes[8].name == p.qbarCallbackClassName &&
                m.parameterTypes[9].name == "com.tencent.mm.plugin.scanner.view.s" && m.parameterTypes[15].name == p.qbarResultClassName
        }) else null
        val found = exact ?: unique("QBar来源处理", search(context, true, "MicroMsg.QBarStringHandler", "key_offline_scan_show_tips")
            .filter { data ->
                val candidate = method(context, data) ?: return@filter false
                Contract.qbar(candidate) && data.usingStrings.any { it == QBAR_ROLE_LOG } &&
                    data.callers.any { caller -> qbarWrapperEdge(context, caller, candidate) }
            }.mapNotNull { method(context, it) })
        found?.also { DexMethodCache.save(prefs, key, "method_v2", it) }
    }

    private fun qbarWrapperEdge(context: FeatureContext, caller: MethodData, body: Method): Boolean {
        val wrapper = method(context, caller) ?: return false
        return Contract.qbarWrapper(wrapper, body) && caller.invokes.any { invoked ->
            method(context, invoked)?.let { Contract.qbarSourceSceneMapper(it, body) } == true
        }
    }

    fun snsGate(context: FeatureContext): Method? = cachedMethod(context, "sns", { Contract.snsGate(it, fields(it.declaringClass)) }) {
        val p = context.dexFinder().hostProfile
        val exact = p?.let { KavaReflector.loadClass(it.snsRouterClassName, context.hostClassLoader()) }
            ?.let { KavaReflector.findMethod(it, "c") }?.takeIf { Contract.snsGate(it, fields(it.declaringClass)) }
        exact ?: unique("朋友圈路由开关", search(context, true, "enableFlutterSNSPage", "com.tencent.mm.plugin.sns.router.SnsRouter")
            // 78 evidence proves these two zero-arg boolean callers contain inlined copies of the gate.
            .filter { data -> data.usingStrings.none { it == "enableLikeCommentCount" || it == "enableNewAlbumAndNewPreview" || it == "ImproveSnsConfig" } }
            .mapNotNull { method(context, it) }.filter { Contract.snsGate(it, fields(it.declaringClass)) })
    }

    fun emojiLimit(context: FeatureContext): Method? = cachedMethod(context, "emoji", Contract::emojiLimit) {
        val exact = if (context.dexFinder().hostProfile == WeChatHostProfile.WX_8080)
            KavaReflector.loadClass("tr.a0", context.hostClassLoader())?.let { KavaReflector.findMethod(it, "a") }
                ?.takeIf(Contract::emojiLimit) else null
        // The reference has no additional verified caller/field anchor. Require one complete public-static ()I candidate.
        exact ?: unique("表情收藏上限", search(context, true, "CustomEmojiMaxSize")
            .mapNotNull { method(context, it) }.filter(Contract::emojiLimit))
    }

    fun isMessage(type: Class<*>): Boolean = Contract.message(fields(type))

    private fun cachedMethod(context: FeatureContext, feature: String, accepts: (Method) -> Boolean,
                             allowDexSearch: Boolean = true, locate: () -> Method?): Method? = serial {
        val prefs = prefs(context, feature)
        val key = key(context)
        DexMethodCache.load(prefs, key, context.hostClassLoader(), "method_v1")?.takeIf(accepts)?.let { return@serial it }
        DexMethodCache.clear(prefs, key, "method_v1")
        if (!allowDexSearch) return@serial null
        locate()?.takeIf(accepts)?.also { DexMethodCache.save(prefs, key, "method_v1", it) }
    }

    private fun prefs(context: FeatureContext, feature: String) =
        DexMethodCache.prefs(context.hostContext(), "Yoo_wxenh_${feature}_$SCHEMA")

    private fun key(context: FeatureContext): String = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
        .takeIf { it.isNotBlank() }?.let { "$it|$SCHEMA" }.orEmpty()

    private fun search(context: FeatureContext, exact: Boolean, vararg strings: String): List<MethodData> =
        context.dexKitBridge().findMethod(FindMethod().matcher(MethodMatcher().apply {
            if (exact) usingEqStrings(*strings) else usingStrings(strings.toList())
        })).toList()

    private fun method(context: FeatureContext, data: MethodData): Method? = try {
        if (data.isConstructor) null else data.getMethodInstance(context.hostClassLoader())
    } catch (failure: Throwable) { Contract.rethrowCancellation(failure); null }

    private fun fields(type: Class<*>?): List<Field> = generateSequence(type) { it.superclass }
        .takeWhile { it != Any::class.java }.flatMap { KavaReflector.declaredFields(it).asSequence() }.toList()

    private fun hierarchyMethods(type: Class<*>): List<Method> = generateSequence(type) { it.superclass }
        .takeWhile { it != Any::class.java }.flatMap { KavaReflector.declaredMethods(it).asSequence() }.toList()

    private fun <T> unique(label: String, candidates: List<T>): T? = Contract.unique(candidates).also {
        if (it == null) HLog.e("[Yoo:FeatureLocator] $label 候选不唯一，跳过此项: count=${candidates.distinct().size}")
    }

    private fun <T> serial(action: () -> T?): T? {
        var result: T? = null
        DexInstallScheduler.runDexKitTask(Runnable {
            result = try { action() } catch (failure: Throwable) {
                Contract.rethrowCancellation(failure)
                HLog.e("[Yoo:FeatureLocator] 能力定位失败", failure)
                null
            }
        })
        return result
    }
}
