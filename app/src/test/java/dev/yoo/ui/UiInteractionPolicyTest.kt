package dev.yoo.ui

import dev.yoo.product.FeatureCatalog
import dev.yoo.ui.FeatureUiPolicy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contracts against the production catalog and policies; callbacks simulate user taps only. */
class UiInteractionPolicyTest {
    private val directSwitchIds = listOf(
        FeatureCatalog.MOMENTS_ADS, FeatureCatalog.TERMINATE, FeatureCatalog.SCAN_CAMERA,
        FeatureCatalog.TYPING_REPORT_BLOCK, FeatureCatalog.EMOJI_SAVE,
        FeatureCatalog.CALL_MEDIA_LIMIT, FeatureCatalog.PROFILE_ID, FeatureCatalog.STATUS_TEXT_LIMIT
    )
    private val detailIds = listOf(
        FeatureCatalog.ANTI_RECALL, FeatureCatalog.SNS_ANTI_RECALL, FeatureCatalog.MUSIC,
        FeatureCatalog.SCHEDULE, FeatureCatalog.LOCAL_PLUGINS, FeatureCatalog.GESTURES,
        FeatureCatalog.INPUT_HINT, FeatureCatalog.GAME_EMOJI, FeatureCatalog.MESSAGE_TIME,
        FeatureCatalog.CHAT_TIME_STYLE
    )

    @Test
    fun catalogRetainsAllEighteenStableFeatureIds() {
        assertEquals(
            listOf(
                "anti_recall", "sns_anti_recall", "qq_music_order", "scheduled_task",
                "quick_terminate", "script_plugin", "swipe_quote", "remove_moments_ads",
                "input_hint", "fake_scan_camera", "block_typing_report", "emoji_save",
                "call_media_limit", "profile_id", "game_emoji_result", "yoo_message_time",
                "chat_time_style", "status_text_limit"
            ),
            FeatureCatalog.visibleIds()
        )
        assertEquals(18, FeatureCatalog.visibleIds().distinct().size)
        FeatureCatalog.visibleIds().forEach { assertTrue(FeatureCatalog.contains(it)) }
    }

    @Test
    fun exactlyEightDirectSwitchesLackDetails() {
        val actual = FeatureCatalog.visibleIds().filterNot { FeatureUiPolicy.hasDetails(it) }
        assertEquals(8, actual.size)
        assertEquals(directSwitchIds.toSet(), actual.toSet())
    }

    @Test
    fun exactlyTenKnownFeaturesHaveDetails() {
        val actual = FeatureCatalog.visibleIds().filter { FeatureUiPolicy.hasDetails(it) }
        assertEquals(10, actual.size)
        assertEquals(detailIds, actual)
    }

    @Test
    fun unknownAndEmptyFeatureIdsHaveNeitherDetailsNorHints() {
        listOf("unknown_feature", "", " ", "anti_recall ", "ANTI_RECALL").forEach { id ->
            assertFalse(id, FeatureCatalog.contains(id))
            assertFalse(id, FeatureUiPolicy.hasDetails(id))
            assertNull(id, FeatureUiPolicy.detailHint(id))
        }
    }

    @Test
    fun everyDetailFeatureShowsExactlyTheSingleTapHint() {
        detailIds.forEach { id ->
            assertTrue(id, FeatureUiPolicy.hasDetails(id))
            assertEquals(id, "单击", FeatureUiPolicy.detailHint(id))
        }
    }

    @Test
    fun allEightDirectSwitchesHaveNoDetailHint() {
        directSwitchIds.forEach { id ->
            assertFalse(id, FeatureUiPolicy.hasDetails(id))
            assertNull(id, FeatureUiPolicy.detailHint(id))
        }
    }

    @Test
    fun queryingInteractionPolicyLeavesAllEighteenCatalogEntriesUntouched() {
        val original = FeatureCatalog.visibleIds()
        val snapshot = original.toList()
        repeat(3) {
            original.forEach { id ->
                FeatureUiPolicy.hasDetails(id)
                FeatureUiPolicy.detailHint(id)
            }
        }
        assertSame(original, FeatureCatalog.visibleIds())
        assertEquals(snapshot, FeatureCatalog.visibleIds())
        assertEquals(18, FeatureCatalog.visibleIds().size)
    }

    @Test
    fun arrangementKeepsStableSecondaryMiddlePrimaryOrder() {
        val primary = PageAction("保存", {})
        val secondary = PageAction("取消", {})
        val middle = PageAction("重置", {})
        repeat(3) {
            val actions = PageActionPolicy.arrange(primary, secondary, middle)
            assertEquals(listOf("取消", "重置", "保存"), actions.map { it.text })
            assertSame(secondary, actions[0])
            assertSame(middle, actions[1])
            assertSame(primary, actions[2])
        }
    }

    @Test
    fun primaryAppearsExactlyOnceAndAtTheEnd() {
        val primary = PageAction("应用", {})
        val actions = PageActionPolicy.arrange(
            primary, PageAction("取消", {}), PageAction("重置", {})
        )
        assertEquals(3, actions.size)
        assertEquals(1, actions.count { it === primary })
        assertSame(primary, actions.last())
    }

    @Test
    fun absentSecondaryRetainsMiddleThenPrimary() {
        val primary = PageAction("保存", {})
        val middle = PageAction("重置", {})
        val actions = PageActionPolicy.arrange(primary, middle = middle)
        assertEquals(2, actions.size)
        assertSame(middle, actions[0])
        assertSame(primary, actions[1])
    }

    @Test
    fun absentOptionalActionsLeaveTheOriginalPrimaryAndItsDefaults() {
        val primary = PageAction("完成", {})
        val actions = PageActionPolicy.arrange(primary)
        assertEquals(1, actions.size)
        assertSame(primary, actions.single())
        assertTrue(actions.single().enabled)
        assertFalse(actions.single().emphasized)
    }

    @Test
    fun blankActionsAreFilteredInEverySlot() {
        val actions = PageActionPolicy.arrange(
            PageAction("", {}), PageAction(" \t", {}), PageAction("\n", {})
        )
        assertTrue(actions.isEmpty())
    }

    @Test
    fun emptyOrWhitespaceSecondaryLeavesMiddleAndPrimary() {
        val primary = PageAction("保存", {})
        val middle = PageAction("重置", {})
        listOf("", " ", "\t\n").forEach { text ->
            val actions = PageActionPolicy.arrange(primary, PageAction(text, {}), middle)
            assertEquals(2, actions.size)
            assertSame(middle, actions[0])
            assertSame(primary, actions[1])
        }
    }

    @Test
    fun backPrimaryIsFilteredWithoutLosingSecondaryOrMiddle() {
        val secondary = PageAction("取消", {})
        val middle = PageAction("重置", {})
        val actions = PageActionPolicy.arrange(PageAction("返回", {}), secondary, middle)
        assertEquals(2, actions.size)
        assertSame(secondary, actions[0])
        assertSame(middle, actions[1])
    }

    @Test
    fun backSecondaryIsFilteredWithoutChangingRemainingOrder() {
        val primary = PageAction("保存", {})
        val middle = PageAction("重置", {})
        val actions = PageActionPolicy.arrange(primary, PageAction("返回", {}), middle)
        assertEquals(2, actions.size)
        assertSame(middle, actions[0])
        assertSame(primary, actions[1])
    }

    @Test
    fun backMiddleIsFilteredWithoutChangingRemainingOrder() {
        val primary = PageAction("保存", {})
        val secondary = PageAction("取消", {})
        val actions = PageActionPolicy.arrange(primary, secondary, PageAction("返回", {}))
        assertEquals(2, actions.size)
        assertSame(secondary, actions[0])
        assertSame(primary, actions[1])
    }

    @Test
    fun cancelAndResetAreRetainedRatherThanTreatedAsNavigation() {
        val primary = PageAction("保存", {})
        val secondary = PageAction("取消", {})
        val middle = PageAction("重置", {})
        val actions = PageActionPolicy.arrange(primary, secondary, middle)
        assertEquals(listOf(secondary, middle, primary), actions)
        assertSame(secondary, actions[0])
        assertSame(middle, actions[1])
    }

    @Test
    fun retainedCallbacksKeepTheirOriginalIdentity() {
        val primaryCallback: () -> Unit = { error("Only an explicit tap may invoke primary") }
        val secondaryCallback: () -> Unit = { error("Only an explicit tap may invoke secondary") }
        val middleCallback: () -> Unit = { error("Only an explicit tap may invoke middle") }
        val actions = PageActionPolicy.arrange(
            PageAction("保存", primaryCallback), PageAction("取消", secondaryCallback),
            PageAction("重置", middleCallback)
        )
        assertSame(secondaryCallback, actions[0].onClick)
        assertSame(middleCallback, actions[1].onClick)
        assertSame(primaryCallback, actions[2].onClick)
    }

    @Test
    fun oneSimulatedPrimaryTapInvokesOnlyItsCallbackExactlyOnce() {
        val calls = IntArray(3)
        val actions = PageActionPolicy.arrange(
            PageAction("保存", { calls[2]++ }), PageAction("取消", { calls[0]++ }),
            PageAction("重置", { calls[1]++ })
        )
        assertArrayEquals(intArrayOf(0, 0, 0), calls)
        actions.last().onClick()
        assertArrayEquals(intArrayOf(0, 0, 1), calls)
    }

    @Test
    fun eachSimulatedTapInvokesOnlyTheSelectedOriginalCallbackOnce() {
        val calls = IntArray(3)
        val actions = PageActionPolicy.arrange(
            PageAction("保存", { calls[2]++ }), PageAction("取消", { calls[0]++ }),
            PageAction("重置", { calls[1]++ })
        )
        assertArrayEquals(intArrayOf(0, 0, 0), calls)
        actions.forEachIndexed { index, action ->
            action.onClick()
            val expected = IntArray(3) { if (it <= index) 1 else 0 }
            assertArrayEquals(expected, calls)
        }
    }

    @Test
    fun repeatedArrangementNeverExecutesAnyCallback() {
        val calls = IntArray(3)
        val primary = PageAction("保存", { calls[2]++ })
        val secondary = PageAction("取消", { calls[0]++ })
        val middle = PageAction("重置", { calls[1]++ })
        repeat(5) {
            assertEquals(3, PageActionPolicy.arrange(primary, secondary, middle).size)
            assertArrayEquals(intArrayOf(0, 0, 0), calls)
        }
    }

    @Test
    fun filteredCallbacksStayUninvokedBeforeAndAfterARetainedActionTap() {
        val calls = IntArray(3)
        val actions = PageActionPolicy.arrange(
            PageAction("", { calls[2]++ }), PageAction("返回", { calls[0]++ }),
            PageAction("取消", { calls[1]++ })
        )
        assertEquals(1, actions.size)
        assertArrayEquals(intArrayOf(0, 0, 0), calls)
        actions.single().onClick()
        assertArrayEquals(intArrayOf(0, 1, 0), calls)
    }

    @Test
    fun enabledStatesArePreservedForEverySlotAndCombination() {
        for (secondaryEnabled in listOf(false, true)) {
            for (middleEnabled in listOf(false, true)) {
                for (primaryEnabled in listOf(false, true)) {
                    val primary = PageAction("保存", {}, enabled = primaryEnabled)
                    val secondary = PageAction("取消", {}, enabled = secondaryEnabled)
                    val middle = PageAction("重置", {}, enabled = middleEnabled)
                    val actions = PageActionPolicy.arrange(primary, secondary, middle)
                    assertEquals(3, actions.size)
                    assertEquals(
                        listOf(secondaryEnabled, middleEnabled, primaryEnabled),
                        actions.map { it.enabled }
                    )
                    assertSame(secondary, actions[0])
                    assertSame(middle, actions[1])
                    assertSame(primary, actions[2])
                }
            }
        }
    }

    @Test
    fun emphasizedStatesArePreservedForEverySlotAndCombination() {
        for (secondaryEmphasized in listOf(false, true)) {
            for (middleEmphasized in listOf(false, true)) {
                for (primaryEmphasized in listOf(false, true)) {
                    val primary = PageAction("保存", {}, emphasized = primaryEmphasized)
                    val secondary = PageAction("取消", {}, emphasized = secondaryEmphasized)
                    val middle = PageAction("重置", {}, emphasized = middleEmphasized)
                    val actions = PageActionPolicy.arrange(primary, secondary, middle)
                    assertEquals(3, actions.size)
                    assertEquals(
                        listOf(secondaryEmphasized, middleEmphasized, primaryEmphasized),
                        actions.map { it.emphasized }
                    )
                    assertSame(secondary, actions[0])
                    assertSame(middle, actions[1])
                    assertSame(primary, actions[2])
                }
            }
        }
    }


    @Test
    fun viewportReservesHeaderNavigationActionsAndLiftExactlyOnce() {
        val viewport = PageViewportPolicy.measure(
            height = 1_000, header = 100, bottom = 60, actions = 200,
            hasActions = true, desiredLift = 32, minimumContent = 72
        )
        assertEquals(100, viewport.header)
        assertEquals(60, viewport.bottom)
        assertEquals(736, viewport.actionLimit)
        assertEquals(32, viewport.actionLift)
        assertEquals(292, viewport.contentBottom)
        assertEquals(608, viewport.contentHeight)
        assertEquals(1_000, viewport.header + viewport.contentBottom + viewport.contentHeight)
    }

    @Test
    fun viewportWithoutActionsReservesOnlySafeNavigationArea() {
        val viewport = PageViewportPolicy.measure(1_000, 100, 60, 300, false, 32, 72)
        assertEquals(0, viewport.actionLimit)
        assertEquals(0, viewport.actionLift)
        assertEquals(60, viewport.contentBottom)
        assertEquals(840, viewport.contentHeight)
    }

    @Test
    fun viewportShrinksContentWhenActionColumnIsMeasured() {
        val plain = PageViewportPolicy.measure(1_000, 100, 60, 0, false, 32, 72)
        val covered = PageViewportPolicy.measure(1_000, 100, 60, 240, true, 32, 72)
        assertEquals(plain.contentHeight - 272, covered.contentHeight)
        assertEquals(100, covered.header)
        assertEquals(60 + 240 + 32, covered.contentBottom)
    }

    @Test
    fun tinyLandscapeViewportCapsActionColumnAndPreservesScrollableBody() {
        val viewport = PageViewportPolicy.measure(240, 64, 40, 200, true, 32, 72)
        assertEquals(36, viewport.actionLimit)
        assertEquals(32, viewport.actionLift)
        assertEquals(36 + 32 + 40, viewport.contentBottom)
        assertEquals(68, viewport.contentHeight)
    }

    @Test
    fun viewportClampsHeaderAndNavigationInsetsToTheWindow() {
        val viewport = PageViewportPolicy.measure(100, 120, 80, 40, true, 32, 72)
        assertEquals(100, viewport.header)
        assertEquals(0, viewport.bottom)
        assertEquals(0, viewport.actionLimit)
        assertEquals(0, viewport.contentHeight)
    }

    @Test
    fun viewportIgnoresActionMeasurementsWhenNoActionSlotExists() {
        val viewport = PageViewportPolicy.measure(480, 56, 24, 900, false, 64, 80)
        assertEquals(0, viewport.actionLimit)
        assertEquals(0, viewport.actionLift)
        assertEquals(24, viewport.contentBottom)
        assertEquals(400, viewport.contentHeight)
    }

    @Test
    fun viewportClampsDesiredLiftWithinAvailableHeight() {
        val viewport = PageViewportPolicy.measure(200, 20, 20, 30, true, 500, 40)
        assertEquals(40, viewport.actionLift)
        assertTrue(viewport.actionLimit >= 0)
        assertTrue(viewport.contentHeight >= 0)
        assertEquals(200, viewport.header + viewport.contentBottom + viewport.contentHeight)
    }

    @Test
    fun viewportGeometryNeverExceedsWindowAcrossSizesAndInsets() {
        for (height in 0..600 step 7) {
            for (header in listOf(0, 24, 64, 120, 640)) {
                for (bottom in listOf(0, 16, 48, 700)) {
                    for (actions in listOf(0, 32, 160, 900)) {
                        for (hasActions in listOf(false, true)) {
                            val viewport = PageViewportPolicy.measure(
                                height, header, bottom, actions, hasActions, 32, 72
                            )
                            assertTrue(viewport.header >= 0 && viewport.header <= height)
                            assertTrue(viewport.bottom >= 0)
                            assertTrue(viewport.actionLimit >= 0)
                            assertTrue(viewport.actionLift >= 0)
                            assertTrue(viewport.contentBottom >= viewport.bottom)
                            assertTrue(viewport.contentHeight >= 0)
                            assertTrue(viewport.header + viewport.contentBottom + viewport.contentHeight <= height)
                        }
                    }
                }
            }
        }
    }
}
