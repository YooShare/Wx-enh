package dev.yoo.hooks.items.yooextra

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import java.util.WeakHashMap

/** Reversible row overlay for the optional original-bubble anti-recall style. */
internal class RecalledRowBadge {
    private class Binding(
        target: View,
        val originalAlpha: Float,
        val badge: TextView
    ) {
        val target = java.lang.ref.WeakReference(target)
        var preDraw: ViewTreeObserver.OnPreDrawListener? = null
    }

    private val bindings = WeakHashMap<View, Binding>()

    @Synchronized
    fun show(root: View, target: View, isSelf: Boolean) {
        val row = root as? ViewGroup ?: return
        if (!isWithin(target, root)) return
        clear(root)
        val badge = TextView(root.context).apply {
            text = "已撤回"
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f)
            setPadding(dp(root, 5), dp(root, 2), dp(root, 5), dp(root, 2))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(root, 8).toFloat()
                setColor(0x99000000.toInt())
            }
            isClickable = false
            isFocusable = false
            tag = TAG
        }
        val binding = Binding(target, target.alpha, badge)
        target.alpha = RECALL_ALPHA
        synchronized(bindings) { bindings[root] = binding }
        row.overlay.add(badge)
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val current = synchronized(bindings) { bindings[root] }
                if (current !== binding || position(root, target, badge, isSelf)) {
                    val observer = root.viewTreeObserver
                    if (observer.isAlive) observer.removeOnPreDrawListener(this)
                    binding.preDraw = null
                }
                return true
            }
        }
        binding.preDraw = listener
        root.viewTreeObserver.addOnPreDrawListener(listener)
    }

    @Synchronized
    fun clear(root: View) {
        val binding = synchronized(bindings) { bindings.remove(root) } ?: return
        binding.preDraw?.let { listener ->
            val observer = root.viewTreeObserver
            if (observer.isAlive) observer.removeOnPreDrawListener(listener)
        }
        (root as? ViewGroup)?.overlay?.remove(binding.badge)
        binding.target.get()?.let { target ->
            if (target.alpha == RECALL_ALPHA) target.alpha = binding.originalAlpha
        }
    }

    @Synchronized
    fun clearAll() {
        val roots = synchronized(bindings) { bindings.keys.toList() }
        roots.forEach(::clear)
    }

    private fun position(root: View, target: View, badge: TextView, isSelf: Boolean): Boolean {
        if (!isWithin(target, root) || root.width <= 0 || root.height <= 0 ||
            target.width <= 0 || target.height <= 0
        ) return false
        val maxWidth = root.width
        badge.measure(
            View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val width = badge.measuredWidth.coerceAtMost(maxWidth)
        val height = badge.measuredHeight
        if (width <= 0 || height <= 0) return false
        val rootLocation = IntArray(2)
        val targetLocation = IntArray(2)
        root.getLocationOnScreen(rootLocation)
        target.getLocationOnScreen(targetLocation)
        val targetLeft = targetLocation[0] - rootLocation[0]
        val targetTop = targetLocation[1] - rootLocation[1]
        val gap = dp(root, 4)
        val requestedLeft = if (isSelf) targetLeft - width - gap else targetLeft + target.width + gap
        val left = requestedLeft.coerceIn(0, (root.width - width).coerceAtLeast(0))
        val top = (targetTop + (target.height - height) / 2).coerceIn(
            0,
            (root.height - height).coerceAtLeast(0)
        )
        badge.layout(left, top, left + width, top + height)
        return true
    }

    private fun isWithin(view: View, root: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }

    private fun dp(view: View, value: Int): Int =
        (value * view.resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val TAG = "yoo_anti_recall_row_badge"
        const val RECALL_ALPHA = 0.4f
    }
}
