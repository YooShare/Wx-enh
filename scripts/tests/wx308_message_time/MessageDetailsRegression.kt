package dev.yoo.hooks.items.yooextra

import java.time.Instant
import java.time.ZoneId
import dev.yoo.preferences.YooStorage
import android.content.Context
import android.view.View

private var cases = 0
private fun case(name: String, action: () -> Unit) {
    action(); cases++; println("PASS: $name")
}

fun main() {
    case("full and payload nested item callbacks mount once and prefer the current adapter item") {
        val stack = MessageDetailsBindStack<Any, Any, Any>()
        val root = Any(); val current = Any(); val wrapper = Any(); val holder = Any()
        stack.push(MessageDetailsBindStack.State(holder, root, current))
        check(stack.contains(root))
        stack.push(MessageDetailsBindStack.State(holder, root, wrapper))
        check(stack.finish() == null)
        check(stack.finish()?.message === current)
        check(stack.finish() == null && !stack.contains(root))
    }
    case("standalone item and missing outer message propagate only to their own row") {
        val stack = MessageDetailsBindStack<Any, Any, Any>()
        val root = Any(); val other = Any(); val message = Any()
        stack.push(MessageDetailsBindStack.State(null, root))
        stack.push(MessageDetailsBindStack.State(null, other, Any()))
        check(stack.finish()?.root === other)
        stack.push(MessageDetailsBindStack.State(null, root, message))
        check(stack.finish() == null)
        check(stack.finish()?.message === message)
        stack.push(MessageDetailsBindStack.State(null, root))
        check(stack.finish()?.message == null)
    }
    case("authoritative missing adapter message never adopts a stale nested wrapper") {
        val stack = MessageDetailsBindStack<Any, Any, Any>()
        val root = Any()
        stack.push(MessageDetailsBindStack.State(null, root, authoritative = true))
        stack.push(MessageDetailsBindStack.State(null, root, Any()))
        check(stack.finish() == null)
        val result = stack.finish() ?: error("missing outer frame")
        check(result.message == null && result.authoritative)
    }
    case("recycled and missing-message rows cannot retain prior data or revive an old retry token") {
        val rows = MessageDetailsRows<Any, Any, Any>()
        val root = Any(); val holder = Any(); val first = Any(); val next = Any()
        val old = rows.begin(root); rows.remember(root, holder, first)
        check(rows.get(root)?.message === first)
        val fresh = rows.begin(root)
        check(rows.get(root) == null && !rows.isCurrent(root, old))
        check(rows.isCurrent(root, fresh))
        rows.remember(root, holder, next)
        check(rows.get(root)?.message === next && rows.get(root)?.token === fresh)
        check(rows.roots() == listOf(root))
    }
    case("disabled row snapshot survives for re-enable, shutdown clears all state and rejects late work") {
        val rows = MessageDetailsRows<Any, Any, Any>()
        val root = Any(); val holder = Any(); val message = Any()
        val token = rows.begin(root); rows.remember(root, holder, message)
        val disabled = rows.get(root)
        check(disabled?.holder === holder && disabled.message === message)
        rows.close()
        check(rows.get(root) == null && rows.roots().isEmpty() && !rows.isCurrent(root, token))
        rows.remember(root, holder, message); val late = rows.begin(root)
        check(rows.get(root) == null && !rows.isCurrent(root, late))
        val stack = MessageDetailsBindStack<Any, Any, Any>()
        stack.push(MessageDetailsBindStack.State(holder, root, message)); stack.clear()
        check(stack.finish() == null)
    }
    case("detach cleanup restores row state and cancels a captured repair before cached reattachment") {
        val queue = MessageDetailsAttachQueue()
        val root = View()
        var restored = 0; var repaired = 0
        queue.observe(root, onDetach = { restored++ }) { repaired++ }
        root.attached()
        val prior = root.viewTreeObserver
        val captured = prior.snapshot()
        root.detached()
        prior.dispatch(captured)
        check(restored == 1 && repaired == 0)
        root.attached(); root.viewTreeObserver.dispatch()
        check(repaired == 1)
        val detachedSnapshot = root.attachmentSnapshot()
        queue.clear()
        detachedSnapshot.forEach { it.onViewDetachedFromWindow(root) }
        check(restored == 1 && root.attachListenerCount == 0)
    }
    case("template accepts both upstream token syntaxes and preserves unknown tokens, dollars and literal text") {
        val source = "\${time} | \$type | \${direction} | \${unknown} | \$msgId"
        check(MessageDetailsTemplate.tokens(source) == setOf("time", "type", "direction", "unknown", "msgId"))
        val values = mapOf("time" to "12:34:56", "type" to "文件", "direction" to "发出", "msgId" to "\$7\\8")
        check(MessageDetailsTemplate.replace(source, values::get) == "12:34:56 | 文件 | 发出 | \${unknown} | \$7\\8")
        check(MessageDetailsTemplate.replace("纯文字", values::get) == "纯文字")
    }
    case("custom time, invalid pattern fallback and missing timestamp never invent the current time") {
        val time = Instant.parse("2026-12-07T04:05:06Z").toEpochMilli()
        val zone = ZoneId.of("Asia/Shanghai")
        check(MessageDetailsTemplate.time(time, MessageDetailsTemplate.formatter("yyyy-MM-dd HH:mm:ss"), zone) == "2026-12-07 12:05:06")
        check(MessageDetailsTemplate.time(time, MessageDetailsTemplate.formatter("'"), zone) == "12:05:06")
        check(MessageDetailsTemplate.time(0L, MessageDetailsTemplate.formatter("HH:mm:ss"), zone).isEmpty())
        check(MessageDetailsTemplate.relative(0L, time, zone).isEmpty())
        check(MessageDetailsTemplate.relative(time - 60_000L, time, zone) == "1分钟前")
        check(MessageDetailsTemplate.relative(time - 86_400_000L, time, zone) == "昨天")
        check(MessageDetailsTemplate.relative(time - 172_800_000L, time, zone) == "2天前")
    }
    case("message-only preference migration preserves current choices and unrelated dormant extension keys") {
        YooStorage.reset()
        val legacy = YooStorage.preferences(Context(), "Yoo_wekit_port_config")
        val current = YooStorage.preferences(Context(), YooExtraSettings.PREFS_NAME)
        val dormantGroupHistoryKey = "group_member_history_enable"
        legacy.edit().putBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS, true)
            .putString(YooExtraSettings.KEY_MESSAGE_DETAILS_TIME_FORMAT, "yyyy-MM-dd")
            .putBoolean(dormantGroupHistoryKey, true).apply()
        current.edit().putString(YooExtraSettings.KEY_MESSAGE_DETAILS_TIME_FORMAT, "HH:mm:ss").apply()
        YooExtraSettings.migrateMessageDetailsPreferences(Context())
        check(current.getBoolean(YooExtraSettings.KEY_MESSAGE_DETAILS, false))
        check(current.getString(YooExtraSettings.KEY_MESSAGE_DETAILS_TIME_FORMAT, "") == "HH:mm:ss")
        check(!current.contains(dormantGroupHistoryKey))
        check(legacy.getBoolean(dormantGroupHistoryKey, false))
    }
    println("Message details production state/template/migration cases: $cases")
}
