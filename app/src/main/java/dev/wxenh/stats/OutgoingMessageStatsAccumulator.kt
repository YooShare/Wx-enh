package dev.wxenh.stats

/**
 * Pure Kotlin counter/index for the current day of outgoing messages.
 *
 * Database-facing code supplies already-classified entries; only compact contributions are
 * retained. Replacing an entry subtracts its previous contribution before adding the new one.
 * Callers confine all accesses to the repository's existing single-threaded worker.
 */
internal class OutgoingMessageStatsAccumulator {
    data class Entry(
        val key: String,
        val isText: Boolean = false,
        val bodyContent: String = "",
        val isEmoji: Boolean = false,
        val isTransfer: Boolean = false,
        val isRedPacket: Boolean = false,
        val isFile: Boolean = false
    )

    data class Snapshot(
        val totalMessages: Long = 0L,
        val textMessages: Long = 0L,
        val textCharacters: Long = 0L,
        val emojiMessages: Long = 0L,
        val transferMessages: Long = 0L,
        val redPacketMessages: Long = 0L,
        val fileMessages: Long = 0L
    )

    private data class Contribution(
        val textMessages: Long,
        val textCharacters: Long,
        val emojiMessages: Long,
        val transferMessages: Long,
        val redPacketMessages: Long,
        val fileMessages: Long
    ) {
        companion object {
            fun from(entry: Entry): Contribution {
                val text = entry.isText
                return Contribution(
                    textMessages = if (text) 1L else 0L,
                    textCharacters = if (text) {
                        entry.bodyContent.codePointCount(0, entry.bodyContent.length).toLong()
                    } else {
                        0L
                    },
                    emojiMessages = if (entry.isEmoji) 1L else 0L,
                    transferMessages = if (entry.isTransfer) 1L else 0L,
                    redPacketMessages = if (entry.isRedPacket) 1L else 0L,
                    fileMessages = if (entry.isFile) 1L else 0L
                )
            }
        }
    }

    private val contributionsByKey = HashMap<String, Contribution>()
    private var totalMessages = 0L
    private var textMessages = 0L
    private var textCharacters = 0L
    private var emojiMessages = 0L
    private var transferMessages = 0L
    private var redPacketMessages = 0L
    private var fileMessages = 0L

    /** Inserts or replaces one row. Returns whether its contribution changed. */
    fun upsert(entry: Entry): Boolean {
        val replacement = Contribution.from(entry)
        val previous = contributionsByKey[entry.key]
        if (previous == replacement) return false

        if (previous != null) apply(previous, direction = -1L)
        contributionsByKey[entry.key] = replacement
        apply(replacement, direction = 1L)
        return true
    }

    /** Removes one row and its contribution. Missing keys leave the aggregate unchanged. */
    fun remove(key: String): Boolean {
        val removed = contributionsByKey.remove(key) ?: return false
        apply(removed, direction = -1L)
        return true
    }

    /** Rebuilds the index and counters from a complete source range, e.g. after a day change. */
    fun replaceAll(entries: Iterable<Entry>) {
        contributionsByKey.clear()
        resetCounters()
        entries.forEach { upsert(it) }
    }

    fun snapshot(): Snapshot = Snapshot(
        totalMessages = totalMessages,
        textMessages = textMessages,
        textCharacters = textCharacters,
        emojiMessages = emojiMessages,
        transferMessages = transferMessages,
        redPacketMessages = redPacketMessages,
        fileMessages = fileMessages
    )

    private fun apply(contribution: Contribution, direction: Long) {
        totalMessages += direction
        textMessages += contribution.textMessages * direction
        textCharacters += contribution.textCharacters * direction
        emojiMessages += contribution.emojiMessages * direction
        transferMessages += contribution.transferMessages * direction
        redPacketMessages += contribution.redPacketMessages * direction
        fileMessages += contribution.fileMessages * direction
    }

    private fun resetCounters() {
        totalMessages = 0L
        textMessages = 0L
        textCharacters = 0L
        emojiMessages = 0L
        transferMessages = 0L
        redPacketMessages = 0L
        fileMessages = 0L
    }
}
