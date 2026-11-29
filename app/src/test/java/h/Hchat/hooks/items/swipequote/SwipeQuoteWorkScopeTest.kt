package h.Hchat.hooks.items.swipequote

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Exercises the production work gate; no Android UI, gesture or sender is present. */
class SwipeQuoteWorkScopeTest {
    @Test fun executorIsLazyAndReusedUntilClose() {
        val worker = ManualWorker()
        var factories = 0
        val scope = SwipeQuoteWorkScope { factories++; worker }
        assertEquals(0, factories)
        var ran = 0
        assertTrue(scope.submit { ran++ })
        assertTrue(scope.submit { ran++ })
        assertEquals(1, factories)
        assertEquals(0, ran)
        worker.drain()
        assertEquals(2, ran)
        scope.close()
        assertEquals(1, worker.shutdownCalls)
    }

    @Test fun closeInvalidatesQueuedWorkEvenIfExecutorKeepsTheRunnable() {
        val worker = ManualWorker()
        val scope = SwipeQuoteWorkScope { worker }
        var ran = 0
        assertTrue(scope.submit { ran++ })
        scope.close()
        // The fake deliberately ignores removal during shutdown: the production gate must reject it.
        worker.drain()
        assertEquals(0, ran)
        assertFalse(scope.isActive())
    }

    @Test fun closedScopeRejectsSubmissionsWithoutCreatingAWorker() {
        var factories = 0
        val scope = SwipeQuoteWorkScope { factories++; ManualWorker() }
        scope.close()
        assertFalse(scope.submit { fail("late work") })
        assertEquals(0, factories)
    }

    @Test fun closingTwiceOnlyShutsDownItsWorkerOnce() {
        val worker = ManualWorker()
        val scope = SwipeQuoteWorkScope { worker }
        assertTrue(scope.submit {})
        scope.close()
        scope.close()
        assertEquals(1, worker.shutdownCalls)
    }

    @Test fun rejectedExecutionIsReportedAsAnUnacceptedOperation() {
        val worker = ManualWorker().apply { reject = true }
        val scope = SwipeQuoteWorkScope { worker }
        assertFalse(scope.submit { fail("rejected task") })
        assertTrue(worker.pending.isEmpty())
        scope.close()
    }

    @Test fun alreadyRunningUninterruptibleWorkLosesItsDeliveryLeaseOnClose() {
        val executor = Executors.newSingleThreadExecutor()
        val scope = SwipeQuoteWorkScope { executor }
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val committed = AtomicInteger()
        try {
            assertTrue(scope.submit {
                started.countDown()
                try {
                    var waiting = true
                    while (waiting) {
                        try { release.await(); waiting = false }
                        catch (_: InterruptedException) { /* emulate an API that completes after cancellation */ }
                    }
                    if (scope.isActive()) committed.incrementAndGet()
                } finally { finished.countDown() }
            })
            assertTrue(started.await(10, TimeUnit.SECONDS))
            scope.close()
            assertFalse(scope.isActive())
            release.countDown()
            assertTrue(finished.await(10, TimeUnit.SECONDS))
            assertEquals(0, committed.get())
        } finally {
            release.countDown()
            scope.close()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
        }
    }

    @Test fun recycledRowsRequireTheSameConversationAndPositiveMessageId() {
        assertTrue(SwipeQuoteWorkScope.matchesBinding("friend", 42, "friend", 42))
        assertFalse(SwipeQuoteWorkScope.matchesBinding("friend", 42, "friend", 43))
        assertFalse(SwipeQuoteWorkScope.matchesBinding("friend", 42, "other", 42))
        assertFalse(SwipeQuoteWorkScope.matchesBinding("friend", 42, null, null))
        assertFalse(SwipeQuoteWorkScope.matchesBinding("", 42, "", 42))
        assertFalse(SwipeQuoteWorkScope.matchesBinding("friend", 0, "friend", 0))
    }

    private class ManualWorker : AbstractExecutorService() {
        val pending = java.util.ArrayDeque<Runnable>()
        var shutdownCalls = 0
        var reject = false
        override fun execute(command: Runnable) {
            if (reject || isShutdown) throw RejectedExecutionException("fixture")
            pending.addLast(command)
        }
        fun drain() { while (pending.isNotEmpty()) pending.removeFirst().run() }
        override fun shutdown() { shutdownCalls++ }
        override fun shutdownNow(): MutableList<Runnable> { shutdownCalls++; return mutableListOf() }
        override fun isShutdown(): Boolean = shutdownCalls > 0
        override fun isTerminated(): Boolean = isShutdown
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = isShutdown
    }
}
