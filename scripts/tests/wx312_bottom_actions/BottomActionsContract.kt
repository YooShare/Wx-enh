package dev.yoo.ui

/** Executes production policies only. No Android/Compose stand-ins or reimplemented geometry. */
object BottomActionsContract {
    private var groups = 0
    private var assertions = 0

    private fun expect(condition: Boolean, message: String) {
        assertions++
        check(condition) { message }
    }

    private fun case(name: String, test: () -> Unit) {
        test()
        groups++
        println("PASS $name")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        case("a single existing action never receives added navigation") {
            var calls = 0
            val importAction = PageAction("导入插件", { calls++ }, emphasized = true)
            val actions = PageActionPolicy.arrange(importAction)
            expect(actions.size == 1 && actions.single() === importAction, "Added an action to a single-button page")
            expect(actions.single().onClick === importAction.onClick, "Original callback replaced")
            expect(calls == 0, "Arranging invoked the callback")
            actions.single().onClick()
            expect(calls == 1, "Import callback not dispatched exactly once")
        }
        case("selection and save retain their original two-button order and callbacks") {
            val calls = IntArray(2)
            val save = PageAction("保存选择", { calls[1]++ }, emphasized = true)
            val select = PageAction("全选", { calls[0]++ })
            val actions = PageActionPolicy.arrange(save, middle = select)
            expect(actions == listOf(select, save), "Selection/save order or visible set changed")
            expect(actions[0].onClick === select.onClick && actions[1].onClick === save.onClick, "Callbacks changed")
            expect(calls.contentEquals(intArrayOf(0, 0)), "Arranging invoked a callback")
            actions[0].onClick()
            expect(calls.contentEquals(intArrayOf(1, 0)), "Selection saved or navigated")
            actions[1].onClick()
            expect(calls.contentEquals(intArrayOf(1, 1)), "Save invoked the selection callback")
        }
        case("input-hint reset cancel and save keep their three original callbacks") {
            val calls = IntArray(3)
            val save = PageAction("保存", { calls[2]++ }, emphasized = true)
            val reset = PageAction("重置", { calls[0]++ })
            val cancel = PageAction("取消", { calls[1]++ })
            val actions = PageActionPolicy.arrange(save, reset, cancel)
            expect(actions == listOf(reset, cancel, save), "Input-hint controls changed")
            actions.forEachIndexed { index, action ->
                expect(action.onClick === listOf(reset, cancel, save)[index].onClick, "Input-hint callback replaced")
                action.onClick()
                expect(calls.indices.all { calls[it] == if (it <= index) 1 else 0 }, "Input-hint callbacks crossed")
            }
        }
        case("task editor retains one to three original actions under every optional combination") {
            for (mask in 0..3) {
                val calls = IntArray(3)
                val save = PageAction("保存带长标签的任务", { calls[2]++ })
                val execute = if (mask and 1 != 0) PageAction("立即执行", { calls[0]++ }) else null
                val delete = if (mask and 2 != 0) PageAction("删除任务", { calls[1]++ }) else null
                val expected = listOfNotNull(execute, delete, save)
                val actions = PageActionPolicy.arrange(save, execute, delete)
                expect(actions == expected, "Task action order or count changed for mask $mask")
                actions.forEachIndexed { index, action ->
                    expect(action === expected[index], "Task action replaced")
                    action.onClick()
                }
                expect(calls.contentEquals(intArrayOf(if (execute != null) 1 else 0,
                    if (delete != null) 1 else 0, 1)), "Task callbacks crossed")
            }
        }
        case("former floating return filtering remains unchanged in every slot") {
            for (slot in 0..2) {
                var hiddenCalls = 0
                val hidden = PageAction("返回", { hiddenCalls++ })
                val items = MutableList(3) { PageAction("动作$it", {}) }
                items[slot] = hidden
                val actions = PageActionPolicy.arrange(items[2], items[0], items[1])
                expect(actions == items.filterIndexed { index, _ -> index != slot }, "A previously hidden return became visible")
                actions.forEach { it.onClick() }
                expect(hiddenCalls == 0, "Filtered return callback was invoked")
            }
            // Already-horizontal BottomActionBar keeps its separate baseline renderer and return.
            expect(PageActionPolicy.arrange(PageAction("返回", {})).isEmpty(), "Former floating primary-return policy changed")
        }
        case("existing cancel and close controls remain visible in every slot") {
            for (label in listOf("取消", "关闭")) {
                for (slot in 0..2) {
                    var calls = 0
                    val original = PageAction(label, { calls++ })
                    val items = MutableList(3) { PageAction("动作$it", {}) }
                    items[slot] = original
                    val actions = PageActionPolicy.arrange(items[2], items[0], items[1])
                    expect(actions.size == 3 && actions[slot] === original, "Existing $label was dropped/duplicated in slot $slot")
                    actions[slot].onClick()
                    expect(calls == 1, "Original $label callback replaced")
                }
            }
        }
        case("disabled save does not disable existing selection or add an action") {
            var selections = 0
            val save = PageAction("正在保存…", { error("disabled save must not be dispatched") }, enabled = false, emphasized = true)
            val select = PageAction("全选", { selections++ })
            val actions = PageActionPolicy.arrange(save, middle = select)
            expect(actions.map { it.enabled } == listOf(true, false), "Disabled state or visible set changed")
            expect(actions.last() === save && actions.last().emphasized, "Save identity/emphasis lost")
            // Models the enabled contract; production surface gating is separately checked at source.
            actions.filter { it.enabled }.forEach { it.onClick() }
            expect(selections == 1, "Enabled selection callback changed")
        }
        case("all enabled and emphasis flags survive original action layouts") {
            for (mask in 0..63) {
                val items = (0..2).map { index ->
                    PageAction("动作$index", {}, enabled = mask and (1 shl index) != 0,
                        emphasized = mask and (1 shl (index + 3)) != 0)
                }
                val actions = PageActionPolicy.arrange(items[2], items[0], items[1])
                expect(actions.size == items.size && actions.indices.all { actions[it] === items[it] }, "Flags/instances changed for mask $mask")
            }
        }
        case("empty or missing optional controls never synthesize footer actions") {
            val save = PageAction("保存", {})
            expect(PageActionPolicy.arrange(save).single() === save, "Navigation was invented")
            expect(PageActionPolicy.arrange(PageAction("", {}), PageAction("  ", {})).isEmpty(), "Empty footer received actions")
            val actions = PageActionPolicy.arrange(save, PageAction("  ", {}), PageAction("", {}))
            expect(actions.single() === save, "Blank optional controls changed the visible set")
        }
        case("recomposition does not invoke replace or expand callbacks") {
            var calls = 0
            val save = PageAction("保存", { calls++ })
            repeat(500) {
                val actions = PageActionPolicy.arrange(save)
                expect(actions.size == 1 && actions.single() === save, "Callback identity or visible set drifted")
            }
            expect(calls == 0, "Composition invoked callbacks")
        }
        case("measured footer height is reserved without a floating lift") {
            for (footer in listOf(0, 48, 68, 96, 144, 220)) {
                val result = PageViewportPolicy.measure(800, 80, 0, footer, true, 0, 72)
                expect(result.contentBottom == footer, "Measured height $footer replaced by a fixed reservation")
                expect(result.actionLift == 0, "Footer is lifted")
                expect(result.contentHeight == 720 - footer, "Incorrect content viewport")
                expect(result.header + result.contentBottom + result.contentHeight == 800, "Height lost/duplicated")
            }
        }
        case("long labels growing and shrinking update real content height") {
            val short = PageViewportPolicy.measure(820, 88, 0, 68, true, 0, 72)
            val wrapped = PageViewportPolicy.measure(820, 88, 0, 174, true, 0, 72)
            val shortAgain = PageViewportPolicy.measure(820, 88, 0, 68, true, 0, 72)
            expect(short.contentHeight - wrapped.contentHeight == 106, "Wrapped labels do not reserve their measured growth")
            expect(shortAgain == short, "Shrinking footer leaves stale reservation")
        }
        case("IME and rotation recompute from the reduced measured viewport") {
            for (page in listOf(0, 1, 48, 96, 160, 240, 360, 640, 900)) {
                for (header in listOf(0, 64, 120)) {
                    for (footer in listOf(0, 68, 96, 180, 520)) {
                        val result = PageViewportPolicy.measure(page, header, 0, footer, true, 0, 72)
                        expect(result.actionLift == 0 && result.contentHeight >= 0, "Negative viewport or lifted footer")
                        expect(result.contentBottom == footer.coerceIn(0, result.actionLimit), "Measured footer limit disagrees with actual reservation")
                        expect(result.header + result.contentBottom + result.contentHeight == page, "IME/rotation viewport overlaps")
                    }
                }
            }
        }
        case("removed or empty footer does not retain stale height") {
            val noSlot = PageViewportPolicy.measure(800, 80, 0, 220, false, 0, 72)
            val empty = PageViewportPolicy.measure(800, 80, 0, 0, true, 0, 72)
            expect(noSlot.contentBottom == 0 && empty.contentBottom == 0, "Stale action reservation")
            expect(noSlot.contentHeight == 720 && empty.contentHeight == 720, "Empty footer consumes content")
        }
        case("extremely small windows clamp every measured dimension") {
            for (height in listOf(-1, 0, 1, 10, 80)) {
                val result = PageViewportPolicy.measure(height, 1000, 0, 1000, true, 0, 72)
                expect(result.header >= 0 && result.contentBottom >= 0 && result.contentHeight >= 0, "Negative geometry")
                expect(result.header + result.contentBottom + result.contentHeight == height.coerceAtLeast(0), "Geometry exceeds window")
            }
        }
        println("WX312 production bottom-action policies PASS: groups=$groups; assertions=$assertions; Android/Compose rendering=not executed")
        check(groups == 15) { "Unexpected contract group count: $groups" }
    }
}
