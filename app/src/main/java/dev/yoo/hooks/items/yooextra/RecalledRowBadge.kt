package dev.yoo.hooks.items.yooextra

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import java.util.WeakHashMap

/** Reversible row overlay for the optional original-bubble anti-recall style. */
internal class RecalledRowBadge {
    private class Binding(
        root: View,
        target: View,
        val originalAlpha: Float,
        val badge: TextView
    ) {
        val target = java.lang.ref.WeakReference(target)
        var preDraw: ViewTreeObserver.OnPreDrawListener? = null
        var layoutListener: View.OnLayoutChangeListener? = null
        val originalPaddingBottom = root.paddingBottom
        var extraPaddingBottom = 0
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
        val binding = Binding(root, target, target.alpha, badge)
        target.alpha = binding.originalAlpha * RECALL_ALPHA
        synchronized(bindings) { bindings[root] = binding }
        row.overlay.add(badge)
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (synchronized(bindings) { bindings[root] } === binding) {
                position(root, target, badge, isSelf, binding)
            }
        }
        binding.layoutListener = layoutListener
        root.addOnLayoutChangeListener(layoutListener)
        target.addOnLayoutChangeListener(layoutListener)
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val current = synchronized(bindings) { bindings[root] }
                if (current !== binding || position(root, target, badge, isSelf, binding)) {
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
        binding.layoutListener?.let { listener ->
            root.removeOnLayoutChangeListener(listener)
            binding.target.get()?.removeOnLayoutChangeListener(listener)
        }
        (root as? ViewGroup)?.overlay?.remove(binding.badge)
        binding.target.get()?.let { target ->
            if (kotlin.math.abs(target.alpha - binding.originalAlpha * RECALL_ALPHA) < 0.001f) {
                target.alpha = binding.originalAlpha
            }
        }
        (root as? ViewGroup)?.let { row ->
            if (row.paddingBottom == binding.originalPaddingBottom + binding.extraPaddingBottom &&
                binding.extraPaddingBottom != 0
            ) {
                row.setPadding(row.paddingLeft, row.paddingTop, row.paddingRight, binding.originalPaddingBottom)
            }
        }
    }

    @Synchronized
    fun clearAll() {
        val roots = synchronized(bindings) { bindings.keys.toList() }
        roots.forEach(::clear)
    }

    private fun position(
        root: View,
        target: View,
        badge: TextView,
        isSelf: Boolean,
        binding: Binding
    ): Boolean {
        val row = root as? ViewGroup ?: return false
        if (row.width <= 0 || row.height <= 0) return false
        val targetBounds = boundsInRow(row, target) ?: return false
        if (targetBounds.width() <= 0 || targetBounds.height() <= 0) return false
        val maxWidth = row.width
        badge.measure(
            View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val width = badge.measuredWidth.coerceAtMost(maxWidth)
        val height = badge.measuredHeight
        if (width <= 0 || height <= 0) return false
        val timeBounds = row.findViewWithTag<View>(MESSAGE_DETAILS_TIME_TAG)
            ?.takeIf { it !== target && it.visibility == View.VISIBLE }
            ?.let { boundsInRow(row, it) }
        val gap = dp(row, 4)
        val placement = RecalledBadgePlacement.place(
            row.width, row.height, targetBounds.left, targetBounds.top,
            targetBounds.width(), targetBounds.height(), width, height, gap, isSelf,
            belowAnchorBottom = maxOf(targetBounds.bottom, timeBounds?.bottom ?: targetBounds.bottom)
        ) ?: return false
        val belowBottom = maxOf(targetBounds.bottom, timeBounds?.bottom ?: targetBounds.bottom)
        val requiredPadding = if (placement.below && belowBottom + gap + height > row.height) gap + height else 0
        if (row.paddingBottom == binding.originalPaddingBottom + binding.extraPaddingBottom &&
            requiredPadding != binding.extraPaddingBottom
        ) {
            binding.extraPaddingBottom = requiredPadding
            row.setPadding(row.paddingLeft, row.paddingTop, row.paddingRight,
                binding.originalPaddingBottom + requiredPadding)
        }
        badge.layout(
            placement.left, placement.top,
            placement.left + placement.width, placement.top + placement.height
        )
        return true
    }

    /** Match WXRecall102: overlay coordinates come from the descendant drawing rect in row space. */
    private fun boundsInRow(row: ViewGroup, target: View): Rect? {
        if (!isWithin(target, row)) return null
        val bounds = Rect()
        return try {
            target.getDrawingRect(bounds)
            row.offsetDescendantRectToMyCoords(target, bounds)
            bounds
        } catch (_: IllegalArgumentException) {
            null
        }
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
        const val MESSAGE_DETAILS_TIME_TAG = "yoo_message_details_view"
        const val RECALL_ALPHA = 0.5f
    }
}
