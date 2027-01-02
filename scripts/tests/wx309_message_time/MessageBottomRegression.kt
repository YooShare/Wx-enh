package dev.yoo.hooks.items.yooextra

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

private var cases = 0
private fun case(name: String, action: () -> Unit) { action(); cases++; println("PASS: $name") }
private val ctx = Context()
private val spacing = MessageDetailsLayout.Margins(8, 3, 8, 4, 2)
private fun view(parent: ViewGroup, l: Int, t: Int, r: Int, b: Int): View = View(ctx).also {
    parent.addView(it); it.layout(l, t, r, b)
}
private fun relative(): RelativeLayout = RelativeLayout(ctx).also { it.layout(0, 0, 300, 500) }
private fun frame(parent: ViewGroup) { parent.performLayout(); parent.viewTreeObserver.dispatch() }
private fun draw(parent: ViewGroup) { repeat(3) { frame(parent) } }
private fun params(label: TextView) = label.layoutParams as RelativeLayout.LayoutParams
private class Message(var raw: String)
private fun measureRow(parent: ViewGroup) {
    parent.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
}

private fun defaultMargins(): MessageDetailsLayout.Margins {
    val base = MessageDetailsGeometry.margins(8, 0, 8, 0)
    return MessageDetailsLayout.Margins(base.left, base.top, base.right, base.bottom, 2)
}

private fun checkPlaceholder(parent: ViewGroup, label: TextView, anchor: View, right: Boolean) {
    check(label.visibility == View.INVISIBLE && label.parent === parent)
    when (parent) {
        is RelativeLayout -> {
            val rules = params(label).rules
            check(anchor.id != View.NO_ID && rules[RelativeLayout.BELOW] == anchor.id)
            check((rules[RelativeLayout.ALIGN_PARENT_RIGHT] != 0) == right)
            check((rules[RelativeLayout.ALIGN_PARENT_LEFT] != 0) != right)
        }
        is LinearLayout -> {
            check(parent.indexOfChild(label) == parent.indexOfChild(anchor) + 1)
            val gravity = (label.layoutParams as LinearLayout.LayoutParams).gravity
            check(gravity == if (right) Gravity.RIGHT else Gravity.LEFT)
        }
        else -> error("Unexpected test parent")
    }
}

fun main(args: Array<String>) {
    case("unchanged default values preserve the visible baseline in both directions and RTL") {
        val base = MessageDetailsGeometry.margins(8, 0, 8, 0)
        check(base == MessageDetailsGeometry.Margins(6, -18, 6, -4))
        for (density in listOf(0.75f, 1f, 2.75f, 3f)) {
            fun px(value: Int) = (value * density).toInt()
            for (linear in listOf(false, true)) for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
                val root: ViewGroup = if (linear) LinearLayout(ctx) else RelativeLayout(ctx)
                root.layout(0, 0, px(300), px(500))
                root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                val body = view(root, px(40), px(30), px(240), px(180))
                val label = TextView(ctx); val layout = MessageDetailsLayout()
                val margins = MessageDetailsLayout.Margins(px(base.left), px(base.top), px(base.right), px(base.bottom), px(2))
                check(layout.attach(label, root, root, listOf(body), self, margins) { true })
                draw(root)
                check(if (self != rtl) label.right == body.right - px(6) else label.left == body.left + px(6))
                check(label.top == body.bottom && (label.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin == 0)
                check(root.paddingTop == 0 && root.paddingBottom == 0 && body.parent === root)
                layout.clear()
            }
        }
    }
    case("custom numeric adjustments remain incremental around the new baseline without clamping them twice") {
        val initial = MessageDetailsGeometry.margins(-6, -6, 12, 12)
        val next = MessageDetailsGeometry.margins(-5, -5, 11, 11)
        check(initial == MessageDetailsGeometry.Margins(-8, -24, 10, 8))
        check(next.left - initial.left == 1 && next.top - initial.top == 1)
        check(next.right - initial.right == -1 && next.bottom - initial.bottom == -1)
    }
    case("configured upper spacing changes reach the rendered label across the saved range") {
        val root = relative()
        val body = view(root, 40, 30, 240, 180)
        val label = TextView(ctx)
        val layout = MessageDetailsLayout()
        for (configuredTop in -6..12) {
            val geometry = MessageDetailsGeometry.margins(8, configuredTop, 8, 0)
            val margins = MessageDetailsLayout.Margins(
                geometry.left, geometry.top, geometry.right, geometry.bottom, 2
            )
            check(layout.attach(label, root, root, listOf(body), false, margins) { true })
            draw(root)
            val expectedSafeTop = configuredTop.coerceAtLeast(0)
            check(params(label).topMargin == expectedSafeTop) {
                "saved upper spacing $configuredTop became ${params(label).topMargin}dp, expected $expectedSafeTop"
            }
        }
        layout.clear()
    }
    case("details content maximum is two thirds of the previous density and screen bound") {
        for (density in listOf(0.75f, 1f, 2.75f, 3f)) for (screen in listOf(320, 640, 1080, 2344, 4000)) {
            val oldLimit = minOf((720 * density).toInt(), (screen * 0.78f).toInt())
            val limit = MessageDetailsGeometry.contentHeightLimit((720 * density).toInt(), screen)
            check(limit == oldLimit * 2 / 3 && limit > 0 && limit < oldLimit)
        }
    }
    case("search has no old 420dp floor that can enlarge a reduced details viewport") {
        for (limit in listOf(1, 120, 280, 480, 1440)) for (panel in listOf(0, 32, 96, 288)) {
            val height = MessageDetailsGeometry.searchContentHeight(limit, panel)
            check(height in 1..limit)
            if (panel < limit) check(height + panel == limit) else check(height == 1)
        }
    }
    case("default margins preserve zero visible top gap while font sizing stays outside geometry") {
        val requested = MessageDetailsGeometry.Margins(10 - 4, 0 - 18, 8 - 2, 0 - 4)
        val actual = MessageDetailsGeometry.margins(8, 0, 8, 0)
        check(actual == requested)
        check((actual.top + 2).coerceAtLeast(0) == 0 && actual.bottom.coerceAtLeast(0) == 0)
    }
    case("first measurement reserves the invisible label below an unmeasured message before pre-draw") {
        val root = RelativeLayout(ctx).also { it.layout(0, 0, 300, 0) }
        val body = View(ctx).also { root.addView(it, ViewGroup.LayoutParams(200, 100)) }
        val label = TextView(ctx).also { it.setPadding(4, 2, 4, 2) }
        val layout = MessageDetailsLayout()
        check(body.width == 0 && body.height == 0)
        check(layout.attach(label, root, root, listOf(body), true, spacing) { true })
        check(label.visibility == View.INVISIBLE)
        measureRow(root)
        val expected = 100 + 5 + 22 + 4
        check(root.measuredHeight == expected) {
            "FIRST_PASS_ROW_HEIGHT: expected $expected including the bottom time; got ${root.measuredHeight}"
        }
        check(params(label).rules[RelativeLayout.BELOW] == body.id && body.id != View.NO_ID)
        // Model a one-shot host bottom placement using the first measured row height.
        val viewportBottom = 450
        val rowTop = viewportBottom - root.measuredHeight
        check(rowTop + 100 + 5 + 22 + 4 == viewportBottom)
        // This independent legacy fixture has no BELOW and therefore misses the time height.
        val old = RelativeLayout(ctx).also { it.layout(0, 0, 300, 0) }
        old.addView(View(ctx), ViewGroup.LayoutParams(200, 100))
        old.addView(TextView(ctx).also { it.visibility = View.INVISIBLE }, RelativeLayout.LayoutParams(-2, -2))
        measureRow(old)
        check(old.measuredHeight == 100 && old.measuredHeight < root.measuredHeight)
        layout.clear()
        check(body.id == View.NO_ID && root.viewTreeObserver.count() == 0)
    }
    case("vertical rows reserve initial margins and insert time before trailing host views") {
        val root = LinearLayout(ctx).also { it.layout(0, 0, 300, 0) }
        val body = View(ctx).also { root.addView(it, LinearLayout.LayoutParams(200, 100)) }
        val footer = View(ctx).also { root.addView(it, LinearLayout.LayoutParams(200, 20)) }
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(body), false, spacing) { true })
        measureRow(root)
        check(root.measuredHeight == 100 + 5 + 18 + 4 + 20)
        check(root.getChildAt(0) === body && root.getChildAt(1) === label && root.getChildAt(2) === footer)
        check(label.visibility == View.INVISIBLE && body.id == View.NO_ID)
        layout.clear(); root.removeView(label); measureRow(root)
        check(root.measuredHeight == 120 && root.getChildAt(1) === footer)
    }
    case("unmeasured nested rows reserve the final height before pre-draw on both sides and RTL") {
        for (linear in listOf(false, true)) for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
            val root: ViewGroup = if (linear) LinearLayout(ctx) else RelativeLayout(ctx)
            root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            root.setPadding(7, 3, 13, 5)
            val body = RelativeLayout(ctx)
            root.addView(body, if (linear) LinearLayout.LayoutParams(200, 100) else RelativeLayout.LayoutParams(200, 100))
            val main = View(ctx).also { body.addView(it, RelativeLayout.LayoutParams(180, 80)) }
            val label = TextView(ctx).also { it.setPadding(4, 2, 4, 2) }
            val layout = MessageDetailsLayout()
            val right = self != rtl
            check(root.width == 0 && body.height == 0 && main.height == 0)
            check(layout.attach(label, root, root, listOf(main), self, spacing.copy(left = 4, right = 9)) { true })
            checkPlaceholder(root, label, body, right)
            measureRow(root)
            val first = root.measuredHeight
            check(first == 3 + 100 + 5 + 22 + 4 + 5) { "First height $first: linear=$linear rtl=$rtl self=$self" }
            root.layout(0, 0, 300, first); body.layout(40, 3, 240, 103); main.layout(12, 0, 192, 80)
            frame(root); check(label.visibility == View.INVISIBLE)
            draw(root); measureRow(root)
            check(label.visibility == View.VISIBLE && label.top == body.bottom + 5)
            check(if (right) label.right == body.left + main.right - 9 else label.left == body.left + main.left + 4)
            check(root.measuredHeight == first && label.bottom + 4 + root.paddingBottom == first)
            layout.clear(); root.removeView(label); measureRow(root)
            check(root.measuredHeight == 108 && body.id == View.NO_ID && main.id == View.NO_ID)
        }
    }
    case("rebind before first draw replaces the anchor, direction and reserved margins without stale callbacks") {
        for (linear in listOf(false, true)) for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
            val root: ViewGroup = if (linear) LinearLayout(ctx) else RelativeLayout(ctx)
            root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            val old = View(ctx).also { root.addView(it, ViewGroup.LayoutParams(200, 100)) }
            val next = View(ctx).also {
                root.addView(it, ViewGroup.LayoutParams(200, 140)); it.id = 77; it.visibility = View.GONE
            }
            val label = TextView(ctx).also { it.setPadding(4, 2, 4, 2) }
            val layout = MessageDetailsLayout()
            val right = self != rtl
            check(layout.attach(label, root, root, listOf(old), !self, spacing) { true })
            checkPlaceholder(root, label, old, !right)
            measureRow(root); check(root.measuredHeight == 131)
            val stale = root.viewTreeObserver.snapshot()
            old.visibility = View.GONE; next.visibility = View.VISIBLE
            check(layout.attach(label, root, root, listOf(next), self, defaultMargins()) { true })
            root.viewTreeObserver.dispatch(stale)
            checkPlaceholder(root, label, next, right)
            check(old.id == View.NO_ID && old.layoutListenerCount() == 0 && root.childCount == 3)
            measureRow(root); check(root.measuredHeight == 140 + 22)
            root.layout(0, 0, 300, root.measuredHeight); next.layout(40, 0, 240, 140)
            draw(root); measureRow(root)
            check(label.visibility == View.VISIBLE && label.top == 140 && label.bottom == root.measuredHeight)
            check(if (right) label.right == 234 else label.left == 46)
            layout.clear(); root.removeView(label); measureRow(root)
            check(root.measuredHeight == 140 && next.id == 77 && root.viewTreeObserver.count() == 0)
        }
    }
    case("unmeasured initial anchor follows actual child order and ignores hidden trailing content") {
        val root = RelativeLayout(ctx).also { it.layout(0, 0, 300, 0) }
        val first = View(ctx).also { root.addView(it, ViewGroup.LayoutParams(200, 100)) }
        val last = View(ctx).also { root.addView(it, ViewGroup.LayoutParams(200, 140)) }
        val hidden = View(ctx).also { root.addView(it); it.visibility = View.GONE }
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        // Deliberately reverse the reflection-derived candidate order.
        check(layout.attach(label, root, root, listOf(last, hidden, first), false, spacing) { true })
        check(params(label).rules[RelativeLayout.BELOW] == last.id && last.id != View.NO_ID)
        measureRow(root)
        check(root.measuredHeight == 140 + 5 + 18 + 4)
        layout.clear()
        check(listOf(first, last, hidden).all { it.id == View.NO_ID })
    }
    case("already laid out content uses lowest measured branch and rebind never accumulates reserved height") {
        val root = relative()
        val lower = view(root, 40, 50, 240, 200)
        val earlier = view(root, 40, 25, 240, 80)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        repeat(3) {
            check(layout.attach(label, root, root, listOf(lower, earlier), true, spacing) { true })
            check(params(label).rules[RelativeLayout.BELOW] == lower.id && lower.id != View.NO_ID)
            measureRow(root)
            check(root.measuredHeight == 200 + 5 + 18 + 4)
            check(root.childCount == 3 && root.paddingBottom == 0 && root.paddingTop == 0)
        }
        layout.clear(); root.removeView(label); measureRow(root)
        check(root.measuredHeight == 200 && lower.id == View.NO_ID && earlier.id == View.NO_ID)
    }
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
    case("time background shares the whole message edge across different inner content shapes") {
        // Synthetic holder shapes vary inner padding, not message identity or fixture text.
        val families = listOf("text", "image", "voice", "video", "emoji", "game", "music",
            "link", "file", "quote", "record", "location", "contact", "payment", "miniapp")
        for ((index, family) in families.withIndex()) for (self in listOf(false, true)) {
            val root = relative()
            val body = RelativeLayout(ctx).also { root.addView(it); it.layout(40, 30, 240, 180) }
            val inset = if (index == 0) 0 else 3 + index
            body.setPadding(inset, 0, inset, 0)
            val inner = view(body, inset, 0, 200 - inset, 150)
            val column = if (self) view(root, 240, 30, 292, 82) else view(root, 0, 30, 40, 82)
            column.setPadding(6, 6, 6, 6) // Avatar image padding must not enter edge geometry.
            val label = TextView(ctx); label.setPadding(12, 6, 12, 6)
            val layout = MessageDetailsLayout()
            check(layout.attach(label, root, root, listOf(inner), self, spacing.copy(left = 4, right = 6),
                horizontal = inner, column = column) { true })
            draw(root)
            val p = params(label)
            val backgroundEdge = if (self) label.right else label.left
            check(backgroundEdge == if (self) body.right - 6 else body.left + 4) { "$family background edge differs from the shared message column" }
            check(p.rules[RelativeLayout.BELOW] == body.id)
            layout.clear()
        }
    }
    case("red packet uses its bounded card click area instead of the row-wide reported main view") {
        val root = relative()
        val rowWideMain = RelativeLayout(ctx).also { root.addView(it); it.layout(0, 20, 300, 220) }
        val card = View(ctx).also { rowWideMain.addView(it); it.layout(30, 0, 230, 160) }
        val selected = MessageDetailsAnchorSelection.horizontalMain(rowWideMain, card, root, 8)
        check(selected === card) { "row-wide holder main must yield to the bounded red packet card" }

        val label = TextView(ctx)
        val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(rowWideMain, card), true, spacing,
            horizontal = selected) { true })
        draw(root)
        check(label.right == card.right - spacing.right) {
            "red packet time must follow the card edge, not the row edge: ${label.right}"
        }
        check(label.right < rowWideMain.right)
        layout.clear()
    }
    case("message-sized reported main remains preferred and broad click area is not substituted") {
        val root = relative()
        val main = view(root, 40, 30, 220, 170)
        val broadClickArea = view(root, 0, 20, 300, 180)
        check(MessageDetailsAnchorSelection.horizontalMain(main, broadClickArea, root, 8) === main)
        check(MessageDetailsAnchorSelection.horizontalMain(broadClickArea, broadClickArea, root, 8) == null)
    }
    case("shared column uses physical asymmetric margins under RTL and includes label padding") {
        for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
            val root = relative(); root.setPadding(7, 3, 13, 5)
            root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            val right = self != rtl
            val body = view(root, 60, 30, 230, 170)
            val column = if (right) view(root, 240, 25, 280, 77) else view(root, 10, 25, 50, 77)
            val noise = view(root, 7, 200, 287, 230)
            val label = TextView(ctx); label.setPadding(12, 6, 12, 6)
            val layout = MessageDetailsLayout()
            check(layout.attach(label, root, root, listOf(body, noise), self,
                spacing.copy(left = 4, right = 6), horizontal = body, column = column) { true })
            draw(root)
            check(label.measuredWidth == 104 && label.width == 104)
            check(if (right) label.right == 234 else label.left == 54)
            check(label.top == noise.bottom + 5 && params(label).rules[RelativeLayout.BELOW] == noise.id)
            layout.clear()
        }
    }
    case("main authority and unavailable column never adopt auxiliary field horizontal bounds") {
        val root = relative(); val body = view(root, 40, 40, 230, 180)
        val noise = view(root, 1, 200, 299, 240)
        val column = view(root, 240, 25, 292, 77)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        column.visibility = View.GONE
        check(layout.attach(label, root, root, listOf(body, noise), true, spacing,
            horizontal = body, column = column) { true }); draw(root)
        check(label.right == 222)
        column.visibility = View.VISIBLE; column.layout(240, 25, 240, 77); draw(root)
        check(label.right == 222) // A hidden-avatar zero-width slot safely uses main.
        column.layout(240, 25, 292, 77); draw(root); check(label.right == 232)
        body.layout(40, 40, 40, 40); draw(root)
        check(label.visibility == View.INVISIBLE) // Do not show a title/auxiliary fallback first.
        body.layout(40, 40, 230, 180); draw(root); check(label.visibility == View.VISIBLE)
        layout.clear()
    }
    case("intermediate ancestor movement recomputes column coordinates without a child relayout") {
        val root = relative()
        val row = RelativeLayout(ctx).also { root.addView(it); it.layout(5, 20, 295, 220) }
        val content = view(row, 40, 0, 220, 180)
        val maskWrapper = RelativeLayout(ctx).also { row.addView(it); it.layout(225, 0, 277, 52) }
        val column = view(maskWrapper, 0, 0, 52, 52)
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(content), true, spacing,
            horizontal = content, column = column) { true }); draw(root)
        check(label.right == 222)
        val listeners = maskWrapper.layoutListenerCount()
        check(listeners > 0)
        maskWrapper.layout(230, 0, 282, 52); draw(root)
        check(column.left == 0 && label.right == 227)
        layout.clear(); check(maskWrapper.layoutListenerCount() == 0 && row.layoutListenerCount() == 0)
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
    case("multi-branch BELOW dependencies reserve the complete first row for received and sent messages") {
        probeBottom(report = "--probe-bottom" in args)
    }
    case("multi-level BELOW chain wins over unrelated content before first measurement") {
        for (stale in listOf(false, true)) for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
            val root = RelativeLayout(ctx)
            root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            val body = View(ctx).also { it.id = 10 }
            val quote = View(ctx).also { it.id = 11 }
            val preview = View(ctx) // Only the label's anchor needs a temporary ID.
            root.addView(preview, RelativeLayout.LayoutParams(160, 30).apply { addRule(RelativeLayout.BELOW, quote.id) })
            root.addView(quote, RelativeLayout.LayoutParams(190, 40).apply { addRule(RelativeLayout.BELOW, body.id) })
            root.addView(body, RelativeLayout.LayoutParams(200, 100))
            if (stale) body.layout(40, 0, 240, 100)
            val unrelated = View(ctx).also { root.addView(it, RelativeLayout.LayoutParams(100, 24)) }
            val label = TextView(ctx)
            val layout = MessageDetailsLayout()
            check(layout.attach(label, root, root, listOf(body, quote, preview, unrelated), self,
                defaultMargins()) { true })
            checkPlaceholder(root, label, preview, self != rtl)
            measureRow(root)
            check(root.measuredHeight == 100 + 40 + 30 + 18) { "first=${root.measuredHeight}" }
            root.layout(0, 0, 300, 188)
            body.layout(40, 0, 240, 100); quote.layout(50, 100, 240, 140)
            preview.layout(70, 140, 230, 170); unrelated.layout(0, 0, 100, 24)
            draw(root); measureRow(root)
            check(root.measuredHeight == 188 && label.visibility == View.VISIBLE && label.top == 170)
            layout.clear(); root.removeView(label); measureRow(root)
            check(root.measuredHeight == 170 && body.id == 10 && quote.id == 11)
            check(preview.id == View.NO_ID && unrelated.id == View.NO_ID)
        }
    }
    case("fully measured bounds still win over conflicting BELOW geometry and cycles fall back") {
        val root = relative()
        val body = View(ctx).also {
            it.id = 20
            it.layout(40, 0, 240, 200)
            root.addView(it, RelativeLayout.LayoutParams(200, 200))
        }
        val preview = View(ctx).also {
            it.id = 21
            it.layout(40, 100, 240, 140)
            root.addView(it, RelativeLayout.LayoutParams(200, 40).apply { addRule(RelativeLayout.BELOW, body.id) })
        }
        val label = TextView(ctx)
        val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(body, preview), false, spacing) { true })
        checkPlaceholder(root, label, body, false)
        layout.clear()

        val cycleRoot = RelativeLayout(ctx).also { it.layout(0, 0, 300, 0) }
        val cycleBody = View(ctx).also {
            it.id = 30
            cycleRoot.addView(it, RelativeLayout.LayoutParams(200, 100).apply { addRule(RelativeLayout.BELOW, 31) })
        }
        val cyclePreview = View(ctx).also {
            it.id = 31
            cycleRoot.addView(it, RelativeLayout.LayoutParams(180, 40).apply { addRule(RelativeLayout.BELOW, cycleBody.id) })
        }
        val cycleLabel = TextView(ctx)
        val cycleLayout = MessageDetailsLayout()
        check(cycleLayout.attach(cycleLabel, cycleRoot, cycleRoot, listOf(cycleBody, cyclePreview), true,
            defaultMargins()) { true })
        checkPlaceholder(cycleRoot, cycleLabel, cyclePreview, true)
        cycleLayout.clear()
        // Do not ask the fixture to measure an invalid host cycle. A tail extending
        // through a measured node in that cycle must not displace the measured bottom.
        cycleBody.layout(0, 0, 200, 100)
        val tail = View(ctx).also {
            cycleRoot.addView(it, RelativeLayout.LayoutParams(180, 30).apply { addRule(RelativeLayout.BELOW, cycleBody.id) })
        }
        check(cycleLayout.attach(cycleLabel, cycleRoot, cycleRoot, listOf(cycleBody, cyclePreview, tail), false,
            defaultMargins()) { true })
        checkPlaceholder(cycleRoot, cycleLabel, cycleBody, false)
        cycleLayout.clear()
    }
    case("ambiguous, hidden and unrelated dependencies do not displace a measured bottom") {
        for (scenario in listOf("missing", "duplicate", "hidden", "unrelated", "self")) {
            val root = relative()
            val body = view(root, 40, 0, 240, 100).also { it.id = 10 }
            val sibling = View(ctx).also { it.id = if (scenario == "duplicate") 10 else 11; root.addView(it) }
            val pending = View(ctx).also { it.id = 12 }
            val target = when (scenario) {
                "missing" -> 777
                "unrelated" -> sibling.id
                "self" -> pending.id
                else -> body.id
            }
            root.addView(pending, RelativeLayout.LayoutParams(200, 40).apply { addRule(RelativeLayout.BELOW, target) })
            if (scenario == "hidden") pending.visibility = View.GONE
            val label = TextView(ctx); val layout = MessageDetailsLayout()
            check(layout.attach(label, root, root, listOf(body, sibling, pending), false, spacing) { true })
            checkPlaceholder(root, label, body, false)
            layout.clear()
        }
    }
    case("IME resize restores bottom only when the list was already following bottom") {
        val list = RecyclerView(ctx).also { it.layout(0, 0, 300, 500); it.setScrollRange(100); it.scrollBy(0, 100) }
        val root = RelativeLayout(ctx).also { list.addView(it, ViewGroup.LayoutParams(300, 300)) }
        val body = View(ctx).also { root.addView(it, RelativeLayout.LayoutParams(200, 100)) }
        val label = TextView(ctx)
        list.setRootWindowInsets(android.view.WindowInsets(false))
        val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(body), false, defaultMargins()) { true })
        list.getViewTreeObserver().dispatchGlobal()
        list.setScrollRange(300); list.setScrollYForTest(100)
        list.setRootWindowInsets(android.view.WindowInsets(true))
        list.getViewTreeObserver().dispatchGlobal()
        check(list.getScrollY() == 300) { "IME open did not restore bottom: ${list.getScrollY()}" }
        list.scrollBy(0, -100)
        check(list.getScrollY() == 200)
        list.setScrollRange(400); list.setRootWindowInsets(android.view.WindowInsets(false))
        list.getViewTreeObserver().dispatchGlobal()
        check(list.getScrollY() == 200) { "IME close moved a scrolled-up list: ${list.getScrollY()}" }
        layout.clear()
    }
    case("IME resize scroll callback preserves bottom snapshot and detach releases listeners") {
        val list = RecyclerView(ctx).also { it.layout(0, 0, 300, 500); it.setScrollRange(100); it.scrollBy(0, 100) }
        val root = RelativeLayout(ctx).also { list.addView(it, ViewGroup.LayoutParams(300, 300)) }
        val body = View(ctx).also { root.addView(it, RelativeLayout.LayoutParams(200, 100)) }
        val label = TextView(ctx); val layout = MessageDetailsLayout()
        list.setRootWindowInsets(android.view.WindowInsets(false))
        check(layout.attach(label, root, root, listOf(body), false, defaultMargins()) { true })
        check(list.viewTreeObserver.globalCount() == 1 && list.viewTreeObserver.scrollCount() == 1)
        list.layout(0, 0, 300, 400)
        list.setScrollRange(300); list.viewTreeObserver.dispatchScroll()
        list.setRootWindowInsets(android.view.WindowInsets(true)); list.viewTreeObserver.dispatchGlobal()
        check(list.getScrollY() == 300) { "resize scroll callback cleared bottom snapshot: ${list.getScrollY()}" }
        list.detach()
        check(list.viewTreeObserver.globalCount() == 0 && list.viewTreeObserver.scrollCount() == 0)
        list.attach()
        layout.clear()
    }
    println("Message bottom/click production helper cases: $cases")
}

/** Always assert the initial and final geometry; the flag only enables diagnostic output. */
private fun probeBottom(report: Boolean) {
    for (staleBody in listOf(true, false)) for (rtl in listOf(false, true)) for (self in listOf(false, true)) {
        val root = RelativeLayout(ctx)
        root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val body = View(ctx).also { it.id = 10 }
        val preview = View(ctx).also { it.id = 11 }
        // The same fixed 100 + 40 px content in both cases. No asynchronous growth.
        val belowBody = RelativeLayout.LayoutParams(160, 40).apply { addRule(RelativeLayout.BELOW, body.id) }
        if (!staleBody) root.addView(preview, belowBody) // Child order is not dependency order.
        root.addView(body, RelativeLayout.LayoutParams(200, 100))
        if (staleBody) {
            body.layout(40, 0, 240, 100) // Reused body has bounds; newly added preview has none.
            root.addView(preview, belowBody)
        }
        val label = TextView(ctx).also { it.setPadding(4, 2, 4, 2) }
        val layout = MessageDetailsLayout()
        check(layout.attach(label, root, root, listOf(body, preview), self, defaultMargins()) { true })
        val initialAnchor = params(label).rules[RelativeLayout.BELOW]
        measureRow(root)
        val first = root.measuredHeight
        check(label.visibility == View.INVISIBLE)
        root.layout(0, 0, 300, first)
        body.layout(40, 0, 240, 100); preview.layout(60, 100, 220, 140)
        draw(root); measureRow(root)
        val finalHeight = root.measuredHeight
        val scenario = if (staleBody) "stale_body" else "all_zero_reverse_dependency"
        val direction = if (self) "sent" else "received"
        if (report) {
            println("BOTTOM_PROBE scenario=$scenario direction=$direction rtl=$rtl first=$first final=$finalHeight " +
                "changed=${first != finalHeight} delta=${finalHeight - first}")
        }
        check(first == 162 && first == finalHeight && initialAnchor == preview.id) {
            "BELOW first pass: scenario=$scenario self=$self rtl=$rtl first=$first final=$finalHeight anchor=$initialAnchor"
        }
        check(label.visibility == View.VISIBLE && label.top == preview.bottom && label.bottom == finalHeight)
        check(if (self != rtl) label.right == body.right - 6 else label.left == body.left + 6)
        layout.clear()
    }
}
