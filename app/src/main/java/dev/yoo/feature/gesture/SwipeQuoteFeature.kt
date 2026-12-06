package dev.yoo.feature.gesture


import dev.yoo.hooks.items.swipequote.SwipeQuoteSettings
import dev.yoo.compat.WeChatHostProfile
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.event.Events
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.media.VoiceMessageDurationResolver
import dev.yoo.hooks.api.message.SingleMessageMenuLocator
import dev.yoo.hooks.api.message.WeChatRetransmitPayload
import dev.yoo.hooks.api.message.WeChatRetransmitPayloadFactory
import dev.yoo.hooks.api.model.WeChatMessage
import dev.yoo.hooks.api.model.WeChatMessageTypes
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.KavaReflector
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

class SwipeQuoteFeature : BaseFeature() {
    private var adapter: SwipeQuoteAdapter? = null

    override fun featureId(): String = ID

    override fun name(): String = "滑动手势"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(SwipeQuoteSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        adapter = SwipeQuoteAdapter(context, ::logFeatureError)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) {
            scheduleInstall()
        }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        adapter?.destroy()
        adapter = null
    }

    private fun logFeatureError(message: String, throwable: Throwable?) {
        logError(message, throwable)
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) {
            adapter?.install() == true
        }
        DexInstallScheduler.schedule(REPEAT_MENU_INSTALL_KEY, "长按菜单复读") {
            adapter?.installRepeatMenu() == true
        }
    }

    companion object {
        const val ID = "swipe_quote"
        private const val REPEAT_MENU_INSTALL_KEY = "swipe_quote:repeat_menu"
    }
}

private class SwipeQuoteAdapter(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val itemMethodCache = ConcurrentHashMap<Class<*>, Method>()
    private val holderRootFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val newQuoteMethodCache = ConcurrentHashMap<Class<*>, Method>()
    private val quoteVisibilityMethodCache = ConcurrentHashMap<Class<*>, Method>()
    private val voiceContentGetterCache = ConcurrentHashMap<Class<*>, Method?>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workScope = SwipeQuoteWorkScope()
    private val inputFocus = SwipeQuoteInputFocus(
        mainHandler,
        { workScope.isActive() && isQuoteEnabled() },
        { WeChatApis.chatPage()?.currentTalker().orEmpty() },
        logger
    )
    @Volatile private var dexQuoteMethod: Method? = null
    @Volatile private var dynamicAdapterContract: DynamicAdapterContract? = null
    @Volatile private var lastFooterRef = WeakReference<Any>(null)
    private val rootTargets = Collections.synchronizedMap(WeakHashMap<View, QuoteTarget>())
    private val recyclerStates = Collections.synchronizedMap(WeakHashMap<View, TouchState>())
    private val repeatMenuTargets = Collections.synchronizedMap(WeakHashMap<MenuItem, QuoteTarget>())
    private val repeatMenuTargetsByGroup = ConcurrentHashMap<Int, QuoteTarget>()
    private val repeatMenuHookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())
    private val methodCachePrefs = DexMethodCache.prefs(context.hostContext(), "Yoo_swipe_quote_method_cache")
    @Volatile private var adapterBindInstalled = false
    private var adapterBindUnhook: XC_MethodHook.Unhook? = null
    private var adapterPayloadBindUnhook: XC_MethodHook.Unhook? = null
    @Volatile private var recyclerInterceptInstalled = false
    @Volatile private var recyclerOnTouchInstalled = false
    @Volatile private var footerLifecycleInstalled = false
    @Volatile private var retransmitDoneHookInstalled = false

    @Synchronized
    fun destroy() {
        workScope.close()
        inputFocus.close()
        mainHandler.removeCallbacksAndMessages(null)
        synchronized(recyclerStates) {
            recyclerStates.forEach { (view, state) ->
                clearSwipeVisual(state.visualRow?.get())
                state.hit = null
                state.visualRow = null
                state.tracking = false
                state.dragging = false
                view.parent?.requestDisallowInterceptTouchEvent(false)
            }
            recyclerStates.clear()
        }
        rootTargets.clear()
        clearRepeatMenuTargets()
        lastFooterRef.clear()
        itemMethodCache.clear()
        holderRootFieldCache.clear()
        newQuoteMethodCache.clear()
        quoteVisibilityMethodCache.clear()
        voiceContentGetterCache.clear()
        repeatMenuHookedMethods.clear()
        dexQuoteMethod = null
        dynamicAdapterContract = null
        runCatching { HookRegistry.get().unhook(adapterPayloadBindUnhook) }
        adapterPayloadBindUnhook = null
        runCatching { HookRegistry.get().unhook(adapterBindUnhook) }
        adapterBindUnhook = null
        adapterBindInstalled = false
        recyclerInterceptInstalled = false
        recyclerOnTouchInstalled = false
        footerLifecycleInstalled = false
        retransmitDoneHookInstalled = false
    }

    @Synchronized
    fun install(): Boolean {
        if (!workScope.isActive() || methodCacheKey().isBlank()) return false
        if (hostProfile() == null && resolveDynamicAdapterContract() == null) return false
        val adapterOk = installAdapterBindHook()
        val touchOk = installRecyclerDispatchHook()
        val footerOk = installFooterLifecycleHook()
        val doneOk = installRetransmitDoneHook()
        // Resolve on the shared installer lane, never from an onTouch/UI callback.
        val quoteOk = dexLocatedQuoteMethod() != null
        return adapterOk && touchOk && footerOk && doneOk && quoteOk
    }

    @Synchronized
    fun installRepeatMenu(): Boolean {
        if (!workScope.isActive() || methodCacheKey().isBlank()) return false
        if (hostProfile() == null &&
            (resolveDynamicAdapterContract() == null || !installRetransmitDoneHook())
        ) return false
        val menuMethods = SingleMessageMenuLocator.menuCreateMethods(context, logger)
        val clickMethods = SingleMessageMenuLocator.menuClickMethods(context, logger)
        var menuHooked = 0
        var clickHooked = 0
        menuMethods.forEach { method ->
            if (hookRepeatMenuMethod(method, menuCreate = true)) menuHooked++
        }
        clickMethods.forEach { method ->
            if (hookRepeatMenuMethod(method, menuCreate = false)) clickHooked++
        }
        if (menuHooked <= 0 || clickHooked <= 0) {
            logger("长按复读菜单Hook未安装", null)
        }
        return menuHooked > 0 && clickHooked > 0
    }

    private fun hookRepeatMenuMethod(method: Method, menuCreate: Boolean): Boolean {
        if (Modifier.isAbstract(method.modifiers) || method.declaringClass.isInterface) return false
        if (!repeatMenuHookedMethods.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (menuCreate) addRepeatMenu(param)
                }

                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!menuCreate) handleRepeatMenuClick(param)
                }
            })
            true
        }.getOrElse {
            repeatMenuHookedMethods.remove(method)
            logger("长按复读菜单Hook安装失败: ${method.toGenericString()}", it)
            false
        }
    }

    private fun addRepeatMenu(param: XC_MethodHook.MethodHookParam) {
        clearRepeatMenuTargets()
        if (!isRepeatMenuEnabled()) return
        val args = param.args ?: return
        val menu = args.getOrNull(0) ?: return
        val view = args.getOrNull(1) as? View ?: return
        val source = view.tag ?: return
        val nativeMessage = resolveNativeMessage(source) ?: return
        val msgId = messageId(nativeMessage)
        val talker = WeChatApis.chatPage()?.currentTalker().orEmpty()
        if (msgId <= 0L || talker.isBlank()) return
        val target = QuoteTarget(talker, msgId, nativeMessage)
        if (!isRepeatMenuSupported(target)) return
        val menuItem = addRepeatMenuItem(menu, view, readMenuGroupId(menu)) ?: return
        repeatMenuTargets[menuItem] = target
        repeatMenuTargetsByGroup[menuItem.groupId] = target
    }

    private fun handleRepeatMenuClick(param: XC_MethodHook.MethodHookParam) {
        val menuItem = param.args?.firstNotNullOfOrNull { it as? MenuItem } ?: return
        if (menuItem.itemId != MENU_REPEAT_ID || !isRepeatMenuEnabled()) return
        val target = consumeRepeatMenuTarget(menuItem)
        if (target == null || !repeatNativeMessage(target)) {
            showToast("该消息暂不支持复读")
        }
    }

    private fun isRepeatMenuSupported(target: QuoteTarget): Boolean {
        val message = runCatching {
            messageFromNative(target.nativeMessage, target.talker, target.msgId)
                ?: WeChatApis.messageStore()?.getMessageById(target.msgId)
        }.getOrNull() ?: return false
        if (isUnsupportedRepeatMessage(message)) return false
        val normalizedType = WeChatMessageTypes.normalize(message.type)
        return message.isQuote() ||
            message.isVoice() ||
            WeChatRetransmitPayloadFactory.isRetransmittableAppMessage(message) ||
            message.isText() ||
            message.isShareCard() ||
            message.isImage() ||
            message.isEmoji() ||
            message.isLocation() ||
            message.isVideo() ||
            normalizedType == 62
    }

    private fun addRepeatMenuItem(menu: Any, view: View, groupId: Int): MenuItem? {
        val icon = RepeatMenuIconDrawable(view.context)
        findMenuItem(menu, MENU_REPEAT_ID)?.let { item ->
            applyRepeatMenuItem(menu, item, icon)
            return item
        }
        val iconRes = menuIconResId(view, "icons_filled_edit_photo_pencil")
        if (iconRes != 0) {
            val iconMethod = KavaReflector.declaredMethods(menu.javaClass).firstOrNull { method ->
                val types = method.parameterTypes
                method.name == "c" &&
                    types.size == 5 &&
                    types[0] == Integer.TYPE &&
                    types[1] == Integer.TYPE &&
                    types[2] == Integer.TYPE &&
                    types[3].isAssignableFrom(String::class.java) &&
                    types[4] == Integer.TYPE
            }
            if (KavaReflector.invokeSuccessfully(
                    iconMethod,
                    menu,
                    groupId,
                    MENU_REPEAT_ID,
                    0,
                    MENU_REPEAT_TITLE,
                    iconRes
                )
            ) {
                return findMenuItem(menu, MENU_REPEAT_ID)?.also { item ->
                    applyRepeatMenuItem(menu, item, icon)
                }
            }
        }
        val added = KavaReflector.invokeMethod(menu, "add", groupId, MENU_REPEAT_ID, 0, MENU_REPEAT_TITLE)
            ?: KavaReflector.invokeMethod(menu, "add", groupId, MENU_REPEAT_ID, 0, MENU_REPEAT_TITLE as CharSequence)
        if (added is MenuItem) {
            applyRepeatMenuItem(menu, added, icon)
            return added
        }
        if (added != null) {
            return findMenuItem(menu, MENU_REPEAT_ID)?.also { item ->
                applyRepeatMenuItem(menu, item, icon)
            }
        }
        val fallback = KavaReflector.invokeMethod(menu, "f", MENU_REPEAT_ID, MENU_REPEAT_TITLE)
            ?: KavaReflector.invokeMethod(menu, "f", MENU_REPEAT_ID, MENU_REPEAT_TITLE as CharSequence)
        return ((fallback as? MenuItem) ?: findMenuItem(menu, MENU_REPEAT_ID))?.also { item ->
            applyRepeatMenuItem(menu, item, icon)
        }
    }

    private fun applyRepeatMenuItem(menu: Any, item: MenuItem, icon: Drawable) {
        runCatching { item.setIcon(icon) }
        moveMenuItemToFront(menu, item)
    }

    private fun moveMenuItemToFront(menu: Any, item: MenuItem) {
        var current: Class<*>? = menu.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (!java.util.List::class.java.isAssignableFrom(field.type)) continue
                @Suppress("UNCHECKED_CAST")
                val items = KavaReflector.readField(field, menu) as? MutableList<Any?> ?: continue
                val index = items.indexOfFirst { candidate ->
                    candidate === item || (candidate as? MenuItem)?.itemId == MENU_REPEAT_ID
                }
                if (index > 0) {
                    runCatching {
                        val moved = items.removeAt(index)
                        items.add(0, moved)
                    }
                }
                if (index >= 0) return
            }
            current = current.superclass
        }
    }

    private fun menuIconResId(view: View, iconName: String): Int {
        val resources = view.context.resources
        val packageName = view.context.packageName
        for (type in arrayOf("raw", "drawable")) {
            val id = resources.getIdentifier(iconName, type, packageName)
            if (id != 0) return id
        }
        return 0
    }

    private fun readMenuGroupId(menu: Any): Int {
        val size = (KavaReflector.invokeMethod(menu, "size") as? Number)?.toInt() ?: 0
        for (index in 0 until size) {
            val item = KavaReflector.invokeMethod(menu, "getItem", index) as? MenuItem ?: continue
            return item.groupId
        }
        return 0
    }

    private fun findMenuItem(menu: Any, itemId: Int): MenuItem? {
        return KavaReflector.invokeMethod(menu, "findItem", itemId) as? MenuItem
    }

    private fun clearRepeatMenuTargets() {
        repeatMenuTargets.clear()
        repeatMenuTargetsByGroup.clear()
    }

    private fun consumeRepeatMenuTarget(menuItem: MenuItem): QuoteTarget? {
        val target = repeatMenuTargets.remove(menuItem) ?: repeatMenuTargetsByGroup.remove(menuItem.groupId)
        clearRepeatMenuTargets()
        return target
    }

    private fun showToast(message: String) {
        val toastContext = context.hostContext().applicationContext ?: context.hostContext()
        mainHandler.post {
            if (workScope.isActive()) Toast.makeText(toastContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun installAdapterBindHook(): Boolean {
        if (adapterBindInstalled && adapterBindUnhook != null && adapterPayloadBindUnhook != null) return true
        val fullBind = locateAdapterBindMethod() ?: run {
            logger("左滑引用定位聊天适配器完整绑定失败", null)
            return false
        }
        val payloadBind = locateAdapterPayloadBindMethod() ?: run {
            logger("左滑引用定位聊天适配器局部绑定失败", null)
            return false
        }
        val adapterClass = if (hostProfile() == null) fullBind.declaringClass
            else KavaReflector.loadClass(CHAT_ADAPTER_CLASS, context.hostClassLoader()) ?: return false
        val registry = HookRegistry.get()
        var fullBindHandle: XC_MethodHook.Unhook? = null
        var payloadBindHandle: XC_MethodHook.Unhook? = null
        return runCatching {
            fullBindHandle = checkNotNull(registry.hook(fullBind, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!param.hasThrowable()) bindMessageRoot(param)
                }
            })) { "完整绑定Hook未返回句柄" }
            payloadBindHandle = checkNotNull(registry.hook(payloadBind, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable() || !adapterClass.isInstance(param.thisObject)) return
                    bindMessageRoot(param)
                }
            })) { "局部绑定Hook未返回句柄" }
            adapterBindUnhook = fullBindHandle
            adapterPayloadBindUnhook = payloadBindHandle
            adapterBindInstalled = true
            true
        }.getOrElse {
            registry.unhook(payloadBindHandle)
            registry.unhook(fullBindHandle)
            adapterBindUnhook = null
            adapterPayloadBindUnhook = null
            adapterBindInstalled = false
            logger("左滑引用聊天适配器Hook安装失败", it)
            false
        }
    }

    private fun installRecyclerDispatchHook(): Boolean {
        if (recyclerInterceptInstalled && recyclerOnTouchInstalled) return true
        var interceptHooked = recyclerInterceptInstalled
        var touchHooked = recyclerOnTouchInstalled
        for (className in RECYCLER_VIEW_CLASSES) {
            val recyclerViewClass = KavaReflector.loadClass(className, context.hostClassLoader()) ?: continue
            if (!interceptHooked) {
                interceptHooked = hookRecyclerTouchMethod(recyclerViewClass, "onInterceptTouchEvent")
            }
            if (!touchHooked) {
                touchHooked = hookRecyclerTouchMethod(recyclerViewClass, "onTouchEvent")
            }
        }
        recyclerInterceptInstalled = interceptHooked
        recyclerOnTouchInstalled = touchHooked
        return interceptHooked && touchHooked
    }

    private fun installFooterLifecycleHook(): Boolean {
        if (footerLifecycleInstalled) return true
        val footerClass = KavaReflector.loadClass(CHAT_FOOTER, context.hostClassLoader()) ?: return false
        val onAttached = KavaReflector.findMethodRecursive(footerClass, "onAttachedToWindow") ?: return false
        val onDetached = KavaReflector.findMethodRecursive(footerClass, "onDetachedFromWindow")
        return runCatching {
            HookRegistry.get().hook(onAttached, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val footer = param.thisObject
                    if (workScope.isActive() && footer is View && footer.isAttachedToWindow && footer.isShown) {
                        lastFooterRef = WeakReference(footer)
                    }
                }
            })
            if (onDetached != null) {
                HookRegistry.get().hook(onDetached, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        (param.thisObject as? View)?.let(inputFocus::onFooterDetached)
                        if (lastFooterRef.get() === param.thisObject) {
                            lastFooterRef = WeakReference(null)
                        }
                    }
                })
            }
            footerLifecycleInstalled = true
            true
        }.getOrElse {
            logger("左滑引用输入栏生命周期Hook失败", it)
            false
        }
    }

    private fun installRetransmitDoneHook(): Boolean {
        if (retransmitDoneHookInstalled) return true
        val methods = locateRetransmitDoneMethods()
        if (methods.isEmpty()) return false
        for (method in methods) {
            val accessible = KavaReflector.accessible(method) ?: continue
            runCatching {
                HookRegistry.get().hook(accessible, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!workScope.isActive()) return
                        val activity = param.thisObject as? android.app.Activity ?: return
                        if (!activity.intent.getBooleanExtra(EXTRA_YOO_SILENT_REPEAT, false)) return
                        val targets = ArrayList<String>()
                        activity.intent.getStringExtra("Select_Conv_User")
                            ?.split(',')
                            ?.map { it.trim() }
                            ?.filter { it.isNotEmpty() }
                            ?.let { targets.addAll(it) }
                        val result = Intent().apply {
                            putStringArrayListExtra("SendMsgUsernames", targets)
                            putExtra("sendResult", 0)
                        }
                        activity.setResult(android.app.Activity.RESULT_OK, result)
                        activity.finish()
                        param.result = null
                    }
                })
            }.onFailure {
                logger("左滑右滑重发完成Hook失败", it)
                return false
            }
        }
        retransmitDoneHookInstalled = true
        return true
    }

    private fun locateRetransmitDoneMethods(): List<Method> {
        val methodCacheKey = methodCacheKey()
        val cached = DexMethodCache.loadList(methodCachePrefs, methodCacheKey, context.hostClassLoader(), "retransmit_done")
            .filter { isRetransmitDoneCandidate(it) }
            .distinctBy { it.toGenericString() }
        if (cached.isNotEmpty()) return cached
        val methods = runCatching {
            context.dexKitBridge().findMethod(
                org.luckypray.dexkit.query.FindMethod().apply {
                    matcher(org.luckypray.dexkit.query.matchers.MethodMatcher().apply {
                        declaredClass(MSG_RETRANSMIT_UI)
                        usingStrings(listOf("sendResult", "SendMsgUsernames"))
                    })
                }
            ).mapNotNull { data ->
                runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }.filter { isRetransmitDoneCandidate(it) }
                .distinctBy { it.toGenericString() }
        }.getOrDefault(emptyList())
        if (methods.isNotEmpty()) {
            DexMethodCache.saveList(methodCachePrefs, methodCacheKey, "retransmit_done", methods)
        } else {
            DexMethodCache.clear(methodCachePrefs, methodCacheKey, "retransmit_done")
        }
        return methods
    }

    private fun isRetransmitDoneCandidate(method: Method): Boolean {
        return method.declaringClass.name == MSG_RETRANSMIT_UI &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0] == String::class.java &&
            method.returnType == Void.TYPE
    }

    private fun hookRecyclerTouchMethod(recyclerViewClass: Class<*>, methodName: String): Boolean {
        val method = KavaReflector.findMethodRecursive(
            recyclerViewClass,
            methodName,
            MotionEvent::class.java
        )?.takeIf { it.declaringClass.name == recyclerViewClass.name } ?: return false
        return runCatching {
            HookRegistry.get().hook(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    val event = param.args?.getOrNull(0) as? MotionEvent ?: return
                    if (!isEnabled()) return
                    val hit = findRecyclerTarget(view, event.x, event.y)
                    if (handleTouch(
                            view,
                            event,
                            hit,
                            recyclerStates,
                            methodName == "onInterceptTouchEvent"
                        )) {
                        param.result = true
                    }
                }
            })
            true
        }.getOrElse {
            logger("左滑引用列表触摸Hook失败: $methodName", it)
            false
        }
    }

    private fun bindMessageRoot(param: XC_MethodHook.MethodHookParam) {
        if (!workScope.isActive()) return
        val args = param.args ?: return
        if (args.size < 2) return
        val holder = args[0] ?: return
        val root = findRootView(holder) ?: return
        // Reused rows must forget the previous message even when the new row is unsupported.
        rootTargets.remove(root)
        clearSwipeVisual(root)
        val position = args[1] as? Int ?: return
        val item = adapterItem(param.thisObject ?: return, position) ?: return
        val msg = resolveNativeMessage(item) ?: return
        val msgId = messageId(msg)
        if (msgId <= 0L) return
        val talker = WeChatApis.chatPage()?.currentTalker().orEmpty()
        if (talker.isEmpty()) return
        rootTargets[root] = QuoteTarget(talker, msgId, msg)
    }

    private fun handleTouch(
        view: View,
        event: MotionEvent,
        hit: QuoteHit?,
        stateMap: MutableMap<View, TouchState>,
        fromIntercept: Boolean
    ): Boolean {
        val state = stateMap.getOrPut(view) { TouchState() }
        if (event.actionMasked == MotionEvent.ACTION_MOVE &&
            state.lastEventTime == event.eventTime &&
            state.lastAction == event.actionMasked
        ) {
            return state.dragging
        }
        state.lastEventTime = event.eventTime
        state.lastAction = event.actionMasked
        // The intercept callback participates in gesture takeover, but the
        // touch callback owns the terminal event. Handling UP/CANCEL here
        // would clear the state before RecyclerView dispatches it to itself.
        if (fromIntercept &&
            (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
        ) return state.dragging
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetSwipeVisual(state)
                state.downX = event.rawX
                state.downY = event.rawY
                state.hit = hit
                state.direction = SwipeDirection.NONE
                state.dragging = false
                state.armed = false
                state.hapticSent = false
                state.tracking = true
                state.triggered = false
                state.visualRow = null
                state.startTranslationX = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                if (!state.tracking) return false
                if (state.triggered) return true
                val activeHit = state.hit ?: hit ?: return false
                val dx = event.rawX - state.downX
                val dy = event.rawY - state.downY
                val quoteEnabled = isQuoteEnabled()
                val repeatEnabled = isRepeatEnabled()
                if (!state.dragging && abs(dy) > dp(32f) && abs(dy) > abs(dx) * 1.2f) {
                    resetSwipeVisual(state)
                    state.tracking = false
                    return false
                }
                if (!state.dragging) {
                    val quoteHorizontalEnough = abs(dx) > dp(6f) && abs(dx) > abs(dy) * 1.15f
                    val repeatHorizontalEnough = abs(dx) > dp(18f) && abs(dx) > abs(dy) * 1.35f
                    val direction = when {
                        // rawX follows the physical screen direction: negative is left, positive is right.
                        quoteHorizontalEnough && dx < 0f && quoteEnabled -> SwipeDirection.LEFT_QUOTE
                        repeatHorizontalEnough && dx > 0f && repeatEnabled -> SwipeDirection.RIGHT_REPEAT
                        else -> SwipeDirection.NONE
                    }
                    if (direction == SwipeDirection.NONE) return false
                    state.direction = direction
                    state.dragging = true
                }
                val drag = when (state.direction) {
                    SwipeDirection.LEFT_QUOTE -> (-dx).coerceAtLeast(0f)
                    SwipeDirection.RIGHT_REPEAT -> dx.coerceAtLeast(0f)
                    SwipeDirection.NONE -> return false
                }.coerceAtMost(dp(150f))
                view.parent?.requestDisallowInterceptTouchEvent(true)
                state.armed = drag >= triggerDistance(state.direction)
                updateSwipeVisual(state, activeHit, drag)
                if (state.armed && !state.hapticSent) {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    state.hapticSent = true
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val activeHit = (state.hit ?: hit)?.takeIf { candidate ->
                    val row = candidate.row ?: return@takeIf false
                    val current = findTargetFromViewTree(row)
                    SwipeQuoteWorkScope.matchesBinding(
                        candidate.target.talker, candidate.target.msgId, current?.talker, current?.msgId
                    )
                }
                val triggered = if (event.actionMasked == MotionEvent.ACTION_UP && state.armed && activeHit != null) {
                    when (state.direction) {
                        SwipeDirection.LEFT_QUOTE -> activeHit.row?.let { showNativeQuote(it, activeHit.target) } == true
                        SwipeDirection.RIGHT_REPEAT -> repeatNativeMessage(activeHit.target)
                        SwipeDirection.NONE -> false
                    }
                } else {
                    false
                }
                if (triggered) {
                    state.triggered = true
                }
                val consume = state.dragging || state.triggered
                resetSwipeVisual(state)
                state.tracking = false
                state.triggered = false
                state.hit = null
                state.direction = SwipeDirection.NONE
                state.dragging = false
                state.armed = false
                state.hapticSent = false
                view.parent?.requestDisallowInterceptTouchEvent(false)
                return consume
            }
        }
        return false
    }

    private fun updateSwipeVisual(state: TouchState, hit: QuoteHit, drag: Float) {
        val row = hit.row ?: return
        if (state.visualRow?.get() !== row) {
            resetSwipeVisual(state)
            state.visualRow = WeakReference(row)
            state.startTranslationX = 0f
            clearSwipeVisual(row)
        }
        val maxOffset = dp(132f)
        val offset = drag.coerceAtMost(maxOffset)
        row.translationX = when (state.direction) {
            SwipeDirection.LEFT_QUOTE -> state.startTranslationX - offset
            SwipeDirection.RIGHT_REPEAT -> state.startTranslationX + offset
            SwipeDirection.NONE -> state.startTranslationX
        }
        row.alpha = 1f - 0.07f * (offset / maxOffset).coerceIn(0f, 1f)
    }

    private fun resetSwipeVisual(state: TouchState) {
        val row = state.visualRow?.get() ?: run {
            state.visualRow = null
            return
        }
        row.animate().cancel()
        row.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(96L)
            .withEndAction {
                row.translationX = 0f
                row.alpha = 1f
            }
            .start()
        state.visualRow = null
        state.startTranslationX = 0f
    }

    private fun clearSwipeVisual(row: View?) {
        row ?: return
        row.animate().cancel()
        if (row.translationX != 0f) row.translationX = 0f
        if (row.alpha != 1f) row.alpha = 1f
    }

    private fun showNativeQuote(row: View, target: QuoteTarget): Boolean {
        inputFocus.cancel()
        if (!workScope.isActive() || !isQuoteEnabled()) return false
        val talker = WeChatApis.chatPage()?.currentTalker().orEmpty()
        if (talker.isEmpty() || talker != target.talker) return false
        val footer = findChatFooterForQuote(row) ?: return false
        if (!invokeNewQuoteMethod(footer, talker, target.msgId)) return false
        refreshQuoteUi(footer)
        focusChatInput(footer, row, talker)
        return true
    }

    private fun repeatNativeMessage(target: QuoteTarget): Boolean {
        val talker = WeChatApis.chatPage()?.currentTalker().orEmpty()
        if (talker.isEmpty() || talker != target.talker) return false
        return runCatching {
            val selection = repeatSelectionForTarget(target) ?: return false
            val message = selection.message
            if (isUnsupportedRepeatMessage(message)) return false
            if (message.isQuote() && repeatQuoteMessage(talker, message)) return true
            if (message.isVoice() && repeatVoiceSilentlyAsync(
                    talker,
                    message,
                    target.nativeMessage,
                    selection.storedMessage,
                    selection.nativeMessage
                )
            ) return true
            val payload = buildRetransmitPayload(message, target.nativeMessage) ?: return false
            startQuickRetransmit(talker, payload)
        }.getOrElse {
            logger("复读消息处理失败", it)
            false
        }
    }

    private fun repeatSelectionForTarget(target: QuoteTarget): RepeatMessageSelection? {
        return runCatching {
            val storedMessage = runCatching { WeChatApis.messageStore()?.getMessageById(target.msgId) }.getOrNull()
            val nativeMessage = messageFromNative(target.nativeMessage, target.talker, target.msgId)
            val message = chooseRepeatMessage(storedMessage, nativeMessage) ?: return@runCatching null
            RepeatMessageSelection(message, storedMessage, nativeMessage)
        }.getOrNull()
    }

    private fun chooseRepeatMessage(storedMessage: WeChatMessage?, nativeMessage: WeChatMessage?): WeChatMessage? {
        val stored = storedMessage
        val native = nativeMessage
        if (native != null && WeChatRetransmitPayloadFactory.isRetransmittableAppMessage(native)) {
            if (stored == null ||
                !WeChatRetransmitPayloadFactory.isRetransmittableAppMessage(stored) ||
                stored.bodyContent().isBlank()
            ) {
                return native
            }
        }
        return stored ?: native
    }

    private fun isUnsupportedRepeatMessage(message: WeChatMessage): Boolean {
        return message.isRedPacket() || message.isTransfer()
    }

    private fun repeatQuoteMessage(talker: String, message: WeChatMessage): Boolean {
        if (talker.isBlank() || message.msgId <= 0L) return false
        val sender = WeChatApis.message()?.sender() ?: return false
        val title = message.getQuoteMsg()?.title?.takeIf { it.isNotBlank() }
            ?: WeChatMessage.xmlTag(message.bodyContent(), "title").takeIf { it.isNotBlank() }
            ?: message.bodyContent()
        return runCatching { sender.sendQuote(talker, message.msgId, title) }.getOrDefault(false)
    }

    private fun repeatVoiceSilentlyAsync(
        talker: String,
        message: WeChatMessage,
        nativeSource: Any?,
        vararg durationCandidates: WeChatMessage?
    ): Boolean {
        if (talker.isBlank() || !workScope.isActive()) return false
        val account = WeChatApis.account()?.selfWxId().orEmpty()
        if (account.isBlank()) return false
        val voices = WeChatApis.media()?.voices() ?: return false
        if (!voices.canSendSilently()) return false
        return workScope.submit {
            if (!workScope.isActive() || WeChatApis.account()?.selfWxId() != account) return@submit
            runCatching {
                val candidates = voiceMessageCandidates(message, durationCandidates)
                val fileName = candidates.asSequence().map { voiceFileName(it) }
                    .firstOrNull { it.isNotBlank() } ?: return@runCatching
                val path = voices.resolvePath(fileName).takeIf { it.isNotBlank() } ?: return@runCatching
                val duration = resolveVoiceDuration(candidates, nativeSource, fileName)
                if (!workScope.isActive() || WeChatApis.account()?.selfWxId() != account) return@runCatching
                mainHandler.post {
                    if (!workScope.isActive() || WeChatApis.account()?.selfWxId() != account) return@post
                    runCatching { voices.send(talker, path, duration) }
                        .onFailure { logger("复读语音发送失败", it) }
                }
            }.onFailure { logger("复读语音准备失败", it) }
        }
    }

    private fun startQuickRetransmit(talker: String, payload: WeChatRetransmitPayload): Boolean {
        val activity = WeChatApis.currentActivity()?.currentActivity()
        val launchContext = activity ?: context.hostContext()
        val intent = Intent()
        intent.setClassName(context.hostContext().packageName, MSG_RETRANSMIT_UI)
        if (activity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent.putExtra("Retr_MsgQuickShare", true)
        intent.putExtra("Select_Conv_User", talker)
        intent.putExtra("custom_send_text", "")
        intent.putExtra("Retr_Msg_Type", payload.retrType)
        intent.putExtra("Retr_Msg_Id", payload.msgId)
        intent.putExtra("Retr_MsgTalker", payload.sourceTalker)
        intent.putExtra("Retr_Msg_content", payload.content)
        intent.putExtra("Retr_File_Name", payload.fileName)
        intent.putExtra("Edit_Mode_Sigle_Msg", true)
        intent.putExtra("Retr_MsgFromScene", payload.msgFromScene)
        intent.putExtra("Retr_show_success_tips", false)
        intent.putExtra("Retr_go_to_chattingUI", false)
        intent.putExtra("Retr_start_where_you_are", true)
        intent.putExtra(EXTRA_YOO_SILENT_REPEAT, true)
        intent.putExtra("scene_from", 17)
        if (payload.length > 0) {
            intent.putExtra("Retr_length", payload.length)
        }
        return runCatching {
            launchContext.startActivity(intent)
            true
        }.getOrElse {
            logger("复读启动微信转发失败", it)
            false
        }
    }

    private fun buildRetransmitPayload(message: WeChatMessage, nativeMessage: Any?): WeChatRetransmitPayload? {
        return WeChatRetransmitPayloadFactory.build(message, nativeMessage)
    }

    private fun voiceFileName(message: WeChatMessage): String {
        message.imagePath.takeIf { it.isNotBlank() }?.let { return it }
        val body = message.bodyContent()
        val colonParts = body.trimEnd('\n', '\r').split(':')
        if (colonParts.size >= 3 && body.indexOf('<') < 0) {
            return when {
                colonParts.size == 4 -> colonParts[1]
                else -> colonParts[0]
            }.trim()
        }
        return WeChatMessage.xmlAttr(body, "filename")
            .ifBlank { WeChatMessage.xmlAttr(body, "voiceurl") }
            .ifBlank { WeChatMessage.xmlTag(body, "filename") }
    }

    private fun resolveVoiceDuration(messages: List<WeChatMessage>, nativeSource: Any?, fileName: String): Int {
        val msgId = messages.firstOrNull { it.msgId > 0L }?.msgId ?: 0L
        val contents = messages.flatMap { message ->
            buildList {
                add(message.bodyContent())
                if (message.content != message.bodyContent()) add(message.content)
            }
        }
        return VoiceMessageDurationResolver.resolve(
            nativeSource,
            fileName,
            msgId,
            contents,
            DEFAULT_VOICE_DURATION_MS
        )
    }

    private fun voiceMessageCandidates(
        primary: WeChatMessage,
        others: Array<out WeChatMessage?>
    ): List<WeChatMessage> {
        val result = ArrayList<WeChatMessage>(others.size + 1)
        fun add(message: WeChatMessage?) {
            if (message == null || !message.isVoice()) return
            if (result.any { it === message }) return
            result += message
        }
        add(primary)
        others.forEach(::add)
        return result
    }

    private fun messageFromNative(nativeMessage: Any?, talker: String, msgId: Long): WeChatMessage? {
        val source = nativeMessage ?: return null
        val content = nativeMessageContent(source)
        val type = parseInt(readMessageValue(source, "getType", "field_type", "type"))
            ?.takeIf { it > 0 }
            ?: WeChatMessage.inferType(content)
        if (type <= 0) return null
        val imagePath = readMessageValue(source, "getImgPath", "field_imgPath", "imgPath") as? String ?: ""
        val sourceTalker = readMessageValue(source, "getTalker", "field_talker", "talker") as? String ?: talker
        val msgSource = readMessageValue(source, "getMsgSource", "field_msgSource", "msgSource") as? String ?: ""
        val isSend = parseInt(readMessageValue(source, "getIsSend", "field_isSend", "isSend")) ?: 0
        return WeChatMessage(
            msgId,
            0L,
            type,
            0,
            isSend,
            0L,
            sourceTalker,
            content,
            imagePath,
            "",
            "",
            0,
            msgSource,
            ""
        )
    }

    private fun nativeMessageContent(source: Any): String {
        (KavaReflector.readField(source, "field_content") as? String)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        (KavaReflector.readField(source, "content") as? String)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        voiceContentGetter(source)?.let { method ->
            (KavaReflector.invoke(method, source) as? String)
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        return (KavaReflector.invoke(KavaReflector.findMethod(source.javaClass, "getContent"), source) as? String).orEmpty()
    }

    private fun voiceContentGetter(source: Any): Method? {
        val clazz = source.javaClass
        return voiceContentGetterCache.getOrPut(clazz) {
            KavaReflector.declaredMethods(clazz)
                .filter { method ->
                    method.parameterTypes.isEmpty() &&
                        method.returnType == String::class.java &&
                        method.name in arrayOf("getContent", "j", "A1", "U1", "W0")
                }
                .mapNotNull { method ->
                    val value = KavaReflector.invoke(method, source) as? String ?: return@mapNotNull null
                    val score = voiceContentScore(value)
                    if (score <= 0) null else method to score
                }
                .maxByOrNull { it.second }
                ?.first
                ?: arrayOf("getContent", "j", "A1", "U1", "W0").firstNotNullOfOrNull { name ->
                    KavaReflector.findMethod(clazz, name)
                        ?.takeIf { it.parameterTypes.isEmpty() && it.returnType == String::class.java }
                }
        }
    }

    private fun voiceContentScore(value: String): Int {
        if (value.isBlank()) return 0
        var score = 1
        if (value.contains("voicelength", ignoreCase = true) || value.contains("length=", ignoreCase = true)) score += 12
        if (value.contains(':')) score += 4
        if (value.contains('<')) score += 2
        return score
    }

    private fun readMessageValue(source: Any, getter: String, fieldName: String, fallbackField: String): Any? {
        KavaReflector.invoke(KavaReflector.findMethod(source.javaClass, getter), source)?.let { return it }
        KavaReflector.readField(source, fieldName)?.let { return it }
        return KavaReflector.readField(source, fallbackField)
    }

    private fun parseInt(value: Any?): Int? {
        return when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }
    }

    private fun findChatFooterForQuote(row: View): View? {
        val footer = SwipeQuoteInputFocus.findFooter(row, lastFooterRef.get() as? View, ::isChatFooter)
        lastFooterRef = WeakReference(footer)
        return footer
    }

    private fun locateAdapterBindMethod(): Method? {
        val profile = hostProfile() ?: return resolveDynamicAdapterContract()?.fullBind
        val methodCacheKey = methodCacheKey().takeIf { it.isNotBlank() } ?: return null
        DexMethodCache.load(methodCachePrefs, methodCacheKey, context.hostClassLoader(), "adapter_bind")
            ?.takeIf { isAdapterBindCandidate(it) }
            ?.let { return it }
        val adapterClass = KavaReflector.loadClass(CHAT_ADAPTER_CLASS, context.hostClassLoader())
        val holderClass = KavaReflector.loadClass(profile.adapterHolderClassName, context.hostClassLoader())
        val method = if (adapterClass != null && holderClass != null) {
            KavaReflector.findMethodRecursive(
                adapterClass,
                profile.adapterBindMethodName,
                holderClass,
                Integer.TYPE
            )?.takeIf { isAdapterBindCandidate(it) }
        } else null
        if (method != null) DexMethodCache.save(methodCachePrefs, methodCacheKey, "adapter_bind", method)
        else DexMethodCache.clear(methodCachePrefs, methodCacheKey, "adapter_bind")
        return method
    }

    private fun isAdapterBindCandidate(method: Method): Boolean {
        val profile = hostProfile() ?: return false
        val types = method.parameterTypes
        return method.declaringClass.name == CHAT_ADAPTER_CLASS &&
            method.name == profile.adapterBindMethodName &&
            !Modifier.isStatic(method.modifiers) &&
            !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && types.size == 2 &&
            types[0].name == profile.adapterHolderClassName && types[1] == Integer.TYPE
    }

    private fun locateAdapterPayloadBindMethod(): Method? {
        val profile = hostProfile() ?: return resolveDynamicAdapterContract()?.payloadBind
        val methodCacheKey = methodCacheKey().takeIf { it.isNotBlank() } ?: return null
        DexMethodCache.load(methodCachePrefs, methodCacheKey, context.hostClassLoader(), "adapter_payload_bind")
            ?.takeIf { isAdapterPayloadBindCandidate(it) }
            ?.let { return it }
        val adapterClass = KavaReflector.loadClass(CHAT_BASE_ADAPTER_CLASS, context.hostClassLoader())
        val holderClass = KavaReflector.loadClass(profile.adapterHolderClassName, context.hostClassLoader())
        val method = if (adapterClass != null && holderClass != null) {
            KavaReflector.findMethodRecursive(
                adapterClass,
                profile.adapterPayloadBindMethodName,
                holderClass,
                Integer.TYPE,
                java.util.List::class.java
            )?.takeIf { isAdapterPayloadBindCandidate(it) }
        } else null
        if (method != null) DexMethodCache.save(methodCachePrefs, methodCacheKey, "adapter_payload_bind", method)
        else DexMethodCache.clear(methodCachePrefs, methodCacheKey, "adapter_payload_bind")
        return method
    }

    private fun isAdapterPayloadBindCandidate(method: Method): Boolean {
        val profile = hostProfile() ?: return false
        val types = method.parameterTypes
        return method.declaringClass.name == CHAT_BASE_ADAPTER_CLASS &&
            method.name == profile.adapterPayloadBindMethodName &&
            !Modifier.isStatic(method.modifiers) &&
            !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && types.size == 3 &&
            types[0].name == profile.adapterHolderClassName &&
            types[1] == Integer.TYPE &&
            types[2] == java.util.List::class.java
    }

    private fun resolveDynamicAdapterContract(): DynamicAdapterContract? {
        val runtimeKey = methodCacheKey().takeIf { it.isNotBlank() } ?: return null
        dynamicAdapterContract?.takeIf { it.runtimeKey == runtimeKey && isDynamicAdapterContract(it) }
            ?.let { return it }
        dynamicAdapterContract = null
        val cached = DexMethodCache.loadList(
            methodCachePrefs, runtimeKey, context.hostClassLoader(), CACHE_DYNAMIC_ADAPTER
        )
        val storedCount = methodCachePrefs.getString(CACHE_DYNAMIC_ADAPTER, "")
            .orEmpty().lineSequence().count { it.isNotBlank() }
        if (storedCount == 4 && cached.size == 4) {
            val full = cached.singleOrNull(::isDynamicFullBind)
            if (full != null) {
                val payload = cached.singleOrNull { isDynamicPayloadBind(it, full) }
                val bridge = cached.singleOrNull { isDynamicItemBridge(it, full.declaringClass) }
                val item = cached.singleOrNull { isDynamicItemGetter(it, full.declaringClass) }
                if (payload != null && bridge != null && item != null) {
                    val restored = DynamicAdapterContract(runtimeKey, full, payload, bridge, item)
                    if (isDynamicAdapterContract(restored)) {
                        dynamicAdapterContract = restored
                        return restored
                    }
                }
            }
        }
        // Invalid or partial cached groups are never considered ready. Rediscover
        // all dependent descriptors together on the shared DexKit installer lane.
        DexMethodCache.clear(methodCachePrefs, runtimeKey, CACHE_DYNAMIC_ADAPTER)
        return runCatching {
            val full = uniqueAdapterMethod(
                findMethodsByStrings("MicroMsg.ChattingDataAdapterV3", "_onBindViewHolder[", "msgInfo"),
                ::isDynamicFullBind
            ) ?: return@runCatching null
            val payload = uniqueAdapterMethod(findMethodsByStrings("holder", "payloads", "itemView")) {
                isDynamicPayloadBind(it, full)
            } ?: return@runCatching null
            val bridge = uniqueAdapterMethod(KavaReflector.declaredMethods(full.declaringClass)) {
                isDynamicItemBridge(it, full.declaringClass)
            } ?: return@runCatching null
            val bridgeData = context.dexKitBridge().getMethodData(bridge) ?: return@runCatching null
            val item = uniqueAdapterMethod(bridgeData.invokes.mapNotNull { invoke ->
                runCatching { invoke.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }) { isDynamicItemGetter(it, full.declaringClass) } ?: return@runCatching null
            val discovered = DynamicAdapterContract(runtimeKey, full, payload, bridge, item)
            if (!isDynamicAdapterContract(discovered)) return@runCatching null
            // The binder and typed getter must both read the same message type;
            // a coincidental storage-returning int method is not enough.
            val binderReadsMessage = readsMessageField(full, item.returnType)
            val getterReadsMessage = readsMessageField(item, item.returnType)
            if (!binderReadsMessage || !getterReadsMessage) return@runCatching null
            DexMethodCache.saveList(
                methodCachePrefs, runtimeKey, CACHE_DYNAMIC_ADAPTER, listOf(full, payload, bridge, item)
            )
            dynamicAdapterContract = discovered
            discovered
        }.getOrElse {
            logger("滑动手势动态绑定合同未就绪", it)
            null
        }
    }

    private fun uniqueAdapterMethod(methods: List<Method>, predicate: (Method) -> Boolean): Method? {
        return methods.filter(predicate).distinct().singleOrNull()
    }

    private fun readsMessageField(method: Method, messageClass: Class<*>): Boolean {
        return context.dexKitBridge().getMethodData(method)?.usingFields.orEmpty().any { usingField ->
            runCatching { usingField.field.getFieldInstance(context.hostClassLoader()).type == messageClass }
                .getOrDefault(false)
        }
    }

    private fun isDynamicAdapterContract(contract: DynamicAdapterContract): Boolean {
        return isDynamicFullBind(contract.fullBind) &&
            isDynamicPayloadBind(contract.payloadBind, contract.fullBind) &&
            isDynamicItemBridge(contract.itemBridge, contract.fullBind.declaringClass) &&
            isDynamicItemGetter(contract.itemGetter, contract.fullBind.declaringClass) &&
            findRootField(contract.fullBind.parameterTypes[0]) != null
    }

    private fun isDynamicFullBind(method: Method): Boolean {
        val types = method.parameterTypes
        val base = KavaReflector.loadClass(CHAT_BASE_ADAPTER_CLASS, context.hostClassLoader()) ?: return false
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            !method.declaringClass.isInterface && !method.isBridge && method.returnType == Void.TYPE &&
            method.declaringClass.name.startsWith("com.tencent.mm.ui.chatting.adapter.") &&
            base.isAssignableFrom(method.declaringClass) && types.size == 2 &&
            types[1] == Integer.TYPE && isLikelyViewHolderClass(types[0])
    }

    private fun isDynamicPayloadBind(method: Method, full: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            !method.declaringClass.isInterface && !method.isBridge && method.returnType == Void.TYPE &&
            method.declaringClass.isAssignableFrom(full.declaringClass) && types.size == 3 &&
            types[0] == full.parameterTypes[0] && types[1] == Integer.TYPE && types[2] == java.util.List::class.java
    }

    private fun isDynamicItemBridge(method: Method, adapterClass: Class<*>): Boolean {
        val types = method.parameterTypes
        return method.declaringClass == adapterClass && method.name == "getItem" &&
            !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            types.size == 1 && types[0] == Integer.TYPE && method.returnType == Any::class.java
    }

    private fun isDynamicItemGetter(method: Method, adapterClass: Class<*>): Boolean {
        val types = method.parameterTypes
        return method.declaringClass == adapterClass && !Modifier.isStatic(method.modifiers) &&
            !Modifier.isAbstract(method.modifiers) && !method.isBridge &&
            types.size == 1 && types[0] == Integer.TYPE && isDynamicMessageClass(method.returnType)
    }

    private fun isDynamicMessageClass(clazz: Class<*>): Boolean {
        if (!clazz.name.startsWith("com.tencent.mm.storage.")) return false
        return listOf(
            "field_msgId" to java.lang.Long.TYPE,
            "field_talker" to String::class.java,
            "field_content" to String::class.java,
            "field_type" to Integer.TYPE
        ).all { (name, type) ->
            val field = KavaReflector.findFieldRecursive(clazz, name)
            field != null && !Modifier.isStatic(field.modifiers) && field.type == type
        }
    }

    private data class DynamicAdapterContract(
        val runtimeKey: String,
        val fullBind: Method,
        val payloadBind: Method,
        val itemBridge: Method,
        val itemGetter: Method
    )

    private fun findMethodsByStrings(vararg strings: String): List<Method> {
        return runCatching {
            context.dexKitBridge().findMethod(
                org.luckypray.dexkit.query.FindMethod().apply {
                    matcher(org.luckypray.dexkit.query.matchers.MethodMatcher().apply {
                        usingStrings(strings.toList())
                    })
                }
            ).mapNotNull { data ->
                runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }
        }.getOrElse {
            logger("左滑引用定位方法失败", it)
            emptyList()
        }
    }

    private fun isLikelyViewHolderClass(clazz: Class<*>?): Boolean {
        if (clazz == null) return false
        if (isRecyclerViewHolder(clazz)) return true
        if (findRootField(clazz) != null) return true
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            if (KavaReflector.declaredFields(current).any { it.type == View::class.java }) return true
            current = current.superclass
        }
        return false
    }

    private fun isRecyclerViewHolder(clazz: Class<*>): Boolean {
        val rvHolder = KavaReflector.loadClass(
            "androidx.recyclerview.widget.RecyclerView\$ViewHolder", context.hostClassLoader()
        ) ?: return false
        return rvHolder.isAssignableFrom(clazz)
    }

    private fun findRootView(holder: Any): View? {
        if (hostProfile() != null) {
            (KavaReflector.readField(holder, "itemView") as? View)?.let { return it }
        }
        return KavaReflector.readField(findRootField(holder.javaClass), holder) as? View
    }

    private fun findRootField(clazz: Class<*>): Field? {
        holderRootFieldCache[clazz]?.let { return it }
        if (hostProfile() == null) {
            val fields = ArrayList<Field>()
            var owner: Class<*>? = clazz
            while (owner != null && owner != Any::class.java) {
                fields.addAll(KavaReflector.declaredFields(owner).filter {
                    !Modifier.isStatic(it.modifiers) && it.type == View::class.java
                })
                owner = owner.superclass
            }
            val namedRoots = fields.filter { it.name == "itemView" }
            val field = if (namedRoots.isEmpty()) fields.singleOrNull() else namedRoots.singleOrNull()
            if (field != null) holderRootFieldCache[clazz] = field
            return field
        }
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val field = KavaReflector.declaredFields(current).firstOrNull {
                it.name == "itemView" || it.type == View::class.java
            }
            if (field != null) {
                holderRootFieldCache[clazz] = field
                return field
            }
            current = current.superclass
        }
        return null
    }

    private fun adapterItem(adapter: Any, position: Int): Any? {
        if (position < 0) return null
        val profile = hostProfile()
        if (profile == null) {
            // No DexKit or guessed getter runs from a bind/touch callback.
            val contract = dynamicAdapterContract ?: return null
            if (!contract.fullBind.declaringClass.isInstance(adapter) ||
                !isDynamicItemGetter(contract.itemGetter, contract.fullBind.declaringClass)
            ) return null
            return KavaReflector.invoke(contract.itemGetter, adapter, position)
                ?.takeIf { contract.itemGetter.returnType.isInstance(it) }
        }
        itemMethodCache[adapter.javaClass]?.let { cached ->
            if (isAdapterItemCandidate(cached, profile)) {
                KavaReflector.invoke(cached, adapter, position)?.let { return it }
            }
            itemMethodCache.remove(adapter.javaClass)
        }
        // The host profile selects the verified version-specific item accessor; prefer the public getItem bridge.
        for (name in arrayOf("getItem", profile.adapterItemMethodName).distinct()) {
            val method = KavaReflector.findMethodRecursive(adapter.javaClass, name, Integer.TYPE)
                ?.takeIf { isAdapterItemCandidate(it, profile) } ?: continue
            val value = KavaReflector.invoke(method, adapter, position) ?: continue
            if (resolveNativeMessage(value) == null) continue
            itemMethodCache[adapter.javaClass] = method
            return value
        }
        return null
    }

    private fun isAdapterItemCandidate(method: Method, profile: WeChatHostProfile): Boolean {
        val types = method.parameterTypes
        if (method.declaringClass.name != CHAT_ADAPTER_CLASS ||
            Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers) ||
            types.size != 1 || types[0] != Integer.TYPE
        ) return false
        return when (method.name) {
            "getItem" -> method.returnType == Any::class.java
            profile.adapterItemMethodName -> method.returnType.name == profile.messageClassName
            else -> false
        }
    }

    private fun messageId(msg: Any): Long {
        if (hostProfile() == null) {
            val messageClass = dynamicAdapterContract?.itemGetter?.returnType ?: return 0L
            if (!messageClass.isInstance(msg)) return 0L
            return (KavaReflector.readField(msg, "field_msgId") as? Long)?.takeIf { it > 0L } ?: 0L
        }
        for (name in arrayOf("getMsgId", "getMsgID", "getId")) {
            val value = KavaReflector.invoke(KavaReflector.findMethod(msg.javaClass, name), msg)
            parseLong(value)?.let { if (it > 0L) return it }
        }
        for (name in arrayOf("field_msgId", "msgId", "msgID", "id")) {
            val value = KavaReflector.readField(msg, name)
            parseLong(value)?.let { if (it > 0L) return it }
        }
        return 0L
    }

    private fun resolveNativeMessage(source: Any): Any? {
        return resolveNativeMessage(source, Collections.newSetFromMap(WeakHashMap<Any, Boolean>()), 0)
    }

    private fun resolveNativeMessage(source: Any?, visited: MutableSet<Any>, depth: Int): Any? {
        if (source == null || depth > 4 || !visited.add(source)) return null
        val className = source.javaClass.name
        if (isLikelyNativeMessage(source) && messageId(source) > 0L) return source
        if (className.startsWith("java.") || className.startsWith("android.")) return null
        if (source is View || source is ViewGroup) return null
        if (source is Collection<*>) {
            for (item in source) {
                resolveNativeMessage(item, visited, depth + 1)?.let { return it }
            }
            return null
        }
        var current: Class<*>? = source.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                val type = field.type
                if (type.isPrimitive || type.isArray) continue
                if (type == String::class.java || Number::class.java.isAssignableFrom(type)) continue
                val value = KavaReflector.readField(field, source) ?: continue
                resolveNativeMessage(value, visited, depth + 1)?.let { return it }
            }
            current = current.superclass
        }
        return null
    }

    private fun isLikelyNativeMessage(value: Any): Boolean {
        val profile = hostProfile() ?: return dynamicAdapterContract?.itemGetter?.returnType?.isInstance(value) == true
        var current: Class<*>? = value.javaClass
        while (current != null && current != Any::class.java) {
            if (current.name == profile.messageClassName) return true
            current = current.superclass
        }
        return false
    }

    private fun parseLong(value: Any?): Long? {
        return when (value) {
            is Number -> value.toLong()
            is String -> value.trim().toLongOrNull()
            else -> null
        }
    }

    private fun isChatFooter(value: Any): Boolean {
        var current: Class<*>? = value.javaClass
        while (current != null && current != Any::class.java) {
            if (current.name == CHAT_FOOTER) return true
            current = current.superclass
        }
        return false
    }

    private fun findRecyclerTarget(recyclerView: View, x: Float, y: Float): QuoteHit? {
        val group = recyclerView as? ViewGroup ?: return null
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i) ?: continue
            if (x < child.left || x > child.right || y < child.top || y > child.bottom) continue
            findTargetFromViewTree(child)?.let { target ->
                return QuoteHit(child, target)
            }
        }
        return null
    }

    private fun findTargetFromViewTree(view: View): QuoteTarget? {
        rootTargets[view]?.let { return it }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findTargetFromViewTree(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun refreshQuoteUi(footer: Any) {
        val method = findQuoteVisibilityMethod(footer.javaClass)
        if (method != null && KavaReflector.invokeSuccessfully(method, footer, View.VISIBLE)) {
            refreshViewTree(footer as? View)
            return
        }
        findTaggedQuoteView(footer)?.let { view ->
            view.visibility = View.VISIBLE
            refreshViewTree(view)
        }
    }

    private fun refreshViewTree(view: View?) {
        var current = view
        repeat(4) {
            val target = current ?: return
            target.requestLayout()
            target.invalidate()
            current = target.parent as? View
        }
    }

    private fun focusChatInput(footer: View, row: View, talker: String) {
        switchTextInputMode(footer)
        inputFocus.request(footer, row, talker)
    }

    private fun switchTextInputMode(footer: Any) {
        KavaReflector.invokeMethod(footer, "setToSendTextColor", true)
        val method = KavaReflector.findMethod(footer.javaClass, "setMode", Integer.TYPE)
            ?: KavaReflector.findMethod(footer.javaClass, "setMode", Int::class.java)
            ?: return
        if (KavaReflector.invokeSuccessfully(method, footer, 1)) return
        KavaReflector.invokeSuccessfully(method, footer, 0)
    }

    private fun findQuoteVisibilityMethod(clazz: Class<*>): Method? {
        quoteVisibilityMethodCache[clazz]?.let { return it }
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            for (method in KavaReflector.declaredMethods(current)) {
                val types = method.parameterTypes
                if (method.returnType == Void.TYPE &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.name == "setMsgQuoteRlVisibility" &&
                    types.size == 1 &&
                    (types[0] == Integer.TYPE || types[0] == Int::class.java)
                ) {
                    val accessible = KavaReflector.accessible(method)
                    if (accessible != null) quoteVisibilityMethodCache[clazz] = accessible
                    return accessible
                }
            }
            current = current.superclass
        }
        return null
    }

    private fun findTaggedQuoteView(footer: Any): View? {
        var current: Class<*>? = footer.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (!View::class.java.isAssignableFrom(field.type)) continue
                val view = KavaReflector.readField(field, footer) as? View ?: continue
                if (view.tag != null) return view
            }
            current = current.superclass
        }
        return null
    }

    private fun invokeNewQuoteMethod(footer: Any, talker: String, msgId: Long): Boolean {
        val method = findNewQuoteMethod(footer.javaClass) ?: return false
        return KavaReflector.invokeSuccessfully(method, footer, talker, msgId, null)
    }

    private fun findNewQuoteMethod(clazz: Class<*>): Method? {
        dexQuoteMethod?.takeIf { it.declaringClass.isAssignableFrom(clazz) && isNewQuoteCandidate(it) }
            ?.let { return it }
        newQuoteMethodCache[clazz]?.takeIf(::isNewQuoteCandidate)?.let { return it }
        // Unknown hosts may use only the validated installer-lane descriptor.
        val profile = hostProfile() ?: return null
        // Reflection-only fallback; no DexKit work is ever started by a touch callback.
        val extra = KavaReflector.loadClass(profile.quoteExtraClassName, context.hostClassLoader()) ?: return null
        val method = KavaReflector.findMethodRecursive(
            clazz,
            profile.quoteMethodName,
            String::class.java,
            java.lang.Long.TYPE,
            extra
        )?.takeIf(::isNewQuoteCandidate) ?: return null
        newQuoteMethodCache[clazz] = method
        return method
    }

    private fun dexLocatedQuoteMethod(): Method? {
        dexQuoteMethod?.takeIf(::isNewQuoteCandidate)?.let { return it }
        dexQuoteMethod = null
        val methodCacheKey = methodCacheKey().takeIf { it.isNotBlank() } ?: return null
        DexMethodCache.load(methodCachePrefs, methodCacheKey, context.hostClassLoader(), "quote_method")
            ?.takeIf { isNewQuoteCandidate(it) }
            ?.let {
                dexQuoteMethod = KavaReflector.accessible(it)
                return dexQuoteMethod
            }
        val located = runCatching {
            context.dexKitBridge().findMethod(
                org.luckypray.dexkit.query.FindMethod().apply {
                    matcher(org.luckypray.dexkit.query.matchers.MethodMatcher().apply {
                        usingStrings(listOf("invalid quote msg id"))
                    })
                }
            ).mapNotNull { data ->
                runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }.filter(::isNewQuoteCandidate).distinct().singleOrNull()
        }.getOrElse {
            logger("左滑引用动态定位失败", it)
            null
        }
        if (located != null) {
            dexQuoteMethod = KavaReflector.accessible(located)
            DexMethodCache.save(methodCachePrefs, methodCacheKey, "quote_method", located)
        } else {
            DexMethodCache.clear(methodCachePrefs, methodCacheKey, "quote_method")
        }
        return dexQuoteMethod
    }

    private fun isNewQuoteCandidate(method: Method): Boolean {
        val profile = hostProfile()
        val types = method.parameterTypes
        if (method.declaringClass.name != CHAT_FOOTER || Modifier.isStatic(method.modifiers) ||
            Modifier.isAbstract(method.modifiers) || method.returnType != Void.TYPE ||
            types.size != 3 || types[0] != String::class.java || types[1] != java.lang.Long.TYPE
        ) return false
        if (profile != null) {
            return method.name == profile.quoteMethodName && types[2].name == profile.quoteExtraClassName
        }
        // invokeNewQuoteMethod passes null, as the verified native callers do.
        // An arbitrary reference type does NOT prove that semantic contract.
        return !types[2].isPrimitive && !types[2].isArray && hasNullableQuoteExtraContract(method)
    }

    private fun hasNullableQuoteExtraContract(method: Method): Boolean {
        return runCatching {
            method.parameterAnnotations.getOrNull(2).orEmpty().any { annotation ->
                annotation.annotationClass.java.name in NULLABLE_PARAMETER_ANNOTATIONS
            }
        }.getOrDefault(false)
    }

    private fun isEnabled(): Boolean {
        return isQuoteEnabled() || isRepeatEnabled()
    }

    private fun isQuoteEnabled(): Boolean {
        // Do not take over a left swipe when only the row/repeat capability is ready.
        if (hostProfile() == null && (dexQuoteMethod == null || !footerLifecycleInstalled)) return false
        val sp = YooStorage.preferences(context.hostContext(), SwipeQuoteSettings.PREFS_NAME)
        return SwipeQuoteSettings.homeEnabled(sp) &&
            sp.getBoolean(SwipeQuoteSettings.KEY_ENABLE, SwipeQuoteSettings.DEFAULT_ENABLE)
    }

    private fun isRepeatEnabled(): Boolean {
        if (hostProfile() == null && !retransmitDoneHookInstalled) return false
        val sp = YooStorage.preferences(context.hostContext(), SwipeQuoteSettings.PREFS_NAME)
        return SwipeQuoteSettings.homeEnabled(sp) &&
            sp.getBoolean(SwipeQuoteSettings.KEY_REPEAT_ENABLE, SwipeQuoteSettings.DEFAULT_REPEAT_ENABLE)
    }

    private fun isRepeatMenuEnabled(): Boolean {
        val sp = YooStorage.preferences(context.hostContext(), SwipeQuoteSettings.PREFS_NAME)
        return SwipeQuoteSettings.homeEnabled(sp) && sp.getBoolean(
            SwipeQuoteSettings.KEY_REPEAT_MENU_ENABLE,
            SwipeQuoteSettings.DEFAULT_REPEAT_MENU_ENABLE
        )
    }

    private fun dp(value: Float): Float {
        return value * context.hostContext().resources.displayMetrics.density
    }

    private fun hostProfile(): WeChatHostProfile? = context.dexFinder().hostProfile

    private fun methodCacheKey(): String {
        if (!DexMethodCache.ensureSchema(methodCachePrefs, CACHE_SCHEMA)) return ""
        return DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
    }

    private fun triggerDistance(direction: SwipeDirection): Float {
        return when (direction) {
            SwipeDirection.RIGHT_REPEAT -> dp(92f)
            SwipeDirection.LEFT_QUOTE -> dp(52f)
            SwipeDirection.NONE -> Float.MAX_VALUE
        }
    }

    private class QuoteHit(row: View, val target: QuoteTarget) {
        private val rowRef = WeakReference(row)
        val row: View? get() = rowRef.get()
    }

    private data class QuoteTarget(val talker: String, val msgId: Long, val nativeMessage: Any?)

    private data class RepeatMessageSelection(
        val message: WeChatMessage,
        val storedMessage: WeChatMessage?,
        val nativeMessage: WeChatMessage?
    )

    private enum class SwipeDirection {
        NONE,
        LEFT_QUOTE,
        RIGHT_REPEAT
    }

    private class TouchState {
        var downX = 0f
        var downY = 0f
        var hit: QuoteHit? = null
        var visualRow: WeakReference<View>? = null
        var startTranslationX = 0f
        var direction = SwipeDirection.NONE
        var tracking = false
        var dragging = false
        var armed = false
        var hapticSent = false
        var triggered = false
        var lastEventTime = 0L
        var lastAction = -1
    }

    private companion object {
        const val CHAT_FOOTER = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"
        const val CHAT_ADAPTER_CLASS = "com.tencent.mm.ui.chatting.adapter.k"
        const val CHAT_BASE_ADAPTER_CLASS = "com.tencent.mm.view.recyclerview.WxRecyclerAdapter"
        const val MSG_RETRANSMIT_UI = "com.tencent.mm.ui.transmit.MsgRetransmitUI"
        const val EXTRA_YOO_SILENT_REPEAT = "yoo_silent_repeat"
        const val MENU_REPEAT_ID = SingleMessageMenuLocator.YOO_REPEAT_MENU_ITEM_ID
        const val MENU_REPEAT_TITLE = "复读[W]"
        const val DEFAULT_VOICE_DURATION_MS = 1000
        const val CACHE_SCHEMA = "swipe-dynamic-contract-v1"
        const val CACHE_DYNAMIC_ADAPTER = "dynamic_adapter_contract"
        val NULLABLE_PARAMETER_ANNOTATIONS = setOf(
            "org.jetbrains.annotations.Nullable", "androidx.annotation.Nullable",
            "android.annotation.Nullable", "javax.annotation.Nullable", "javax.annotation.CheckForNull"
        )
        val RECYCLER_VIEW_CLASSES = arrayOf(
            "androidx.recyclerview.widget.RecyclerView",
            "android.support.v7.widget.RecyclerView"
        )
    }

    private class RepeatMenuIconDrawable(context: android.content.Context) : Drawable() {
        private val density = context.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if ((context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            ) {
                Color.WHITE
            } else {
                Color.rgb(51, 51, 51)
            }
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = paint.color
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        override fun draw(canvas: Canvas) {
            val bounds = bounds
            val size = minOf(bounds.width(), bounds.height()).toFloat()
            if (size <= 0f) return
            val centerX = bounds.exactCenterX()
            val centerY = bounds.exactCenterY()
            paint.strokeWidth = maxOf(1.6f * density, size * 0.065f)
            canvas.drawCircle(centerX, centerY, size * 0.38f, paint)
            textPaint.textSize = size * 0.34f
            val metrics = textPaint.fontMetrics
            val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
            canvas.drawText("+1", centerX, baseline, textPaint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            textPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            textPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getIntrinsicWidth(): Int = (32f * density).toInt()

        override fun getIntrinsicHeight(): Int = (32f * density).toInt()
    }
}
