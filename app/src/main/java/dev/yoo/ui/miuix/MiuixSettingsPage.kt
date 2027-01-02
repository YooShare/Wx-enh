package dev.yoo.ui.miuix

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import dev.yoo.BuildConfig
import dev.yoo.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.feature.antirecall.AntiRecallFeature
import dev.yoo.hooks.items.antirecall.AntiRecallSettings
import dev.yoo.hooks.items.callmedialimit.CallMediaLimitFeature
import dev.yoo.hooks.items.chattime.ChatTimeStyleSettings
import dev.yoo.hooks.items.emojisave.EmojiSaveFeature
import dev.yoo.feature.scan.FakeScanCameraFeature
import dev.yoo.hooks.items.gameemoji.GameEmojiFeature
import dev.yoo.feature.input.InputHintFeature
import dev.yoo.hooks.items.inputhint.InputHintSettings
import dev.yoo.hooks.items.inputhint.InputHintStats
import dev.yoo.hooks.items.inputhint.OutgoingMessageStatsRepository
import dev.yoo.feature.music.QQMusicOrderFeature
import dev.yoo.hooks.items.moments.RemoveMomentsAdsFeature
import dev.yoo.hooks.items.moments.SnsAntiRecallFeature
import dev.yoo.hooks.items.moments.SnsAntiRecallSettings
import dev.yoo.hooks.items.profileid.ProfileIdFeature
import dev.yoo.feature.restart.QuickRestartFeature
import dev.yoo.hooks.items.script.ScriptPluginFeature
import dev.yoo.hooks.items.script.ScriptPluginManager
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskFeature
import dev.yoo.hooks.items.scheduledtask.ScheduledTaskSettings
import dev.yoo.hooks.items.statuslimit.StatusTextLimitFeature
import dev.yoo.hooks.items.statuslimit.StatusTextLimitSettings
import dev.yoo.feature.gesture.SwipeQuoteFeature
import dev.yoo.hooks.items.typingreport.TypingReportBlockFeature
import dev.yoo.hooks.items.yooextra.MessageDetailsSettingsProvider
import dev.yoo.hooks.items.yooextra.YooExtraSettings
import dev.yoo.preferences.YooStorage
import dev.yoo.ui.FeatureSettingsProvider
import dev.yoo.ui.UIRegistry
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.compat.xposed.XposedBridge
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.LinkedHashSet
import java.util.Locale

internal const val UI_PREFS_NAME = "Yoo_miuix_ui"
internal const val PRESS_RELEASE_DELAY_MS = 110L
internal const val CONFIG_EXPORT_REQUEST_CODE = 0x48435258
internal const val CONFIG_IMPORT_REQUEST_CODE = 0x48435259
internal const val SCHEDULED_TASK_FILE_REQUEST_CODE = 0x4843525A
internal const val SCRIPT_PLUGIN_EXPORT_REQUEST_CODE = 0x48435260
internal const val SCRIPT_PLUGIN_IMPORT_REQUEST_CODE = 0x48435261
internal val NAVIGATION_BUTTON_MIN_INSET = 24.dp
internal val NAVIGATION_BUTTON_EXTRA_GAP = 8.dp

internal val antiRecallTemplateVariables = listOf(
    TemplateVariable(AntiRecallSettings.VAR_RECALLER_NAME, "撤回者"),
    TemplateVariable(AntiRecallSettings.VAR_RECALL_TEXT, "文字内容"),
    TemplateVariable(AntiRecallSettings.VAR_SEND_TIME, "发送时间"),
    TemplateVariable(AntiRecallSettings.VAR_RECALL_TIME, "撤回时间")
)
internal fun antiRecallNoticeStyleChoices(): List<PopupChoice<String>> = listOf(
    PopupChoice("插入提示消息", AntiRecallSettings.NOTICE_STYLE_INSERTED),
    PopupChoice("原消息气泡标记", AntiRecallSettings.NOTICE_STYLE_ROW_BADGE)
)

internal fun antiRecallNoticeStyleLabel(style: String): String = when (
    AntiRecallSettings.normalizeNoticeStyle(style)
) {
    AntiRecallSettings.NOTICE_STYLE_ROW_BADGE -> "在原消息气泡旁显示已撤回标记"
    else -> "在被撤回消息下方插入自定义提示"
}

internal val inputHintTemplateVariables = listOf(
    TemplateVariable(InputHintSettings.VAR_TOTAL_MESSAGES, "发送总数"),
    TemplateVariable(InputHintSettings.VAR_TEXT_MESSAGES, "文字消息数"),
    TemplateVariable(InputHintSettings.VAR_TEXT_CHARACTERS, "文字字数"),
    TemplateVariable(InputHintSettings.VAR_EMOJI_MESSAGES, "表情消息数"),
    TemplateVariable(InputHintSettings.VAR_TRANSFER_MESSAGES, "转账消息数"),
    TemplateVariable(InputHintSettings.VAR_RED_PACKET_MESSAGES, "红包消息数"),
    TemplateVariable(InputHintSettings.VAR_FILE_MESSAGES, "文件消息数")
)
internal val scheduledTaskTemplateVariables = listOf(
    TemplateVariable("%friendName%", "好友/成员名")
)

internal object NavIcons {
    val More: ImageVector = navIcon(
        name = "Rounded.MoreVert",
        path = "M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2z M12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z M12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"
    )
    val Export: ImageVector = navIcon(
        name = "Rounded.FileUpload",
        path = "M9,16h6v-6h4l-7,-7 -7,7h4v6z M5,18v2h14v-2H5z"
    )
    val Entertainment: ImageVector = navIcon(
        name = "Rounded.PlayCircle",
        path = "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10s10,-4.48 10,-10S17.52,2 12,2z M10,15.5v-7c0,-0.4 0.45,-0.64 0.78,-0.42l5.25,3.5c0.3,0.2 0.3,0.64 0,0.84l-5.25,3.5C10.45,16.14 10,15.9 10,15.5z"
    )
    val Refresh: ImageVector = navIcon(
        name = "Rounded.Refresh",
        path = "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z"
    )
    val Edit: ImageVector = navIcon(
        name = "Rounded.Edit",
        path = "M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25z M20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z"
    )
    val Delete: ImageVector = navIcon(
        name = "Rounded.Delete",
        path = "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12z M8,9h8v10H8V9z M15.5,4l-1,-1h-5l-1,1H5v2h14V4z"
    )
    val Pin: ImageVector = navIcon(
        name = "Rounded.PushPin",
        path = "M16,9V4l1,-1V2H7v1l1,1v5c0,1.66 -1.34,3 -3,3v2h6v7l1,1 1,-1v-7h6v-2c-1.66,0 -3,-1.34 -3,-3z"
    )
    val Drag: ImageVector = navIcon(
        name = "Rounded.DragHandle",
        path = "M4,10.5h16v-2H4v2z M4,15.5h16v-2H4v2z"
    )

    private fun navIcon(name: String, path: String): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = addPathNodes(path),
            fill = SolidColor(Color.Black)
        ).build()
    }
}

internal class SettingsBackHandlerRegistry {
    private val handlers = LinkedHashMap<Any, () -> Unit>()

    @Synchronized
    fun register(token: Any, handler: () -> Unit) {
        handlers.remove(token)
        handlers[token] = handler
    }

    @Synchronized
    fun unregister(token: Any) {
        handlers.remove(token)
    }

    fun handle(): Boolean {
        val handler = synchronized(this) { handlers.values.lastOrNull() } ?: return false
        handler()
        return true
    }

    @Synchronized
    fun clear() {
        handlers.clear()
    }
}

internal val LocalSettingsBackHandlerRegistry = staticCompositionLocalOf<SettingsBackHandlerRegistry?> { null }

@Composable
internal fun RegisterSettingsBackHandler(onBack: (() -> Unit)?) {
    val registry = LocalSettingsBackHandlerRegistry.current
    val currentOnBack by rememberUpdatedState(onBack)
    val token = remember { Any() }
    DisposableEffect(registry, token, onBack != null) {
        if (registry != null && onBack != null) {
            registry.register(token) { currentOnBack?.invoke() }
        }
        onDispose { registry?.unregister(token) }
    }
}

object MiuixSettingsPage {
    private const val PAGE_TAG = "Yoo:MiuixSettingsPage"

    private class SettingsPageHostTag {
        var close: (() -> Unit)? = null
    }

    @OptIn(ExperimentalAnimationApi::class)
    @JvmStatic
    fun show(context: Context) {
        show(context, null)
    }

    @OptIn(ExperimentalAnimationApi::class)
    @JvmStatic
    fun showScriptPluginAgent(context: Context) {
        // Agent UI is excluded from Wx-enh, including calls from retained shared code.
    }

    @JvmStatic
    fun showFeature(context: Context, featureId: String): Boolean {
        val provider = UIRegistry.get().getAllProviders()
            .firstOrNull { it.featureId() == featureId }
            ?: return false
        val initialPage = if (dev.yoo.ui.FeatureUiPolicy.hasDetails(provider.featureId())) {
            DetailPage.Feature(provider)
        } else {
            null
        }
        show(context, initialPage)
        return true
    }

    @JvmStatic
    fun toggleFloatingScriptPluginAgent(context: Context): Boolean = false

    @JvmStatic
    fun collapseFloatingScriptPluginAgent(context: Context): Boolean = false

    @OptIn(ExperimentalAnimationApi::class)
    private fun show(context: Context, initialPage: DetailPage?) {
        val activity = context as? Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        removeExistingPage(decor)

        val hostTag = SettingsPageHostTag()
        val owner = EmbeddedComposeOwner()
        val window = activity.window ?: return
        val originalSoftInputMode = window.attributes.softInputMode
        // Decor overlays inherit the chat Activity's mode; keep every non-adjustment flag.
        val resizedSoftInputMode = (originalSoftInputMode and
            WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        window.setSoftInputMode(resizedSoftInputMode)
        val detailBackStack = navBackStackOf(SettingsNavKey(initialPage))
        fun currentDetail(): DetailPage? = (detailBackStack.lastOrNull() as? SettingsNavKey)?.page
        fun openDetail(page: DetailPage?) {
            if (page is DetailPage.Feature && !dev.yoo.ui.FeatureUiPolicy.hasDetails(page.provider.featureId())) return
            detailBackStack.add(SettingsNavKey(page))
        }
        fun popDetail() {
            if (detailBackStack.size > 1) detailBackStack.removeLastOrNull()
        }
        val settingsBackHandlers = SettingsBackHandlerRegistry()
        lateinit var page: FrameLayout
        val activityBackHooks = ArrayList<XC_MethodHook.Unhook>()
        var ownerLifecycleCallback: android.app.Application.ActivityLifecycleCallbacks? = null
        var consumingBack = false
        var closed = false
        fun unhookActivityBack() {
            activityBackHooks.forEach {
                try {
                    it.unhook()
                } catch (_: Throwable) {
                }
            }
            activityBackHooks.clear()
        }
        fun closePage() {
            if (closed) return
            closed = true
            ownerLifecycleCallback?.let { callback ->
                runCatching { activity.application.unregisterActivityLifecycleCallbacks(callback) }
                    .onFailure { dev.yoo.utils.HLog.e("[Yoo:Lifecycle] 注销页面生命周期失败", it) }
            }
            ownerLifecycleCallback = null
            YooUiOwnerLifecycle.clearOwner(activity)
            hostTag.close = null
            settingsBackHandlers.clear()
            unhookActivityBack()
            runCatching {
                if (window.attributes.softInputMode == resizedSoftInputMode) {
                    window.setSoftInputMode(originalSoftInputMode)
                }
            }.onFailure {
                dev.yoo.utils.HLog.e("[Yoo:MiuixSettings] 恢复输入法窗口模式失败: ${it.message}", it)
            }
            runCatching {
                page.findViewById<ComposeView>(android.R.id.content)?.disposeComposition()
            }.onFailure {
                dev.yoo.utils.HLog.e("[Yoo:MiuixSettings] 销毁页面 Composition 失败: ${it.message}", it)
            }
            runCatching {
                if (page.parent === decor) decor.removeView(page)
            }.onFailure {
                dev.yoo.utils.HLog.e("[Yoo:MiuixSettings] 移除页面失败: ${it.message}", it)
            }
            runCatching { owner.destroy() }.onFailure {
                dev.yoo.utils.HLog.e("[Yoo:MiuixSettings] 销毁页面 Owner 失败: ${it.message}", it)
            }
        }
        fun handleBack() {
            if (consumingBack) return
            consumingBack = true
            val selected = currentDetail()
            if (settingsBackHandlers.handle()) {
                // The current nested settings route owns this back event.
            } else if (selected == null) {
                closePage()
            } else {
                popDetail()
            }
            page.post { consumingBack = false }
        }
        hostTag.close = { closePage() }
        fun installActivityBackHooks() {
            if (closed || activityBackHooks.isNotEmpty()) return
            val keyHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (closed || param.thisObject !== activity) return
                    val event = param.args.firstOrNull { it is KeyEvent } as? KeyEvent ?: return
                    if (event.keyCode != KeyEvent.KEYCODE_BACK || page.parent == null) return
                    if (event.action == KeyEvent.ACTION_UP) {
                        handleBack()
                    }
                    param.result = true
                }
            }
            val pressedHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (closed || param.thisObject !== activity || page.parent == null) return
                    handleBack()
                    param.result = null
                }
            }
            listOf(Activity::class.java, activity.javaClass).forEach { clazz ->
                try {
                    activityBackHooks.addAll(XposedBridge.hookAllMethods(clazz, "dispatchKeyEvent", keyHook))
                } catch (_: Throwable) {
                }
                try {
                    activityBackHooks.addAll(XposedBridge.hookAllMethods(clazz, "onKeyDown", keyHook))
                } catch (_: Throwable) {
                }
                try {
                    activityBackHooks.addAll(XposedBridge.hookAllMethods(clazz, "onKeyUp", keyHook))
                } catch (_: Throwable) {
                }
                try {
                    activityBackHooks.addAll(XposedBridge.hookAllMethods(clazz, "onBackPressed", pressedHook))
                } catch (_: Throwable) {
                }
            }
        }
        page = object : FrameLayout(activity) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) {
                        handleBack()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            tag = PAGE_TAG
            setTag(R.id.yoo_settings_page_host, hostTag)
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit
                override fun onViewDetachedFromWindow(view: View) {
                    // 宿主销毁或外部移除页面也必须释放全局返回 Hook 和私有 Owner。
                    closePage()
                }
            })
            setBackgroundColor(if (isDarkMode(activity)) AndroidColor.BLACK else AndroidColor.WHITE)
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // A weak owner/tag callback also covers Activity destruction before a detach callback.
        val weakOwner = WeakReference(activity)
        val weakHost = WeakReference(hostTag)
        ownerLifecycleCallback = object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(owner: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(owner: Activity) = Unit
            override fun onActivityResumed(owner: Activity) = Unit
            override fun onActivityPaused(owner: Activity) = Unit
            override fun onActivityStopped(owner: Activity) = Unit
            override fun onActivitySaveInstanceState(owner: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(owner: Activity) {
                if (owner === weakOwner.get()) weakHost.get()?.close?.invoke()
            }
        }.also { activity.application.registerActivityLifecycleCallbacks(it) }
        try {
            owner.install(page)
            owner.attach()
        } catch (failure: Throwable) {
            closePage()
            dev.yoo.utils.HLog.e("[Yoo:Lifecycle] 页面Owner安装失败", failure)
            return
        }
        val composeView = try {
            ComposeView(activity).apply {
                id = android.R.id.content
                owner.install(this)
                owner.installComposition(this)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                val mainListState = rememberLazyListState()
                CompositionLocalProvider(
                    LocalNavigationEventDispatcherOwner provides owner,
                    LocalSettingsBackHandlerRegistry provides settingsBackHandlers
                ) {
                    YooSettingsTheme(activity) {
                        NavDisplay(
                            backStack = detailBackStack,
                            modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background),
                            transition = NavTransitions.MiuixDefault,
                            onBack = {
                                if (detailBackStack.size > 1) popDetail() else closePage()
                            }
                        ) {
                            entry<SettingsNavKey> { route ->
                                val targetPage = route.page
                            if (targetPage == null) {
                                MainSettingsPage(
                                    context = activity,
                                    providers = UIRegistry.get().getAllProviders(),
                                    listState = mainListState,
                                    onOpenProvider = { openDetail(DetailPage.Feature(it)) },
                                    onOpenScriptPluginManager = { openDetail(DetailPage.ScriptPluginManager()) }
                                )
                            } else if (targetPage is DetailPage.Feature) {
                                FeatureSettingsPage(
                                    context = activity,
                                    provider = targetPage.provider,
                                    onBack = {
                                        popDetail()
                                    },
                                )
                            } else if (targetPage is DetailPage.ScriptPluginManager) {
                                ScriptPluginSettingsMiuixContent.ScriptPluginManagerPage(
                                    context = activity,
                                    onBack = { popDetail() }
                                )
                            }
                            }
                        }
                    }
                }
                }
            }
        } catch (throwable: Throwable) {
            closePage()
            dev.yoo.utils.HLog.e(
                "[Yoo:MiuixSettings] 创建页面 ComposeView 失败: ${throwable.message}",
                throwable
            )
            return
        }

        try {
            page.addView(
                composeView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            decor.addView(page)
            composeView.createComposition()
        } catch (throwable: Throwable) {
            closePage()
            dev.yoo.utils.HLog.e(
                "[Yoo:MiuixSettings] 创建页面 Composition 失败: ${throwable.message}",
                throwable
            )
            return
        }
        if (closed || activity.isFinishing || activity.isDestroyed || page.parent !== decor) {
            closePage()
            return
        }
        installActivityBackHooks()
        page.requestFocus()
    }

    private fun removeExistingPage(decor: ViewGroup) {
        val pages = (decor.childCount - 1 downTo 0)
            .map { decor.getChildAt(it) }
            .filter { it.tag == PAGE_TAG }
        pages.forEach { child ->
            val close = (child.getTag(R.id.yoo_settings_page_host) as? SettingsPageHostTag)?.close
            if (close != null) close() else decor.removeView(child)
        }
    }
}

internal object AvatarMemoryCache {
    private const val MAX_ENTRIES = 256
    private const val MAX_BYTES = 8L * 1024 * 1024
    private data class Entry(val bitmap: ImageBitmap, val bytes: Long)
    private val bitmaps = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private var totalBytes = 0L

    @Synchronized
    fun cached(value: String): Pair<Boolean, ImageBitmap?> {
        val entry = bitmaps[value] ?: return false to null
        return true to entry.bitmap
    }

    @Synchronized
    fun put(value: String, bitmap: ImageBitmap?) {
        if (bitmap == null) return
        val bytes = bitmap.asAndroidBitmap().allocationByteCount.toLong()
        bitmaps.remove(value)?.let { totalBytes -= it.bytes }
        if (bytes <= 0L || bytes > MAX_BYTES) return
        bitmaps[value] = Entry(bitmap, bytes)
        totalBytes += bytes
        val oldest = bitmaps.entries.iterator()
        while ((bitmaps.size > MAX_ENTRIES || totalBytes > MAX_BYTES) && oldest.hasNext()) {
            totalBytes -= oldest.next().value.bytes
            oldest.remove()
        }
        // 缓存淘汰只释放引用；Compose 中仍显示的头像不能主动 recycle。
    }
}

internal object WeChatAvatarPathCache {
    @Volatile
    private var avatarRoot: String? = null

    fun resolveAvatarRoot(): String? {
        avatarRoot?.let { return it }
        val api = WeChatApis.database() ?: return null
        val rows = try {
            api.query("PRAGMA database_list", null)
        } catch (_: Throwable) {
            emptyList()
        }
        for (row in rows) {
            val filePath = row["file"]?.toString().orEmpty()
            if (filePath.isBlank()) continue
            val dbFile = File(filePath)
            val parent = dbFile.parentFile ?: continue
            val avatarDir = File(parent, "avatar")
            if (avatarDir.isDirectory || parent.isDirectory) {
                val path = avatarDir.absolutePath
                avatarRoot = path
                return path
            }
        }
        return null
    }
}

internal fun Intent.preferSystemDocumentsUi(context: Context): Intent {
    val candidates = listOf(
        "com.google.android.documentsui",
        "com.android.documentsui"
    )
    for (packageName in candidates) {
        val copy = Intent(this).setPackage(packageName)
        val resolved = runCatching {
            context.packageManager.queryIntentActivities(copy, 0)
        }.getOrDefault(emptyList())
        if (resolved.isNotEmpty()) {
            setPackage(packageName)
            break
        }
    }
    return this
}

internal object ScheduledTaskFilePickerBridge {
    private val hookedClasses = HashSet<Class<*>>()
    private val pending = dev.yoo.utils.lifecycle.PendingUiResult<Activity, List<String>>()
    private var pendingMaxItems: Int? = null

    fun clearOwner(activity: Activity) {
        pending.cancelOwner(activity)
        pendingMaxItems = null
    }

    @Synchronized
    fun launch(activity: Activity, taskType: Int, maxItems: Int? = null, onResult: (List<String>) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        YooUiOwnerLifecycle.ensure(activity)
        if (pending.hasPending()) {
            Toast.makeText(activity, "已有文件选择正在进行", Toast.LENGTH_SHORT).show()
            return
        }
        val ticket = pending.begin(activity) { onResult(it) }
        pendingMaxItems = maxItems?.coerceAtLeast(1)
        hookActivityResult(activity.javaClass)
        hookActivityResult(Activity::class.java)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }.preferSystemDocumentsUi(activity)
        try {
            activity.startActivityForResult(intent, SCHEDULED_TASK_FILE_REQUEST_CODE)
        } catch (_: Throwable) {
            val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                activity.startActivityForResult(
                    Intent.createChooser(fallback, scheduledTaskPickerTitle(taskType)),
                    SCHEDULED_TASK_FILE_REQUEST_CODE
                )
            } catch (failure: Throwable) {
                pending.cancel(ticket)
                pendingMaxItems = null
                dev.yoo.utils.HLog.e("[Yoo:ScheduledPicker] 文件选择器启动失败", failure)
                Toast.makeText(activity, "当前系统不支持选择文件", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Synchronized
    private fun hookActivityResult(clazz: Class<*>) {
        if (hookedClasses.contains(clazz)) return
        try {
            XposedBridge.hookAllMethods(clazz, "onActivityResult", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val requestCode = param.args.getOrNull(0) as? Int ?: return
                    if (requestCode != SCHEDULED_TASK_FILE_REQUEST_CODE) return
                    val activity = param.thisObject as? Activity ?: return
                    val ticket = pending.claim(activity) ?: return
                    val itemLimit = pendingMaxItems
                    pendingMaxItems = null
                    val resultCode = param.args.getOrNull(1) as? Int
                    val data = param.args.getOrNull(2) as? Intent
                    if (resultCode != Activity.RESULT_OK || data == null ||
                        activity.isFinishing || activity.isDestroyed) {
                        pending.cancel(ticket)
                        return
                    }
                    val createdFiles = ArrayList<File>()
                    val paths = try {
                        scheduledTaskPickedUris(data).take(itemLimit ?: Int.MAX_VALUE).mapNotNull { uri ->
                            scheduledTaskTakeReadPermission(activity, data, uri)
                            copyScheduledTaskFileToCache(activity, uri, createdFiles)
                        }.distinct()
                    } catch (failure: Throwable) {
                        pending.cancel(ticket)
                        createdFiles.forEach { it.delete() }
                        dev.yoo.utils.HLog.e("[Yoo:ScheduledPicker] 读取文件选择结果失败", failure)
                        return
                    }
                    if (paths.isEmpty() || activity.isFinishing || activity.isDestroyed) {
                        pending.cancel(ticket)
                        createdFiles.forEach { it.delete() }
                        return
                    }
                    // Successful delivery transfers file ownership to the task editor. A late
                    // cancelled/replaced result only deletes files created by this request.
                    pending.complete(ticket, paths) { createdFiles.forEach { it.delete() } }
                }
            })
            hookedClasses.add(clazz)
        } catch (_: Throwable) {
        }
    }

    private fun scheduledTaskPickedUris(data: Intent): List<Uri> {
        val result = ArrayList<Uri>()
        data.data?.let { result.add(it) }
        data.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                try {
                    clip.getItemAt(index)?.uri?.let { result.add(it) }
                } catch (_: Throwable) {
                }
            }
        }
        @Suppress("DEPRECATION")
        (data.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)?.let { result.add(it) }
        return result.distinct()
    }

    private fun scheduledTaskTakeReadPermission(activity: Activity, data: Intent, uri: Uri) {
        if (uri.scheme != "content") return
        try {
            val flags = data.flags and
                (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            if ((flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) return
            activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Throwable) {
        }
    }

    private fun copyScheduledTaskFileToCache(context: Context, uri: Uri, createdFiles: MutableList<File>): String? {
        if ("file".equals(uri.scheme, ignoreCase = true)) {
            val path = uri.path.orEmpty()
            if (path.isNotBlank() && File(path).isFile) return path
        }
        var created: File? = null
        return try {
            val name = safeScheduledTaskFileName(queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "scheduled_task_file")
            val dir = File(context.filesDir, "Yoo/scheduled_task").apply { mkdirs() }
            val target = File.createTempFile("scheduled_", "_$name", dir)
            created = target
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return null.also { target.delete() }
            if (!target.isFile || target.length() <= 0L) {
                target.delete()
                null
            } else {
                createdFiles.add(target)
                target.absolutePath
            }
        } catch (_: Throwable) {
            created?.delete()
            null
        }
    }

    private fun safeScheduledTaskFileName(value: String): String {
        return value.replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .ifBlank { "scheduled_task_file" }
    }
}

internal object ScriptPluginDocumentBridge {
    private val hookedClasses = HashSet<Class<*>>()
    private val exports = dev.yoo.utils.lifecycle.PendingUiResult<Activity, Uri>()
    private val imports = dev.yoo.utils.lifecycle.PendingUiResult<Activity, Uri>()

    fun clearOwner(activity: Activity) {
        exports.cancelOwner(activity)
        imports.cancelOwner(activity)
    }

    @Synchronized
    fun launchExport(activity: Activity, fileName: String, onPicked: (Uri) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (exports.hasPending()) {
            Toast.makeText(activity, "已有导出文件选择正在进行", Toast.LENGTH_SHORT).show()
            return
        }
        YooUiOwnerLifecycle.ensure(activity)
        val ticket = exports.begin(activity) { onPicked(it) }
        hookActivityResult(activity.javaClass)
        hookActivityResult(Activity::class.java)
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, fileName)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.preferSystemDocumentsUi(activity)
        try {
            activity.startActivityForResult(intent, SCRIPT_PLUGIN_EXPORT_REQUEST_CODE)
        } catch (_: Throwable) {
            exports.cancel(ticket)
            Toast.makeText(activity, "当前系统不支持创建 ZIP 文件", Toast.LENGTH_SHORT).show()
        }
    }

    @Synchronized
    fun launchImport(activity: Activity, onPicked: (Uri) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (imports.hasPending()) {
            Toast.makeText(activity, "已有导入文件选择正在进行", Toast.LENGTH_SHORT).show()
            return
        }
        YooUiOwnerLifecycle.ensure(activity)
        val ticket = imports.begin(activity) { onPicked(it) }
        hookActivityResult(activity.javaClass)
        hookActivityResult(Activity::class.java)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }.preferSystemDocumentsUi(activity)
        try {
            activity.startActivityForResult(intent, SCRIPT_PLUGIN_IMPORT_REQUEST_CODE)
        } catch (_: Throwable) {
            val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                activity.startActivityForResult(
                    Intent.createChooser(fallback, "选择插件 ZIP 文件"),
                    SCRIPT_PLUGIN_IMPORT_REQUEST_CODE
                )
            } catch (_: Throwable) {
                imports.cancel(ticket)
                Toast.makeText(activity, "当前系统不支持选择 ZIP 文件", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Synchronized
    private fun hookActivityResult(clazz: Class<*>) {
        if (hookedClasses.contains(clazz)) return
        try {
            XposedBridge.hookAllMethods(clazz, "onActivityResult", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val requestCode = param.args.getOrNull(0) as? Int ?: return
                    if (requestCode != SCRIPT_PLUGIN_EXPORT_REQUEST_CODE &&
                        requestCode != SCRIPT_PLUGIN_IMPORT_REQUEST_CODE
                    ) {
                        return
                    }
                    val owner = param.thisObject as? Activity ?: return
                    val pending = if (requestCode == SCRIPT_PLUGIN_EXPORT_REQUEST_CODE) exports else imports
                    val ticket = pending.claim(owner) ?: return
                    val resultCode = param.args.getOrNull(1) as? Int
                    val data = param.args.getOrNull(2) as? Intent
                    val uri = data?.data
                    if (resultCode != Activity.RESULT_OK || data == null || uri == null ||
                        owner.isFinishing || owner.isDestroyed) {
                        pending.cancel(ticket)
                        return
                    }
                    if (requestCode == SCRIPT_PLUGIN_IMPORT_REQUEST_CODE && uri.scheme == "content") {
                        runCatching {
                            val flags = data.flags and
                                (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                            if ((flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
                                owner.contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                        }
                    }
                    pending.complete(ticket, uri, null)
                }
            })
            hookedClasses.add(clazz)
        } catch (_: Throwable) {
        }
    }
}

internal object ConfigImportExportBridge {
    private val hookedClasses = HashSet<Class<*>>()
    private val exports = dev.yoo.utils.lifecycle.PendingUiResult<Activity, Uri>()
    private val imports = dev.yoo.utils.lifecycle.PendingUiResult<Activity, Uri>()

    fun clearOwner(activity: Activity) {
        exports.cancelOwner(activity)
        imports.cancelOwner(activity)
    }

    @Synchronized
    fun launchExport(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed || exports.hasPending()) return
        YooUiOwnerLifecycle.ensure(activity)
        val ticket = exports.begin(activity) { uri ->
            val count = YooConfigBackup.exportToUri(activity, uri)
            Toast.makeText(activity, if (count > 0) "已导出 $count 项配置" else "导出失败", Toast.LENGTH_SHORT).show()
        }
        hookActivityResult(activity.javaClass)
        hookActivityResult(Activity::class.java)
        val fileName = "Wx-enh_config_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".json"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, fileName)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.preferSystemDocumentsUi(activity)
        try {
            activity.startActivityForResult(intent, CONFIG_EXPORT_REQUEST_CODE)
        } catch (_: Throwable) {
            exports.cancel(ticket)
            Toast.makeText(activity, "当前系统不支持创建配置文件", Toast.LENGTH_SHORT).show()
        }
    }

    @Synchronized
    fun launchImport(activity: Activity, onDone: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed || imports.hasPending()) return
        YooUiOwnerLifecycle.ensure(activity)
        val ticket = imports.begin(activity) { uri ->
            val count = YooConfigBackup.importFromUri(activity, uri)
            if (count > 0) {
                onDone()
                Toast.makeText(activity, "已导入 $count 项配置，当前设置页已刷新", Toast.LENGTH_LONG).show()
            } else Toast.makeText(activity, "导入失败或文件无配置", Toast.LENGTH_SHORT).show()
        }
        hookActivityResult(activity.javaClass)
        hookActivityResult(Activity::class.java)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.preferSystemDocumentsUi(activity)
        try {
            activity.startActivityForResult(intent, CONFIG_IMPORT_REQUEST_CODE)
        } catch (_: Throwable) {
            val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                activity.startActivityForResult(Intent.createChooser(fallback, "选择 Wx-enh 配置文件"), CONFIG_IMPORT_REQUEST_CODE)
            } catch (_: Throwable) {
                imports.cancel(ticket)
                Toast.makeText(activity, "当前系统不支持选择配置文件", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Synchronized
    private fun hookActivityResult(clazz: Class<*>) {
        if (hookedClasses.contains(clazz)) return
        try {
            XposedBridge.hookAllMethods(clazz, "onActivityResult", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val requestCode = param.args.getOrNull(0) as? Int ?: return
                    if (requestCode != CONFIG_EXPORT_REQUEST_CODE && requestCode != CONFIG_IMPORT_REQUEST_CODE) return
                    val activity = param.thisObject as? Activity ?: return
                    val pending = if (requestCode == CONFIG_EXPORT_REQUEST_CODE) exports else imports
                    val ticket = pending.claim(activity) ?: return
                    val resultCode = param.args.getOrNull(1) as? Int
                    val data = param.args.getOrNull(2) as? Intent
                    val uri = data?.data
                    if (resultCode != Activity.RESULT_OK || uri == null ||
                        activity.isFinishing || activity.isDestroyed) {
                        pending.cancel(ticket)
                        return
                    }
                    pending.complete(ticket, uri, null)
                }
            })
            hookedClasses.add(clazz)
        } catch (_: Throwable) {
        }
    }
}

internal object YooConfigBackup {
    private const val VERSION = 1
    private const val TYPE_BOOLEAN = "boolean"
    private const val TYPE_INT = "int"
    private const val TYPE_LONG = "long"
    private const val TYPE_FLOAT = "float"
    private const val TYPE_STRING = "string"
    private const val TYPE_STRING_SET = "string_set"
    private const val KEY_TYPE = "type"
    private const val KEY_VALUE = "value"

    // Stored configuration names remain backup-compatible independently of installed features.
    private val prefsNames = listOf(
        UI_PREFS_NAME,
        "Yoo_call_media_limit_config",
        "Yoo_fake_location_config",
        "Yoo_game_emoji_config",
        "Yoo_finder_media_download",
        "Yoo_extra_config",
        "Yoo_status_text_limit_config",
        "Yoo_edit_message_config",
        "Yoo_disable_hot_update_config",
        "Yoo_remove_moments_ads_config",
        "Yoo_moments_auto_comment_config",
        "Yoo_moments_auto_like_config",
        "Yoo_moments_auto_forward_config",
        "Yoo_moments_auto_refresh_config",
        "Yoo_moments_contact_filter_config",
        "Yoo_moments_bottom_detail_config",
        "Yoo_moments_post_notification_config",
        "Yoo_moments_fake_interaction_config",
        "Yoo_profile_id_config",
        "settings_entry",
        "floating_shortcut_menu",
        "Yoo_quick_mark_read_config",
        "Yoo_custom_notification",
        "Yoo_conversation_groups",
        "Yoo_conversation_tabs",
        "Yoo_auto_reply_config",
        "Yoo_message_affix_config",
        "Yoo_input_hint_config",
        "Yoo_legacy_chat_input_config",
        "Yoo_link_parse_config",
        "Yoo_auto_original_image_config",
        "Yoo_auto_view_original_config",
        "Yoo_block_at_all_notification_config",
        "Yoo_keyword_notification_config",
        "Yoo_text_speech_config",
        "Yoo_text_voice_config",
        "Yoo_zombie_check_config",
        "Yoo_wechat_keep_alive_config",
        "Yoo_quote_delete_clear_config",
        "Yoo_chat_time_style_config",
        "Yoo_emoji_save_config",
        "Yoo_swipe_quote_config",
        "Yoo_audio_transform_config",
        "Yoo_fake_voice_duration_config",
        "Yoo_message_bubble_config",
        "Yoo_message_text_color_config",
        "Yoo_hide_chat_avatar_config",
        "Yoo_hide_chat_menu_config",
        "Yoo_quick_contact_edit_config",
        "Yoo_round_avatar_config",
        "Yoo_custom_friend_avatar_config",
        "Yoo_message_block_config",
        "Yoo_group_leave_monitor_config",
        "Yoo_group_rename_monitor_config",
        "Yoo_multi_recall_config",
        "Yoo_voice_forward_config",
        "Yoo_fake_scan_camera_config",
        "Yoo_redpacket_config",
        "Yoo_anti_recall_config",
        "Yoo_protobuf_packet_config",
        "Yoo_script_plugin_config",
        "Yoo_wechat_tablet_config",
        "Yoo_transfer_config",
        "Yoo_fake_wallet_balance_config",
        "Yoo_member_title_config",
        "Yoo_real_name_tail_config",
        "Yoo_group_nickname_color_config"
    ).distinct()

    fun exportToUri(context: Context, uri: Uri): Int {
        return runCatching {
            val prefsJson = JSONObject()
            var itemCount = 0
            prefsNames.forEach { name ->
                val sp = YooStorage.preferences(context, name)
                val entries = JSONObject()
                sp.all.forEach { (key, value) ->
                    encodePreferenceValue(value)?.let { encoded ->
                        entries.put(key, encoded)
                        itemCount++
                    }
                }
                if (entries.length() > 0) {
                    prefsJson.put(name, entries)
                }
            }
            val root = JSONObject().apply {
                put("format", "YooConfigBackup")
                put("version", VERSION)
                put("appVersion", BuildConfig.VERSION_NAME)
                put("exportedAt", System.currentTimeMillis())
                put("prefs", prefsJson)
            }
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                output.write(root.toString(2).toByteArray(Charsets.UTF_8))
            } ?: return 0
            itemCount
        }.getOrDefault(0)
    }

    fun importFromUri(context: Context, uri: Uri): Int {
        return runCatching {
            val text = context.contentResolver.openInputStream(uri)?.use { input ->
                input.reader(Charsets.UTF_8).readText()
            }.orEmpty()
            if (text.isBlank()) return 0
            val root = JSONObject(text)
            if (root.optString("format") !in setOf("YooConfigBackup", dev.yoo.migration.LegacyNames.LEGACY_BACKUP_FORMAT)) return 0
            val prefsJson = root.optJSONObject("prefs") ?: return 0
            var itemCount = 0
            prefsNames.forEach { name ->
                val entries = prefsJson.optJSONObject(name)
                    ?: prefsJson.optJSONObject(dev.yoo.migration.LegacyNames.toLegacyConfigName(name))
                    ?: return@forEach
                val editor = YooStorage.preferences(context, name).edit().clear()
                val keys = entries.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val encoded = entries.optJSONObject(key) ?: continue
                    if (decodePreferenceValue(editor, key, encoded)) {
                        itemCount++
                    }
                }
                editor.commit()
            }
            itemCount
        }.getOrDefault(0)
    }

    private fun encodePreferenceValue(value: Any?): JSONObject? {
        val obj = JSONObject()
        when (value) {
            is Boolean -> {
                obj.put(KEY_TYPE, TYPE_BOOLEAN)
                obj.put(KEY_VALUE, value)
            }
            is Int -> {
                obj.put(KEY_TYPE, TYPE_INT)
                obj.put(KEY_VALUE, value)
            }
            is Long -> {
                obj.put(KEY_TYPE, TYPE_LONG)
                obj.put(KEY_VALUE, value)
            }
            is Float -> {
                obj.put(KEY_TYPE, TYPE_FLOAT)
                obj.put(KEY_VALUE, value.toDouble())
            }
            is String -> {
                obj.put(KEY_TYPE, TYPE_STRING)
                obj.put(KEY_VALUE, value)
            }
            is Set<*> -> {
                obj.put(KEY_TYPE, TYPE_STRING_SET)
                obj.put(KEY_VALUE, JSONArray().apply {
                    value.filterIsInstance<String>().forEach { put(it) }
                })
            }
            else -> return null
        }
        return obj
    }

    private fun decodePreferenceValue(
        editor: SharedPreferences.Editor,
        key: String,
        encoded: JSONObject
    ): Boolean {
        return try {
            when (encoded.optString(KEY_TYPE)) {
                TYPE_BOOLEAN -> editor.putBoolean(key, encoded.optBoolean(KEY_VALUE))
                TYPE_INT -> editor.putInt(key, encoded.optInt(KEY_VALUE))
                TYPE_LONG -> editor.putLong(key, encoded.optLong(KEY_VALUE))
                TYPE_FLOAT -> editor.putFloat(key, encoded.optDouble(KEY_VALUE).toFloat())
                TYPE_STRING -> editor.putString(key, encoded.optString(KEY_VALUE, ""))
                TYPE_STRING_SET -> editor.putStringSet(key, decodeStringSet(encoded.optJSONArray(KEY_VALUE)))
                else -> return false
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun decodeStringSet(array: JSONArray?): Set<String> {
        if (array == null) return emptySet()
        val result = LinkedHashSet<String>()
        for (i in 0 until array.length()) {
            result.add(array.optString(i, ""))
        }
        return result
    }
}

@Composable
internal fun Modifier.responsiveTap(
    onClick: () -> Unit,
    onPressedChange: (Boolean) -> Unit = {}
): Modifier {
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnPressedChange by rememberUpdatedState(onPressedChange)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            currentOnPressedChange(true)
            val up = waitForUpOrCancellation()
            currentOnPressedChange(false)
            if (up != null) {
                currentOnClick()
            }
        }
    }
}

@Composable
internal fun rememberPressFeedbackColor(pressed: Boolean): Color {
    var feedbackVisible by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (pressed) {
            feedbackVisible = true
        } else {
            delay(PRESS_RELEASE_DELAY_MS)
            feedbackVisible = false
        }
    }
    val target = if (feedbackVisible) {
        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.075f)
    } else {
        Color.Transparent
    }
    return animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = if (pressed) 90 else 210),
        label = "PressFeedback"
    ).value
}

@Composable
internal fun YooSettingsTheme(context: Context, content: @Composable () -> Unit) {
    dev.yoo.ui.YooTheme(context, content)
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun MainSettingsPage(
    context: Context,
    providers: List<FeatureSettingsProvider>,
    listState: LazyListState,
    onOpenProvider: (FeatureSettingsProvider) -> Unit,
    onOpenScriptPluginManager: () -> Unit
) {
    dev.yoo.ui.YooSettingsHome(context, providers, listState, onOpenProvider, onOpenScriptPluginManager)
}

internal data class TemplateVariable(
    val token: String,
    val label: String
)

internal sealed class DetailPage {
    data class Feature(val provider: FeatureSettingsProvider) : DetailPage()
    class ScriptPluginManager : DetailPage()
}

internal data class SettingsNavKey(val page: DetailPage?) : NavKey

internal fun featureSubSearchTerms(featureId: String): List<String> {
    return when (featureId) {
        AntiRecallFeature.ID -> listOf(
            "私聊防撤回", "群聊防撤回", "公众号防撤回", "撤回提示", "自定义撤回提示", "发送时间", "撤回时间", "时间格式", "语音防撤回", "图片防撤回", "视频防撤回"
        )
        InputHintFeature.ID -> listOf(
            "输入框提示", "聊天输入框", "默认提示", "占位文字", "发送统计", "消息数量", "文字字数"
        )
        TypingReportBlockFeature.ID -> listOf("拦截正在输入上报", "屏蔽正在输入", "正在输入", "输入状态", "输入上报")
        MessageDetailsSettingsProvider.FEATURE_ID -> listOf(
            "消息显示时间", "消息显示详情", "消息详情", "消息时间", "消息类型", "时间格式", "时间颜色", "间距", "字体大小",
            "会话时间样式", "会话时间", "微信时间", "自定义时间", "隐藏时间"
        )
        EmojiSaveFeature.ID -> listOf("保存表情", "表情保存", "动画表情", "长按菜单", "本地文件")
        SwipeQuoteFeature.ID -> listOf("滑动手势", "左滑引用", "右滑复读", "长按复读", "菜单复读", "+1", "复读语音", "语音时长", "滑动距离")
        CallMediaLimitFeature.ID -> listOf("通话媒体限制", "语音通话", "视频通话", "播放语音", "查看视频", "打开拍摄")
        GameEmojiFeature.ID -> listOf("指定骰子猜拳", "自定义骰子", "骰子点数", "猜拳结果", "剪刀", "石头", "布", "发送时选择")
        ScheduledTaskFeature.ID -> listOf("定时任务", "定时发送", "聊天发送", "朋友圈定时发布", "朋友圈任务", "文字图片视频", "计划发送", "循环发送", "每日发送", "每周发送", "定时转发")
            QQMusicOrderFeature.ID -> listOf("QQ点歌", "点歌", "音乐卡片", "type=3", "type=76", "切换卡片类型", "点歌发送卡片", "点歌发送语音", "列表选歌", "XML列表", "账号参数", "状态查询", "UIN", "UID", "GUID", "OpenUDID", "触发词", "歌手", "封面", "AppID", "允许点歌聊天")
        SnsAntiRecallFeature.ID -> listOf(
            "朋友圈防撤回", "朋友圈评论防撤回", "评论防撤回", "已删除标签", "自定义撤回提示", "评论撤回提示", "提示开关", "三天可见", "个人主页朋友圈", "发现页朋友圈", "强制旧版个人主页朋友圈"
        )
        RemoveMomentsAdsFeature.ID -> listOf("去除朋友圈广告", "朋友圈广告", "广告屏蔽")
        ProfileIdFeature.ID -> listOf("显示ID", "好友ID", "群聊ID", "wxid", "复制ID", "资料页ID")
        QuickRestartFeature.ID -> listOf("快捷重启", "重启微信", "重新打开微信", "加号菜单", "快捷终止", "结束微信")
        FakeScanCameraFeature.ID -> listOf("伪造扫码相机", "扫码相机", "扫一扫", "相册扫码", "扫码入口")
        StatusTextLimitFeature.ID -> listOf("解除状态词长度限制", "状态词", "微信状态", "状态长度", "字数限制")
        ScriptPluginFeature.ID -> listOf("本地插件", "插件列表", "插件导入", "插件编辑", "插件重载", "插件配置", "启用插件", "禁用插件")
        else -> emptyList()
    }
}

internal sealed class ScheduledTaskRoute {
    object Main : ScheduledTaskRoute()
    object Editor : ScheduledTaskRoute()
    object ContactPicker : ScheduledTaskRoute()
    data class FavoritePicker(val index: Int, val request: FavoritePickerRequest) : ScheduledTaskRoute()
}

internal fun ScheduledTaskRoute.depth(): Int = when (this) {
    ScheduledTaskRoute.Main -> 0
    ScheduledTaskRoute.Editor -> 1
    ScheduledTaskRoute.ContactPicker,
    is ScheduledTaskRoute.FavoritePicker -> 2
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun <T> SettingsRouteTransition(
    targetState: T,
    modifier: Modifier = Modifier.fillMaxSize(),
    label: String,
    depthOf: (T) -> Int,
    horizontalOnSameDepth: Boolean = true,
    content: @Composable (T) -> Unit
) {
    AnimatedContent(
        targetState = targetState,
        transitionSpec = {
            val initialDepth = depthOf(initialState)
            val targetDepth = depthOf(targetState)
            if (!horizontalOnSameDepth && initialDepth == targetDepth) {
                fadeIn(animationSpec = tween(120)) togetherWith
                    fadeOut(animationSpec = tween(90))
            } else {
                val forward = targetDepth >= initialDepth
                val enter = slideInHorizontally(
                    animationSpec = tween(240),
                    initialOffsetX = { width -> if (forward) width else -width / 4 }
                ) + fadeIn(animationSpec = tween(160))
                val exit = slideOutHorizontally(
                    animationSpec = tween(220),
                    targetOffsetX = { width -> if (forward) -width / 4 else width }
                ) + fadeOut(animationSpec = tween(140))
                enter togetherWith exit
            }
        },
        modifier = modifier.background(MiuixTheme.colorScheme.background),
        label = label
    ) { route ->
        content(route)
    }
}

@Composable
internal fun FeatureSettingsPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    CompositionLocalProvider(dev.yoo.ui.LocalSettingsNavigateBack provides onBack) {
        when (provider.featureId()) {
            GameEmojiFeature.ID -> GameEmojiMiuixPage(context, provider, onBack)
            MessageDetailsSettingsProvider.FEATURE_ID -> MessageDetailsConfigPage(
                context,
                remember(context) { YooStorage.preferences(context, YooExtraSettings.PREFS_NAME) },
                onBack
            )
            StatusTextLimitFeature.ID -> StatusTextLimitMiuixPage(context, provider, onBack)
            else -> dev.yoo.ui.FeatureScreen(context, provider, onBack)
        }
    }
}

@Composable
internal fun StatusTextLimitMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { YooStorage.preferences(context, StatusTextLimitSettings.PREFS_NAME) }
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        bottomBar = {
            BottomActionBar("返回", onBack)
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp
            )
        ) {
            item { SmallTitle(text = "个人状态") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        StatusTextLimitSettings.KEY_ENABLE,
                        "解除状态词长度限制",
                        "开启后个人状态词可超过微信默认 10 字限制",
                        StatusTextLimitSettings.DEFAULT_ENABLE
                    )
                }
            }
        }
    }
}

@Composable
internal fun InputHintMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { InputHintSettings.preferences(context) }
    var enabled by remember {
        mutableStateOf(sp.getBoolean(InputHintSettings.KEY_ENABLE, InputHintSettings.DEFAULT_ENABLE))
    }
    var statisticsEnabled by remember {
        mutableStateOf(
            sp.getBoolean(
                InputHintSettings.KEY_STATISTICS_ENABLE,
                InputHintSettings.DEFAULT_STATISTICS_ENABLE
            )
        )
    }
    var template by remember { mutableStateOf(InputHintSettings.template(sp)) }
    var stats by remember { mutableStateOf(InputHintStats()) }
    DisposableEffect(statisticsEnabled) {
        val subscription = if (statisticsEnabled) {
            stats = OutgoingMessageStatsRepository.current()
            OutgoingMessageStatsRepository.subscribe {
                stats = OutgoingMessageStatsRepository.current()
            }
        } else {
            stats = InputHintStats()
            null
        }
        onDispose { subscription?.unsubscribe() }
    }
    val preview = InputHintSettings.renderTemplate(template, stats)
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack,
        floatingActions = {
            PageActionColumn(
                primaryText = "保存",
                onPrimaryClick = {
                    template = InputHintSettings.normalizeTemplate(template)
                    sp.edit()
                        .putBoolean(InputHintSettings.KEY_ENABLE, enabled)
                        .putBoolean(InputHintSettings.KEY_STATISTICS_ENABLE, statisticsEnabled)
                        .putString(InputHintSettings.KEY_TEMPLATE, template)
                        .apply()
                    Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
                },
                secondaryText = "重置",
                onSecondaryClick = {
                    enabled = InputHintSettings.DEFAULT_ENABLE
                    statisticsEnabled = InputHintSettings.DEFAULT_STATISTICS_ENABLE
                    template = InputHintSettings.DEFAULT_TEMPLATE
                },
                middleText = "取消",
                onMiddleClick = onBack
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "聊天输入框") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = enabled,
                        title = "输入框提示",
                        summary = "自定义聊天输入框没有文字时显示的内容"
                    ) {
                        enabled = it
                    }
                    if (enabled) {
                        InsetDivider()
                        SwitchRow(
                            checked = statisticsEnabled,
                            title = "统计今日发送数量",
                            summary = "统计今天自己实际发送的消息"
                        ) {
                            statisticsEnabled = it
                        }
                        InsetDivider()
                        VariableInputRow(
                            title = "提示文本",
                            summary = if (statisticsEnabled) {
                                "点击下方中文变量插入到光标位置"
                            } else {
                                "输入自定义提示内容"
                            },
                            value = template,
                            variables = if (statisticsEnabled) inputHintTemplateVariables else emptyList(),
                            minLines = 1,
                            contentHorizontalPadding = 18.dp,
                            useSettingsRowTypography = true
                        ) {
                            template = it
                        }
                        InsetDivider()
                        InfoRow("当前提示", preview, 15.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SnsAntiRecallMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { YooStorage.preferences(context, SnsAntiRecallSettings.PREFS_NAME) }
    var momentMarkText by remember {
        mutableStateOf(
            sp.getString(
                SnsAntiRecallSettings.KEY_CUSTOM_MARK_TEXT,
                SnsAntiRecallSettings.DEFAULT_CUSTOM_MARK_TEXT
            ).orEmpty()
        )
    }
    var commentMarkText by remember {
        mutableStateOf(
            sp.getString(
                SnsAntiRecallSettings.KEY_COMMENT_CUSTOM_MARK_TEXT,
                SnsAntiRecallSettings.DEFAULT_COMMENT_CUSTOM_MARK_TEXT
            ).orEmpty()
        )
    }
    var momentMarkEnabled by remember {
        mutableStateOf(
            sp.getBoolean(
                SnsAntiRecallSettings.KEY_CUSTOM_MARK_ENABLE,
                SnsAntiRecallSettings.DEFAULT_CUSTOM_MARK_ENABLE
            )
        )
    }
    var commentMarkEnabled by remember {
        mutableStateOf(
            sp.getBoolean(
                SnsAntiRecallSettings.KEY_COMMENT_CUSTOM_MARK_ENABLE,
                SnsAntiRecallSettings.DEFAULT_COMMENT_CUSTOM_MARK_ENABLE
            )
        )
    }
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "朋友圈") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        SnsAntiRecallSettings.KEY_ENABLE,
                        "朋友圈防撤回",
                        "已缓存的朋友圈在对方删除或限制可见范围后继续显示",
                        SnsAntiRecallSettings.DEFAULT_ENABLE
                    )
                    InsetDivider()
                    SwitchRow(
                        checked = momentMarkEnabled,
                        title = "自定义朋友圈撤回提示",
                        summary = "开启后可自定义朋友圈正文被删除时的提示文案"
                    ) { checked ->
                        momentMarkEnabled = checked
                        sp.edit().putBoolean(SnsAntiRecallSettings.KEY_CUSTOM_MARK_ENABLE, checked).apply()
                    }
                    if (momentMarkEnabled) {
                        InsetDivider()
                        InputRow(
                            "朋友圈提示文案", "默认 [已删除]", momentMarkText,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true
                        ) { momentMarkText = it }
                    }
                    InsetDivider()
                    SwitchRow(
                        sp,
                        SnsAntiRecallSettings.KEY_COMMENT_ENABLE,
                        "朋友圈评论防撤回",
                        "已缓存的朋友圈评论被删除后继续显示，并标记已删除",
                        SnsAntiRecallSettings.DEFAULT_COMMENT_ENABLE
                    )
                    InsetDivider()
                    SwitchRow(
                        checked = commentMarkEnabled,
                        title = "自定义评论撤回提示",
                        summary = "开启后可自定义朋友圈评论被删除时的提示文案"
                    ) { checked ->
                        commentMarkEnabled = checked
                        sp.edit().putBoolean(SnsAntiRecallSettings.KEY_COMMENT_CUSTOM_MARK_ENABLE, checked).apply()
                    }
                    if (commentMarkEnabled) {
                        InsetDivider()
                        InputRow(
                            "评论提示文案", "默认 [已删除]", commentMarkText,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true
                        ) { commentMarkText = it }
                    }
                    InsetDivider()
                    SwitchRow(
                        sp,
                        SnsAntiRecallSettings.KEY_FORCE_LEGACY_PROFILE,
                        "强制旧版个人主页朋友圈",
                        "Flutter 个人主页看不到已删除朋友圈时，改用微信旧版 SnsUserUI",
                        SnsAntiRecallSettings.DEFAULT_FORCE_LEGACY_PROFILE
                    )
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            sp.edit()
                .putString(
                    SnsAntiRecallSettings.KEY_CUSTOM_MARK_TEXT,
                    momentMarkText.ifBlank { SnsAntiRecallSettings.DEFAULT_CUSTOM_MARK_TEXT }
                )
                .putString(
                    SnsAntiRecallSettings.KEY_COMMENT_CUSTOM_MARK_TEXT,
                    commentMarkText.ifBlank { SnsAntiRecallSettings.DEFAULT_COMMENT_CUSTOM_MARK_TEXT }
                )
                .apply()
        }
    }
}

@Composable
internal fun MessageDetailsConfigPage(
    context: Context,
    sp: SharedPreferences,
    onBack: () -> Unit
) {
    val chatTimePrefs = remember(context) { YooStorage.preferences(context, ChatTimeStyleSettings.PREFS_NAME) }
    var enabled by remember {
        mutableStateOf(
            sp.getBoolean(
                YooExtraSettings.KEY_MESSAGE_DETAILS,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS
            )
        )
    }
    var marginLeft by remember {
        mutableStateOf(
            sp.getInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_LEFT,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL
            ).toString()
        )
    }
    var marginTop by remember {
        mutableStateOf(
            sp.getInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_TOP,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL
            ).toString()
        )
    }
    var marginRight by remember {
        mutableStateOf(
            sp.getInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_RIGHT,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL
            ).toString()
        )
    }
    var marginBottom by remember {
        mutableStateOf(
            sp.getInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_BOTTOM,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL
            ).toString()
        )
    }
    var lightBg by remember {
        mutableStateOf(
            sp.getString(
                YooExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_BG,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_BG
            ).orEmpty()
        )
    }
    var lightText by remember {
        mutableStateOf(
            sp.getString(
                YooExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_TEXT,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT
            ).orEmpty()
        )
    }
    var darkBg by remember {
        mutableStateOf(
            sp.getString(
                YooExtraSettings.KEY_MESSAGE_DETAILS_DARK_BG,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_BG
            ).orEmpty()
        )
    }
    var darkText by remember {
        mutableStateOf(
            sp.getString(
                YooExtraSettings.KEY_MESSAGE_DETAILS_DARK_TEXT,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_TEXT
            ).orEmpty()
        )
    }
    var format by remember {
        mutableStateOf(
            sp.getString(
                YooExtraSettings.KEY_MESSAGE_DETAILS_FORMAT,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT
            ).orEmpty()
        )
    }
    var timeFormat by remember {
        mutableStateOf(
            sp.getString(
                YooExtraSettings.KEY_MESSAGE_DETAILS_TIME_FORMAT,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_TIME_FORMAT
            ).orEmpty()
        )
    }
    var textSize by remember {
        mutableStateOf(
            sp.getInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_TEXT_SIZE,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_TEXT_SIZE
            ).toString()
        )
    }
    var clickShow by remember {
        mutableStateOf(
            sp.getBoolean(
                YooExtraSettings.KEY_MESSAGE_DETAILS_CLICK,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_CLICK
            )
        )
    }
    var formatContent by remember {
        mutableStateOf(
            sp.getBoolean(
                YooExtraSettings.KEY_MESSAGE_DETAILS_FORMAT_CONTENT,
                YooExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT_CONTENT
            )
        )
    }
    var chatTimeEnabled by remember {
        mutableStateOf(
            chatTimePrefs.getBoolean(
                ChatTimeStyleSettings.KEY_ENABLE,
                ChatTimeStyleSettings.DEFAULT_ENABLE
            )
        )
    }
    var chatTimeMode by remember {
        mutableStateOf(
            ChatTimeStyleSettings.normalizeMode(
                chatTimePrefs.getString(ChatTimeStyleSettings.KEY_MODE, ChatTimeStyleSettings.DEFAULT_MODE)
            )
        )
    }
    var chatTimeFormat by remember {
        mutableStateOf(
            chatTimePrefs.getString(
                ChatTimeStyleSettings.KEY_TIME_FORMAT,
                ChatTimeStyleSettings.DEFAULT_TIME_FORMAT
            ).orEmpty().ifBlank { ChatTimeStyleSettings.DEFAULT_TIME_FORMAT }
        )
    }

    fun setClickShow(value: Boolean) {
        clickShow = value
        sp.edit().putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS_CLICK, value).apply()
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        sp.edit().putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS, value).apply()
    }

    fun setChatTimeEnabled(value: Boolean) {
        chatTimeEnabled = value
        chatTimePrefs.edit().putBoolean(ChatTimeStyleSettings.KEY_ENABLE, value).apply()
    }

    fun setChatTimeMode(value: String) {
        val normalized = ChatTimeStyleSettings.normalizeMode(value)
        chatTimeMode = normalized
        chatTimePrefs.edit().putString(ChatTimeStyleSettings.KEY_MODE, normalized).apply()
    }

    fun setChatTimeFormat(value: String) {
        chatTimeFormat = value
        chatTimePrefs.edit().putString(ChatTimeStyleSettings.KEY_TIME_FORMAT, value).apply()
    }

    fun resetChatTimeValues() {
        chatTimeEnabled = ChatTimeStyleSettings.DEFAULT_ENABLE
        chatTimeMode = ChatTimeStyleSettings.DEFAULT_MODE
        chatTimeFormat = ChatTimeStyleSettings.DEFAULT_TIME_FORMAT
        chatTimePrefs.edit()
            .putBoolean(ChatTimeStyleSettings.KEY_ENABLE, chatTimeEnabled)
            .putString(ChatTimeStyleSettings.KEY_MODE, chatTimeMode)
            .putString(ChatTimeStyleSettings.KEY_TIME_FORMAT, chatTimeFormat)
            .apply()
    }

    fun resetValues() {
        setEnabled(YooExtraSettings.DEFAULT_MESSAGE_DETAILS)
        setClickShow(YooExtraSettings.DEFAULT_MESSAGE_DETAILS_CLICK)
        marginLeft = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL.toString()
        marginTop = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL.toString()
        marginRight = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL.toString()
        marginBottom = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL.toString()
        lightBg = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_BG
        lightText = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT
        darkBg = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_BG
        darkText = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_TEXT
        format = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT
        timeFormat = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_TIME_FORMAT
        textSize = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_TEXT_SIZE.toString()
        formatContent = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT_CONTENT
        resetChatTimeValues()
    }

    fun saveValues() {
        val savedLightBg = cleanMessageDetailsColor(lightBg, YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_BG)
        val savedLightText = cleanMessageDetailsColor(lightText, YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT)
        val savedDarkBg = cleanMessageDetailsColor(darkBg, YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_BG)
        val savedDarkText = cleanMessageDetailsColor(darkText, YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_TEXT)
        sp.edit()
            .putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS, enabled)
            .putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS_CLICK, clickShow)
            .putInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_LEFT,
                marginLeft.toIntOrNull()?.coerceIn(
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MIN,
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MAX
                ) ?: YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL
            )
            .putInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_TOP,
                marginTop.toIntOrNull()?.coerceIn(
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MIN,
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MAX
                ) ?: YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL
            )
            .putInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_RIGHT,
                marginRight.toIntOrNull()?.coerceIn(
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MIN,
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MAX
                ) ?: YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL
            )
            .putInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_BOTTOM,
                marginBottom.toIntOrNull()?.coerceIn(
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MIN,
                    YooExtraSettings.MESSAGE_DETAILS_MARGIN_MAX
                ) ?: YooExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL
            )
            .putString(YooExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_BG, savedLightBg)
            .putString(YooExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_TEXT, savedLightText)
            .putString(YooExtraSettings.KEY_MESSAGE_DETAILS_DARK_BG, savedDarkBg)
            .putString(YooExtraSettings.KEY_MESSAGE_DETAILS_DARK_TEXT, savedDarkText)
            .putString(YooExtraSettings.KEY_MESSAGE_DETAILS_FORMAT, format.ifBlank { YooExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT })
            .putString(YooExtraSettings.KEY_MESSAGE_DETAILS_TIME_FORMAT, timeFormat.ifBlank { YooExtraSettings.DEFAULT_MESSAGE_DETAILS_TIME_FORMAT })
            .putInt(
                YooExtraSettings.KEY_MESSAGE_DETAILS_TEXT_SIZE,
                (textSize.toIntOrNull() ?: YooExtraSettings.DEFAULT_MESSAGE_DETAILS_TEXT_SIZE)
                    .coerceIn(
                        YooExtraSettings.MESSAGE_DETAILS_TEXT_SIZE_MIN,
                        YooExtraSettings.MESSAGE_DETAILS_TEXT_SIZE_MAX
                    )
            )
            .putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS_FORMAT_CONTENT, formatContent)
            .apply()
        lightBg = savedLightBg
        lightText = savedLightText
        darkBg = savedDarkBg
        darkText = savedDarkText
        Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
    }

    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    PageScaffold(
        title = "消息显示时间",
        largeTitle = "消息显示时间",
        scrollBehavior = scrollBehavior,
        bottomBar = {
            BottomActionBar(
                primaryText = "保存设置",
                onPrimaryClick = { saveValues() },
                secondaryText = "返回",
                onSecondaryClick = onBack
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp
            )
        ) {
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "基础") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = enabled,
                        title = "消息显示时间",
                        summary = "显示在整条消息内容下方，按收发方向对齐",
                        onCheckedChange = ::setEnabled
                    )
                    if (enabled) {
                        InsetDivider()
                        SwitchRow(
                            checked = clickShow,
                            title = "点击显详情",
                            summary = "点击时间文字后打开该条消息内容详情",
                            onCheckedChange = ::setClickShow
                        )
                        if (clickShow) {
                            InsetDivider()
                            SwitchRow(
                                checked = formatContent,
                                title = "内容格式化",
                                summary = "打开详情时格式化 XML 内容",
                                onCheckedChange = { formatContent = it }
                            )
                        }
                    }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "会话时间") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = chatTimeEnabled,
                        title = "启用会话时间样式",
                        summary = "关闭后完全交给微信原生处理",
                        onCheckedChange = ::setChatTimeEnabled
                    )
                    if (chatTimeEnabled) {
                        InsetDivider()
                        PopupChoiceRow(
                            title = "显示方式",
                            summary = chatTimeModeLabel(chatTimeMode),
                            options = chatTimeModeChoices(),
                            currentValue = chatTimeMode,
                            onValueChanged = ::setChatTimeMode,
                            useSettingsRowTypography = true
                        )
                        if (chatTimeMode == ChatTimeStyleSettings.MODE_CUSTOM ||
                            chatTimeMode == ChatTimeStyleSettings.MODE_EVERY
                        ) {
                            InsetDivider()
                            InputRow(
                                title = "会话时间格式",
                                summary = "例如 yyyy-MM-dd HH:mm:ss",
                                value = chatTimeFormat,
                                useSecondaryVariantSurface = true,
                                useSettingsRowTypography = true,
                                onValueChange = ::setChatTimeFormat
                            )
                        }
                    }
                }
            }
            if (enabled) {
                item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "颜色") }
                item {
                    SettingsCard {
                        MessageDetailsStyleColorRow(
                            "浅色背景",
                            "浅色模式消息时间背景",
                            lightBg,
                            onReset = { lightBg = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_BG }
                        ) { lightBg = it.take(9) }
                        InsetDivider()
                        MessageDetailsStyleColorRow(
                            "浅色文字",
                            "浅色模式消息时间文字",
                            lightText,
                            onReset = { lightText = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT }
                        ) { lightText = it.take(9) }
                        InsetDivider()
                        MessageDetailsStyleColorRow(
                            "深色背景",
                            "深色模式消息时间背景",
                            darkBg,
                            onReset = { darkBg = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_BG }
                        ) { darkBg = it.take(9) }
                        InsetDivider()
                        MessageDetailsStyleColorRow(
                            "深色文字",
                            "深色模式消息时间文字",
                            darkText,
                            onReset = { darkText = YooExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_TEXT }
                        ) { darkText = it.take(9) }
                    }
                }
            }
            if (enabled) {
                item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "文本") }
                item {
                    SettingsCard {
                        VariableInputRow(
                            title = "文本格式",
                            summary = "显示在消息旁的内容模板",
                            value = format,
                            variables = messageDetailsVariables(),
                            useSettingsRowTypography = true,
                            onValueChange = { format = it }
                        )
                        InsetDivider()
                        PopupChoiceRow(
                            title = "时间显示",
                            summary = messageDetailsTimeFormatChoices(timeFormat).first { it.value == timeFormat }.label,
                            options = messageDetailsTimeFormatChoices(timeFormat),
                            currentValue = timeFormat,
                            onValueChanged = { timeFormat = it },
                            useSettingsRowTypography = true
                        )
                        InsetDivider()
                        InputRow(
                            "自定义时间格式", "yyyy 年、MM 月、dd 日；例如 yyyy-MM-dd HH:mm:ss", timeFormat,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true,
                            onValueChange = { timeFormat = it }
                        )
                    }
                }
            }
            if (enabled) {
                item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "布局") }
                item {
                    SettingsCard {
                        NumberInputRow(
                            "字体大小", "单位 sp，范围 8–16", textSize,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true,
                            onValueChange = { textSize = it }
                        )
                        InsetDivider()
                        NumberInputRow(
                            "左间距", "范围 -6–12dp，负数向左偏移", marginLeft,
                            allowNegative = true,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true,
                            onValueChange = { marginLeft = it }
                        )
                        InsetDivider()
                        NumberInputRow(
                            "上间距", "范围 -6–12dp，负数向上偏移", marginTop,
                            allowNegative = true,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true,
                            onValueChange = { marginTop = it }
                        )
                        InsetDivider()
                        NumberInputRow(
                            "右间距", "范围 -6–12dp，负数向右偏移", marginRight,
                            allowNegative = true,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true,
                            onValueChange = { marginRight = it }
                        )
                        InsetDivider()
                        NumberInputRow(
                            "下间距", "时间文字下方的间距，范围 -6–12dp", marginBottom,
                            allowNegative = true,
                            useSecondaryVariantSurface = true,
                            useSettingsRowTypography = true,
                            onValueChange = { marginBottom = it }
                        )
                    }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "操作") }
            item {
                SettingsCard {
                    SettingsActionRow("恢复默认", "重置本页全部消息显示时间设置") {
                        resetValues()
                        Toast.makeText(context, "已关闭消息时间，请保存默认样式", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
}

internal fun cleanMessageDetailsColor(value: String, fallback: String): String {
    return cleanUiColor(value).ifEmpty { fallback }
}

internal fun messageDetailsTimeFormatChoices(current: String): List<PopupChoice<String>> {
    val choices = listOf(
        PopupChoice(label = "时分秒 · 14:30:05", value = "HH:mm:ss"),
        PopupChoice(label = "月日 时分秒 · 09-11 14:30:05", value = "MM-dd HH:mm:ss"),
        PopupChoice(label = "年月日 时分秒 · 2026-09-11 14:30:05", value = "yyyy-MM-dd HH:mm:ss"),
        PopupChoice(label = "中文年月日 · 2026年9月11日 14:30:05", value = "yyyy年M月d日 HH:mm:ss"),
        PopupChoice(label = "仅年月日 · 2026-09-11", value = "yyyy-MM-dd")
    )
    return if (choices.any { it.value == current }) choices
    else choices + PopupChoice(label = "自定义 · "+ current.ifBlank { "默认时分秒" }, value = current)
}

internal fun messageDetailsVariables(): List<TemplateVariable> {
    return listOf(
        TemplateVariable("\${time}", "时间"),
        TemplateVariable("\${relativeTime}", "相对时间"),
        TemplateVariable("\${type}", "消息类型（含文件、红包、小程序等）"),
        TemplateVariable("\${appType}", "卡片子类型编号（非卡片为空）"),
        TemplateVariable("\${baseType}", "基础消息类型编号"),
        TemplateVariable("\${direction}", "收发方向"),
        TemplateVariable("\${talker}", "会话 ID"),
        TemplateVariable("\${createTime}", "消息时间戳（毫秒）"),
        TemplateVariable("\${rawAtUserList}", "原始艾特名单"),
        TemplateVariable("\${typeDec}", "类型编号（十进制）"),
        TemplateVariable("\${typeHex}", "类型编号（十六进制）"),
        TemplateVariable("\${msgId}", "本地消息编号"),
        TemplateVariable("\${msgSvrId}", "服务端消息编号"),
        TemplateVariable("\${atUserList}", "艾特对象"),
        TemplateVariable("\${mentionedUsers}", "提及摘要")
    )
}

internal fun scheduledTaskPickerTitle(taskType: Int): String = when (taskType) {
    ScheduledTaskSettings.TYPE_IMAGE -> "选择图片"
    ScheduledTaskSettings.TYPE_VIDEO -> "选择视频"
    ScheduledTaskSettings.TYPE_VOICE -> "选择语音文件"
    ScheduledTaskSettings.TYPE_EMOJI -> "选择表情文件"
    ScheduledTaskSettings.TYPE_FILE -> "选择文件"
    ScheduledTaskSettings.TYPE_FAVORITE -> "选择收藏"
    else -> "选择文件"
}
