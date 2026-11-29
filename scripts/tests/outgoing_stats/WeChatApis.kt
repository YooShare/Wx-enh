package dev.yoo.hooks.api.core

import dev.yoo.hooks.api.model.WeChatMessage
import dev.yoo.hooks.api.runtime.WeChatDatabaseListenerApi
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Database boundary only: the runner compiles the production repository and message classifiers. */
object WeChatApis {
    val changes = WeChatDatabaseListenerApi()
    val fixtureStore = StatsStore()
    private val messageApi = StatsMessageApi()
    fun databaseChanges(): WeChatDatabaseListenerApi? = changes
    fun message(): StatsMessageApi = messageApi
}

class StatsMessageApi {
    fun store(): StatsStore? = WeChatApis.fixtureStore
}

class StatsStore {
    @Volatile var rows: List<WeChatMessage> = emptyList()
    @Volatile var failFullRead = false
    @Volatile var afterCapture: ((List<WeChatMessage>) -> Unit)? = null
    val byId = ConcurrentHashMap<Long, WeChatMessage>()
    val fullRanges = CopyOnWriteArrayList<Pair<Long, Long>>()
    val readThreads = CopyOnWriteArrayList<String>()
    val rowLookups = AtomicInteger()

    fun replaceRows(replacement: List<WeChatMessage>) {
        rows = replacement.toList()
        byId.clear()
        replacement.forEach { if (it.msgId > 0L) byId[it.msgId] = it }
    }

    fun getMessageById(msgId: Long): WeChatMessage? {
        readThreads += Thread.currentThread().name
        rowLookups.incrementAndGet()
        return byId[msgId]
    }

    fun getOutgoingMessagesOrNull(start: Long, end: Long): List<WeChatMessage>? {
        readThreads += Thread.currentThread().name
        fullRanges += start to end
        if (failFullRead) return null
        val captured = rows
        afterCapture?.invoke(captured)
        return captured
    }

    fun reset() {
        failFullRead = false
        afterCapture = null
        replaceRows(emptyList())
        clearObservations()
    }

    fun clearObservations() {
        fullRanges.clear()
        readThreads.clear()
        rowLookups.set(0)
    }
}
