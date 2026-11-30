package dev.yoo.feature.input


import dev.yoo.hooks.items.inputhint.InputHintSettings
import dev.yoo.hooks.items.inputhint.InputHintStats
import dev.yoo.hooks.items.inputhint.OutgoingMessageStatsRepository
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.View
import android.widget.TextView
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.hooks.items.script.ScriptSendButtonHook
import dev.yoo.utils.KavaReflector
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

class InputHintFeature : BaseFeature() {
    private var runtime: InputHintRuntime? = null
    private var statisticsInstalled = false

    override fun featureId(): String = ID

    override fun name(): String = "输入框提示"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(InputHintSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        runtime = InputHintRuntime(context.hostContext(), context.hostClassLoader(), ::logError)
        runtime?.installInputHook()
        scheduleStatistics()
        subscribe(Events.DexReady::class.java) {
            runtime?.installInputHook()
            scheduleStatistics()
        }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        runtime?.destroy()
        runtime = null
        statisticsInstalled = false
    }

    private fun scheduleStatistics() {
        DexInstallScheduler.schedule("$ID:statistics", "输入框真实发送统计", stage = DexInstallScheduler.Stage.WARMUP) {
            if (runtime == null) true else installStatistics()
        }
    }

    private fun installStatistics(): Boolean {
        if (statisticsInstalled) return true
        val subscription = runtime?.installStatistics() ?: return false
        trackSubscription(subscription)
        statisticsInstalled = true
        return true
    }

    companion object {
        const val ID = "input_hint"
    }
}

private class InputHintRuntime(
    context: Context,
    private val classLoader: ClassLoader,
    private val logger: (String, Throwable?) -> Unit
) {
    private val appContext = context.applicationContext ?: context
    private val prefs = InputHintSettings.preferences(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val inputBindings = Collections.synchronizedMap(
        WeakHashMap<Any, InputHintBinding>()
    )
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == InputHintSettings.KEY_ENABLE ||
            key == InputHintSettings.KEY_TEMPLATE ||
            key == InputHintSettings.KEY_STATISTICS_ENABLE
        ) {
            refreshAttachedInputs()
        }
    }

    @Volatile
    private var active = true

    @Volatile
    private var inputHookInstalled = false

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    @Synchronized
    fun installInputHook(): Boolean {
        if (!active) return false
        if (inputHookInstalled) return true
        val footerClass = KavaReflector.loadClass(CHAT_FOOTER_CLASS, classLoader) ?: run {
            logger("未找到微信聊天输入区类", null)
            return false
        }
        val attachMethod = KavaReflector.declaredMethods(footerClass).singleOrNull { method ->
            method.name == "onAttachedToWindow" &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.isEmpty()
        } ?: run {
            logger("未找到聊天输入区挂载方法", null)
            return false
        }
        return runCatching {
            HookRegistry.get().hook(attachMethod, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    bindFooter(param.thisObject)
                }
            })
            inputHookInstalled = true
            true
        }.getOrElse {
            logger("聊天输入框提示 Hook 安装失败", it)
            false
        }
    }

    fun installStatistics(): OutgoingMessageStatsRepository.Subscription? {
        if (!active) return null
        if (!OutgoingMessageStatsRepository.install(logger)) {
            logger("消息变更 API 未就绪，发送统计暂不可用", null)
            return null
        }
        return OutgoingMessageStatsRepository.subscribe(::refreshAttachedInputs)
    }

    fun destroy() {
        active = false
        mainHandler.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        val inputs = synchronized(inputBindings) {
            inputBindings.entries.map { WeakReference(it.key) to it.value }.also { inputBindings.clear() }
        }
        inputs.forEach { (ref, binding) ->
            mainHandler.post {
                val input = ref.get() ?: return@post
                if (binding.appliedHint != null && TextUtils.equals(readHint(input), binding.appliedHint)) {
                    writeHint(input, binding.originalHint)
                }
            }
        }
    }

    private fun bindFooter(footer: Any?) {
        if (!active || footer == null) return
        val input = ScriptSendButtonHook.findInputView(footer)
        if (input != null) {
            bindInput(input)
            postToInput(input) { target -> bindInput(target) }
            return
        }
        val ref = WeakReference(footer)
        mainHandler.post {
            if (!active) return@post
            ref.get()?.let { target -> ScriptSendButtonHook.findInputView(target)?.let(::bindInput) }
        }
    }

    private fun bindInput(input: Any) {
        if (!active) return
        ScriptSendButtonHook.trackInputView(input)
        if (!supportsHint(input)) return
        synchronized(inputBindings) {
            if (!inputBindings.containsKey(input)) {
                inputBindings[input] = InputHintBinding(readHint(input))
            }
        }
        applyHint(input)
    }

    private fun refreshAttachedInputs() {
        if (!active) return
        val inputs = synchronized(inputBindings) { inputBindings.keys.map { WeakReference(it) } }
        mainHandler.post {
            if (!active) return@post
            inputs.forEach { ref ->
                val input = ref.get() ?: return@forEach
                if ((input as? View)?.isAttachedToWindow != false) applyHint(input)
            }
        }
    }

    private fun applyHint(input: Any) {
        if (!active) return
        val binding = synchronized(inputBindings) { inputBindings[input] } ?: return
        if (!prefs.getBoolean(InputHintSettings.KEY_ENABLE, InputHintSettings.DEFAULT_ENABLE)) {
            if (binding.appliedHint != null && TextUtils.equals(readHint(input), binding.appliedHint)) {
                writeHint(input, binding.originalHint)
            }
            binding.appliedHint = null
            return
        }
        val statisticsEnabled = prefs.getBoolean(
            InputHintSettings.KEY_STATISTICS_ENABLE,
            InputHintSettings.DEFAULT_STATISTICS_ENABLE
        )
        val stats = if (statisticsEnabled) {
            OutgoingMessageStatsRepository.current()
        } else {
            InputHintStats()
        }
        val renderedHint = InputHintSettings.renderTemplate(InputHintSettings.template(prefs), stats)
        val currentHint = readHint(input)
        if (binding.appliedHint == null || !TextUtils.equals(currentHint, binding.appliedHint)) {
            binding.originalHint = currentHint
        }
        binding.appliedHint = renderedHint
        writeHint(input, renderedHint)
    }

    private fun supportsHint(input: Any): Boolean {
        return input is TextView || KavaReflector.findMethodRecursive(
            input.javaClass,
            "setHint",
            CharSequence::class.java
        ) != null
    }

    private fun readHint(input: Any): CharSequence? {
        if (input is TextView) return input.hint
        return KavaReflector.invoke(
            KavaReflector.findMethodRecursive(input.javaClass, "getHint"),
            input
        ) as? CharSequence
    }

    private fun writeHint(input: Any, hint: CharSequence?) {
        if (input is TextView) {
            input.hint = hint
            return
        }
        KavaReflector.invokeSuccessfully(
            KavaReflector.findMethodRecursive(
                input.javaClass,
                "setHint",
                CharSequence::class.java
            ),
            input,
            hint
        )
    }

    private fun postToInput(input: Any, block: (Any) -> Unit) {
        val ref = WeakReference(input)
        mainHandler.post {
            if (!active) return@post
            ref.get()?.let(block)
        }
    }

    companion object {
        private const val CHAT_FOOTER_CLASS = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"
    }

    private data class InputHintBinding(
        var originalHint: CharSequence?,
        var appliedHint: CharSequence? = null
    )
}
