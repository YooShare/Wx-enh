package dev.yoo.hooks.items.script

import android.content.Context
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private var assertions = 0
private val cases = ArrayList<String>()
private fun verify(value: Boolean, message: String) {
    assertions++
    check(value) { message }
}
private fun test(name: String, body: () -> Unit) {
    body(); cases += name; println("PASS $name")
}

private class Ui : Executor {
    private val owner = Thread.currentThread()
    private val queue = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
    override fun execute(command: Runnable) {
        if (Thread.currentThread() === owner) command.run() else queue += command
    }
    fun drain() { while (true) (queue.poll() ?: break).run() }
    val size get() = queue.size
}

private class Lane : AutoCloseable {
    val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "fixture-toggle-worker") }
    fun barrier() { executor.submit {}.get(5, TimeUnit.SECONDS) }
    override fun close() { executor.shutdownNow(); check(executor.awaitTermination(5, TimeUnit.SECONDS)) }
}

private class Gate {
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    fun awaitEntered() = verify(entered.await(5, TimeUnit.SECONDS), "worker never reached gate")
    fun block() { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) { "gate timeout" } }
    fun open() { release.countDown() }
}

private class View : ScriptPluginToggleController.Listener {
    val states = ArrayList<ScriptPluginToggleController.State>()
    val errors = ArrayList<String>()
    private val owner = Thread.currentThread()
    val state get() = states.last()
    override fun onState(state: ScriptPluginToggleController.State) {
        verify(Thread.currentThread() === owner, "state delivered off UI")
        states += state
    }
    override fun onFailure(message: String, error: Throwable) {
        verify(Thread.currentThread() === owner, "failure delivered off UI")
        errors += "$message:${error.message}"
    }
}

private class Backend : ScriptPluginToggleController.Backend {
    private val uiThread = Thread.currentThread()
    private val values = linkedMapOf("A" to false, "B" to false)
    var global = false
    val events = CopyOnWriteArrayList<String>()
    val actions = CopyOnWriteArrayList<String>()
    val callbacks = CopyOnWriteArrayList<() -> Unit>()
    val maxActive = AtomicInteger()
    private val active = AtomicInteger()
    var subscribeGate: Gate? = null
    var loadGate: Gate? = null
    var actionGate: Gate? = null
    var subscribeFailure = false
    var loadFailure = false
    var readFailure = false
    var failureId: String? = "none"
    var throwId: String? = "none"
    var failGlobal = false
    var disableAOnGlobalFailure = false
    var notifyDuringLoad = 0
    var notifyDuringAction = 0
    var activeSubscriptions = AtomicInteger()
    var unsubscribeCount = AtomicInteger()
    private fun record(event: String) {
        verify(Thread.currentThread() !== uiThread, "blocking work on UI: $event")
        events += event
    }
    override fun subscribe(listener: () -> Unit): ScriptPluginToggleController.Subscription {
        record("subscribe"); subscribeGate?.block()
        check(!subscribeFailure) { "subscribe failure" }
        callbacks += listener; activeSubscriptions.incrementAndGet()
        return ScriptPluginToggleController.Subscription {
            if (callbacks.remove(listener)) {
                activeSubscriptions.decrementAndGet(); unsubscribeCount.incrementAndGet()
            }
        }
    }
    override fun loadSnapshot(): ScriptPluginToggleController.Snapshot {
        record("snapshot"); loadGate?.block()
        repeat(notifyDuringLoad) { notifyChange() }; notifyDuringLoad = 0
        check(!loadFailure) { "snapshot failure" }
        return ScriptPluginToggleController.Snapshot(
            globalEnabled = global, pluginEnabled = values.toMap(), settingsPluginIds = setOf("A"),
            pluginRootPath = "synthetic-root"
        )
    }
    override fun readEnabled(pluginId: String?): Boolean {
        record("read:${pluginId ?: "global"}")
        check(!readFailure) { "preference failure" }
        return if (pluginId == null) global else values[pluginId] == true
    }
    override fun setGlobalEnabled(enabled: Boolean): Result<Unit> = apply(null, enabled)
    override fun setPluginEnabled(pluginId: String, enabled: Boolean): Result<Unit> = apply(pluginId, enabled)
    private fun apply(pluginId: String?, enabled: Boolean): Result<Unit> {
        val id = pluginId ?: "global"
        record("begin:$id:$enabled"); actions += "$id:$enabled"
        maxActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
        try {
            actionGate?.block()
            repeat(notifyDuringAction) { notifyChange() }; notifyDuringAction = 0
            if (throwId == id) error("thrown $id failure")
            if (failureId == id || (pluginId == null && failGlobal)) {
                if (pluginId == null && disableAOnGlobalFailure) values["A"] = false
                return Result.failure(IllegalStateException("$id lifecycle failure"))
            }
            if (pluginId == null) global = enabled else values[pluginId] = enabled
            return Result.success(Unit)
        } finally {
            record("end:$id:$enabled"); active.decrementAndGet()
        }
    }
    fun notifyChange() { callbacks.toList().forEach { it() } }
    fun setActual(id: String, enabled: Boolean) { values[id] = enabled }
}

private class Rig(val lane: Lane = Lane(), val backend: Backend = Backend()) : AutoCloseable {
    val ui = Ui()
    val view = View()
    val controller = ScriptPluginToggleController(backend, lane.executor, ui)
    fun start() { controller.start(view); settle() }
    fun settle() { repeat(3) { lane.barrier(); ui.drain() } }
    override fun close() { controller.close(); lane.close() }
}

fun main() {
    Looper.getMainLooper()
    test("initial-frame-does-no-blocking-work") {
        Rig().use { r ->
            val gate = Gate(); r.backend.subscribeGate = gate
            r.controller.start(r.view); gate.awaitEntered()
            verify(r.view.state.loading && !r.view.state.ready, "initial loading frame missing")
            verify(r.backend.events == listOf("subscribe"), "snapshot ran before blocked subscribe")
            verify(!r.controller.setPluginEnabled("A", true), "accepted action before initial state")
            gate.open(); r.settle(); verify(r.view.state.ready, "initial snapshot missing")
        }
    }
    test("initial-snapshot-runs-on-worker") {
        Rig().use { r -> r.start(); verify(r.backend.events.take(2) == listOf("subscribe", "snapshot"), "initial order") }
    }
    test("blocked-enable-updates-ui-immediately") {
        Rig().use { r ->
            r.start(); val gate = Gate(); r.backend.actionGate = gate
            verify(r.controller.setPluginEnabled("A", true), "enable rejected"); gate.awaitEntered()
            verify(r.view.state.snapshot.pluginEnabled["A"] == true, "thumb not immediate")
            verify(r.view.state.pendingPluginIds == setOf("A"), "pending not immediate")
            verify(r.backend.events.count { it == "snapshot" } == 1, "UI initiated scan during blocked load")
            gate.open(); r.settle(); verify(r.view.state.pendingPluginIds.isEmpty(), "pending not settled")
        }
    }
    test("same-row-rapid-toggles-are-rejected") {
        Rig().use { r ->
            r.start(); val gate = Gate(); r.backend.actionGate = gate
            verify(r.controller.setPluginEnabled("A", true), "enable rejected"); gate.awaitEntered()
            repeat(100) { verify(!r.controller.setPluginEnabled("A", it % 2 == 0), "duplicate accepted") }
            gate.open(); r.settle(); verify(r.backend.actions == listOf("A:true"), "duplicates ran")
        }
    }
    test("different-rows-remain-responsive-and-serialize") {
        Rig().use { r ->
            r.start(); val gate = Gate(); r.backend.actionGate = gate
            r.controller.setPluginEnabled("A", true); gate.awaitEntered()
            verify(r.controller.setPluginEnabled("B", true), "unrelated row disabled")
            verify(r.view.state.pendingPluginIds == setOf("A", "B"), "second row not immediate")
            verify(r.backend.actions == listOf("A:true"), "second action escaped serial lane")
            gate.open(); r.settle()
            verify(r.backend.actions == listOf("A:true", "B:true"), "action order changed")
            verify(r.backend.maxActive.get() == 1, "lifecycle actions overlapped")
        }
    }
    test("failed-row-does-not-roll-back-other-pending-row") {
        Rig().use { r ->
            r.start(); r.backend.failureId = "A"; val gate = Gate(); r.backend.actionGate = gate
            r.controller.setPluginEnabled("A", true); gate.awaitEntered(); r.controller.setPluginEnabled("B", true)
            gate.open(); r.settle()
            verify(r.view.state.snapshot.pluginEnabled == mapOf("A" to false, "B" to true), "old map restored")
            verify(r.view.errors.single().contains("A lifecycle failure"), "failure detail missing")
        }
    }
    test("returned-failure-restores-real-pref") {
        Rig().use { r -> r.start(); r.backend.failureId = "A"; r.controller.setPluginEnabled("A", true); r.settle()
            verify(r.view.state.snapshot.pluginEnabled["A"] == false, "failed enable stayed on")
            verify(r.view.state.pendingPluginIds.isEmpty(), "failure left pending") }
    }
    test("thrown-runtime-failure-settles-and-keeps-worker") {
        Rig().use { r -> r.start(); r.backend.throwId = "A"; r.controller.setPluginEnabled("A", true); r.settle()
            verify(r.view.errors.single().contains("thrown A failure"), "throw not delivered")
            r.controller.setPluginEnabled("B", true); r.settle()
            verify(r.view.state.snapshot.pluginEnabled["B"] == true, "worker died after throw") }
    }
    test("successful-disable-runs-and-settles") {
        Rig().use { r -> r.backend.setActual("A", true); r.start()
            verify(r.controller.setPluginEnabled("A", false), "disable rejected"); r.settle()
            verify(r.backend.actions == listOf("A:false"), "disable missing")
            verify(r.view.state.snapshot.pluginEnabled["A"] == false, "disable state missing") }
    }
    test("failed-disable-reads-real-on-state") {
        Rig().use { r -> r.backend.setActual("A", true); r.start(); r.backend.failureId = "A"
            r.controller.setPluginEnabled("A", false); r.settle()
            verify(r.view.state.snapshot.pluginEnabled["A"] == true, "failed disable misreported off") }
    }
    test("global-blocked-action-has-immediate-state") {
        Rig().use { r -> r.start(); val gate = Gate(); r.backend.actionGate = gate
            r.controller.setGlobalEnabled(true); gate.awaitEntered()
            verify(r.view.state.globalPending && r.view.state.snapshot.globalEnabled, "global optimistic missing")
            verify(!r.controller.setGlobalEnabled(false), "duplicate global accepted")
            gate.open(); r.settle(); verify(!r.view.state.globalPending, "global pending remains") }
    }
    test("global-then-individual-respects-order") {
        Rig().use { r -> r.start(); val gate = Gate(); r.backend.actionGate = gate
            r.controller.setGlobalEnabled(true); gate.awaitEntered()
            verify(r.controller.setPluginEnabled("A", true), "individual blocked by global")
            verify(r.view.state.snapshot.pluginEnabled["A"] == true, "individual thumb late")
            gate.open(); r.settle(); verify(r.backend.actions == listOf("global:true", "A:true"), "dependency order") }
    }
    test("individual-then-global-respects-order") {
        Rig().use { r -> r.start(); val gate = Gate(); r.backend.actionGate = gate
            r.controller.setPluginEnabled("A", true); gate.awaitEntered(); r.controller.setGlobalEnabled(true)
            gate.open(); r.settle(); verify(r.backend.actions == listOf("A:true", "global:true"), "reverse dependency order") }
    }
    test("global-failure-refreshes-all-runtime-disabled-prefs") {
        Rig().use { r -> r.backend.setActual("A", true); r.start(); r.backend.failGlobal = true
            r.backend.disableAOnGlobalFailure = true; r.controller.setGlobalEnabled(true); r.settle()
            verify(!r.view.state.snapshot.globalEnabled, "global failed enable on")
            verify(r.view.state.snapshot.pluginEnabled["A"] == false, "runtime auto-disable not reflected") }
    }
    test("global-failure-does-not-clobber-pending-individual") {
        Rig().use { r -> r.start(); r.backend.failGlobal = true; val gate = Gate(); r.backend.actionGate = gate
            r.controller.setGlobalEnabled(true); gate.awaitEntered(); r.controller.setPluginEnabled("B", true)
            gate.open(); r.settle(); verify(r.view.state.snapshot.pluginEnabled["B"] == true, "global rollback erased B") }
    }
    test("no-op-and-unknown-ids-do-not-run-lifecycle") {
        Rig().use { r -> r.start(); verify(!r.controller.setPluginEnabled("missing", true), "unknown accepted")
            verify(!r.controller.setPluginEnabled("A", false), "row no-op accepted")
            verify(!r.controller.setGlobalEnabled(false), "global no-op accepted")
            r.settle(); verify(r.backend.actions.isEmpty(), "no-op ran") }
    }
    test("catalog-burst-coalesces-one-scan") {
        Rig().use { r -> r.start(); val gate = Gate(); r.lane.executor.execute { gate.block() }; gate.awaitEntered()
            repeat(1000) { r.backend.notifyChange() }; gate.open(); r.settle()
            verify(r.backend.events.count { it == "snapshot" } == 2, "catalog burst scanned repeatedly") }
    }
    test("notifications-during-action-absorb-into-one-snapshot") {
        Rig().use { r -> r.start(); r.backend.notifyDuringAction = 1000
            r.controller.setPluginEnabled("A", true); r.settle()
            verify(r.backend.events.count { it == "snapshot" } == 2, "action notifications caused duplicate scans") }
    }
    test("scan-cannot-starve-already-queued-action") {
        Rig().use { r -> r.start(); val gate = Gate(); r.backend.loadGate = gate
            r.controller.refresh(); gate.awaitEntered(); r.controller.setPluginEnabled("A", true)
            repeat(100) { r.backend.notifyChange() }; r.backend.loadGate = null; gate.open(); r.settle()
            val begin = r.backend.events.indexOf("begin:A:true")
            verify(begin == 3, "catalog scan ran ahead of already queued action: ${r.backend.events}") }
    }
    test("queued-old-ui-deliveries-read-latest-choice") {
        Rig().use { r -> r.start(); r.controller.setPluginEnabled("A", true); r.lane.barrier()
            verify(r.ui.size > 0, "completion was not queued to UI")
            r.controller.setPluginEnabled("A", false)
            verify(r.view.state.snapshot.pluginEnabled["A"] == false, "second choice not immediate")
            r.ui.drain(); verify(r.view.state.snapshot.pluginEnabled["A"] == false, "old completion overwrote new thumb")
            r.settle(); verify(r.backend.actions == listOf("A:true", "A:false"), "new generation lost") }
    }
    test("external-catalog-refresh-observes-current-prefs") {
        Rig().use { r -> r.start(); r.backend.setActual("B", true); r.backend.global = true
            r.backend.notifyChange(); r.settle(); verify(r.view.state.snapshot.pluginEnabled["B"] == true, "external B missing")
            verify(r.view.state.snapshot.globalEnabled, "external global missing") }
    }
    test("snapshot-failure-falls-back-to-only-target-real-pref") {
        Rig().use { r -> r.start(); r.backend.loadFailure = true
            r.controller.setPluginEnabled("B", true); r.settle()
            verify(r.view.state.snapshot.pluginEnabled == mapOf("A" to false, "B" to true), "target pref fallback wrong")
            verify(r.backend.events.contains("read:B"), "real pref fallback missing")
            verify(r.view.errors.single().contains("snapshot failure"), "read failure not reported") }
    }
    test("initial-snapshot-failure-is-visible-and-recoverable") {
        Rig().use { r -> r.backend.loadFailure = true; r.start()
            verify(!r.view.state.ready && !r.view.state.loading, "initial failure invisible")
            verify(r.view.errors.single().contains("snapshot failure"), "initial error missing")
            r.backend.loadFailure = false; r.controller.refresh(); r.settle(); verify(r.view.state.ready, "retry not recovered") }
    }
    test("subscription-failure-still-loads-snapshot") {
        Rig().use { r -> r.backend.subscribeFailure = true; r.start()
            verify(r.view.state.ready, "failed observer prevented snapshot")
            verify(r.view.errors.single().contains("subscribe failure"), "observer failure not reported") }
    }
    test("close-before-started-worker-prevents-subscription") {
        Rig().use { r -> val gate = Gate(); r.lane.executor.execute { gate.block() }; gate.awaitEntered()
            r.controller.start(r.view); r.controller.close(); gate.open(); r.settle()
            verify(r.backend.events.isEmpty(), "closed page initialized backend")
            verify(r.view.states.size == 1, "closed page received state") }
    }
    test("close-during-subscribe-unsubscribes-late-registration") {
        Rig().use { r -> val gate = Gate(); r.backend.subscribeGate = gate
            r.controller.start(r.view); gate.awaitEntered(); r.controller.close(); gate.open(); r.settle()
            verify(r.backend.activeSubscriptions.get() == 0, "late subscription leaked")
            verify(r.backend.unsubscribeCount.get() == 1, "late unsubscribe missing")
            verify(r.backend.events == listOf("subscribe"), "closed page scanned") }
    }
    test("close-clears-listener-and-existing-subscription-immediately") {
        Rig().use { r -> r.start(); r.controller.close()
            verify(r.backend.activeSubscriptions.get() == 0, "subscription not released synchronously")
            val field = r.controller.javaClass.getDeclaredField("listener").apply { isAccessible = true }
            verify(field.get(r.controller) == null, "controller still retains Activity listener")
            verify(!r.controller.setPluginEnabled("A", true), "closed page accepted new action") }
    }
    test("close-during-running-action-keeps-commit-and-drops-ui") {
        Rig().use { r -> r.start(); val gate = Gate(); r.backend.actionGate = gate
            r.controller.setPluginEnabled("A", true); gate.awaitEntered(); val before = r.view.states.size
            r.controller.close(); gate.open(); r.settle()
            verify(r.backend.actions == listOf("A:true"), "accepted action cancelled")
            verify(r.backend.events.contains("end:A:true"), "accepted action never completed")
            verify(r.view.states.size == before && r.view.errors.isEmpty(), "detached UI was called") }
    }
    test("close-keeps-already-queued-individual-and-global-actions") {
        Rig().use { r -> r.start(); val gate = Gate(); r.backend.actionGate = gate
            r.controller.setPluginEnabled("A", true); gate.awaitEntered(); r.controller.setGlobalEnabled(true)
            r.controller.setPluginEnabled("B", true); r.controller.close(); gate.open(); r.settle()
            verify(r.backend.actions == listOf("A:true", "global:true", "B:true"), "queued accepted action cancelled") }
    }
    test("close-drops-pending-ui-completion") {
        Rig().use { r -> r.start(); r.controller.setPluginEnabled("A", true); r.lane.barrier()
            val before = r.view.states.size; verify(r.ui.size > 0, "no queued completion")
            r.controller.close(); r.ui.drain(); verify(r.view.states.size == before, "queued completion called detached view") }
    }
    test("close-during-failed-action-logs-without-toast") {
        Rig().use { r -> r.start(); r.backend.failureId = "A"; val gate = Gate(); r.backend.actionGate = gate
            r.controller.setPluginEnabled("A", true); gate.awaitEntered(); val count = dev.yoo.utils.HLog.failures.size
            r.controller.close(); gate.open(); r.settle()
            verify(r.view.errors.isEmpty(), "detached failure called toast")
            verify(dev.yoo.utils.HLog.failures.size == count + 1, "detached failure not logged") }
    }
    test("page-reentry-shares-serial-lane") {
        Lane().use { lane -> val backend = Backend(); val first = Rig(lane, backend)
            first.start(); val gate = Gate(); backend.actionGate = gate
            first.controller.setPluginEnabled("A", true); gate.awaitEntered(); first.controller.close()
            val second = Rig(lane, backend); second.controller.start(second.view)
            verify(!second.view.state.ready, "new page bypassed running lifecycle")
            gate.open(); second.settle(); verify(second.view.state.snapshot.pluginEnabled["A"] == true, "new page saw stale prefs")
            verify(backend.maxActive.get() == 1, "reentry actions overlapped")
            second.controller.close() }
    }
    test("runtime-backend-uses-app-context-and-worker-for-every-read") {
        Boundary.reset(); val app = Context(); val page = object : Context() { override val applicationContext = app }
        val view = View(); val controller = ScriptPluginToggleController.create(page)
        val delivered = CountDownLatch(1)
        controller.start(object : ScriptPluginToggleController.Listener {
            override fun onState(state: ScriptPluginToggleController.State) { view.onState(state); if (state.ready) delivered.countDown() }
            override fun onFailure(message: String, error: Throwable) { view.onFailure(message, error) }
        })
        productionBarrier(); Looper.drain()
        verify(delivered.count == 0L, "factory snapshot not delivered")
        verify(Boundary.records.all { it.second === app }, "Activity leaked into production backend")
        verify(Boundary.records.map { it.first }.containsAll(listOf("subscribe", "listForDisplay", "preferences", "scriptDir")), "production backend read seam incomplete")
        verify(Boundary.events.containsAll(listOf("settings:A", "settings:B")), "settings source detection absent")
        verify(view.state.snapshot.settingsPluginIds == setOf("A"), "settings snapshot wrong")
        verify(view.state.snapshot.managedPlugins.map { it.plugin.id } == listOf("A", "B"), "display order not retained")
        controller.setPluginEnabled("A", true); productionBarrier(); Looper.drain()
        verify(view.state.snapshot.pluginEnabled["A"] == true, "production single API not called")
        controller.setGlobalEnabled(true); productionBarrier(); Looper.drain()
        verify(view.state.snapshot.globalEnabled, "production global API not called")
        verify(Boundary.threads.distinct().size == 1, "factory used multiple worker threads")
        controller.close(); verify(Boundary.listeners.isEmpty(), "factory observer not released")
    }
    println("SCRIPT_TOGGLE_RESULT={\"status\":\"PASS\",\"cases\":${cases.size},\"assertions\":$assertions}")
}

private fun productionBarrier() {
    val field = ScriptPluginToggleController::class.java.getDeclaredField("worker").apply { isAccessible = true }
    val worker = field.get(null) as java.util.concurrent.ThreadPoolExecutor
    // Two barriers cover subscribe enqueuing the initial refresh and notifications enqueued by actions.
    repeat(2) { worker.submit {}.get(5, TimeUnit.SECONDS) }
}
