package dev.yoo.hooks.items.yooextra

import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Message-bottom only: add an owned sibling after the complete content, never move a host view. */
internal class MessageDetailsLayout {
    data class Margins(val left: Int, val top: Int, val right: Int, val bottom: Int, val gap: Int)

    private class Session(
        label: TextView, root: View, parent: ViewGroup, content: List<View>,
        horizontal: View, column: View?,
        val isSelf: Boolean, val margins: Margins, val current: (View) -> Boolean
    ) {
        val label = WeakReference(label)
        val root = WeakReference(root)
        val parent = WeakReference(parent)
        val content = content.map(::WeakReference)
        val horizontal = WeakReference(horizontal)
        val column = column?.let(::WeakReference)
        val generatedIds = WeakHashMap<View, Int>()
        val observed = ArrayList<WeakReference<View>>()
        var listener: View.OnLayoutChangeListener? = null
        var attempts = 0
    }

    private val sessions = WeakHashMap<TextView, Session>()
    private val pending = MessageDetailsPreDrawQueue()

    fun attach(
        label: TextView, root: View, parent: ViewGroup, content: List<View>,
        isSelf: Boolean, margins: Margins, horizontal: View? = null, column: View? = null,
        current: (View) -> Boolean
    ): Boolean {
        remove(label)
        val usable = content.filter { it !== label && directChild(parent, it) != null }.distinct()
        val main = horizontal ?: usable.firstOrNull() ?: return false
        if (!supported(parent) || usable.isEmpty() || !within(parent, root) ||
            main === label || directChild(parent, main) == null) return false
        val slot = column?.takeIf { it !== label && directChild(parent, it) != null }
        val session = Session(label, root, parent, usable, main, slot, isSelf, margins, current)
        sessions[label] = session
        MessageDetailsImeCoordinator.observe(root)
        label.visibility = View.INVISIBLE
        // Install a complete vertical placeholder before the first parent measure. The
        // pre-draw pass still owns final horizontal geometry, but BELOW/order must already
        // make the host row reserve the label's height on its first traversal.
        if (!installInitialPlaceholder(session, label, parent) && label.parent !== parent) {
            // This is only a defensive fallback for a host that changed its children between
            // validation and insertion; supported parents with usable content always anchor.
            (label.parent as? ViewGroup)?.removeView(label)
            if (parent is RelativeLayout) {
                parent.addView(label, RelativeLayout.LayoutParams(-2, -2))
            } else {
                parent.addView(label, LinearLayout.LayoutParams(-2, -2))
            }
        }
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> request(session) }
        session.listener = listener
        val observed = linkedSetOf<View>(parent)
        // An intermediate wrapper may move without changing its child's local bounds.
        (usable + main + listOfNotNull(slot)).forEach { view ->
            var ancestor: View? = view
            while (ancestor != null && ancestor !== parent) {
                observed += ancestor
                ancestor = ancestor.parent as? View
            }
        }
        observed.forEach { view ->
            session.observed += WeakReference(view)
            view.addOnLayoutChangeListener(listener)
        }
        request(session)
        return true
    }

    fun remove(label: TextView) {
        pending.cancel(label)
        val session = sessions.remove(label) ?: return
        session.listener?.let { listener ->
            session.observed.forEach { it.get()?.removeOnLayoutChangeListener(listener) }
        }
        session.generatedIds.forEach { (view, generated) ->
            // Native code may have replaced an ID since installation; only undo our own value.
            if (view.id == generated) view.id = View.NO_ID
        }
        session.generatedIds.clear()
    }

    fun clear() {
        sessions.keys.toList().forEach(::remove)
        pending.clear()
        MessageDetailsImeCoordinator.clear()
    }

    /**
     * Gives the parent a usable vertical contract before any pre-draw callback can run.
     * Content may be nested, so the host child order is the deterministic fallback when
     * bounds are not available yet. This never changes the host's children except for our
     * owned label and never mutates host padding/minHeight.
     */
    private fun installInitialPlaceholder(session: Session, label: TextView, parent: ViewGroup): Boolean {
        val anchor = initialAnchor(session, parent) ?: return false
        val safeTop = (session.margins.gap + session.margins.top).coerceAtLeast(0)
        val safeBottom = session.margins.bottom.coerceAtLeast(0)
        val alignRight = session.isSelf != (parent.layoutDirection == View.LAYOUT_DIRECTION_RTL)
        if (parent is RelativeLayout) {
            val anchorId = if (anchor.id != View.NO_ID) anchor.id else {
                View.generateViewId().also {
                    anchor.id = it
                    session.generatedIds[anchor] = it
                }
            }
            val next = RelativeLayout.LayoutParams(-2, -2).apply {
                addRule(RelativeLayout.BELOW, anchorId)
                addRule(if (alignRight) RelativeLayout.ALIGN_PARENT_RIGHT else RelativeLayout.ALIGN_PARENT_LEFT)
                topMargin = safeTop
                bottomMargin = safeBottom
            }
            if (label.parent !== parent) {
                (label.parent as? ViewGroup)?.removeView(label)
                parent.addView(label, next)
            } else {
                label.layoutParams = next
            }
            return true
        }
        if (parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL) {
            val next = LinearLayout.LayoutParams(-2, -2).apply {
                gravity = if (alignRight) Gravity.RIGHT else Gravity.LEFT
                topMargin = safeTop
                bottomMargin = safeBottom
            }
            if (label.parent !== parent) {
                (label.parent as? ViewGroup)?.removeView(label)
                parent.addView(label, parent.indexOfChild(anchor) + 1, next)
            } else if (parent.indexOfChild(label) != parent.indexOfChild(anchor) + 1) {
                parent.removeView(label)
                parent.addView(label, parent.indexOfChild(anchor) + 1, next)
            } else {
                label.layoutParams = next
            }
            return true
        }
        return false
    }

    /** Prefer real bounds unless a pending preview is explicitly below the measured bottom. */
    private fun initialAnchor(session: Session, parent: ViewGroup): View? {
        val branches = session.content.mapNotNull { it.get() }
            .mapNotNull { directChild(parent, it) }.distinct()
        if (branches.isEmpty()) return null
        val visible = branches.filter { visibleWithin(it, parent) }
        var pending = false
        var best: View? = null
        var bestBottom = Int.MIN_VALUE
        var bestIndex = Int.MIN_VALUE
        visible.forEach { branch ->
            val rect = bounds(parent, branch)
            if (rect == null) {
                pending = true
                return@forEach
            }
            val index = parent.indexOfChild(branch)
            if (best == null || rect.bottom > bestBottom ||
                rect.bottom == bestBottom && index > bestIndex) {
                best = branch
                bestBottom = rect.bottom
                bestIndex = index
            }
        }
        if (parent is RelativeLayout && pending && visible.size > 1) {
            pendingBelowAnchor(parent, visible, best)?.let { return it }
        }
        return best ?: visible.maxByOrNull { parent.indexOfChild(it) }
            ?: branches.maxByOrNull { parent.indexOfChild(it) }
    }

    /** Only follow unambiguous BELOW links between visible content siblings in this row. */
    private fun pendingBelowAnchor(parent: RelativeLayout, visible: List<View>, measured: View?): View? {
        val byId = HashMap<Int, View>()
        for (branch in visible) {
            if (branch.id > 0 && byId.put(branch.id, branch) != null) return null
        }
        val above = HashMap<View, View>()
        for (branch in visible) {
            val params = branch.layoutParams as? RelativeLayout.LayoutParams ?: continue
            val target = byId[params.rules[RelativeLayout.BELOW]] ?: continue
            above[branch] = target
        }
        if (above.isEmpty()) return null
        val targets = above.values.toSet()
        return visible.asSequence().filter { leaf ->
            leaf in above && leaf !in targets && (leaf.width <= 0 || leaf.height <= 0)
        }.filter { leaf ->
            // Check the entire path, even beyond a reused body: a cycle can have a tail.
            var cursor = leaf
            var connected = measured == null
            repeat(visible.size) {
                cursor = above[cursor] ?: return@filter connected
                if (cursor === measured) connected = true
            }
            false // An acyclic path has fewer edges than visible siblings.
        }.maxByOrNull(parent::indexOfChild)
    }

    private fun request(session: Session) {
        val label = session.label.get() ?: return
        val parent = session.parent.get() ?: return
        if (sessions[label] !== session) return
        session.root.get()?.let(MessageDetailsImeCoordinator::contentChanged)
        pending.schedule(label, parent) {
            val root = session.root.get() ?: return@schedule
            if (sessions[label] !== session || !session.current(root) || label.parent !== parent ||
                !within(parent, root)) return@schedule
            if (!position(session, label, parent)) {
                label.visibility = View.INVISIBLE
                if (session.attempts++ < 3) request(session)
            }
        }
    }

    private fun position(session: Session, label: TextView, parent: ViewGroup): Boolean {
        if (parent.width <= 0) return false
        val views = session.content.mapNotNull { it.get() }
            .filter { visibleWithin(it, parent) && it.width > 0 && it.height > 0 }
        val branches = views.mapNotNull { directChild(parent, it) }.distinct()
        val measured = branches.mapNotNull { branch -> bounds(parent, branch)?.let { branch to it } }
        val bottomBranch = measured.maxByOrNull { it.second.bottom }?.first ?: return false
        // Only vertical placement uses every complete content branch. Horizontal placement
        // has one semantic main view; a thumbnail/title/status cannot change its edge.
        val main = session.horizontal.get() ?: return false
        if (!visibleWithin(main, parent)) return false
        val rect = bounds(parent, main) ?: return false
        val margin = session.margins
        val innerLeft = parent.paddingLeft
        val innerRight = parent.width - parent.paddingRight
        if (innerRight <= innerLeft) return false
        val alignRight = session.isSelf != (parent.layoutDirection == View.LAYOUT_DIRECTION_RTL)
        // The avatar mask/content-column boundary is common to text, media and cards.
        // Their own arrows and native outer margins must not each add another inset.
        val reference = session.column?.get()?.let { columnEdge(parent, main, it, alignRight) }
            ?: if (alignRight) rect.right else rect.left
        val edge = if (alignRight) (reference - margin.right).coerceIn(innerLeft + 1, innerRight)
            else (reference + margin.left).coerceIn(innerLeft, innerRight - 1)
        // Bound width from the content's aligned edge, so long templates never shift that edge.
        val available = (if (alignRight) edge - innerLeft - margin.left.coerceAtLeast(0)
            else innerRight - edge - margin.right.coerceAtLeast(0)).coerceAtLeast(1)
        if (label.maxWidth != available) label.maxWidth = available
        label.measure(View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val labelLeft = if (alignRight) edge - label.measuredWidth else edge
        val leftInset = labelLeft - parent.paddingLeft
        val rightInset = parent.width - parent.paddingRight - labelLeft - label.measuredWidth
        val top = (margin.gap + margin.top).coerceAtLeast(0)
        // The label itself determines row height. Do not add per-bind padding/min-height compensation.
        val bottom = margin.bottom.coerceAtLeast(0)
        var layoutChanged = false
        if (parent is RelativeLayout) {
            val anchorId = if (bottomBranch.id != View.NO_ID) bottomBranch.id else {
                View.generateViewId().also { bottomBranch.id = it; session.generatedIds[bottomBranch] = it }
            }
            val next = RelativeLayout.LayoutParams(-2, -2).apply {
                addRule(RelativeLayout.BELOW, anchorId)
                addRule(if (alignRight) RelativeLayout.ALIGN_PARENT_RIGHT else RelativeLayout.ALIGN_PARENT_LEFT)
                leftMargin = leftInset
                rightMargin = rightInset
                topMargin = top
                bottomMargin = bottom
            }
            val previous = label.layoutParams as? RelativeLayout.LayoutParams
            if (previous == null || !sameMargins(previous, next) || !previous.rules.contentEquals(next.rules)) {
                label.layoutParams = next
                layoutChanged = true
            }
        } else if (parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL) {
            val next = LinearLayout.LayoutParams(-2, -2).apply {
                gravity = if (alignRight) Gravity.RIGHT else Gravity.LEFT
                leftMargin = leftInset
                rightMargin = rightInset
                topMargin = top
                bottomMargin = bottom
            }
            val previous = label.layoutParams as? LinearLayout.LayoutParams
            val index = parent.indexOfChild(bottomBranch) + 1
            if (parent.indexOfChild(label) != index) {
                parent.removeView(label)
                parent.addView(label, parent.indexOfChild(bottomBranch) + 1, next)
                layoutChanged = true
            } else if (previous == null || !sameMargins(previous, next) || previous.gravity != next.gravity) {
                label.layoutParams = next
                layoutChanged = true
            }
        } else return false
        if (layoutChanged) {
            // Pre-draw follows layout: requestLayout cannot move this frame's existing bounds.
            // INVISIBLE still participates in measurement; the bounded retry reveals the
            // label only after a later traversal has applied these parameters.
            label.visibility = View.INVISIBLE
            // Valid placement is progress even after the earlier zero-size retries expired.
            session.attempts = 0
            return false
        }
        label.gravity = if (alignRight) Gravity.RIGHT else Gravity.LEFT
        label.textAlignment = View.TEXT_ALIGNMENT_GRAVITY
        label.translationX = 0f
        label.translationY = 0f
        label.visibility = View.VISIBLE
        session.attempts = 0
        return true
    }

    private fun columnEdge(parent: ViewGroup, main: View, column: View, alignRight: Boolean): Int? {
        if (!visibleWithin(column, parent) || column.width <= 0 || column.height <= 0 ||
            within(main, column) || within(column, main)) return null
        var common = main.parent as? ViewGroup
        while (common != null && within(common, parent) && !within(column, common)) {
            common = common.parent as? ViewGroup
        }
        val row = common?.takeIf { within(it, parent) && within(column, it) } ?: return null
        val mainBranch = directChild(row, main) ?: return null
        val avatarBranch = directChild(row, column) ?: return null
        if (mainBranch === avatarBranch) return null
        val contentBounds = bounds(parent, mainBranch) ?: return null
        val avatarBounds = bounds(parent, avatarBranch) ?: return null
        if (contentBounds.bottom <= avatarBounds.top || avatarBounds.bottom <= contentBounds.top ||
            if (alignRight) contentBounds.right > avatarBounds.left else contentBounds.left < avatarBounds.right) return null
        val maskBounds = bounds(parent, column) ?: return null
        return if (alignRight) maskBounds.left else maskBounds.right
    }

    private fun sameMargins(a: ViewGroup.MarginLayoutParams, b: ViewGroup.MarginLayoutParams): Boolean =
        a.width == b.width && a.height == b.height && a.leftMargin == b.leftMargin &&
            a.topMargin == b.topMargin && a.rightMargin == b.rightMargin && a.bottomMargin == b.bottomMargin

    private fun bounds(parent: ViewGroup, view: View): Rect? {
        if (!within(view, parent) || view.width <= 0 || view.height <= 0) return null
        return Rect(0, 0, view.width, view.height).also { parent.offsetDescendantRectToMyCoords(view, it) }
    }

    companion object {
        fun supported(parent: ViewGroup): Boolean = parent is RelativeLayout ||
            parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL

        fun directChild(parent: ViewGroup, view: View): View? {
            if (view === parent) return null
            var child = view
            while (child.parent !== parent) child = child.parent as? View ?: return null
            return child
        }

        fun within(view: View, parent: View): Boolean {
            var current: View? = view
            while (current != null) {
                if (current === parent) return true
                current = current.parent as? View
            }
            return false
        }

        fun visibleWithin(view: View, parent: View): Boolean {
            var current: View? = view
            while (current != null && current !== parent) {
                if (current.visibility != View.VISIBLE) return false
                current = current.parent as? View
            }
            return current === parent
        }
    }
}
