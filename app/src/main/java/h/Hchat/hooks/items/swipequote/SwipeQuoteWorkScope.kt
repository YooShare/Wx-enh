package h.Hchat.hooks.items.swipequote

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** A feature-owned, lazy worker. Closing invalidates queued work and late UI deliveries. */
internal class SwipeQuoteWorkScope(
    private val createExecutor: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "Wx-enh-SwipeRepeatVoice").apply { isDaemon = true }
        }
    }
) {
    private var executor: ExecutorService? = null
    @Volatile private var closed = false

    fun isActive(): Boolean = !closed

    @Synchronized
    fun submit(action: () -> Unit): Boolean {
        if (closed) return false
        val worker = executor ?: createExecutor().also { executor = it }
        return try {
            worker.execute { if (!closed) action() }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        executor?.shutdownNow()
        executor = null
    }

    companion object {
        fun matchesBinding(talker: String, msgId: Long, boundTalker: String?, boundId: Long?): Boolean =
            talker.isNotBlank() && msgId > 0L && talker == boundTalker && msgId == boundId
    }
}
