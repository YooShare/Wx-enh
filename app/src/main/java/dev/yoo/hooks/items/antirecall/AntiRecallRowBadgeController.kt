package dev.yoo.hooks.items.antirecall

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.event.Events
import dev.yoo.compat.WeChatHostProfile
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.hooks.items.yooextra.RecalledRowBadge
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.KavaReflector
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Owns the original-row badge lifecycle independently from the message-time feature. */
internal class AntiRecallRowBadgeController(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private data class BoundRow(
        val holder: WeakReference<Any>,
        val message: WeakReference<Any>,
        val talker: String,
        val serverId: Long,
        val isSelf: Boolean
    )

    private data class PendingBind(val holder: Any?, val root: View?, val position: Int)

    private val main = Handler(Looper.getMainLooper())
    private val prefs = YooStorage.preferences(context.hostContext(), AntiRecallSettings.PREFS_NAME)
    private val badge = RecalledRowBadge()
    private val rows = WeakHashMap<View, BoundRow>()
    private val bindStacks = ThreadLocal.withInitial { ArrayDeque<PendingBind>() }
    private val hooks = ConcurrentHashMap<Method, XC_MethodHook.Unhook>()
    private val holderItemViewFields = ConcurrentHashMap<Class<*>, Field>()
    private val holderMainMethods = ConcurrentHashMap<Class<*>, Method>()
    private val holderMainMissing = ConcurrentHashMap.newKeySet<Class<*>>()
    @Volatile private var destroyed = false
    @Volatile private var adapter: dev.yoo.dexkit.WxEnhFeatureLocator.SwipeBinding? = null

    private val preferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (destroyed) return@OnSharedPreferenceChangeListener
        if (key == null || key == AntiRecallSettings.KEY_SHOW_NOTICE ||
            key == AntiRecallSettings.KEY_NOTICE_STYLE || key == AntiRecallSettings.KEY_RECALLED_KEYS
        ) {
            if (key == null || key == AntiRecallSettings.KEY_RECALLED_KEYS) AntiRecallRowMarkers.invalidate()
            main.post { refreshRows() }
        }
    }

    private val markerSubscription = context.eventBus().subscribe(
        Events.RecalledRowMarkersChanged::class.java
    ) { event ->
        main.post { refreshRows(event.talker, event.lookupSvrIds) }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    @Synchronized
    fun install(): Boolean {
        if (destroyed) return false
        val binding = dev.yoo.dexkit.WxEnhFeatureLocator.swipeBinding(context) ?: return false
        adapter = binding
        var complete = true
        val recycled = generateSequence(binding.full.declaringClass) { it.superclass }
            .takeWhile { it != Any::class.java }
            .flatMap { KavaReflector.declaredMethods(it).asSequence() }
            .filter { candidate ->
                candidate.name == "onViewRecycled" && candidate.returnType == Void.TYPE &&
                    candidate.parameterTypes.size == 1 &&
                    candidate.parameterTypes[0].isAssignableFrom(binding.full.parameterTypes[0])
            }.distinct().toList()
        (listOf(binding.full, binding.payload) + recycled).distinct().forEach { method ->
            if (hooks.containsKey(method)) return@forEach
            try {
                val unhook = HookRegistry.get().hook(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val recycle = method.name == "onViewRecycled"
                        val holder = param.args?.getOrNull(0)
                        val root = holder?.let(::holderRoot)
                        if (root != null && Looper.myLooper() == Looper.getMainLooper()) {
                            forget(root)
                        }
                        if (!recycle) {
                            bindStack().addLast(
                                PendingBind(holder, root, (param.args?.getOrNull(1) as? Number)?.toInt() ?: -1)
                            )
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (method.name == "onViewRecycled") return
                        val stack = bindStack()
                        val pending = if (stack.isEmpty()) null else stack.removeLast()
                        if (stack.isEmpty()) bindStacks.remove()
                        if (destroyed || param.hasThrowable() || pending?.root == null) return
                        val row = pending.root
                        val owner = adapter ?: return
                        val message = if (pending.position >= 0 && owner.full.declaringClass.isInstance(param.thisObject)) {
                            KavaReflector.invoke(owner.item, param.thisObject, pending.position)
                        } else null
                        if (message == null || !owner.messageClass.isInstance(message)) return
                        val identity = identity(message) ?: return
                        val outgoing = isOutgoing(message)
                        val bound = BoundRow(
                            WeakReference(pending.holder ?: return), WeakReference(message),
                            identity.first, identity.second, outgoing
                        )
                        val action = Runnable {
                            if (!destroyed) {
                                synchronized(rows) { rows[row] = bound }
                                render(row, bound, retry = true)
                            }
                        }
                        if (Looper.myLooper() == Looper.getMainLooper()) action.run() else row.post(action)
                    }
                })
                hooks[method] = unhook
            } catch (failure: Throwable) {
                logger("原消息气泡绑定Hook安装失败: $method", failure)
                complete = false
            }
        }
        return complete && hooks.containsKey(binding.full) && hooks.containsKey(binding.payload)
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        context.eventBus().unsubscribe(markerSubscription)
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        hooks.values.toList().forEach(HookRegistry.get()::unhook)
        hooks.clear()
        adapter = null
        main.removeCallbacksAndMessages(null)
        val cleanup = Runnable {
            badge.clearAll()
            synchronized(rows) { rows.clear() }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else main.post(cleanup)
    }

    private fun refreshRows(talker: String? = null, ids: Set<Long>? = null) {
        if (destroyed) return
        val snapshot = synchronized(rows) { rows.entries.map { it.key to it.value } }
        snapshot.forEach { (root, bound) ->
            if (synchronized(rows) { rows[root] !== bound }) return@forEach
            if (talker != null && (bound.talker != talker || ids?.contains(bound.serverId) == false)) return@forEach
            render(root, bound, retry = true)
        }
    }

    private fun render(root: View, bound: BoundRow, retry: Boolean) {
        if (destroyed || synchronized(rows) { rows[root] !== bound }) return
        if (!isBadgeEnabled() || !AntiRecallRowMarkers.contains(
                context.hostContext(), bound.talker, bound.serverId
            )
        ) {
            badge.clear(root)
            return
        }
        val holder = bound.holder.get()
        val message = bound.message.get()
        if (holder == null || message == null) {
            forget(root)
            return
        }
        val target = mainBubble(holder, root)
        if (target == null) {
            badge.clear(root)
            if (retry) root.postOnAnimation {
                if (!destroyed && synchronized(rows) { rows[root] === bound }) render(root, bound, retry = false)
            }
            return
        }
        badge.show(root, target, bound.isSelf)
    }

    private fun isBadgeEnabled(): Boolean {
        val showNotice = try {
            prefs.getBoolean(AntiRecallSettings.KEY_SHOW_NOTICE, AntiRecallSettings.DEFAULT_SHOW_NOTICE)
        } catch (_: ClassCastException) {
            AntiRecallSettings.DEFAULT_SHOW_NOTICE
        }
        val style = try {
            prefs.getString(AntiRecallSettings.KEY_NOTICE_STYLE, AntiRecallSettings.DEFAULT_NOTICE_STYLE)
                .let(AntiRecallSettings::normalizeNoticeStyle)
        } catch (_: ClassCastException) {
            AntiRecallSettings.DEFAULT_NOTICE_STYLE
        }
        return showNotice && style == AntiRecallSettings.NOTICE_STYLE_ROW_BADGE
    }

    private fun holderRoot(holder: Any): View? {
        val field = holderItemViewFields[holder.javaClass] ?: KavaReflector.findFieldRecursive(
            holder.javaClass, "itemView"
        )?.takeIf { View::class.java.isAssignableFrom(it.type) }?.also {
            holderItemViewFields[holder.javaClass] = it
        } ?: return null
        return KavaReflector.readField(field, holder) as? View
    }

    private fun mainBubble(holder: Any, root: View): View? {
        var method = holderMainMethods[holder.javaClass]
        if (method == null && !holderMainMissing.contains(holder.javaClass)) {
            method = KavaReflector.findMethodRecursive(holder.javaClass, "getMainContainerView")
                ?.takeIf { it.parameterTypes.isEmpty() && View::class.java.isAssignableFrom(it.returnType) }
            if (method == null) holderMainMissing.add(holder.javaClass) else holderMainMethods[holder.javaClass] = method
        }
        val primary = method?.let { KavaReflector.invoke(it, holder) as? View }
            ?.takeIf { it !== root && it.visibility == View.VISIBLE && isWithin(it, root) }
        if (primary != null) return primary
        // WXRecall102's verified 8.0.81 fallback: text bubble when the holder's lazy
        // getMainContainerView() is unavailable. Never use that resource ID on other builds.
        if (context.dexFinder().hostProfile == WeChatHostProfile.WX_8081) {
            root.findViewById<View>(WX8081_TEXT_BUBBLE_ID)
                ?.takeIf { it !== root && it.visibility == View.VISIBLE && isWithin(it, root) }
                ?.let { return it }
        }
        return (KavaReflector.readField(holder, "clickArea") as? View)
            ?.takeIf { it !== root && it.visibility == View.VISIBLE && isWithin(it, root) }
    }

    private fun identity(message: Any): Pair<String, Long>? {
        val talker = (KavaReflector.invokeMethod(message, "getTalker") as? String)
            ?: (KavaReflector.readField(message, "field_talker") as? String)
            ?: return null
        val rawId = KavaReflector.invokeMethod(message, "getMsgSvrId")
            ?: KavaReflector.readField(message, "field_msgSvrId")
        val id = (rawId as? Number)?.toLong() ?: return null
        if (talker.isBlank() || id <= 0L) return null
        return talker to id
    }

    private fun isOutgoing(message: Any): Boolean {
        val raw = KavaReflector.readField(message, "field_isSend")
            ?: KavaReflector.readField(message, "isSend")
            ?: KavaReflector.invokeMethod(message, "getIsSend")
        return when (raw) {
            is Boolean -> raw
            is Number -> raw.toInt() == 1
            else -> false
        }
    }

    private fun isWithin(view: View, root: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current.visibility != View.VISIBLE) return false
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }

    private fun forget(root: View) {
        synchronized(rows) { rows.remove(root) }
        badge.clear(root)
    }

    private fun bindStack(): ArrayDeque<PendingBind> =
        bindStacks.get() ?: ArrayDeque<PendingBind>().also(bindStacks::set)

    private companion object {
        const val WX8081_TEXT_BUBBLE_ID = 0x7f0a0f9c
    }
}
