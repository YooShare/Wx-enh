package dev.yoo.hooks.items.inputhint

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.TimeZone

/** Tests the real template implementation and unchanged settings schema; no database access. */
class InputHintSettingsContractTest {
    @Test fun existingSettingsAndDefaultSwitchStatesRemainCompatible() {
        assertEquals("Yoo_input_hint_config", InputHintSettings.PREFS_NAME)
        assertEquals("input_hint_enable", InputHintSettings.KEY_ENABLE)
        assertEquals("input_hint_template", InputHintSettings.KEY_TEMPLATE)
        assertEquals("input_hint_statistics_enable", InputHintSettings.KEY_STATISTICS_ENABLE)
        assertFalse(InputHintSettings.DEFAULT_ENABLE)
        assertTrue(InputHintSettings.DEFAULT_STATISTICS_ENABLE)
        assertEquals("今日已发\${totalMsg}条", InputHintSettings.DEFAULT_TEMPLATE)
    }

    @Test fun blankOrMissingTemplatesUseTheOriginalDefault() {
        for (value in listOf(null, "", " \n\t")) {
            assertEquals(InputHintSettings.DEFAULT_TEMPLATE, InputHintSettings.normalizeTemplate(value))
        }
        assertEquals("  保留周围空格  ", InputHintSettings.normalizeTemplate("  保留周围空格  "))
    }

    @Test fun allSevenStatisticsVariablesRenderTheirOwnValues() {
        val template = listOf(
            InputHintSettings.VAR_TOTAL_MESSAGES, InputHintSettings.VAR_TEXT_MESSAGES,
            InputHintSettings.VAR_TEXT_CHARACTERS, InputHintSettings.VAR_EMOJI_MESSAGES,
            InputHintSettings.VAR_TRANSFER_MESSAGES, InputHintSettings.VAR_RED_PACKET_MESSAGES,
            InputHintSettings.VAR_FILE_MESSAGES
        ).joinToString("|")
        assertEquals("7|2|123|1|3|4|5", InputHintSettings.renderTemplate(
            template, InputHintStats(7, 2, 123, 1, 3, 4, 5)
        ))
    }

    @Test fun repeatedVariablesAreAllReplacedAndUnknownTokensStayAsWritten() {
        assertEquals("12/12/\${unknown}", InputHintSettings.renderTemplate(
            "\${totalMsg}/\${totalMsg}/\${unknown}", InputHintStats(totalMessages = 12)
        ))
    }

    @Test fun literalUnicodeAndLineBreaksSurviveRendering() {
        val literal = "今日🎵\n已发：\${totalMsg}；𠮷 / é"
        assertEquals("今日🎵\n已发：3；𠮷 / é", InputHintSettings.renderTemplate(
            literal, InputHintStats(totalMessages = 3)
        ))
    }

    @Test fun zeroAndLargeCountsKeepLongPrecision() {
        assertEquals("今日已发0条", InputHintSettings.renderTemplate("", InputHintStats()))
        assertEquals(Long.MAX_VALUE.toString(), InputHintSettings.renderTemplate(
            InputHintSettings.VAR_TEXT_CHARACTERS, InputHintStats(textCharacters = Long.MAX_VALUE)
        ))
    }

    @Test fun templateReadsTheExistingPreferenceKeyAndNormalizesItsValue() {
        for ((stored, expected) in listOf(null to InputHintSettings.DEFAULT_TEMPLATE,
                "" to InputHintSettings.DEFAULT_TEMPLATE, "自定义\${fileMsg}" to "自定义\${fileMsg}")) {
            val prefs = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
                arrayOf(SharedPreferences::class.java)) { _, method, args ->
                check(method.name == "getString")
                assertEquals(InputHintSettings.KEY_TEMPLATE, args!![0])
                assertEquals(InputHintSettings.DEFAULT_TEMPLATE, args[1])
                stored
            } as SharedPreferences
            assertEquals(expected, InputHintSettings.template(prefs))
        }
    }

    @Test fun idleEmptyInputShowsCustomHintAndKeepsNativeHintForRestore() {
        val decision = InputHintSettings.decideHintForInput(
            enabled = true,
            inputEmpty = true,
            currentHint = "可按住 转文字",
            ownership = InputHintOwnership("可按住 转文字"),
            customHint = "今日已发3条"
        )
        assertTrue(decision.shouldWrite)
        assertEquals("可按住 转文字", decision.ownership.nativeHint)
        assertEquals("今日已发3条", decision.ownership.appliedHint)
        assertEquals("今日已发3条", decision.valueToWrite)
    }

    @Test fun lateHostHintWriteWhileIdleIsInterceptedAndRemembered() {
        val decision = InputHintSettings.decideHostHintWrite(
            enabled = true,
            inputEmpty = true,
            currentHint = "今日已发3条",
            requestedHint = "可按住 转文字",
            ownership = InputHintOwnership("原生旧提示", "今日已发3条"),
            customHint = "今日已发4条"
        )
        assertTrue(decision.shouldWrite)
        assertEquals("可按住 转文字", decision.ownership.nativeHint)
        assertEquals("今日已发4条", decision.ownership.appliedHint)
        assertEquals("今日已发4条", decision.valueToWrite)
    }

    @Test fun nonEmptyInputLetsHostHintThroughAndClearingReclaimsCustomHint() {
        val native = InputHintSettings.decideHostHintWrite(
            enabled = true,
            inputEmpty = false,
            currentHint = "今日已发3条",
            requestedHint = "可按住 转文字",
            ownership = InputHintOwnership("原生旧提示", "今日已发3条"),
            customHint = "今日已发4条"
        )
        assertFalse(native.shouldWrite)
        assertEquals("可按住 转文字", native.valueToWrite)
        assertEquals("可按住 转文字", native.ownership.nativeHint)
        assertNull(native.ownership.appliedHint)

        val cleared = InputHintSettings.decideHintForInput(
            enabled = true,
            inputEmpty = true,
            currentHint = native.valueToWrite,
            ownership = native.ownership,
            customHint = "今日已发4条"
        )
        assertTrue(cleared.shouldWrite)
        assertEquals("今日已发4条", cleared.valueToWrite)
        assertEquals("可按住 转文字", cleared.ownership.nativeHint)
    }

    @Test fun footerSetterBeforeAndAfterStagesKeepOneConsistentOwnershipState() {
        val before = InputHintSettings.decideHostHintWrite(
            enabled = true,
            inputEmpty = true,
            currentHint = "原生提示",
            requestedHint = "可按住 转文字",
            ownership = InputHintOwnership("原生提示"),
            customHint = "模块提示"
        )
        assertTrue(before.shouldWrite)
        assertEquals("模块提示", before.valueToWrite)
        val after = InputHintSettings.decideHostHintWrite(
            enabled = true,
            inputEmpty = true,
            currentHint = "模块提示",
            requestedHint = before.valueToWrite,
            ownership = before.ownership,
            customHint = "模块提示"
        )
        assertFalse(after.shouldWrite)
        assertEquals("可按住 转文字", after.ownership.nativeHint)
        assertEquals("模块提示", after.ownership.appliedHint)
    }

    @Test fun footerSetterAfterStageReclaimsCustomWhenHostClearsInput() {
        val beforeWhileTyping = InputHintSettings.decideHostHintWrite(
            enabled = true,
            inputEmpty = false,
            currentHint = "模块提示",
            requestedHint = "可按住 转文字",
            ownership = InputHintOwnership("原生提示", "模块提示"),
            customHint = "模块提示"
        )
        assertFalse(beforeWhileTyping.shouldWrite)
        val afterClear = InputHintSettings.decideHostHintWrite(
            enabled = true,
            inputEmpty = true,
            currentHint = "可按住 转文字",
            requestedHint = beforeWhileTyping.valueToWrite,
            ownership = beforeWhileTyping.ownership,
            customHint = "模块提示"
        )
        assertTrue(afterClear.shouldWrite)
        assertEquals("模块提示", afterClear.valueToWrite)
        assertEquals("可按住 转文字", afterClear.ownership.nativeHint)
    }

    @Test fun nonEmptyTextRestoresOnlyTheHintOwnedByTheModule() {
        val owned = InputHintSettings.decideHintForInput(
            enabled = true,
            inputEmpty = false,
            currentHint = "今日已发3条",
            ownership = InputHintOwnership("可按住 转文字", "今日已发3条"),
            customHint = "今日已发4条"
        )
        assertTrue(owned.shouldWrite)
        assertEquals("可按住 转文字", owned.valueToWrite)
        assertNull(owned.ownership.appliedHint)

        val hostOwned = InputHintSettings.decideHintForInput(
            enabled = true,
            inputEmpty = false,
            currentHint = "微信临时提示",
            ownership = InputHintOwnership("旧提示", "今日已发3条"),
            customHint = "今日已发4条"
        )
        assertFalse(hostOwned.shouldWrite)
        assertEquals("微信临时提示", hostOwned.valueToWrite)
        assertNull(hostOwned.ownership.appliedHint)
    }

    @Test fun disablingRestoresOwnedHintButNeverOverwritesLaterHostHint() {
        val owned = InputHintSettings.decideHintForInput(
            enabled = false,
            inputEmpty = true,
            currentHint = "今日已发3条",
            ownership = InputHintOwnership("可按住 转文字", "今日已发3条"),
            customHint = "今日已发4条"
        )
        assertTrue(owned.shouldWrite)
        assertEquals("可按住 转文字", owned.valueToWrite)
        assertNull(owned.ownership.appliedHint)

        val hostChanged = InputHintSettings.decideHintForInput(
            enabled = false,
            inputEmpty = true,
            currentHint = "微信刚设置的新提示",
            ownership = InputHintOwnership("旧提示", "今日已发3条"),
            customHint = "今日已发4条"
        )
        assertFalse(hostChanged.shouldWrite)
        assertEquals("微信刚设置的新提示", hostChanged.valueToWrite)
        assertNull(hostChanged.ownership.appliedHint)
    }

    @Test fun nativeNullHintCanBeRestoredAfterModuleHint() {
        val shown = InputHintSettings.decideHintForInput(
            enabled = true,
            inputEmpty = true,
            currentHint = null,
            ownership = InputHintOwnership(null),
            customHint = "自定义提示"
        )
        assertTrue(shown.shouldWrite)
        val restored = InputHintSettings.decideHintForInput(
            enabled = false,
            inputEmpty = true,
            currentHint = "自定义提示",
            ownership = shown.ownership,
            customHint = "自定义提示"
        )
        assertTrue(restored.shouldWrite)
        assertNull(restored.valueToWrite)
    }

    @Test fun naturalDayFollowsTheLocalTimezoneRatherThanUtc() {
        val previous = TimeZone.getDefault()
        try {
            val time = Instant.parse("2026-11-26T16:00:00Z").toEpochMilli()
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            assertEquals("2026-11-27", InputHintSettings.dayKey(time))
            assertEquals("2026-11-26", InputHintSettings.dayKey(time - 1))
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("2026-11-26", InputHintSettings.dayKey(time))
        } finally { TimeZone.setDefault(previous) }
    }
}
