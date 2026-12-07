package dev.yoo.hooks.items.yooextra

import android.content.Context
import android.view.View
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Only the owned time label is clickable. No host message/holder listener or tag is changed. */
internal class MessageDetailsClickBinding(
    private val rows: MessageDetailsRows<View, Any, Any>,
    private val enabled: () -> Boolean,
    private val open: (Context, Any) -> Unit
) {
    private val listeners = WeakHashMap<TextView, View.OnClickListener>()

    fun bind(label: TextView, root: View, message: Any?) {
        clear(label)
        if (!enabled() || message == null) return
        val rootRef = WeakReference(root)
        val messageRef = WeakReference(message)
        val token = rows.token(root)
        lateinit var listener: View.OnClickListener
        listener = View.OnClickListener { clicked ->
            val currentLabel = clicked as? TextView ?: return@OnClickListener
            if (listeners[currentLabel] !== listener || !enabled() ||
                !currentLabel.isAttachedToWindow || !currentLabel.isShown) return@OnClickListener
            val row = rootRef.get() ?: return@OnClickListener
            val currentMessage = messageRef.get() ?: return@OnClickListener
            if (!rows.isCurrent(row, token) || rows.get(row)?.message !== currentMessage ||
                !within(currentLabel, row)) return@OnClickListener
            // The caller reads full content here, never the template's lazily captured metadata.
            open(currentLabel.context, currentMessage)
        }
        listeners[label] = listener
        label.setOnClickListener(listener)
        label.isClickable = true
        label.isLongClickable = false
    }

    fun clear(label: TextView) {
        listeners.remove(label)
        label.setOnClickListener(null)
        label.isClickable = false
    }

    fun clear() {
        listeners.keys.toList().forEach(::clear)
        listeners.clear()
    }

    private fun within(view: View, root: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }
}

/** Opening, viewing, copying and entering edit mode cannot send; only the positive edit action can. */
internal class MessageDetailsDialogState {
    var editing = false
        private set

    fun beginEdit() { editing = true }

    fun positive(close: () -> Unit, send: () -> Unit) {
        if (editing) send() else close()
    }
}
