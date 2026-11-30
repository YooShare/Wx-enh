package dev.yoo.hooks.items.scheduledtask

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Pure model + production occurrence gate tests. Never creates a host task or calls a sender. */
class YooScheduledTaskContractTest {
    private lateinit var previousZone: TimeZone

    @Before fun setUtc() {
        previousZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After fun restoreZone() { TimeZone.setDefault(previousZone) }

    private fun task(): ScheduledTaskItem = ScheduledTaskItem(
        id = "fixture-task", type = ScheduledTaskSettings.TYPE_TEXT, content = "hello %friendName%",
        mediaPaths = emptyList(), targetIds = listOf("fixture-friend", "fixture-group@chatroom"),
        planTime = BASE, repeatType = ScheduledTaskSettings.REPEAT_NONE, repeatDays = emptySet(),
        intervalSeconds = 2, mediaIntervalSeconds = 3, sendOnTimeout = true
    )

    private fun momentsTask(): ScheduledTaskItem = task().copy(
        id = "fixture-moments",
        type = ScheduledTaskSettings.TYPE_TEXT,
        content = "hello fixture",
        contentItems = listOf("hello fixture"),
        targetIds = emptyList(),
        targetType = ScheduledTaskSettings.TARGET_MOMENTS,
        momentsType = ScheduledTaskSettings.MOMENTS_TEXT,
        sendChannel = ScheduledTaskSettings.SEND_CHANNEL_MODULE
    )

    private fun objectForTask(): JSONObject = JSONArray(ScheduledTaskSettings.encodeTasks(listOf(task())))
        .getJSONObject(0)

    private fun parseObject(obj: JSONObject): List<ScheduledTaskItem> =
        ScheduledTaskSettings.parseTasks(JSONArray().put(obj).toString())

    private fun expectInvalid(action: () -> Unit) {
        try { action(); fail("Expected unsupported task to be rejected") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun defaultsStayDisabledAndDraftHasNoRecipientsOrPersistedTask() {
        val settings = ScheduledTaskSettings(null)
        assertFalse(settings.isEnabled())
        assertTrue(settings.tasks().isEmpty())
        val draft = ScheduledTaskSettings.newDraft(BASE)
        assertEquals(ScheduledTaskSettings.TARGET_CHAT, draft.targetType)
        assertEquals(ScheduledTaskSettings.SEND_CHANNEL_MODULE, draft.sendChannel)
        assertEquals(ScheduledTaskSettings.REPEAT_NONE, draft.repeatType)
        assertTrue(draft.targetIds.isEmpty())
        assertTrue(draft.content.isEmpty())
        assertEquals(BASE + 300_000L, draft.planTime)
        assertTrue(settings.tasks().isEmpty())
    }

    @Test fun everyChatContentTypeRoundTripsWithoutChangingOrderOrPayload() {
        val items = (ScheduledTaskSettings.TYPE_TEXT..ScheduledTaskSettings.TYPE_SELECTED_MESSAGE)
            .map { ScheduledTaskContentItem(it, "fixture-value-$it 中文 \"quote\" \\ &") }
        val normalized = ScheduledTaskSettings.normalizeForSave(task().copy(items = items))
        val restored = ScheduledTaskSettings.parseTasks(ScheduledTaskSettings.encodeTasks(listOf(normalized))).single()
        assertEquals(items, restored.items)
        assertEquals(items, ScheduledTaskSettings.normalizedItems(restored))
        assertEquals(task().targetIds, restored.targetIds)
    }

    @Test fun bothChatSendChannelsArePreserved() {
        for (channel in listOf(ScheduledTaskSettings.SEND_CHANNEL_MODULE, ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL)) {
            val restored = ScheduledTaskSettings.parseTasks(ScheduledTaskSettings.encodeTasks(listOf(task().copy(sendChannel = channel)))).single()
            assertEquals(channel, restored.sendChannel)
        }
    }

    @Test fun legacyChatWithSinglePlanAndOrderedContentStillImports() {
        val obj = JSONObject().put("id", "legacy").put("type", ScheduledTaskSettings.TYPE_TEXT)
            .put("content", "first").put("contentItems", JSONArray().put("first").put("second"))
            .put("targetIds", JSONArray().put("fixture-friend")).put("planTime", BASE)
        val restored = parseObject(obj).single()
        assertEquals(ScheduledTaskSettings.TARGET_CHAT, restored.targetType)
        assertEquals(ScheduledTaskSettings.SEND_CHANNEL_MODULE, restored.sendChannel)
        assertEquals(listOf(BASE), restored.planTimes)
        assertEquals(listOf("first", "second"), ScheduledTaskSettings.normalizedItems(restored).map { it.value })
    }

    @Test fun unknownExplicitTargetsAreSkippedInsteadOfBecomingChat() {
        for (target in listOf<Any>(2, -1, "bad", JSONObject.NULL, true, 0.5, JSONObject())) {
            val obj = objectForTask().put("targetType", target)
            assertTrue("Target must be skipped: $target", parseObject(obj).isEmpty())
        }
    }

    @Test fun badTargetDoesNotDiscardValidChatOrMomentsSiblingImports() {
        val valid = objectForTask()
        val moments = momentsTask().let { JSONArray(ScheduledTaskSettings.encodeTasks(listOf(it))).getJSONObject(0) }
        val unknown = objectForTask().put("id", "unknown").put("targetType", 88)
        val parsed = ScheduledTaskSettings.parseTasks(JSONArray().put(unknown).put(moments).put(valid).toString())
        assertEquals(listOf("fixture-moments", "fixture-task"), parsed.map { it.id })
    }

    @Test fun exportPreservesMomentsAndChatButExcludesUnknownTarget() {
        val encoded = ScheduledTaskSettings.encodeTasks(listOf(
            momentsTask(), task(), task().copy(id = "unknown", targetType = 7)
        ))
        val array = JSONArray(encoded)
        assertEquals(2, array.length())
        val moments = array.getJSONObject(0)
        assertEquals("fixture-moments", moments.getString("id"))
        assertEquals(ScheduledTaskSettings.TARGET_MOMENTS, moments.getInt("targetType"))
        assertEquals(ScheduledTaskSettings.MOMENTS_TEXT, moments.getInt("momentsType"))
        assertTrue(moments.getJSONArray("targetIds").length() == 0)
        val chat = array.getJSONObject(1)
        assertEquals("fixture-task", chat.getString("id"))
        assertEquals(ScheduledTaskSettings.TARGET_CHAT, chat.getInt("targetType"))
        assertFalse(chat.has("momentsType"))
    }

    @Test fun directSaveAndNormalizePreserveMomentsWithoutConvertingToChat() {
        val moments = momentsTask().copy(targetIds = listOf("unused-target"), sendChannel = ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL)
        val normalized = ScheduledTaskSettings.normalizeForSave(moments)
        assertEquals(ScheduledTaskSettings.TARGET_MOMENTS, normalized.targetType)
        assertEquals(ScheduledTaskSettings.SEND_CHANNEL_MODULE, normalized.sendChannel)
        assertTrue(normalized.targetIds.isEmpty())
        assertEquals("hello fixture", normalized.content)
        assertEquals(0, normalized.momentsType)
        ScheduledTaskSettings(null).saveTask(normalized)
    }

    @Test fun momentsContentFormsValidateTheirActualPayloads() {
        val imageA = java.io.File.createTempFile("yoo-moments-a", ".jpg").apply { writeBytes(byteArrayOf(1)) }
        val imageB = java.io.File.createTempFile("yoo-moments-b", ".jpg").apply { writeBytes(byteArrayOf(2)) }
        val video = java.io.File.createTempFile("yoo-moments", ".mp4").apply { writeBytes(byteArrayOf(3)) }
        try {
            val textOnly = momentsTask()
            assertNull(ScheduledTaskSettings.momentsValidationError(textOnly))
            val textImages = textOnly.copy(momentsType = ScheduledTaskSettings.MOMENTS_TEXT_IMAGE,
                items = listOf(ScheduledTaskContentItem(0, "caption"), ScheduledTaskContentItem(1, imageA.path),
                    ScheduledTaskContentItem(1, imageB.path)))
            assertNull(ScheduledTaskSettings.momentsValidationError(textImages))
            assertEquals(3, ScheduledTaskSettings.normalizedMomentsItems(textImages).size)
            val textVideo = textOnly.copy(momentsType = ScheduledTaskSettings.MOMENTS_TEXT_VIDEO,
                items = listOf(ScheduledTaskContentItem(0, "caption"), ScheduledTaskContentItem(2, video.path)))
            assertNull(ScheduledTaskSettings.momentsValidationError(textVideo))
            assertEquals(2, ScheduledTaskSettings.normalizedMomentsItems(textVideo).size)
            assertNull(ScheduledTaskSettings.momentsValidationError(textOnly.copy(momentsType = 3,
                items = listOf(ScheduledTaskContentItem(1, imageA.path)))))
            assertNull(ScheduledTaskSettings.momentsValidationError(textOnly.copy(momentsType = 4,
                items = listOf(ScheduledTaskContentItem(2, video.path)))))
            assertNotNull(ScheduledTaskSettings.momentsValidationError(textOnly.copy(content = "", contentItems = emptyList())))
            assertNotNull(ScheduledTaskSettings.momentsValidationError(textOnly.copy(momentsType = 1,
                items = listOf(ScheduledTaskContentItem(0, "caption")))))
            assertNotNull(ScheduledTaskSettings.momentsValidationError(textOnly.copy(momentsType = 2,
                items = listOf(ScheduledTaskContentItem(0, "caption"), ScheduledTaskContentItem(1, imageA.path)))))
            assertNotNull(ScheduledTaskSettings.momentsValidationError(textImages.copy(
                items = textImages.items + ScheduledTaskContentItem(ScheduledTaskSettings.TYPE_FILE, "bad"))))
            val tenImages = (1..10).map { ScheduledTaskContentItem(ScheduledTaskSettings.TYPE_IMAGE, imageA.path + "-$it") }
            assertEquals("朋友圈图片最多 9 张", ScheduledTaskSettings.momentsValidationError(
                textOnly.copy(momentsType = ScheduledTaskSettings.MOMENTS_IMAGE, items = tenImages)
            ))
            val missingPath = "/not-an-existing-media-file/yoo-moments.jpg"
            val missing = textOnly.copy(momentsType = ScheduledTaskSettings.MOMENTS_IMAGE,
                items = listOf(ScheduledTaskContentItem(ScheduledTaskSettings.TYPE_IMAGE, missingPath)))
            assertEquals("朋友圈媒体文件不存在，请重新选择", ScheduledTaskSettings.momentsValidationError(missing))
            val roundTrip = ScheduledTaskSettings.parseTasks(ScheduledTaskSettings.encodeTasks(listOf(missing))).single()
            assertEquals(missingPath, roundTrip.items.single().value)
        } finally {
            imageA.delete(); imageB.delete(); video.delete()
        }
    }

    @Test fun unknownContentTypesAreNeverCoercedToText() {
        val invalid = task().copy(items = listOf(ScheduledTaskContentItem(999, "must-stay-unsent")))
        assertFalse(ScheduledTaskSettings.isSupportedChatTask(invalid))
        assertTrue(ScheduledTaskSettings.normalizedItems(invalid).isEmpty())
        expectInvalid { ScheduledTaskSettings.normalizeForSave(invalid) }
        assertEquals(0, JSONArray(ScheduledTaskSettings.encodeTasks(listOf(invalid))).length())
        assertTrue(parseObject(objectForTask().put("type", 999)).isEmpty())
    }

    @Test fun aMalformedOrUnknownItemRejectsTheEntireImportedTask() {
        for (badItem in listOf<Any>(
            JSONObject().put("type", 999).put("value", "unknown"),
            JSONObject().put("type", "invalid").put("value", "unknown"),
            JSONObject().put("type", JSONObject.NULL).put("value", "unknown"),
            "not-an-object"
        )) {
            val items = JSONArray().put(JSONObject().put("type", 0).put("value", "valid-first")).put(badItem)
            assertTrue(parseObject(objectForTask().put("items", items)).isEmpty())
        }
        assertTrue(parseObject(objectForTask().put("items", JSONObject.NULL)).isEmpty())
        assertTrue(parseObject(objectForTask().put("items", "invalid")).isEmpty())
    }

    @Test fun unknownSendChannelsAndRepeatModesNeverFallBackToModuleOrOnce() {
        for (key in listOf("sendChannel", "repeatType")) {
            for (value in listOf<Any>(99, -1, "invalid", JSONObject.NULL, true, 0.2)) {
                assertTrue("$key=$value", parseObject(objectForTask().put(key, value)).isEmpty())
            }
        }
        expectInvalid { ScheduledTaskSettings.normalizeForSave(task().copy(sendChannel = 99)) }
        expectInvalid { ScheduledTaskSettings.normalizeForSave(task().copy(repeatType = 99)) }
    }

    @Test fun normalizationPreservesAllTargetsAndMultipleSortedPlanTimes() {
        val normalized = ScheduledTaskSettings.normalizeForSave(task().copy(
            remark = "  fixture remark  ", targetIds = listOf(" fixture-friend ", "fixture-group@chatroom", "fixture-friend", ""),
            planTimes = listOf(BASE + 3000, BASE, 0, BASE + 1000, BASE),
            intervalSeconds = 9999, mediaIntervalSeconds = -10,
            repeatDays = setOf(Calendar.MONDAY, Calendar.FRIDAY, -1, 99)
        ))
        assertEquals("fixture remark", normalized.remark)
        assertEquals(listOf("fixture-friend", "fixture-group@chatroom"), normalized.targetIds)
        assertEquals(listOf(BASE, BASE + 1000, BASE + 3000), normalized.planTimes)
        assertEquals(BASE, normalized.planTime)
        assertEquals(3600, normalized.intervalSeconds)
        assertEquals(0, normalized.mediaIntervalSeconds)
        assertEquals(setOf(Calendar.MONDAY, Calendar.FRIDAY), normalized.repeatDays)
    }

    @Test fun runningStateAndLastResultCountersRoundTrip() {
        val source = task().copy(status = ScheduledTaskSettings.STATUS_RUNNING, lastExecutedTime = BASE - 1,
            lastSuccessCount = 2, lastFailCount = 3)
        val restored = ScheduledTaskSettings.parseTasks(ScheduledTaskSettings.encodeTasks(listOf(source))).single()
        assertEquals(ScheduledTaskSettings.STATUS_RUNNING, restored.status)
        assertEquals(BASE - 1, restored.lastExecutedTime)
        assertEquals(2, restored.lastSuccessCount)
        assertEquals(3, restored.lastFailCount)
    }

    @Test fun emptyAndMalformedImportsStayEmpty() {
        for (value in listOf<String?>(null, "", " ", "{", "{}", "[null,1,\"x\",{}]")) {
            assertTrue(ScheduledTaskSettings.parseTasks(value).isEmpty())
        }
    }

    @Test fun duplicateOrderedMessagesAndFavoriteOrSnapshotPayloadsAreRetained() {
        val snapshot = "{\"fixture\":\"opaque snapshot\"}"
        val items = listOf(
            ScheduledTaskContentItem(0, "repeat"), ScheduledTaskContentItem(0, "repeat"),
            ScheduledTaskContentItem(7, "fixture-favorite"), ScheduledTaskContentItem(8, snapshot)
        )
        val restored = ScheduledTaskSettings.parseTasks(ScheduledTaskSettings.encodeTasks(listOf(task().copy(items = items)))).single()
        assertEquals(items, restored.items)
    }

    @Test fun legacyMediaPathsStillBecomeTheOriginalChatContentType() {
        val obj = JSONObject().put("id", "legacy-media").put("type", ScheduledTaskSettings.TYPE_IMAGE)
            .put("mediaPaths", JSONArray().put("fixture/a.jpg").put("fixture/b.jpg"))
            .put("planTime", BASE)
        val items = ScheduledTaskSettings.normalizedItems(parseObject(obj).single())
        assertEquals(listOf(1, 1), items.map { it.type })
        assertEquals(listOf("fixture/a.jpg", "fixture/b.jpg"), items.map { it.value })
    }

    @Test fun dailyRepeatRetainsTimeOfDayAndSeconds() {
        val next = ScheduledTaskSettings.calculateNextPlanTime(BASE + 17_000, 1, emptySet())
        assertEquals(BASE + 86_400_000L + 17_000L, next)
        val future = ScheduledTaskSettings.resolveNextPlanTime(BASE + 17_000, 1, emptySet(), BASE + 2 * 86_400_000L)
        assertEquals(BASE + 2 * 86_400_000L + 17_000L, future)
    }

    @Test fun firstWeeklyOccurrenceHonorsSelectedWeekdays() {
        // BASE is Monday, 2024-01-01 12:00:00 UTC.
        val next = ScheduledTaskSettings.resolveNextPlanTime(BASE, 2, setOf(Calendar.WEDNESDAY), BASE - 1000)
        assertEquals(BASE + 2 * 86_400_000L, next)
        val future = ScheduledTaskSettings.calculateNextPlanTime(next, 2, setOf(Calendar.MONDAY, Calendar.WEDNESDAY))
        assertEquals(BASE + 7 * 86_400_000L, future)
    }

    @Test fun onceKeepsExactTimestampWhilePlanListNormalizesIndependently() {
        assertEquals(BASE, ScheduledTaskSettings.resolveNextPlanTime(BASE, 0, emptySet(), BASE + 1000))
        val multi = task().copy(planTimes = listOf(BASE + 5000, BASE, BASE + 1000))
        assertEquals(listOf(BASE, BASE + 1000, BASE + 5000), ScheduledTaskSettings.normalizedPlanTimes(multi))
        assertEquals(listOf(BASE + 5000, BASE, BASE + 1000), multi.planTimes)
    }

    @Test fun policyAcceptsValidatedMomentsAndRejectsUnknownTargetOrRunningTask() {
        assertEquals(ScheduledTaskSchedulePolicy.Decision.DUE,
            ScheduledTaskSchedulePolicy.evaluate(momentsTask(), BASE, BASE))
        for (invalid in listOf(task().copy(targetType = 99), task().copy(type = 99),
            task().copy(sendChannel = 99), task().copy(status = ScheduledTaskSettings.STATUS_RUNNING))) {
            assertEquals(ScheduledTaskSchedulePolicy.Decision.STALE, ScheduledTaskSchedulePolicy.evaluate(invalid, BASE, BASE))
        }
    }

    @Test fun policyRejectsOldCallbacksAndANonNearestOccurrence() {
        assertEquals(ScheduledTaskSchedulePolicy.Decision.STALE,
            ScheduledTaskSchedulePolicy.evaluate(task().copy(planTime = BASE + 1000), BASE, BASE + 1000))
        val inconsistent = task().copy(planTimes = listOf(BASE - 1000, BASE))
        assertEquals(ScheduledTaskSchedulePolicy.Decision.STALE,
            ScheduledTaskSchedulePolicy.evaluate(inconsistent, BASE, BASE))
        assertEquals(ScheduledTaskSchedulePolicy.Decision.STALE,
            ScheduledTaskSchedulePolicy.evaluate(task(), 0, BASE))
    }

    @Test fun policyReschedulesWallClockRollbackInsteadOfSendingEarly() {
        assertEquals(ScheduledTaskSchedulePolicy.Decision.EARLY,
            ScheduledTaskSchedulePolicy.evaluate(task(), BASE, BASE - 1))
    }

    @Test fun policyKeepsTheMinuteGraceEvenWhenCatchUpIsOff() {
        val source = task().copy(sendOnTimeout = false)
        for (offset in listOf(0L, 1L, 59_999L, 60_000L)) {
            assertEquals(ScheduledTaskSchedulePolicy.Decision.DUE,
                ScheduledTaskSchedulePolicy.evaluate(source, BASE, BASE + offset))
        }
        assertEquals(ScheduledTaskSchedulePolicy.Decision.SKIP_MISSED,
            ScheduledTaskSchedulePolicy.evaluate(source, BASE, BASE + 60_001))
    }

    @Test fun policyOnceCatchUpEndsAtTheTenMinuteBoundary() {
        assertEquals(ScheduledTaskSchedulePolicy.Decision.DUE,
            ScheduledTaskSchedulePolicy.evaluate(task(), BASE, BASE + 599_999))
        assertEquals(ScheduledTaskSchedulePolicy.Decision.SKIP_MISSED,
            ScheduledTaskSchedulePolicy.evaluate(task(), BASE, BASE + 600_000))
    }

    @Test fun policyRepeatingCatchUpRemainsEligibleBeyondTenMinutesOnlyWhenEnabled() {
        for (repeat in listOf(1, 2)) {
            val repeating = task().copy(repeatType = repeat, repeatDays = setOf(Calendar.MONDAY))
            assertEquals(ScheduledTaskSchedulePolicy.Decision.DUE,
                ScheduledTaskSchedulePolicy.evaluate(repeating, BASE, BASE + 86_400_000))
            assertEquals(ScheduledTaskSchedulePolicy.Decision.SKIP_MISSED,
                ScheduledTaskSchedulePolicy.evaluate(repeating.copy(sendOnTimeout = false), BASE, BASE + 86_400_000))
        }
    }

    @Test fun textXmlAndAllMediaClassifiersPreserveTheirChatSemantics() {
        assertTrue(ScheduledTaskSettings.scheduledTypeUsesText(0))
        assertTrue(ScheduledTaskSettings.scheduledTypeUsesText(6))
        for (type in listOf(1, 2, 3, 4, 5, 7)) assertTrue(ScheduledTaskSettings.scheduledTypeUsesMedia(type))
        assertFalse(ScheduledTaskSettings.scheduledTypeUsesMedia(8))
        assertTrue(ScheduledTaskSettings.targetTypeIsValid(ScheduledTaskSettings.TARGET_MOMENTS))
        assertFalse(ScheduledTaskSettings.targetTypeIsValid(99))
        assertFalse(ScheduledTaskSettings.scheduledTypeIsValid(99))
    }

    companion object { private const val BASE = 1_704_110_400_000L }
}
