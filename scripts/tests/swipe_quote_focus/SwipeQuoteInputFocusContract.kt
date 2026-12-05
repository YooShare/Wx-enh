package dev.yoo.feature.gesture

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.text.Editable
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import dev.yoo.hooks.items.script.ScriptSendButtonHook
import dev.yoo.utils.KavaReflector
import java.lang.ref.WeakReference

/** Synthetic data only: spans/selection are sentinels, not Android's Editable/IME implementation. */
class FocusDraft(private val value: String) : Editable {
    val mentionSpan = Any()
    val composingSpan = Any()
    val composingStart = 4
    val composingEnd = 7
    override val length: Int get() = value.length
    override fun get(index: Int): Char = value[index]
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = value.subSequence(startIndex, endIndex)
    override fun toString(): String = value
}

class FocusFooter(context: Context) : ViewGroup(context) {
    @JvmField var nativeInput: Any? = null
    @JvmField var sharedInput: Any? = null
    var getterCalls = 0
    var onGetInput: (() -> Unit)? = null
    fun getToSendEt(): Any? {
        getterCalls++
        onGetInput?.invoke()
        return nativeInput
    }
}

class FocusInterfaceOnly {
    fun j(): Boolean = true // Must never be mistaken for a View API.
}

class FocusCustomEditor(context: Context) : View(context) {
    private val draft = FocusDraft("自定义编辑器")
    fun getText(): Editable = draft
    override fun onCheckIsTextEditor(): Boolean = true
}

object SwipeQuoteInputFocusContract {
    private var cases = 0
    private var checks = 0

    private fun expect(condition: Boolean, message: String) {
        checks++
        if (!condition) throw AssertionError(message)
    }

    private fun scenario(name: String, test: () -> Unit) {
        ScriptSendButtonHook.calls = 0
        KavaReflector.calls.clear()
        Build.VERSION.SDK_INT = 34
        test()
        cases++
        println("PASS $name")
    }

    private class Fixture {
        val context = Context()
        val handler = Handler()
        val root = ViewGroup(context)
        val row = View(context)
        val footer = FocusFooter(context)
        val editor = TextView(context)
        val draft = FocusDraft("@成员 中文组合草稿")
        var active = true
        var talker = "room-a"
        val errors = ArrayList<Throwable?>()
        val focus = SwipeQuoteInputFocus(handler, { active }, { talker }, { _, error -> errors.add(error) })
        val imm: InputMethodManager get() = context.imm

        init {
            root.addView(row)
            root.addView(footer)
            footer.addView(editor)
            editor.textEditor = true
            editor.text = draft
            editor.setSelection(2, 5)
            footer.nativeInput = editor
        }

        fun request() = focus.request(footer, row, talker)

        fun noShow() {
            expect(imm.showCalls == 0, "Cancelled/invalid request showed IME")
            expect(handler.pendingCount() == 0, "Cancelled/invalid request left a callback")
            expect(errors.isEmpty(), "Unexpected production error: $errors")
        }

        fun shownOnce() {
            expect(imm.showCalls == 1, "Expected exactly one IME show, got ${imm.showCalls}")
            expect(imm.lastInput === editor, "IME target is not the real editor")
            expect(imm.lastFlags == InputMethodManager.SHOW_IMPLICIT, "Only SHOW_IMPLICIT is permitted")
            expect(handler.pendingCount() == 0, "A show request must end callback ownership")
            expect(errors.isEmpty(), "Unexpected production error: $errors")
        }

        fun draftUnchanged() {
            expect(editor.text === draft, "Draft identity changed")
            expect(editor.text.toString() == "@成员 中文组合草稿", "Draft content changed")
            expect(editor.selectionStart == 2 && editor.selectionEnd == 5, "Existing selection changed")
            expect(editor.setTextCalls == 1 && editor.selectionCalls == 1, "Helper mutated text/selection")
            expect(editor.clearComposingCalls == 0, "Helper cleared composing text")
            expect(editor.clickCalls == 0, "Helper clicked the editor")
            expect(draft.composingStart == 4 && draft.composingEnd == 7, "Composing sentinel changed")
        }
    }

    private fun footerCases() {
        scenario("offscreen cached footer is skipped for the current visible footer") {
            val f = Fixture()
            val stale = FocusFooter(f.context).apply { globallyVisible = false }
            f.root.addView(stale)
            expect(stale.isAttachedToWindow && stale.isShown, "Fixture must model an attached/shown offscreen footer")
            expect(SwipeQuoteInputFocus.findFooter(f.row, stale) { it is FocusFooter } === f.footer,
                "Offscreen cached footer masked the current footer")
            f.footer.width = 0
            expect(SwipeQuoteInputFocus.findFooter(f.row, stale) { it is FocusFooter } == null,
                "Zero-size footer accepted")
            f.footer.width = 240
            f.root.width = 0
            expect(SwipeQuoteInputFocus.findFooter(f.row, stale) { it is FocusFooter } === f.footer,
                "Traversal incorrectly requires every ancestor to have measured bounds")
        }
        scenario("cached footer must match row root and window") {
            val f = Fixture()
            val other = Fixture()
            val found = SwipeQuoteInputFocus.findFooter(f.row, other.footer) { it is FocusFooter }
            expect(found === f.footer, "Cross-root cache escaped row-anchored search")
            val tokenMismatch = FocusFooter(f.context).apply { tokenOverride = object : IBinder {} }
            f.root.addView(tokenMismatch)
            expect(SwipeQuoteInputFocus.findFooter(f.row, tokenMismatch) { it is FocusFooter } === f.footer,
                "Cross-window cache accepted under same root")
            expect(SwipeQuoteInputFocus.findFooter(f.row, f.footer) { it is FocusFooter } === f.footer,
                "Valid attached/shown cache rejected")
        }
        scenario("hidden detached and foreign footer cannot be quoted") {
            val f = Fixture()
            f.footer.shown = false
            expect(SwipeQuoteInputFocus.findFooter(f.row, f.footer) { it is FocusFooter } == null,
                "Hidden footer accepted")
            f.footer.shown = true
            f.footer.attached = false
            expect(SwipeQuoteInputFocus.findFooter(f.row, f.footer) { it is FocusFooter } == null,
                "Detached footer accepted")
            f.root.removeView(f.footer)
            val other = Fixture()
            expect(SwipeQuoteInputFocus.findFooter(f.row, other.footer) { it is FocusFooter } == null,
                "Lookup found an unrelated Activity/footer")
            f.row.attached = false
            expect(SwipeQuoteInputFocus.findFooter(f.row, null) { it is FocusFooter } == null,
                "Detached row accepted")
        }
    }

    private fun readinessCases() {
        scenario("normal path focuses first and shows on next post only") {
            val f = Fixture()
            f.request()
            expect(f.imm.showCalls == 0 && f.editor.requestFocusCalls == 0, "Request ran synchronously")
            f.handler.runNext()
            expect(f.editor.hasFocus(), "First post did not focus the real editor")
            expect(f.imm.showCalls == 0 && f.handler.pendingCount() == 1, "Show must wait for the next post")
            f.handler.drain()
            f.shownOnce()
            expect(f.editor.requestFocusCalls == 1, "Normal path repeated focus")
            expect(ScriptSendButtonHook.calls == 0, "Validated getToSendEt was not preferred")
            f.draftUnchanged()
        }
        scenario("null input becomes ready within the retry budget") {
            val f = Fixture()
            f.footer.nativeInput = null
            f.editor.shown = false
            f.request()
            f.handler.runNext()
            expect(f.handler.pendingCount() == 1 && f.imm.showCalls == 0, "Null input was not retried")
            f.editor.shown = true
            f.footer.nativeInput = f.editor
            f.handler.drain()
            f.shownOnce()
            expect(f.footer.getterCalls == 2, "Input was not re-resolved after null")
        }
        scenario("already focused editor waits for its unfocused window") {
            val f = Fixture()
            f.editor.focused = true
            f.root.windowFocused = false
            f.request()
            f.handler.runNext()
            expect(f.imm.showCalls == 0 && f.imm.activeChecks == 0, "hasFocus was treated as IME readiness")
            f.root.windowFocused = true
            f.handler.drain()
            f.shownOnce()
            expect(f.editor.requestFocusCalls == 0, "Already focused editor was needlessly refocused")
            f.draftUnchanged()
        }
        scenario("window focus alone is not a served input connection") {
            val f = Fixture()
            f.editor.focused = true
            f.imm.served = false
            f.request()
            f.handler.runNext()
            f.handler.runNext()
            expect(f.imm.showCalls == 0 && f.imm.activeChecks == 1, "Unserved editor showed IME")
            expect(f.handler.pendingCount() == 1, "Input connection readiness was not retried")
            f.imm.served = true
            f.handler.drain()
            f.shownOnce()
        }
        scenario("zero-size editor may become ready but never forces focusability") {
            val f = Fixture()
            f.editor.width = 0
            f.editor.focusable = false
            f.request()
            f.handler.runNext()
            expect(f.editor.requestFocusCalls == 0 && !f.editor.focusable, "Invalid editor was forced focusable")
            f.editor.width = 240
            f.editor.focusable = true
            f.handler.drain()
            f.shownOnce()
        }
        scenario("API below 30 and missing insets have bounded public-IME behavior") {
            for (sdk in listOf(29, 34)) {
                val f = Fixture()
                Build.VERSION.SDK_INT = sdk
                f.root.insets = null
                f.request()
                f.handler.drain()
                f.shownOnce()
            }
        }
    }

    private fun candidateCases() {
        scenario("non-editor TextView and cross-footer candidate are refused") {
            val f = Fixture()
            val label = TextView(f.context).apply { text = "引用标签" }
            f.footer.addView(label)
            val foreignFooter = FocusFooter(f.context)
            val foreign = TextView(f.context).apply {
                textEditor = true
                text = FocusDraft("不能选中")
            }
            foreignFooter.addView(foreign)
            f.root.addView(foreignFooter)
            f.footer.nativeInput = label
            f.footer.sharedInput = foreign
            f.editor.shown = false
            f.request()
            f.handler.drain()
            f.noShow()
            expect(label.requestFocusCalls == 0 && foreign.requestFocusCalls == 0,
                "A non-editor or another footer's input was focused")
        }
        scenario("interface return uses only the unique visible editable descendant") {
            val f = Fixture()
            f.footer.nativeInput = FocusInterfaceOnly()
            val label = TextView(f.context).apply { text = "first TextView is not the editor" }
            f.footer.addView(label)
            f.request()
            f.handler.drain()
            f.shownOnce()
            expect(KavaReflector.calls.none { it == "j" || it == "U0" }, "A forbidden legacy API was used")
        }
        scenario("shared input is a checked candidate, not authority") {
            val f = Fixture()
            f.footer.nativeInput = FocusInterfaceOnly()
            f.footer.sharedInput = f.editor
            f.request()
            f.handler.drain()
            f.shownOnce()
            expect(ScriptSendButtonHook.calls == 1, "Shared candidate was not checked")
        }
        scenario("ambiguous visible editors fail closed") {
            val f = Fixture()
            f.footer.nativeInput = FocusInterfaceOnly()
            val second = TextView(f.context).apply { textEditor = true; text = FocusDraft("另一个") }
            f.footer.addView(second)
            f.request()
            f.handler.drain()
            f.noShow()
            expect(f.editor.requestFocusCalls == 0 && second.requestFocusCalls == 0,
                "Fallback selected an arbitrary editor")
            expect(f.handler.executed == 6, "Ambiguous search exceeded the retry limit")
        }
        scenario("read-only disabled occluded and wrong-window inputs are rejected") {
            for (kind in listOf("read-only", "disabled", "occluded", "window")) {
                val f = Fixture()
                when (kind) {
                    "read-only" -> f.editor.text = "not Editable"
                    "disabled" -> f.editor.enabled = false
                    "occluded" -> f.editor.globallyVisible = false
                    "window" -> f.editor.tokenOverride = object : IBinder {}
                }
                f.request()
                f.handler.drain()
                f.noShow()
                expect(f.editor.requestFocusCalls == 0, "$kind input was focused")
            }
        }
        scenario("non-TextView editor needs public editor capability and Editable") {
            val f = Fixture()
            f.editor.shown = false
            val custom = FocusCustomEditor(f.context)
            f.footer.addView(custom)
            f.footer.nativeInput = custom
            f.request()
            f.handler.drain()
            expect(f.imm.showCalls == 1 && f.imm.lastInput === custom, "Capable custom editor was rejected")
            expect(KavaReflector.calls.contains("getText"), "Custom editor's Editable capability was not checked")
        }
    }

    private fun cancellationCases() {
        scenario("latest request wins even when removed callback arrives late") {
            val f = Fixture()
            val next = FocusFooter(f.context)
            val nextEditor = TextView(f.context).apply { textEditor = true; text = FocusDraft("下一引用") }
            next.addView(nextEditor)
            next.nativeInput = nextEditor
            f.root.addView(next)
            f.request()
            val stale = f.handler.peek()
            f.focus.request(next, f.row, f.talker)
            stale.run()
            expect(f.editor.requestFocusCalls == 0, "Stale request regained focus")
            expect(f.handler.pendingCount() == 1, "Stale callback removed the new request")
            f.handler.drain()
            expect(f.imm.showCalls == 1 && f.imm.lastInput === nextEditor, "Latest request did not own IME show")
        }
        scenario("toggle active-state talker and exit invalidate late work") {
            for (kind in listOf("toggle", "active", "talker", "exit")) {
                val f = Fixture()
                f.request()
                when (kind) {
                    "toggle", "active" -> f.active = false
                    "talker" -> f.talker = "room-b"
                    "exit" -> f.talker = ""
                }
                f.handler.drain()
                f.noShow()
                expect(f.editor.requestFocusCalls == 0, "$kind cancellation arrived too late")
            }
        }
        scenario("state is checked again between focus and show") {
            val f = Fixture()
            f.request()
            f.handler.runNext()
            f.active = false
            f.handler.drain()
            f.noShow()
        }
        scenario("detach then reattach cannot revive a request") {
            val f = Fixture()
            f.request()
            val stale = f.handler.peek()
            f.footer.attached = false
            f.focus.onFooterDetached(f.footer)
            f.footer.attached = true
            stale.run()
            f.handler.drain()
            f.noShow()
            expect(f.editor.requestFocusCalls == 0, "Reattachment revived the detached request")
        }
        scenario("destroy rejects queued late and newly submitted requests") {
            val f = Fixture()
            f.request()
            val stale = f.handler.peek()
            f.focus.close()
            f.focus.close()
            stale.run()
            f.request()
            f.handler.drain()
            f.noShow()
            expect(f.editor.requestFocusCalls == 0, "Destroyed helper focused input")
        }
        scenario("detaching a different footer does not cancel the current request") {
            val f = Fixture()
            f.request()
            f.focus.onFooterDetached(FocusFooter(f.context))
            f.handler.drain()
            f.shownOnce()
        }
        scenario("hidden footer and replaced root token stop pending show") {
            for (kind in listOf("hidden", "token", "detached")) {
                val f = Fixture()
                f.request()
                f.handler.runNext()
                when (kind) {
                    "hidden" -> f.footer.shown = false
                    "token" -> f.root.token = object : IBinder {}
                    "detached" -> f.footer.attached = false
                }
                f.handler.drain()
                f.noShow()
            }
        }
        scenario("resolved editor detachment never redirects focus to a replacement") {
            val f = Fixture()
            f.request()
            f.handler.runNext()
            f.footer.removeView(f.editor)
            val replacement = TextView(f.context).apply { textEditor = true; text = FocusDraft("replacement") }
            f.footer.addView(replacement)
            f.footer.nativeInput = replacement
            f.handler.drain()
            f.noShow()
            expect(replacement.requestFocusCalls == 0, "A stale request followed a new editor")
        }
        scenario("user focus loss or window focus loss is not counteracted") {
            for (kind in listOf("editor", "window")) {
                val f = Fixture()
                f.request()
                f.handler.runNext()
                if (kind == "editor") f.editor.focused = false else f.root.windowFocused = false
                f.handler.drain()
                f.noShow()
                expect(f.editor.requestFocusCalls == 1, "Focus loss was counteracted")
            }
        }
        scenario("observed keyboard hide cancels before or after focus") {
            for (focusFirst in listOf(false, true)) {
                val f = Fixture()
                f.root.insets = WindowInsets(true)
                f.request()
                if (focusFirst) f.handler.runNext()
                f.root.insets.imeVisible = false
                f.handler.drain()
                f.noShow()
            }
        }
        scenario("successful show leaves no work to reopen a user-hidden keyboard") {
            val f = Fixture()
            f.request()
            val stale = f.handler.peek()
            f.handler.drain()
            f.shownOnce()
            f.root.insets.imeVisible = false
            f.editor.focused = false
            stale.run()
            f.handler.drain()
            f.shownOnce()
            expect(f.editor.requestFocusCalls == 1, "Ended request recaptured input focus")
        }
        scenario("host reentry replacing request during focus is respected") {
            val f = Fixture()
            val next = FocusFooter(f.context)
            val nextEditor = TextView(f.context).apply { textEditor = true; text = FocusDraft("next") }
            next.nativeInput = nextEditor
            next.addView(nextEditor)
            f.root.addView(next)
            f.editor.onRequestFocus = Runnable { f.focus.request(next, f.row, f.talker) }
            f.request()
            f.handler.drain()
            expect(f.imm.showCalls == 1 && f.imm.lastInput === nextEditor, "Reentrant focus kept stale ownership")
        }
        scenario("host reentry replacing request during input resolution or IMM check is respected") {
            for (stage in listOf("getter", "ime")) {
                val f = Fixture()
                val next = FocusFooter(f.context)
                val nextEditor = TextView(f.context).apply { textEditor = true; text = FocusDraft("next") }
                next.nativeInput = nextEditor
                next.addView(nextEditor)
                f.root.addView(next)
                var replaced = false
                val replace = {
                    if (!replaced) {
                        replaced = true
                        f.focus.request(next, f.row, f.talker)
                    }
                }
                if (stage == "getter") f.footer.onGetInput = replace
                else f.imm.onIsActive = Runnable { replace() }
                f.request()
                f.handler.drain()
                expect(f.imm.showCalls == 1 && f.imm.lastInput === nextEditor, "$stage reentry kept stale IME ownership")
                if (stage == "getter") expect(f.editor.requestFocusCalls == 0, "Stale getter request focused input")
            }
        }
        scenario("host reentry invalidating state in isActive cannot show IME") {
            val f = Fixture()
            f.imm.onIsActive = Runnable { f.active = false }
            f.request()
            f.handler.drain()
            f.noShow()
        }
    }

    private fun boundedAndOwnershipCases() {
        scenario("input never ready has exactly five delayed retries") {
            val f = Fixture()
            f.footer.nativeInput = null
            f.editor.shown = false
            f.request()
            f.handler.drain()
            f.noShow()
            expect(f.handler.executed == 6 && f.handler.now() == 400L, "Null retry budget changed")
        }
        scenario("unfocused window and unserved connection have strict finite budgets") {
            for (kind in listOf("window", "connection", "focus")) {
                val f = Fixture()
                when (kind) {
                    "window" -> f.root.windowFocused = false
                    "connection" -> f.imm.served = false
                    "focus" -> f.editor.acceptFocus = false
                }
                f.request()
                f.handler.drain()
                f.noShow()
                expect(f.handler.executed <= 7 && f.handler.now() == 400L, "$kind retry was unbounded")
            }
        }
        scenario("IME false result does not create a show loop") {
            val f = Fixture()
            f.imm.showResult = false
            f.request()
            f.handler.drain()
            f.shownOnce()
            expect(f.handler.executed == 2, "IME false result restarted readiness or show")
        }
        scenario("handler rejection cancels ownership immediately") {
            val f = Fixture()
            f.handler.accepting = false
            f.request()
            f.noShow()
        }
        scenario("initial Handler enqueue exceptions cancel and use only normal error reporting") {
            val f = Fixture()
            f.handler.throwOnPost = true
            f.request()
            expect(f.imm.showCalls == 0 && f.handler.pendingCount() == 0, "Initial enqueue failure retained work")
            expect(f.errors.singleOrNull() is IllegalStateException, "Initial enqueue exception escaped normal error handling")
            f.errors.clear()
            f.handler.throwOnPost = false
            f.request()
            f.handler.drain()
            f.shownOnce()
        }
        scenario("pending request stores only weak targets and close clears them") {
            val f = Fixture()
            f.request()
            f.handler.runNext()
            val currentField = SwipeQuoteInputFocus::class.java.getDeclaredField("current").apply { isAccessible = true }
            val request = currentField.get(f.focus)
            val targetRefs = ArrayList<WeakReference<*>>()
            for (name in listOf("footer", "root", "token", "input")) {
                val field = request.javaClass.getDeclaredField(name).apply { isAccessible = true }
                val value = field.get(request)
                expect(value is WeakReference<*>, "$name must not be strongly owned")
                targetRefs.add(value as WeakReference<*>)
            }
            expect(request.javaClass.declaredFields.none { View::class.java.isAssignableFrom(it.type) },
                "Request strongly owns a View")
            f.focus.close()
            expect(currentField.get(f.focus) == null, "Close retained current request")
            expect(targetRefs.all { it.get() == null }, "Close retained weak target values")
            f.noShow()
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        footerCases()
        readinessCases()
        candidateCases()
        cancellationCases()
        boundedAndOwnershipCases()
        println("SwipeQuoteInputFocus: $cases scenarios, $checks checks; all executed, skipped=0.")
        println("Boundary: synthetic Android/Handler/IME/reflection stubs, NOT ART/device/WeChat keyboard validation.")
    }
}
