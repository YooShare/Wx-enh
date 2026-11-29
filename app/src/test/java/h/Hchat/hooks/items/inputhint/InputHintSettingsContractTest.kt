package h.Hchat.hooks.items.inputhint

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.TimeZone

/** Tests the real template implementation and unchanged settings schema; no database access. */
class InputHintSettingsContractTest {
    @Test fun existingSettingsAndDefaultSwitchStatesRemainCompatible() {
        assertEquals("Hchat_input_hint_config", InputHintSettings.PREFS_NAME)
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
