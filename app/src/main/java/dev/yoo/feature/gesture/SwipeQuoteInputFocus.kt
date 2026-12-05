package dev.yoo.feature.gesture

import android.graphics.Rect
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

/** A short-lived, latest-quote-only focus request. No view listeners or draft mutations. */
internal class SwipeQuoteInputFocus(
    private val handler: Handler,
    private val isActive: () -> Boolean,
    private val currentTalker: () -> String,
    private val logger: (String, Throwable?) -> Unit
) {
    private class Request(footer: View, root: View, token: IBinder, val talker: String) {
        val footer = WeakReference(footer)
        val root = WeakReference(root)
        val token = WeakReference(token)
        var input = WeakReference<View>(null)
        var pending: Runnable? = null
        var retries = 0
        var resolvedInput = false
        var hadInputFocus = false
        var hadWindowFocus = footer.hasWindowFocus()
        var sawImeVisible = false
    }

    private var current: Request? = null
    private var closed = false

    @Synchronized
    fun request(footer: View, row: View, talker: String) {
        cancel()
        try {
            if (closed || talker.isBlank() || !isActive() || currentTalker() != talker) return
            if (!sameWindow(footer, row)) return
            val root = row.rootView ?: return
            val token = row.windowToken ?: return
            val request = Request(footer, root, token, talker)
            request.sawImeVisible = imeVisible(root) == true
            current = request
            enqueue(request, show = false, delay = 0L)
        } catch (throwable: Throwable) {
            cancel()
            logger("左滑引用输入框聚焦失败", throwable)
        }
    }

    @Synchronized
    fun cancel() {
        val request = current ?: return
        current = null
        request.pending?.let(handler::removeCallbacks)
        request.pending = null
        request.footer.clear()
        request.root.clear()
        request.token.clear()
        request.input.clear()
    }

    @Synchronized
    fun onFooterDetached(footer: View) {
        if (current?.footer?.get() === footer) cancel()
    }

    @Synchronized
    fun close() {
        closed = true
        cancel()
    }

    private fun cancel(request: Request) {
        if (current === request) cancel()
    }

    private fun enqueue(request: Request, show: Boolean, delay: Long) {
        if (current !== request) return
        val callback = Runnable { run(request, show) }
        request.pending = callback
        if (!handler.postDelayed(callback, delay)) cancel(request)
    }

    @Synchronized
    private fun run(request: Request, show: Boolean) {
        if (current !== request) return
        request.pending = null
        try {
            val footer = request.footer.get()
            val root = request.root.get()
            val token = request.token.get()
            if (closed || !isActive() || currentTalker() != request.talker ||
                footer == null || root == null || token == null ||
                !inWindow(footer, root, token) || !visibleBounds(footer)
            ) {
                cancel(request)
                return
            }
            val visibleIme = imeVisible(root)
            if (request.sawImeVisible && visibleIme == false) {
                cancel(request)
                return
            }
            if (visibleIme == true) request.sawImeVisible = true
            val windowFocused = footer.hasWindowFocus() && root.hasWindowFocus()
            if (request.hadWindowFocus && !windowFocused) {
                cancel(request)
                return
            }
            if (windowFocused) request.hadWindowFocus = true

            val input = if (request.resolvedInput) request.input.get() else findInput(footer, root, token)
            if (current !== request) return
            if (input == null) {
                if (request.resolvedInput) cancel(request) else retry(request, show = false)
                return
            }
            if (!editableInFooter(input, footer, root, token)) {
                cancel(request)
                return
            }
            if (current !== request) return
            if (!request.resolvedInput) {
                request.input = WeakReference(input)
                request.resolvedInput = true
                request.hadInputFocus = input.hasFocus()
            }
            if (request.hadInputFocus && !input.hasFocus()) {
                cancel(request)
                return
            }
            if (!windowFocused || !input.hasWindowFocus()) {
                retry(request, show)
                return
            }
            if (!show) {
                // Do not click, change focusability, move selection or touch Editable/composing spans.
                if (!input.hasFocus()) input.requestFocus()
                if (current !== request) return
                if (!input.hasFocus()) {
                    retry(request, show = false)
                    return
                }
                request.hadInputFocus = true
                // Let Android process the editor focus/startInput before asking the IME to show.
                enqueue(request, show = true, delay = 0L)
                return
            }
            if (!input.hasFocus()) {
                cancel(request)
                return
            }
            val imm = input.context.getSystemService(InputMethodManager::class.java)
            if (imm == null || !imm.isActive(input)) {
                retry(request, show = true)
                return
            }
            // isActive/startInput can re-enter host callbacks; do not consume a replacement request.
            if (current !== request) return
            if (closed || !isActive() || currentTalker() != request.talker ||
                !inWindow(footer, root, token) || !visibleBounds(footer) ||
                !editableInFooter(input, footer, root, token) ||
                !footer.hasWindowFocus() || !input.hasWindowFocus() || !input.hasFocus() ||
                (request.sawImeVisible && imeVisible(root) == false)
            ) {
                cancel(request)
                return
            }
            if (current !== request) return
            // End ownership before the only show request; a later hide must never trigger a retry.
            cancel(request)
            imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        } catch (throwable: Throwable) {
            cancel(request)
            logger("左滑引用输入框聚焦失败", throwable)
        }
    }

    private fun retry(request: Request, show: Boolean) {
        if (current !== request) return
        if (request.retries >= MAX_RETRIES) {
            cancel(request)
            return
        }
        request.retries++
        enqueue(request, show, RETRY_DELAY_MS)
    }

    private fun findInput(footer: View, root: View, token: IBinder): View? {
        // Both 8.0.78 and 8.0.80 expose this API, but its interface need not itself be a View.
        val native = KavaReflector.invokeMethod(footer, "getToSendEt") as? View
        if (native != null && editableInFooter(native, footer, root, token)) return native
        val shared = ScriptSendButtonHook.findInputView(footer) as? View
        if (shared != null && editableInFooter(shared, footer, root, token)) return shared
        // Never pick the first TextView: only an unambiguous visible editor inside this footer.
        var editor: View? = null
        var ambiguous = false
        fun visit(view: View) {
            if (ambiguous || !view.isShown) return
            if (editableInFooter(view, footer, root, token)) {
                if (editor != null) ambiguous = true else editor = view
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
        }
        visit(footer)
        return editor.takeUnless { ambiguous }
    }

    private fun editableInFooter(input: View, footer: View, root: View, token: IBinder): Boolean {
        if (input === footer || !inWindow(input, root, token) || !input.isEnabled || !input.isFocusable ||
            !visibleBounds(input) || !input.onCheckIsTextEditor()
        ) return false
        var parent = input.parent
        while (parent !== footer) {
            parent = (parent as? View)?.parent ?: return false
        }
        return if (input is TextView) input.text is Editable
        else KavaReflector.invokeMethod(input, "getText") is Editable
    }

    private fun imeVisible(root: View): Boolean? {
        return if (Build.VERSION.SDK_INT >= 30) root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) else null
    }

    companion object {
        private const val RETRY_DELAY_MS = 80L
        private const val MAX_RETRIES = 5

        /** The cache and tree search are anchored to the swiped row, never currentActivity/decor. */
        fun findFooter(row: View, cached: View?, isFooter: (View) -> Boolean): View? {
            val root = row.rootView ?: return null
            val token = row.windowToken ?: return null
            if (!inWindow(row, root, token)) return null
            if (cached != null && isFooter(cached) && inWindow(cached, root, token) && visibleBounds(cached)) return cached
            fun visit(view: View): View? {
                if (!inWindow(view, root, token)) return null
                if (isFooter(view) && visibleBounds(view)) return view
                if (view is ViewGroup) {
                    for (index in 0 until view.childCount) visit(view.getChildAt(index))?.let { return it }
                }
                return null
            }
            return visit(root)
        }

        private fun sameWindow(footer: View, row: View): Boolean {
            val root = row.rootView ?: return false
            val token = row.windowToken ?: return false
            return inWindow(row, root, token) && inWindow(footer, root, token) && visibleBounds(footer)
        }

        private fun visibleBounds(view: View): Boolean =
            view.width > 0 && view.height > 0 && view.getGlobalVisibleRect(Rect())

        private fun inWindow(view: View, root: View, token: IBinder): Boolean {
            return root.isAttachedToWindow && root.isShown && root.windowVisibility == View.VISIBLE &&
                root.windowToken === token && view.isAttachedToWindow && view.isShown &&
                view.windowVisibility == View.VISIBLE && view.rootView === root && view.windowToken === token
        }
    }
}
