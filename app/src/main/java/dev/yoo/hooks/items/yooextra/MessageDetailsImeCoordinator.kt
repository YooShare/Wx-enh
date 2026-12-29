package dev.yoo.hooks.items.yooextra

import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Keeps the chat list at the bottom across IME resize only when it was already
 * following the bottom. It never replaces the host's WindowInsets listener and
 * never moves a list that the user has scrolled away from the bottom.
 */
internal object MessageDetailsImeCoordinator {
    private class Entry(
        private val owner: MessageDetailsImeCoordinator,
        list: View
    ) : ViewTreeObserver.OnGlobalLayoutListener,
        ViewTreeObserver.OnScrollChangedListener,
        View.OnAttachStateChangeListener {
        private val listRef = WeakReference(list)
        private var lastImeVisible: Boolean? = null
        private var lastHeight = 0
        private var lastFrameBottom = 0
        private var followBottom = false
        private var scheduled = false
        private var active = true

        fun install() {
            val list = listRef.get() ?: return clear()
            val observer = list.viewTreeObserver
            if (!observer.isAlive) return clear()
            lastImeVisible = imeVisible(list)
            lastHeight = list.height
            lastFrameBottom = visibleFrameBottom(list)
            followBottom = atBottom(list)
            observer.addOnGlobalLayoutListener(this)
            observer.addOnScrollChangedListener(this)
            list.addOnAttachStateChangeListener(this)
        }

        override fun onGlobalLayout() {
            val list = listRef.get() ?: return clear()
            if (!active) return
            val currentIme = imeVisible(list)
            val previousIme = lastImeVisible
            val geometryChanged = list.height != lastHeight || visibleFrameBottom(list) != lastFrameBottom
            lastImeVisible = currentIme
            lastHeight = list.height
            lastFrameBottom = visibleFrameBottom(list)
            if (previousIme != null && currentIme != previousIme || geometryChanged) {
                if (followBottom) scheduleBottom(list)
                return
            }
            if (!scheduled) followBottom = atBottom(list)
        }

        override fun onScrollChanged() {
            val list = listRef.get() ?: return clear()
            if (!active || scheduled) return
            // RecyclerView can report a scroll/range change before the following
            // global-layout/insets pass. Do not clear the bottom snapshot during
            // that resize window; the next global pass decides whether to recover.
            val geometryChanged = list.height != lastHeight || visibleFrameBottom(list) != lastFrameBottom
            val imeChanged = lastImeVisible != null && imeVisible(list) != lastImeVisible
            if (geometryChanged || imeChanged) return
            followBottom = atBottom(list)
        }

        override fun onViewAttachedToWindow(view: View) {
            if (active) view.requestApplyInsets()
        }

        override fun onViewDetachedFromWindow(view: View) {
            owner.remove(view)
        }

        fun contentChanged(row: View) {
            val list = listRef.get() ?: return clear()
            if (active && followBottom && row.rootView === list.rootView) scheduleBottom(list)
        }

        private fun scheduleBottom(list: View) {
            if (!active || scheduled) return
            scheduled = true
            list.post {
                if (!active) return@post
                list.scrollBy(0, Int.MAX_VALUE)
                list.post {
                    if (!active) return@post
                    list.scrollBy(0, Int.MAX_VALUE)
                    scheduled = false
                    followBottom = atBottom(list)
                }
            }
        }

        fun clear() {
            if (!active) return
            active = false
            val list = listRef.get() ?: return
            val observer = list.viewTreeObserver
            if (observer.isAlive) {
                observer.removeOnGlobalLayoutListener(this)
                observer.removeOnScrollChangedListener(this)
            }
            list.removeOnAttachStateChangeListener(this)
            owner.remove(list)
        }
    }

    private val entries = WeakHashMap<View, Entry>()

    fun observe(row: View) {
        val list = findScrollingContainer(row) ?: return
        if (entries.containsKey(list)) return
        Entry(this, list).also {
            entries[list] = it
            it.install()
        }
    }

    fun contentChanged(row: View) {
        findScrollingContainer(row)?.let { entries[it]?.contentChanged(row) }
    }

    fun clear() {
        entries.values.toList().forEach(Entry::clear)
        entries.clear()
    }

    private fun remove(list: View) {
        entries.remove(list)?.clear()
    }

    private fun findScrollingContainer(row: View): View? {
        var current: View? = row
        repeat(12) {
            val parent = current?.parent as? View ?: return null
            if (isScrollingContainer(parent)) return parent
            current = parent
        }
        return null
    }

    private fun isScrollingContainer(view: View): Boolean {
        val name = view.javaClass.name
        return name.contains("RecyclerView") || name.contains("ListView") || name.contains("ScrollView")
    }

    private fun atBottom(view: View): Boolean = !view.canScrollVertically(1)

    private fun visibleFrameBottom(view: View): Int {
        val frame = Rect()
        view.getWindowVisibleDisplayFrame(frame)
        return frame.bottom
    }

    private fun imeVisible(view: View): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            if (view.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return true
        }
        val rootHeight = view.rootView?.height ?: view.height
        val obscured = (rootHeight - visibleFrameBottom(view)).coerceAtLeast(0)
        return rootHeight > 0 && obscured > rootHeight / 5
    }
}
