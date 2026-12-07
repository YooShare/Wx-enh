package dev.yoo.hooks.items.yooextra

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView

private var cases = 0
private fun case(name: String, action: () -> Unit) { action(); cases++; println("PASS: $name") }
private val ctx = Context()
private val spacing = MessageDetailsLayout.Margins(8, 3, 8, 4, 2)
private fun view(parent: ViewGroup, l: Int, t: Int, r: Int, b: Int): View = View(ctx).also {
    parent.addView(it); it.layout(l, t, r, b)
}
private fun relative(): RelativeLayout = RelativeLayout(ctx).also { it.layout(0, 0, 300, 500) }
private fun draw(parent: ViewGroup) { repeat(3) { parent.viewTreeObserver.dispatch() } }
private fun params(label: TextView) = label.layoutParams as RelativeLayout.LayoutParams
private class Message(var raw: String)

fun main() {
    case("message bottom follows the complete quote/card wrapper, not the top text or avatar") {
        val root = relative(); root.setPadding(1, 2, 3, 4)
        val avatar = view(root, 0, 30, 30, 60); avatar.visibility = View.GONE
        val body = RelativeLayout(ctx).also { root.addView(it); it.layout(40, 30, 240, 230) }
        val text = view(body, 0, 0, 190, 50)
        val quote = view(body, 0, 70, 200, 200)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        val nativeTag = Any(); body.tag = nativeTag
        check(layout.attach(label, root, root, listOf(text, quote), false, spacing) { true })
        draw(root)
        check(params(label).rules[RelativeLayout.BELOW] == body.id)
        check(params(label).leftMargin == 48 - root.paddingLeft)
        check(params(label).topMargin == 5 && params(label).bottomMargin == 4)
        check(label.visibility == View.VISIBLE && body.parent === root && quote.parent === body)
        check(body.tag === nativeTag && listOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom) == listOf(1, 2, 3, 4))
        val writes = label.layoutParamWrites
        repeat(5) { draw(root) }
        check(label.layoutParamWrites == writes && root.childCount == 3)
        layout.remove(label)
        check(body.id == View.NO_ID && body.layoutListenerCount() == 0 && quote.layoutListenerCount() == 0)
    }
    case("separate reference preview is included and the lowest whole branch anchors BELOW") {
        val root = relative()
        val top = view(root, 45, 25, 230, 65)
        val reference = view(root, 40, 70, 240, 240)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(top, reference), false, spacing) { true })
        draw(root)
        check(params(label).rules[RelativeLayout.BELOW] == reference.id)
        val writes = label.layoutParamWrites
        reference.layout(40, 70, 240, 340); draw(root)
        check(params(label).rules[RelativeLayout.BELOW] == reference.id && label.layoutParamWrites == writes)
        // Host layout changes can move another content branch below the quote.
        top.layout(45, 350, 230, 390); draw(root)
        check(params(label).rules[RelativeLayout.BELOW] == top.id)
        layout.clear()
        check(top.id == View.NO_ID && reference.id == View.NO_ID)
    }
    case("received/sent alignment uses actual content edges and respects RTL") {
        val root = relative(); val content = view(root, 40, 50, 240, 150)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
            root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            check(layout.attach(label, root, root, listOf(content), self, spacing) { true }); draw(root)
            val right = self != rtl
            val p = params(label)
            check((p.rules[RelativeLayout.ALIGN_PARENT_RIGHT] != 0) == right)
            check((p.rules[RelativeLayout.ALIGN_PARENT_LEFT] != 0) != right)
            check(if (right) p.rightMargin == 68 else p.leftMargin == 48)
            check(p.topMargin == 5 && p.bottomMargin == 4)
        }
        layout.clear()
    }
    case("vertical LinearLayout inserts only its label after complete content and preserves host ordering") {
        val root = LinearLayout(ctx).also { it.layout(0, 0, 300, 500) }
        val time = view(root, 0, 0, 60, 20)
        val body = RelativeLayout(ctx).also { root.addView(it); it.layout(40, 20, 240, 200) }
        val text = view(body, 0, 0, 180, 50); val quote = view(body, 0, 60, 200, 180)
        val footer = view(root, 0, 220, 200, 240)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(text, quote), true, spacing) { true }); draw(root)
        check(root.getChildAt(0) === time && root.getChildAt(1) === body && root.getChildAt(2) === label && root.getChildAt(3) === footer)
        val writes = label.layoutParamWrites; repeat(4) { draw(root) }
        check(label.layoutParamWrites == writes && root.childCount == 4)
        layout.remove(label); root.removeView(label)
        check(root.getChildAt(2) === footer && body.parent === root)
    }
    case("nested parent, hidden avatar and preserved native IDs/tags/listeners require no padding mutation") {
        val outer = LinearLayout(ctx).also { it.layout(0, 0, 320, 500) }
        val root = relative().also { outer.addView(it) }
        val body = view(root, 35, 70, 250, 210); body.id = 77; val tag = Any(); body.tag = tag
        var nativeClicks = 0; var nativeLong = 0
        body.setOnClickListener { nativeClicks++ }; body.setOnLongClickListener { nativeLong++; true }
        val nativeLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> }
        body.addOnLayoutChangeListener(nativeLayout)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        check(layout.attach(label, outer, root, listOf(body), true, spacing) { true }); draw(root)
        check(params(label).rules[RelativeLayout.BELOW] == 77)
        layout.clear(); root.removeView(label)
        body.performClick(); body.performLongClick()
        check(body.id == 77 && body.tag === tag && body.layoutListenerCount() == 1 && nativeClicks == 1 && nativeLong == 1)
        check(root.paddingTop == 0 && root.paddingBottom == 0)
    }
    case("stale pre-draw and layout callbacks cannot repair a rebound, disabled or destroyed row") {
        val root = relative(); val body = view(root, 40, 50, 240, 140); val label = TextView(ctx)
        val rows = MessageDetailsRows<View, Any, Any>(); val holder = Any(); val first = Message("first")
        val old = rows.begin(root); rows.remember(root, holder, first)
        val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(body), false, spacing) { rows.isCurrent(it, old) })
        val stale = root.viewTreeObserver.snapshot(); val staleLayouts = body.layoutSnapshot()
        val fresh = rows.begin(root); rows.remember(root, holder, Message("new"))
        check(layout.attach(label, root, root, listOf(body), true, spacing) { rows.isCurrent(it, fresh) })
        root.viewTreeObserver.dispatch(stale)
        check(label.visibility == View.INVISIBLE)
        draw(root); check(label.visibility == View.VISIBLE)
        layout.remove(label); root.removeView(label); rows.close()
        root.viewTreeObserver.dispatch(stale)
        staleLayouts.forEach { it.onLayoutChange(body, 0, 0, 1, 1, 0, 0, 0, 0) }
        draw(root)
        check(body.id == View.NO_ID && body.layoutListenerCount() == 0 && root.viewTreeObserver.count() == 0)
    }
    case("zero-size content defers safely, async measured content repairs once, unsupported layout declines") {
        val root = relative(); val body = view(root, 0, 0, 0, 0); val label = TextView(ctx)
        val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(body), false, spacing) { true }); draw(root)
        check(label.visibility == View.INVISIBLE)
        body.layout(40, 50, 240, 180); draw(root)
        check(label.visibility == View.VISIBLE && params(label).rules[RelativeLayout.BELOW] == body.id)
        layout.clear(); root.removeView(label)
        val horizontal = LinearLayout(ctx).also { it.orientation = LinearLayout.HORIZONTAL; it.layout(0, 0, 300, 200) }
        val content = view(horizontal, 0, 0, 100, 100)
        check(!layout.attach(label, horizontal, horizontal, listOf(content), false, spacing) { true })
        check(label.parent == null)
    }
    case("long label stays within row and repeated config/size refresh does not grow native state") {
        val root = relative(); val body = view(root, 40, 20, 240, 170); val label = TextView(ctx)
        label.intrinsicWidth = 900; val layout = MessageDetailsLayout()
        repeat(5) {
            for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
                root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                check(layout.attach(label, root, root, listOf(body), self, spacing) { true }); draw(root)
                if (self != rtl) {
                    check(label.measuredWidth == 224 && params(label).leftMargin == 8 && params(label).rightMargin == 68)
                } else {
                    check(label.measuredWidth == 244 && params(label).leftMargin == 48 && params(label).rightMargin == 8)
                }
                check(root.childCount == 2 && root.paddingTop == 0 && root.paddingBottom == 0 && body.height == 150)
            }
        }
        layout.clear()
    }
    case("new or changed placement stays hidden until a later stable layout traversal") {
        val parents = listOf<ViewGroup>(relative(), LinearLayout(ctx).also { it.layout(0, 0, 300, 500) })
        for (root in parents) {
            val body = view(root, 40, 50, 240, 170)
            val label = TextView(ctx); val layout = MessageDetailsLayout()
            check(layout.attach(label, root, root, listOf(body), false, spacing) { true })
            root.viewTreeObserver.dispatch()
            check(label.visibility == View.INVISIBLE)
            val writes = label.layoutParamWrites
            // Each dispatch models a separate traversal; INVISIBLE participates in layout.
            root.viewTreeObserver.dispatch()
            check(label.visibility == View.VISIBLE && label.layoutParamWrites == writes)
            val changed = spacing.copy(top = spacing.top + 3)
            check(layout.attach(label, root, root, listOf(body), true, changed) { true })
            root.viewTreeObserver.dispatch()
            check(label.visibility == View.INVISIBLE)
            val changedWrites = label.layoutParamWrites
            root.viewTreeObserver.dispatch()
            check(label.visibility == View.VISIBLE && label.layoutParamWrites == changedWrites)
            check(root.childCount == 2 && root.viewTreeObserver.count() == 0)
            layout.clear()
        }
    }
    case("click reads fresh full content and initial view/close or copy cannot send") {
        val root = relative(); val body = view(root, 40, 50, 240, 170)
        val label = TextView(ctx).also { root.addView(it) }
        val rows = MessageDetailsRows<View, Any, Any>(); val msg = Message("raw before bind")
        rows.begin(root); rows.remember(root, Any(), msg)
        var enabled = true; var reads = 0; var opened = ""; var sends = 0; var closes = 0
        val clicks = MessageDetailsClickBinding(rows, { enabled }) { _, message ->
            reads++; opened = (message as Message).raw
            val state = MessageDetailsDialogState()
            check(!state.editing)
            state.positive(close = { closes++ }, send = { sends++ })
        }
        clicks.bind(label, root, msg)
        check(reads == 0 && sends == 0)
        msg.raw = "fresh complete XML/content"
        label.performClick()
        check(reads == 1 && opened == msg.raw && closes == 1 && sends == 0)
        val captured = label.clickSnapshot()
        enabled = false; clicks.clear(label); captured.onClick(label)
        check(reads == 1 && !label.isClickable)
        enabled = true; clicks.bind(label, root, msg); label.performClick()
        check(reads == 2 && sends == 0)
        val state = MessageDetailsDialogState(); state.beginEdit()
        check(sends == 0); state.positive(close = { closes++ }, send = { sends++ })
        check(sends == 1)
        clicks.clear(); check(body.parent === root)
    }
    case("old clicks cannot open another message after full/payload reuse, detachment or destroy") {
        val root = relative(); val label = TextView(ctx).also { root.addView(it) }
        val rows = MessageDetailsRows<View, Any, Any>(); val first = Message("first"); val second = Message("second")
        val opened = mutableListOf<Any>(); val clicks = MessageDetailsClickBinding(rows, { true }) { _, m -> opened += m }
        rows.begin(root); rows.remember(root, Any(), first); clicks.bind(label, root, first)
        val old = label.clickSnapshot()
        rows.begin(root); rows.remember(root, Any(), second)
        old.onClick(label); check(opened.isEmpty())
        clicks.bind(label, root, second); old.onClick(label); check(opened.isEmpty())
        label.performClick(); check(opened == listOf(second))
        val current = label.clickSnapshot(); label.detach(); current.onClick(label)
        check(opened.size == 1)
        label.attach(); root.removeView(label); current.onClick(label); check(opened.size == 1)
        root.addView(label); rows.close(); clicks.clear(); current.onClick(label)
        check(opened.size == 1 && !label.isClickable)
    }
    println("Message bottom/click production helper cases: $cases")
}
