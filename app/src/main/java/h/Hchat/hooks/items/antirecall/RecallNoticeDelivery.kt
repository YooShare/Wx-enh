package h.Hchat.hooks.items.antirecall

/** Tracks acknowledged notice insertion, independently of whether the recall is blocked. */
internal class RecallNoticeDelivery(private val capacity: Int = 4096) {
    enum class Result { INSERTED, ALREADY_INSERTED, IN_FLIGHT, RETRYABLE_FAILURE }

    private val completed = LinkedHashSet<String>()
    private val inFlight = HashSet<String>()

    init {
        require(capacity > 0)
    }

    fun deliver(key: String, insert: () -> Boolean): Result {
        require(key.isNotBlank())
        synchronized(this) {
            if (key in completed) return Result.ALREADY_INSERTED
            if (!inFlight.add(key)) return Result.IN_FLIGHT
        }
        var acknowledged = false
        try {
            acknowledged = insert()
            return if (acknowledged) Result.INSERTED else Result.RETRYABLE_FAILURE
        } finally {
            synchronized(this) {
                inFlight.remove(key)
                if (acknowledged) {
                    completed.add(key)
                    while (completed.size > capacity) {
                        completed.iterator().also { it.next(); it.remove() }
                    }
                }
            }
        }
    }
}
