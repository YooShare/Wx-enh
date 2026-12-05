package dev.yoo.hooks.items.script

import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.core.TestMessage
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.CopyOnWriteArrayList

fun main() {
    check(ScriptMessageHook.install(FeatureContext()))
    val changes = WeChatApis.message().changes()
    changes.emit(1)
    check(ScriptMessageBean.constructed.get() == 0) { "Idle plugins allocated message beans" }
    val ids = CopyOnWriteArrayList<Long>()
    val started = CountDownLatch(1)
    val release = CountDownLatch(1)
    val done = CountDownLatch(129)
    val caller = Thread.currentThread()
    ScriptPluginRuntime.enabled = true
    ScriptPluginRuntime.consumer = { message ->
        check(Thread.currentThread() !== caller) { "Script callback ran on producer thread" }
        if (message.getMsgId() == 1L) {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        ids.add(message.getMsgId())
        done.countDown()
    }
    changes.emit(1)
    check(started.await(5, TimeUnit.SECONDS))
    for (id in 2L..400L) changes.emit(id)
    val field = ScriptMessageHook::class.java.getDeclaredField("dispatchExecutor").apply { isAccessible = true }
    val executor = field.get(null) as ThreadPoolExecutor
    check(executor.queue.size == 128) { "Message backlog not bounded" }
    check(HLog.errors.count { it.contains("消息分发队列已满") } == 1)
    release.countDown()
    check(done.await(5, TimeUnit.SECONDS))
    check(ids.toList() == (1L..129L).toList()) { "Accepted messages lost FIFO order" }

    val blocked = CountDownLatch(1)
    val unblock = CountDownLatch(1)
    val finished = CountDownLatch(1)
    ScriptPluginRuntime.consumer = {
        blocked.countDown()
        check(unblock.await(5, TimeUnit.SECONDS))
        finished.countDown()
    }
    changes.emit(1_000)
    check(blocked.await(5, TimeUnit.SECONDS))
    for (id in 1_001L..1_100L) changes.emit(id)
    ScriptPluginRuntime.enabled = false
    ScriptMessageHook.clearPendingMessages()
    check(executor.queue.isEmpty()) { "Disabling consumers retained queued events" }
    unblock.countDown()
    check(finished.await(5, TimeUnit.SECONDS))

    ScriptPluginRuntime.images = true
    changes.emit(2_000, "image")
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
    while (ScriptPluginRuntime.mediaCalls.get() == 0 && System.nanoTime() < deadline) Thread.yield()
    check(ScriptPluginRuntime.mediaCalls.get() == 1) { "Media-only plugin was skipped" }
    check(executor.queue.isEmpty())

    // A self-sent visible group @ with an omitted source marker is delayed once,
    // after dedup, so the existing worker reads the settled row before the only callback.
    android.os.Handler.postedDelays.clear()
    val delayedCallbacks = CopyOnWriteArrayList<Long>()
    val delayedDone = CountDownLatch(3)
    ScriptPluginRuntime.images = false
    ScriptPluginRuntime.enabled = true
    ScriptPluginRuntime.consumer = { message -> delayedCallbacks.add(message.getMsgId()); delayedDone.countDown() }
    val omitted = "<msgsource><membercount>2</membercount></msgsource>"
    val outgoing = TestMessage(3_000L, outgoing = true, talker = "synthetic@chatroom",
        content = "/gpt @member\u2005", source = omitted)
    changes.emit(outgoing)
    check(delayedCallbacks.isEmpty()) { "Outgoing mention callback ran before the settle window" }
    check(android.os.Handler.pending.size == 1 && android.os.Handler.postedDelays.toList() == listOf(1_500L)) {
        "Only one bounded 1500ms settle task should be posted"
    }
    changes.emit(outgoing) // Same stable ID remains deduplicated while pending.
    check(android.os.Handler.pending.size == 1) { "Duplicate update scheduled a second callback" }
    android.os.Handler.drain()
    val incoming = TestMessage(3_001L, outgoing = false, talker = "synthetic@chatroom",
        content = "@incoming", source = omitted)
    changes.emit(incoming)
    val explicitEmpty = TestMessage(3_002L, outgoing = true, talker = "synthetic@chatroom",
        content = "@explicit", source = "<msgsource><atuserlist/></msgsource>")
    changes.emit(explicitEmpty)
    check(delayedDone.await(5, TimeUnit.SECONDS)) { "Deferred message and non-deferred controls did not dispatch: callbacks=$delayedCallbacks errors=${HLog.errors} queue=${executor.queue.size} delayed=${android.os.Handler.pending.size}" }
    check(delayedCallbacks.toList() == listOf(3_000L, 3_001L, 3_002L)) {
        "Exactly one deferred outgoing callback and unchanged incoming/explicit-empty callbacks expected"
    }
    val clearPending = TestMessage(3_003L, outgoing = true, talker = "synthetic@chatroom",
        content = "@test\u2005", source = omitted)
    changes.emit(clearPending)
    check(android.os.Handler.pending.size == 1) { "Expected one deferred callback before consumer shutdown" }
    ScriptPluginRuntime.enabled = false
    ScriptMessageHook.clearPendingMessages()
    android.os.Handler.drain()
    check(delayedCallbacks.size == 3 && android.os.Handler.pending.isEmpty()) {
        "Unloading last consumer must cancel the delayed callback"
    }
    // The synthetic timer does not prove wall-clock timing. Its acceptance/failure,
    // capacity and explicit run-after-cancel paths do exercise actual Hook branches.
    fun barrier() { executor.submit(Runnable {}).get(5, TimeUnit.SECONDS) }
    fun mention(id: Long) = TestMessage(id, outgoing = true, talker = "synthetic@chatroom",
        content = "/gpt @test$id\u2005", source = omitted)
    ScriptPluginRuntime.enabled = true
    ScriptPluginRuntime.consumer = { message ->
        check(Thread.currentThread().name == "YooScriptMessage") { "Timer executed callback outside message worker" }
        delayedCallbacks.add(message.getMsgId())
    }
    changes.emit(mention(3_004L))
    val alreadyDequeuedTimer = android.os.Handler.pending.removeAt(0)
    ScriptPluginRuntime.enabled = false
    ScriptMessageHook.clearPendingMessages()
    ScriptPluginRuntime.enabled = true
    alreadyDequeuedTimer.run()
    barrier()
    check(delayedCallbacks.size == 3) { "Dequeued old timer survived generation clear/re-enable" }

    android.os.Handler.reject = true
    try { changes.emit(mention(3_005L)) } finally { android.os.Handler.reject = false }
    barrier()
    check(android.os.Handler.pending.isEmpty() && delayedCallbacks.last() == 3_005L) {
        "Rejected timer must fall back once to original worker path"
    }
    android.os.Handler.throwOnPost = true
    try { changes.emit(mention(3_006L)) } finally { android.os.Handler.throwOnPost = false }
    barrier()
    check(android.os.Handler.pending.isEmpty() && delayedCallbacks.last() == 3_006L) {
        "Throwing timer must release pending slot and fall back once"
    }
    check(delayedCallbacks.size == 5)
    val pendingField = ScriptMessageHook::class.java.getDeclaredField("pendingMentionDispatches").apply { isAccessible = true }
    val pendingMap = pendingField.get(null) as Map<*, *>
    check(pendingMap.isEmpty()) { "Failed timer retained a pending slot" }
    repeat(130) { changes.emit(mention(4_000L + it)) }
    barrier()
    check(android.os.Handler.pending.size == 128 && pendingMap.size == 128) { "Deferred source queue exceeded 128 slots" }
    check(delayedCallbacks.size == 7 && delayedCallbacks.takeLast(2) == listOf(4_128L, 4_129L)) {
        "Only timer-overflow messages should take immediate bounded worker path"
    }
    ScriptPluginRuntime.enabled = false
    ScriptMessageHook.clearPendingMessages()
    android.os.Handler.drain()
    barrier()
    check(pendingMap.isEmpty() && android.os.Handler.pending.isEmpty() && delayedCallbacks.size == 7) {
        "Cancellation failed to clear saturated pending queue"
    }
    println("PASS: message FIFO/128 backlog and media baseline; outgoing settle target=1500ms, serial dedup, incoming/explicit-empty immediate, worker-only callbacks, delayed capacity128, timer reject/throw fallback, unload/dequeued-generation cancellation (synthetic scheduling, not timing guarantee)")
}
