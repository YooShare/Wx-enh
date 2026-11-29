package dev.wxenh.stats

import dev.wxenh.stats.OutgoingMessageStatsAccumulator.Entry
import dev.wxenh.stats.OutgoingMessageStatsAccumulator.Snapshot
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

/** Exercises the production pure Kotlin counter/index, independently of Android and the database. */
class OutgoingMessageStatsAccumulatorTest {
    @Test fun insertsCountAllSevenIndependentContributions() {
        val stats = OutgoingMessageStatsAccumulator()
        assertTrue(stats.upsert(Entry("text", isText = true, bodyContent = "你好")))
        assertTrue(stats.upsert(Entry("emoji", isEmoji = true)))
        assertTrue(stats.upsert(Entry("transfer", isTransfer = true)))
        assertTrue(stats.upsert(Entry("red-packet", isRedPacket = true)))
        assertTrue(stats.upsert(Entry("file", isFile = true)))
        assertTrue(stats.upsert(Entry("other", bodyContent = "非文字的正文")))
        assertEquals(Snapshot(6, 1, 2, 1, 1, 1, 1), stats.snapshot())
    }

    @Test fun repeatedUpdatesOfTheSameKeyAreIdempotent() {
        val stats = OutgoingMessageStatsAccumulator()
        val original = Entry("id:42", isText = true, bodyContent = "hello😀")
        assertTrue(stats.upsert(original))
        repeat(100) { assertFalse(stats.upsert(original.copy())) }
        assertEquals(Snapshot(totalMessages = 1, textMessages = 1, textCharacters = 6), stats.snapshot())
    }

    @Test fun contentUpdatesSubtractTheOldCharacterCountBeforeAddingTheNewOne() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.upsert(Entry("id:42", isText = true, bodyContent = "a😀𠮷"))
        assertTrue(stats.upsert(Entry("id:42", isText = true, bodyContent = "长文本\nhello")))
        assertEquals(Snapshot(totalMessages = 1, textMessages = 1, textCharacters = 9), stats.snapshot())
        assertTrue(stats.upsert(Entry("id:42", isText = true)))
        assertEquals(Snapshot(totalMessages = 1, textMessages = 1), stats.snapshot())
    }

    @Test fun changingMessageTypeReplacesRatherThanAddsItsContribution() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.upsert(Entry("id:42", isText = true, bodyContent = "hello"))
        stats.upsert(Entry("id:42", isEmoji = true, bodyContent = "<emoji/>"))
        assertEquals(Snapshot(totalMessages = 1, emojiMessages = 1), stats.snapshot())
        stats.upsert(Entry("id:42", isFile = true))
        assertEquals(Snapshot(totalMessages = 1, fileMessages = 1), stats.snapshot())
    }

    @Test fun changedContentCanMoveBetweenNonexclusiveMessageCategories() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.upsert(Entry("id:42", isTransfer = true))
        stats.upsert(Entry("id:42", isRedPacket = true, isFile = true))
        assertEquals(Snapshot(totalMessages = 1, redPacketMessages = 1, fileMessages = 1), stats.snapshot())
        stats.upsert(Entry("id:42", isText = true, bodyContent = "x", isTransfer = true, isRedPacket = true))
        assertEquals(Snapshot(1, 1, 1, 0, 1, 1, 0), stats.snapshot())
    }

    @Test fun deletionRemovesTheLastStoredContributionAfterUpdates() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.upsert(Entry("kept", isEmoji = true))
        stats.upsert(Entry("deleted", isText = true, bodyContent = "old"))
        stats.upsert(Entry("deleted", isTransfer = true, isRedPacket = true, isFile = true))
        assertTrue(stats.remove("deleted"))
        assertEquals(Snapshot(totalMessages = 1, emojiMessages = 1), stats.snapshot())
        assertTrue(stats.remove("kept"))
        assertEquals(Snapshot(), stats.snapshot())
    }

    @Test fun missingAndRepeatedDeletionsLeaveCountersUnchanged() {
        val stats = OutgoingMessageStatsAccumulator()
        assertFalse(stats.remove("missing"))
        stats.upsert(Entry("present", isText = true, bodyContent = "x"))
        assertFalse(stats.remove("missing"))
        assertEquals(Snapshot(totalMessages = 1, textMessages = 1, textCharacters = 1), stats.snapshot())
        assertTrue(stats.remove("present"))
        assertFalse(stats.remove("present"))
        assertEquals(Snapshot(), stats.snapshot())
    }

    @Test fun fullReplacementDiscardsOldRowsAndEmptyReplacementResetsEveryCounter() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.replaceAll(listOf(Entry("old-text", isText = true, bodyContent = "old"), Entry("old-file", isFile = true)))
        stats.replaceAll(listOf(Entry("new-emoji", isEmoji = true), Entry("new-transfer", isTransfer = true)))
        assertFalse(stats.remove("old-text"))
        assertFalse(stats.remove("old-file"))
        assertEquals(Snapshot(totalMessages = 2, emojiMessages = 1, transferMessages = 1), stats.snapshot())
        stats.replaceAll(emptyList())
        assertFalse(stats.remove("new-emoji"))
        assertEquals(Snapshot(), stats.snapshot())
    }

    @Test fun duplicateKeysInFullReplacementKeepOnlyTheirFinalContribution() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.replaceAll(listOf(
            Entry("same", isText = true, bodyContent = "first"),
            Entry("other", isText = true, bodyContent = "😀"),
            Entry("same", isFile = true),
            Entry("same", isEmoji = true)
        ))
        assertEquals(Snapshot(totalMessages = 2, textMessages = 1, textCharacters = 1, emojiMessages = 1), stats.snapshot())
        assertTrue(stats.remove("same"))
        assertEquals(Snapshot(totalMessages = 1, textMessages = 1, textCharacters = 1), stats.snapshot())
    }

    @Test fun unicodeCountsCodePointsRatherThanUtf16UnitsOrGraphemeClusters() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.upsert(Entry("unicode", isText = true, bodyContent = "A中😀𠮷e\u0301👩\u200D💻"))
        stats.upsert(Entry("unpaired-surrogate", isText = true, bodyContent = "x\uD83Dy"))
        stats.upsert(Entry("non-text", bodyContent = "😀𠮷"))
        assertEquals(Snapshot(totalMessages = 3, textMessages = 2, textCharacters = 12), stats.snapshot())
    }

    @Test fun newDayRebuildRemovesPreviousDayContributionsEvenWhenIdsAreReused() {
        val stats = OutgoingMessageStatsAccumulator()
        stats.replaceAll(listOf(Entry("id:42", isText = true, bodyContent = "yesterday"), Entry("id:43", isFile = true)))
        stats.replaceAll(listOf(Entry("id:42", isEmoji = true)))
        assertEquals(Snapshot(totalMessages = 1, emojiMessages = 1), stats.snapshot())
        assertFalse(stats.remove("id:43"))
        stats.upsert(Entry("id:44", isText = true, bodyContent = "今日😀"))
        assertEquals(Snapshot(totalMessages = 2, textMessages = 1, textCharacters = 3, emojiMessages = 1), stats.snapshot())
    }

    @Test fun mixedOperationsMatchAnIndependentFullFoldReference() {
        val stats = OutgoingMessageStatsAccumulator()
        val reference = LinkedHashMap<String, Entry>()
        val random = Random(4189L)
        val bodies = listOf("", "你好", "a😀𠮷", "e\u0301", "\n", "👩\u200D💻")
        repeat(4000) { step ->
            val key = "id:${random.nextInt(64)}"
            when (random.nextInt(6)) {
                0 -> { stats.remove(key); reference.remove(key) }
                1 -> {
                    val rows = List(random.nextInt(24)) { index ->
                        Entry("id:${index % 9}", random.nextBoolean(), bodies[random.nextInt(bodies.size)],
                            random.nextBoolean(), random.nextBoolean(), random.nextBoolean(), random.nextBoolean())
                    }
                    stats.replaceAll(rows)
                    reference.clear()
                    rows.forEach { reference[it.key] = it }
                }
                else -> {
                    val row = Entry(key, random.nextBoolean(), bodies[random.nextInt(bodies.size)],
                        random.nextBoolean(), random.nextBoolean(), random.nextBoolean(), random.nextBoolean())
                    stats.upsert(row)
                    reference[key] = row
                }
            }
            val expected = Snapshot(
                totalMessages = reference.size.toLong(),
                textMessages = reference.values.count { it.isText }.toLong(),
                textCharacters = reference.values.filter { it.isText }.sumOf {
                    it.bodyContent.codePointCount(0, it.bodyContent.length).toLong()
                },
                emojiMessages = reference.values.count { it.isEmoji }.toLong(),
                transferMessages = reference.values.count { it.isTransfer }.toLong(),
                redPacketMessages = reference.values.count { it.isRedPacket }.toLong(),
                fileMessages = reference.values.count { it.isFile }.toLong()
            )
            assertEquals("step=$step", expected, stats.snapshot())
        }
    }
}
