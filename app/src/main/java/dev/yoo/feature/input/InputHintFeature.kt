package dev.yoo.feature.input

import dev.yoo.hooks.items.inputhint.InputHintSettings
import dev.yoo.hooks.items.inputhint.InputHintStats
import dev.yoo.hooks.items.inputhint.InputHintOwnership
import dev.yoo.hooks.items.inputhint.OutgoingMessageStatsRepository
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.View
import android.widget.TextView
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.compat.xposed.callbacks.XCallback
import dev.yoo.event.Events
import dev.yoo.hooks.core.BaseFeature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.hooks.items.script.ScriptSendButtonHook
import dev.yoo.utils.KavaReflector
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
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
    private val footerInputs = Collections.synchronizedMap(
        WeakHashMap<Any, WeakReference<Any>>()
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

    @Volatile
    private var footerAttachHookInstalled = false

    @Volatile
    private var footerHintHookInstalled = false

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
        if (!footerAttachHookInstalled) {
            footerAttachHookInstalled = runCatching {
                HookRegistry.get().hook(attachMethod, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        bindFooter(param.thisObject)
                    }
                })
                true
            }.getOrElse {
                logger("聊天输入框挂载 Hook 安装失败", it)
                false
            }
        }
        if (!footerAttachHookInstalled) return false
        if (!footerHintHookInstalled) footerHintHookInstalled = installFooterHintHook(footerClass)
        inputHookInstalled = footerAttachHookInstalled && footerHintHookInstalled
        return inputHookInstalled
    }

    private fun installFooterHintHook(footerClass: Class<*>): Boolean {
        val method = KavaReflector.findDeclaredMethod(
            footerClass,
            "setHint",
            CharSequence::class.java
        )
        if (method == null || method.declaringClass != footerClass ||
            method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers) ||
            Modifier.isAbstract(method.modifiers)
        ) {
            logger("未找到已验证的 ChatFooter.setHint(CharSequence):void", null)
            return false
        }
        return runCatching {
            HookRegistry.get().hook(method, object : XC_MethodHook(XCallback.PRIORITY_HIGHEST) {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    interceptFooterHint(param, afterOriginal = false)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    // Reconcile once the host has completed its ChatFooter forwarding setter.
                    interceptFooterHint(param, afterOriginal = true)
                }
            })
            true
        }.getOrElse {
            logger("ChatFooter.setHint Hook 安装失败", it)
            false
        }
    }

    private fun interceptFooterHint(param: XC_MethodHook.MethodHookParam, afterOriginal: Boolean) {
        if (!active || param.args.isEmpty()) return
        val footer = param.thisObject ?: return
        val input = synchronized(footerInputs) { footerInputs[footer]?.get() }
            ?: ScriptSendButtonHook.findInputView(footer)?.also { resolved ->
                synchronized(footerInputs) { footerInputs[footer] = WeakReference(resolved) }
                bindInput(resolved)
            }
            ?: return
        if (!supportsHint(input)) return
        val binding = synchronized(inputBindings) {
            inputBindings[input] ?: InputHintBinding(InputHintOwnership(readHint(input))).also { inputBindings[input] = it }
        }
        synchronized(binding) {
            val requestedHint = param.args[0] as? CharSequence
            val decision = InputHintSettings.decideHostHintWrite(
                enabled = prefs.getBoolean(InputHintSettings.KEY_ENABLE, InputHintSettings.DEFAULT_ENABLE),
                inputEmpty = isInputEmpty(input),
                currentHint = readHint(input),
                requestedHint = requestedHint,
                ownership = binding.ownership,
                customHint = renderHint()
            )
            binding.ownership = decision.ownership
            if (decision.shouldWrite) {
                if (afterOriginal) writeHint(input, decision.valueToWrite)
                else param.args[0] = decision.valueToWrite
            }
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
                binding.textWatcher?.let { removeInputTextWatcher(input, it) }
                synchronized(binding) {
                    val ownership = binding.ownership
                    if (ownership.appliedHint != null && TextUtils.equals(readHint(input), ownership.appliedHint)) {
                        writeHint(input, ownership.nativeHint)
                    }
                    binding.textWatcher = null
                }
            }
        }
    }

    private fun bindFooter(footer: Any?) {
        if (!active || footer == null) return
        val input = ScriptSendButtonHook.findInputView(footer)
        if (input != null) {
            synchronized(footerInputs) { footerInputs[footer] = WeakReference(input) }
            bindInput(input)
            postToInput(input) { target -> bindInput(target) }
            return
        }
        val ref = WeakReference(footer)
        mainHandler.post {
            if (!active) return@post
            ref.get()?.let { target ->
                ScriptSendButtonHook.findInputView(target)?.let { resolved ->
                    synchronized(footerInputs) { footerInputs[target] = WeakReference(resolved) }
                    bindInput(resolved)
                }
            }
        }
    }

    private fun bindInput(input: Any) {
        if (!active) return
        ScriptSendButtonHook.trackInputView(input)
        if (!supportsHint(input)) return
        val binding = synchronized(inputBindings) {
            inputBindings[input] ?: InputHintBinding(InputHintOwnership(readHint(input))).also {
                inputBindings[input] = it
            }
        }
        installInputTextWatcher(input, binding)
        applyHint(input)
    }

    private fun installInputTextWatcher(input: Any, binding: InputHintBinding) {
        synchronized(binding) {
            if (binding.textWatcher != null) return
            val addMethod = KavaReflector.findMethodRecursive(
                input.javaClass,
                "addTextChangedListener",
                TextWatcher::class.java
            ) ?: return
            val inputRef = WeakReference(input)
            val watcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    postToInput(inputRef.get() ?: return) { target ->
                        if ((target as? View)?.isAttachedToWindow != false) applyHint(target)
                    }
                }
            }
            if (KavaReflector.invokeSuccessfully(addMethod, input, watcher)) {
                binding.textWatcher = watcher
            }
        }
    }

    private fun removeInputTextWatcher(input: Any, watcher: TextWatcher) {
        val removeMethod = KavaReflector.findMethodRecursive(
            input.javaClass,
            "removeTextChangedListener",
            TextWatcher::class.java
        ) ?: return
        KavaReflector.invokeSuccessfully(removeMethod, input, watcher)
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
        synchronized(binding) {
            val decision = InputHintSettings.decideHintForInput(
                enabled = prefs.getBoolean(InputHintSettings.KEY_ENABLE, InputHintSettings.DEFAULT_ENABLE),
                inputEmpty = isInputEmpty(input),
                currentHint = readHint(input),
                ownership = binding.ownership,
                customHint = renderHint()
            )
            binding.ownership = decision.ownership
            if (decision.shouldWrite) writeHint(input, decision.valueToWrite)
        }
    }

    private fun renderHint(): String {
        val statisticsEnabled = prefs.getBoolean(
            InputHintSettings.KEY_STATISTICS_ENABLE,
            InputHintSettings.DEFAULT_STATISTICS_ENABLE
        )
        val stats = if (statisticsEnabled) OutgoingMessageStatsRepository.current() else InputHintStats()
        return InputHintSettings.renderTemplate(InputHintSettings.template(prefs), stats)
    }

    /** Unknown input state fails closed: do not replace a host hint unless emptiness is verified. */
    private fun isInputEmpty(input: Any): Boolean {
        val text = if (input is TextView) input.text else {
            KavaReflector.invoke(
                KavaReflector.findMethodRecursive(input.javaClass, "getText"),
                input
            ) as? CharSequence
        }
        return text != null && text.isEmpty()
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
        var ownership: InputHintOwnership,
        var textWatcher: TextWatcher? = null
    )
}
