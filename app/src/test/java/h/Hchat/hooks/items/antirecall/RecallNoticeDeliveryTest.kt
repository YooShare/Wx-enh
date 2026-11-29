package h.Hchat.hooks.items.antirecall

import h.Hchat.hooks.items.antirecall.RecallNoticeDelivery.Result
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RecallNoticeDeliveryTest {
    @Test
    fun acknowledgedInsertRunsOnceAndRepeatsAreSkipped() {
        val delivery = RecallNoticeDelivery()
        val inserts = AtomicInteger()

        assertEquals(Result.INSERTED, delivery.deliver("talker:100") {
            inserts.incrementAndGet()
            true
        })
        repeat(3) {
            assertEquals(Result.ALREADY_INSERTED, delivery.deliver("talker:100") {
                throw AssertionError("A completed notice must skip the insert callback")
            })
        }
        assertEquals(1, inserts.get())
    }

    @Test
    fun falseResultReleasesTheKeyForRetry() {
        val delivery = RecallNoticeDelivery()
        val inserts = AtomicInteger()

        assertEquals(Result.RETRYABLE_FAILURE, delivery.deliver("talker:101") {
            inserts.incrementAndGet()
            false
        })
        assertEquals(Result.INSERTED, delivery.deliver("talker:101") {
            inserts.incrementAndGet()
            true
        })
        assertEquals(Result.ALREADY_INSERTED, delivery.deliver("talker:101") {
            throw AssertionError("The successful retry must be remembered")
        })
        assertEquals(2, inserts.get())
    }

    @Test
    fun thrownExceptionPropagatesAndReleasesTheKeyForRetry() {
        val delivery = RecallNoticeDelivery()
        val inserts = AtomicInteger()
        val failure = IllegalStateException("native insert failed")

        try {
            delivery.deliver("talker:102") {
                inserts.incrementAndGet()
                throw failure
            }
            fail("The original insert exception must reach the caller")
        } catch (actual: IllegalStateException) {
            assertSame(failure, actual)
        }
        assertEquals(Result.INSERTED, delivery.deliver("talker:102") {
            inserts.incrementAndGet()
            true
        })
        assertEquals(Result.ALREADY_INSERTED, delivery.deliver("talker:102") {
            throw AssertionError("A successful retry must complete the notice")
        })
        assertEquals(2, inserts.get())
    }

    @Test
    fun concurrentDuplicatesReturnInFlightAndOnlyOneInsertRuns() {
        val delivery = RecallNoticeDelivery()
        val inserts = AtomicInteger()
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit(Callable {
                delivery.deliver("talker:103") {
                    inserts.incrementAndGet()
                    firstEntered.countDown()
                    assertTrue("The first insert must be released", await(releaseFirst))
                    true
                }
            })
            assertTrue("The first insert must acquire the key", await(firstEntered))

            val duplicates = executor.submit(Callable {
                List(8) {
                    delivery.deliver("talker:103") {
                        inserts.incrementAndGet()
                        true
                    }
                }
            })
            assertEquals(List(8) { Result.IN_FLIGHT },
                duplicates.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            assertFalse("The winner must still be paused", first.isDone)
            assertEquals(1, inserts.get())

            releaseFirst.countDown()
            assertEquals(Result.INSERTED, first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            assertEquals(Result.ALREADY_INSERTED, delivery.deliver("talker:103") {
                throw AssertionError("Concurrent attempts must produce only one notice")
            })
            assertEquals(1, inserts.get())
        } finally {
            releaseFirst.countDown()
            executor.shutdownNow()
            assertTrue("Worker threads must terminate",
                executor.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        }
    }

    @Test
    fun differentKeyCanFinishWhileAnotherInsertIsPaused() {
        val delivery = RecallNoticeDelivery()
        val inserts = AtomicInteger()
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit(Callable {
                delivery.deliver("talkerA:104") {
                    inserts.incrementAndGet()
                    firstEntered.countDown()
                    assertTrue("The first key must eventually be released", await(releaseFirst))
                    true
                }
            })
            assertTrue("The first key must be in flight", await(firstEntered))

            val independent = executor.submit(Callable {
                delivery.deliver("talkerB:104") {
                    inserts.incrementAndGet()
                    true
                }
            })
            assertEquals(Result.INSERTED, independent.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            assertFalse("An unrelated key must finish before releasing the first", first.isDone)
            assertEquals(Result.ALREADY_INSERTED, delivery.deliver("talkerB:104") {
                throw AssertionError("The second key must have independent completed state")
            })

            releaseFirst.countDown()
            assertEquals(Result.INSERTED, first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            assertEquals(2, inserts.get())
        } finally {
            releaseFirst.countDown()
            executor.shutdownNow()
            assertTrue("Worker threads must terminate",
                executor.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        }
    }

    @Test
    fun capacityEvictsOldestAcknowledgementAndFailuresDoNotConsumeCapacity() {
        val delivery = RecallNoticeDelivery(capacity = 2)
        val inserts = AtomicInteger()
        fun insert(key: String): Result = delivery.deliver(key) {
            inserts.incrementAndGet()
            true
        }
        fun alreadyInserted(key: String) {
            assertEquals(Result.ALREADY_INSERTED, delivery.deliver(key) {
                throw AssertionError("Expected a retained acknowledgement for $key")
            })
        }

        assertEquals(Result.INSERTED, insert("oldest"))
        assertEquals(Result.INSERTED, insert("second"))
        assertEquals(Result.RETRYABLE_FAILURE, delivery.deliver("failed") {
            inserts.incrementAndGet()
            false
        })
        alreadyInserted("oldest")
        alreadyInserted("second")

        assertEquals(Result.INSERTED, insert("third"))
        alreadyInserted("second")
        alreadyInserted("third")
        // Reading a completed key above does not turn the insertion-order set into an LRU.
        assertEquals(Result.INSERTED, insert("oldest"))
        alreadyInserted("third")
        assertEquals(Result.INSERTED, insert("second"))
        assertEquals(6, inserts.get())
    }

    @Test
    fun recursiveSameKeyReturnsInFlightWithoutCallingTheNestedInsert() {
        val delivery = RecallNoticeDelivery()
        val inserts = AtomicInteger()

        assertEquals(Result.INSERTED, delivery.deliver("recursive") {
            inserts.incrementAndGet()
            assertEquals(Result.IN_FLIGHT, delivery.deliver("recursive") {
                throw AssertionError("A recursive duplicate must skip its insert callback")
            })
            true
        })
        assertEquals(Result.ALREADY_INSERTED, delivery.deliver("recursive") {
            throw AssertionError("The outer acknowledged insert must complete the key")
        })
        assertEquals(1, inserts.get())
    }

    @Test
    fun recursiveDifferentKeyInsertsBothAndCompletesThemIndependently() {
        val delivery = RecallNoticeDelivery()
        val events = ArrayList<String>()

        assertEquals(Result.INSERTED, delivery.deliver("outer") {
            events.add("outer-before")
            assertEquals(Result.INSERTED, delivery.deliver("inner") {
                events.add("inner")
                true
            })
            events.add("outer-after")
            true
        })
        assertEquals(listOf("outer-before", "inner", "outer-after"), events)
        for (key in listOf("outer", "inner")) {
            assertEquals(Result.ALREADY_INSERTED, delivery.deliver(key) {
                throw AssertionError("The recursive acknowledgement for $key must be retained")
            })
        }
    }

    private fun await(latch: CountDownLatch): Boolean =
        latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)

    companion object {
        private const val TIMEOUT_SECONDS = 10L
    }
}
