package dev.yoo.hooks.items.yooextra

import java.lang.ref.WeakReference
import java.util.ArrayDeque
import java.util.WeakHashMap

/** Shared by full, payload and item callbacks: only the outermost callback mounts the row. */
internal class MessageDetailsBindStack<R : Any, H : Any, M : Any> {
    data class State<R, H, M>(
        val holder: H?, val root: R? = null, var message: M? = null,
        var authoritative: Boolean = false
    )
    private val frames = ThreadLocal<ArrayDeque<State<R, H, M>>>()

    fun contains(root: R): Boolean = frames.get()?.any { it.root === root } == true

    fun push(state: State<R, H, M>) {
        val stack = frames.get() ?: ArrayDeque<State<R, H, M>>().also(frames::set)
        stack.addLast(state)
    }

    fun finish(): State<R, H, M>? {
        val stack = frames.get() ?: return null
        val state = stack.pollLast() ?: return null
        val outer = stack.lastOrNull { state.root != null && it.root === state.root }
        // The verified adapter getItem is authoritative; an inner wrapper must not replace it.
        if (outer != null && outer.message == null && !outer.authoritative) {
            outer.message = state.message
            outer.authoritative = state.authoritative
        }
        if (stack.isEmpty()) frames.remove()
        return state.takeIf { outer == null }
    }

    fun clear() { frames.remove() }
}

/** Values never retain a descendant of their weak row key, including disabled/cached rows. */
internal class MessageDetailsRows<R : Any, H : Any, M : Any> {
    class Row<H : Any, M : Any>(holder: H, message: M, val token: Any) {
        private val holderRef = WeakReference(holder)
        private val messageRef = WeakReference(message)
        val holder: H? get() = holderRef.get()
        val message: M? get() = messageRef.get()
    }

    private val tokens = WeakHashMap<R, Any>()
    private val rows = WeakHashMap<R, Row<H, M>>()
    private var closed = false

    @Synchronized fun begin(root: R): Any {
        rows.remove(root)
        return Any().also { if (!closed) tokens[root] = it }
    }

    @Synchronized fun token(root: R): Any = tokens[root] ?: begin(root)

    @Synchronized fun isCurrent(root: R, token: Any): Boolean = !closed && tokens[root] === token

    @Synchronized fun remember(root: R, holder: H, message: M) {
        if (!closed) rows[root] = Row(holder, message, token(root))
    }

    @Synchronized fun get(root: R): Row<H, M>? = if (closed) null else rows[root]

    @Synchronized fun roots(): List<R> = if (closed) emptyList() else rows.keys.toList()

    @Synchronized fun close() {
        closed = true
        tokens.clear()
        rows.clear()
    }
}
