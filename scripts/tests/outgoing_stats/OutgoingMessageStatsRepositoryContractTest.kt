package dev.yoo.hooks.items.inputhint

import android.content.ContentValues
import android.os.Handler
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.model.DatabaseChange
import dev.yoo.hooks.api.model.WeChatMessage
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Production repository + message classifiers; only Android scheduling and database APIs are fixtures. */
class OutgoingMessageStatsRepositoryContractTest {
    private val repository = OutgoingMessageStatsRepository
    private val store = WeChatApis.fixtureStore
    private val subscriptions = ArrayList<OutgoingMessageStatsRepository.Subscription>()
    private val executor: ExecutorService
        get() = field("executor").get(repository) as ExecutorService

    @Before fun prepare() {
        settle()
        Handler.clearPosted()
        store.reset()
        assertTrue(repository.install { _, error -> if (error != null) throw AssertionError(error) })
        repository.refreshAsync()
        settle()
        assertEquals(InputHintStats(), repository.current())
        store.clearObservations()
    }

    @After fun cleanup() {
        store.afterCapture = null
        store.failFullRead = false
        subscriptions.forEach { it.unsubscribe() }
        subscriptions.clear()
        settle()
        Handler.clearPosted()
    }

    @Test fun firstRefreshReadsTheCompleteNaturalDayWithoutTruncatingLargeHistories() {
        val before = System.currentTimeMillis()
        val rows = List(12_345) { message(it.toLong() + 1L, content = "中😀", time = before) }
        store.replaceRows(rows)
        repository.refreshAsync()
        settle()
        assertEquals(InputHintStats(totalMessages = 12_345, textMessages = 12_345, textCharacters = 24_690), repository.current())
        val start = Calendar.getInstance().apply {
            timeInMillis = before
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val expectedStart = start.timeInMillis
        start.add(Calendar.DAY_OF_MONTH, 1)
        assertEquals(listOf(expectedStart to start.timeInMillis), store.fullRanges.toList())
        assertTrue(store.readThreads.all { it == "WxEnh-Stats" })
    }

    @Test fun insertAndDuplicateStatusUpdatesKeepOneRowAndSuppressUnchangedPublications() {
        val changed = AtomicInteger()
        subscriptions += repository.subscribe { changed.incrementAndGet() }
        store.byId[42L] = message(42, content = "hello😀")
        emit(DatabaseChange.INSERT, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 6), repository.current())
        assertEquals(1, changed.get())
        repeat(10) { emit(DatabaseChange.UPDATE, id = 42) }
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 6), repository.current())
        assertEquals(1, changed.get())
        assertTrue(store.fullRanges.isEmpty())
        assertEquals(11, store.rowLookups.get())
        assertTrue(store.readThreads.all { it == "WxEnh-Stats" })
        subscriptions.single().unsubscribe()
        subscriptions.single().unsubscribe()
        emit(DatabaseChange.DELETE, id = 42)
        settle()
        assertEquals(1, changed.get())
    }

    @Test fun contentAndTypeChangesUseRealMessageClassifiersAndUnicodeBodyContent() {
        store.byId[42L] = message(42, content = "sender:\nA中😀𠮷e\u0301", talker = "group@chatroom")
        emit(DatabaseChange.INSERT, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 6), repository.current())
        store.byId[42L] = message(42, content = "x")
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 1), repository.current())
        store.byId[42L] = message(42, type = 47, content = "<emoji/>")
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, emojiMessages = 1), repository.current())
        store.byId[42L] = message(42, type = 49, content = "<appmsg><type>2000</type></appmsg>")
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, transferMessages = 1), repository.current())
        store.byId[42L] = message(42, type = 49, content = "<appmsg><type>2001</type></appmsg>")
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, redPacketMessages = 1), repository.current())
        store.byId[42L] = message(42, type = 49, content = "<appmsg><type>6</type></appmsg>")
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, fileMessages = 1), repository.current())
        assertTrue(store.fullRanges.isEmpty())
    }

    @Test fun knownAndMissingDeletesSubtractOnlyTheLatestStoredContribution() {
        store.replaceRows(listOf(message(42, content = "old"), message(43, type = 47)))
        repository.refreshAsync()
        settle()
        store.byId[42L] = message(42, type = 49, content = "<appmsg><type>6</type></appmsg>")
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        store.clearObservations()
        emit(DatabaseChange.DELETE, id = 42)
        emit(DatabaseChange.DELETE, id = 42)
        emit(DatabaseChange.DELETE, id = 999)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, emojiMessages = 1), repository.current())
        assertTrue(store.fullRanges.isEmpty())
        assertEquals(0, store.rowLookups.get())
    }

    @Test fun directionDateAndSecondsTimestampChangesPreserveTheExistingEligibilityRules() {
        store.byId[42L] = message(42, content = "today")
        emit(DatabaseChange.INSERT, id = 42)
        settle()
        store.byId[42L] = message(42, outgoing = false)
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(), repository.current())
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
        store.byId[42L] = message(42, time = yesterday)
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(), repository.current())
        store.byId[42L] = message(42, content = "秒😀", time = System.currentTimeMillis() / 1000L)
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 2), repository.current())
        store.byId[42L] = message(42, time = 0)
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(), repository.current())
        assertTrue(store.fullRanges.isEmpty())
    }

    @Test fun unknownIdsAndUnresolvedPositiveIdsStillRequestCompleteRefreshes() {
        store.replaceRows(listOf(message(100, type = 47)))
        emit(DatabaseChange.UPDATE)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, emojiMessages = 1), repository.current())
        assertEquals(1, store.fullRanges.size)
        store.replaceRows(listOf(message(101, type = 49, content = "<appmsg><type>6</type></appmsg>")))
        emit(DatabaseChange.UPDATE, id = 999)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, fileMessages = 1), repository.current())
        assertEquals(2, store.fullRanges.size)
        store.replaceRows(emptyList())
        emit(DatabaseChange.DELETE)
        settle()
        assertEquals(InputHintStats(), repository.current())
        assertEquals(3, store.fullRanges.size)
    }

    @Test fun irrelevantTablesAndExplicitIncomingInsertsLeaveStatisticsUntouched() {
        store.byId[42L] = message(42)
        emit(DatabaseChange.INSERT, id = 42, table = "rcontact")
        emit(DatabaseChange.UPDATE, id = 42, table = null)
        val incomingValues = ContentValues().apply { put("msgId", 42L); put("isSend", 0) }
        emit(DatabaseChange.INSERT, values = incomingValues)
        settle()
        assertEquals(InputHintStats(), repository.current())
        assertTrue(store.fullRanges.isEmpty())
        assertEquals(0, store.rowLookups.get())
    }

    @Test fun completeRefreshPreservesIdAndFallbackIdentityDeduplication() {
        val now = System.currentTimeMillis()
        val fallback = message(0, content = "row", time = now, svrId = 80)
        store.replaceRows(listOf(
            message(42, content = "old", time = now), message(42, type = 47, time = now),
            fallback, fallback, message(0, content = "row😀", time = now, svrId = 80)
        ))
        repository.refreshAsync()
        settle()
        assertEquals(InputHintStats(totalMessages = 3, textMessages = 2, textCharacters = 7, emojiMessages = 1), repository.current())
        store.replaceRows(listOf(message(90, type = 49, content = "<appmsg><type>6</type></appmsg>")))
        repository.refreshAsync()
        settle()
        assertEquals(InputHintStats(totalMessages = 1, fileMessages = 1), repository.current())
    }

    @Test fun failedFullReadRetainsTheLastValidSnapshotAndContributionIndex() {
        store.replaceRows(listOf(message(42, content = "old")))
        repository.refreshAsync()
        settle()
        store.failFullRead = true
        repository.refreshAsync()
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 3), repository.current())
        store.byId[42L] = message(42, content = "新😀")
        emit(DatabaseChange.UPDATE, id = 42)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 2), repository.current())
    }

    @Test fun changeArrivingDuringARefreshIsReappliedAfterTheCapturedRows() {
        val old = message(42, content = "captured")
        val fresh = message(42, type = 47)
        store.replaceRows(listOf(old))
        store.afterCapture = {
            store.afterCapture = null
            store.replaceRows(listOf(fresh))
            emit(DatabaseChange.UPDATE, id = 42)
        }
        repository.refreshAsync()
        settle()
        assertEquals(InputHintStats(totalMessages = 1, emojiMessages = 1), repository.current())
        assertEquals(1, store.fullRanges.size)
        assertEquals(1, store.rowLookups.get())
    }

    @Test fun refreshRequestedDuringARefreshStillRunsThePendingCompleteReload() {
        store.replaceRows(listOf(message(42, content = "captured")))
        store.afterCapture = {
            store.afterCapture = null
            store.replaceRows(listOf(message(43, type = 47), message(44, content = "late😀")))
            repository.refreshAsync()
        }
        repository.refreshAsync()
        settle()
        assertEquals(InputHintStats(totalMessages = 2, textMessages = 1, textCharacters = 5, emojiMessages = 1), repository.current())
        assertEquals(2, store.fullRanges.size)
    }

    @Test fun staleNaturalDayReturnsZeroUntilACompleteRebuildAndThenAcceptsUpdates() {
        store.replaceRows(listOf(message(42, content = "previous")))
        repository.refreshAsync()
        settle()
        val previousDay = InputHintSettings.dayKey(Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, -1)
        }.timeInMillis)
        field("cachedDay").set(repository, previousDay)
        field("snapshotDay").set(repository, previousDay)
        store.replaceRows(listOf(message(43, type = 47)))
        store.clearObservations()
        assertEquals(InputHintStats(), repository.current())
        settle()
        assertEquals(InputHintStats(totalMessages = 1, emojiMessages = 1), repository.current())
        assertEquals(1, store.fullRanges.size)
        store.byId[43L] = message(43, content = "今日😀")
        emit(DatabaseChange.UPDATE, id = 43)
        settle()
        assertEquals(InputHintStats(totalMessages = 1, textMessages = 1, textCharacters = 3), repository.current())
    }

    private fun emit(
        operation: String,
        id: Long? = null,
        table: String? = "message",
        values: ContentValues? = id?.let { ContentValues().apply { put("msgId", it) } }
    ) {
        WeChatApis.changes.emit(DatabaseChange(operation, table, null, values, null, null, 0L, "fixture"))
    }

    private fun message(
        id: Long,
        type: Int = 1,
        content: String = "x",
        outgoing: Boolean = true,
        time: Long = System.currentTimeMillis(),
        talker: String = "friend",
        svrId: Long = 0
    ): WeChatMessage = WeChatMessage(id, svrId, type, 0, if (outgoing) 1 else 0, time, talker, content, "", "", "", 0)

    private fun field(name: String) = repository.javaClass.getDeclaredField(name).apply { isAccessible = true }

    /** A queued change may append one refresh; two FIFO barriers include both levels. */
    private fun settle() {
        repeat(2) { executor.submit {}.get(30, TimeUnit.SECONDS) }
        Handler.dispatchPosted()
    }
}
