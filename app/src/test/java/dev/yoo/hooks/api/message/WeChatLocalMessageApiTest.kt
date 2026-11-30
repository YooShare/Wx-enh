package dev.yoo.hooks.api.message

import dev.yoo.dexkit.DexFinder
import dev.yoo.utils.HLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Runs the real API against native-shaped fixtures via scripts/run_notice_fix_tests.py.
 * Reflection keeps this file compilable by regular Android test source compilation too;
 * the isolated fixture-only cases are skipped when that fixture classpath is absent.
 * Locator/cache correctness is intentionally outside the field-binding stub's coverage.
 */
class WeChatLocalMessageApiTest {
    private lateinit var finder: DexFinder
    private lateinit var storage: Any
    private lateinit var api: WeChatLocalMessageApi
    private val loggerMessages = ArrayList<String>()

    @Before
    fun setUp() {
        assumeTrue("Use the offline notice-fix runner for the native-shaped fixtures",
            runCatching {
                HLog::class.java.getField("errors")
                Class.forName(MESSAGE)
            }.isSuccess)
        resetEnvironment()
    }

    @Test
    fun exactMillisecondsUseNativeSettersAndReturnTheActualRowId() {
        setStatic(MESSAGE, "initialFlags", 32)
        val time = 1_700_000_000_123L

        assertEquals(9137L, api.insertSystemMessageAt(TALKER, CONTENT, time))
        val message = requireNotNull(field(storage, "lastInserted"))
        assertEquals(TALKER, field(message, "field_talker"))
        assertEquals(CONTENT, field(message, "field_content"))
        assertEquals(time, number(message, "field_createTime"))
        assertEquals(0L, number(message, "field_isSend"))
        assertEquals(6L, number(message, "field_status"))
        assertEquals(10000L, number(message, "field_type"))
        assertEquals(40L, number(message, "field_flag"))
        assertEquals(9137L, number(message, "field_msgId"))
        assertEquals(listOf("j1", "t1", "s1", "a1", "d1", "setType", "s0", "f1"),
            field(message, "setterCalls"))
        assertEquals(0L, staticNumber(CLOCK, "calls"))
    }

    @Test
    fun exactSecondsAreNormalizedWithoutCallingTheNativeClock() {
        assertEquals(9137L, api.insertSystemMessageAt(TALKER, CONTENT, 1_700_000_001L))
        assertEquals(1_700_000_001_000L,
            number(requireNotNull(field(storage, "lastInserted")), "field_createTime"))
        assertEquals(0L, staticNumber(CLOCK, "calls"))
    }

    @Suppress("DEPRECATION")
    @Test
    fun exactInsertionAndCompatibilityAliasWorkWithoutAClockMethod() {
        setField(finder, "clockEnabled", false)
        assertTrue(api.installCreateTimeHook())
        assertTrue(api.isAvailable())
        assertEquals(null, finder.localMessageCreateTimeMethod)
        assertEquals(9137L, api.insertSystemMessageAt(TALKER, CONTENT, 1_700_000_000_124L))
        assertEquals(1_700_000_000_124L,
            number(requireNotNull(field(storage, "lastInserted")), "field_createTime"))
        assertEquals(0L, staticNumber(CLOCK, "calls"))
    }

    @Test
    fun zeroAndNegativeInsertAcknowledgementsAreFailuresWithRecordedCauses() {
        for (result in listOf(0L, -1L)) {
            resetEnvironment()
            setField(storage, "insertResult", result)
            assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
            assertEquals(1L, number(storage, "insertCalls"))
            val entry = errors().last()
            assertTrue(field(entry, "message").toString().contains("stage=insert"))
            val failure = field(entry, "failure") as Throwable
            assertTrue(failure.message.orEmpty().contains("result=$result"))
            assertTrue(loggerMessages.isNotEmpty())
        }
    }

    @Test
    fun thrownInsertFailureReturnsZeroAndRetainsTheRootCause() {
        val sentinel = IllegalStateException("storage insert sentinel")
        setField(storage, "insertFailure", sentinel)

        assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
        assertEquals(1L, number(storage, "insertCalls"))
        assertLoggedCause("stage=insert", sentinel)
    }

    @Test
    fun absentAndWrongTypeServicesFailBeforeAnyStorageInsert() {
        for (service in listOf(null, Any())) {
            resetEnvironment()
            setStatic(REGISTRY, "currentService", service)
            assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
            assertEquals(0L, number(storage, "insertCalls"))
            assertTrue(errors().isNotEmpty())
            assertNotNull(field(errors().last(), "failure"))
            assertTrue(field(errors().last(), "message").toString().contains("stage=service"))
        }
    }

    @Test
    fun absentStorageFailsBeforeInsertion() {
        val service = requireNotNull(staticField(REGISTRY, "currentService"))
        setField(service, "storage", null)
        assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
        assertEquals(0L, number(storage, "insertCalls"))
        assertTrue(field(errors().last(), "message").toString().contains("stage=storage"))
    }

    @Test
    fun everyRequiredSetterFailureStopsBeforeServiceLookupAndInsertion() {
        for (setter in listOf("j1", "t1", "s1", "a1", "d1", "setType", "s0", "f1")) {
            resetEnvironment()
            val sentinel = IllegalStateException("setter sentinel $setter")
            setStatic(MESSAGE, "failingSetter", setter)
            setStatic(MESSAGE, "setterFailure", sentinel)
            assertEquals(setter, 0L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
            assertEquals(setter, 0L, number(storage, "insertCalls"))
            assertEquals(setter, 0L, staticNumber(REGISTRY, "serviceGetterCalls"))
            assertLoggedCause("stage=fill MsgInfo", sentinel)
        }
    }

    @Test
    fun storedSortTimeComesFromTheValidatedNativeRowInsteadOfDisplayTime() {
        val row = storedRow()
        setField(storage, "storedMessage", row)
        val sequenceRow = storedRow().also { setField(it, "field_createTime", TIME + 999L) }
        setField(storage, "sequenceMessage", sequenceRow)

        assertEquals(TIME, api.getStoredMessageCreateTime(TALKER, SERVER_ID))
        assertEquals(TALKER, field(storage, "lastLookupTalker"))
        assertEquals(SERVER_ID, number(storage, "lastLookupServerId"))
        assertEquals(1L, number(storage, "lookupCalls"))
        assertEquals(0L, number(storage, "sequenceLookupCalls"))
        assertEquals(0L, number(row, "displayTimeReads"))
        assertEquals(0L, staticNumber(CLOCK, "calls"))
    }

    @Test
    fun storedSortTimeRejectsWrongSessionServerIdLocalIdAndInvalidTime() {
        val invalidRows: List<Pair<String, (Any) -> Unit>> = listOf(
            "session" to { row -> setField(row, "field_talker", "other@chatroom") },
            "server ID" to { row -> setField(row, "field_msgSvrId", SERVER_ID + 1L) },
            "zero local ID" to { row -> setField(row, "field_msgId", 0L) },
            "negative local ID" to { row -> setField(row, "field_msgId", -1L) },
            "zero sort time" to { row -> setField(row, "field_createTime", 0L) },
            "negative sort time" to { row -> setField(row, "field_createTime", -1L) }
        )
        for ((label, invalidate) in invalidRows) {
            val row = storedRow()
            invalidate(row)
            setField(storage, "storedMessage", row)
            assertEquals(label, 0L, api.getStoredMessageCreateTime(TALKER, SERVER_ID))
            assertEquals(label, 0L, number(row, "displayTimeReads"))
        }
        setField(storage, "storedMessage", null)
        assertEquals(0L, api.getStoredMessageCreateTime(TALKER, SERVER_ID))
    }

    @Test
    fun serviceAndStorageAreResolvedAgainAfterAnAccountSwitch() {
        assertEquals(9137L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
        val secondStorage = construct(STORAGE)
        setField(secondStorage, "insertResult", 24680L)
        setStatic(REGISTRY, "currentService", construct(SERVICE, secondStorage))

        assertEquals(24680L, api.insertSystemMessageAt(TALKER, CONTENT, TIME + 1L))
        assertEquals(1L, number(storage, "insertCalls"))
        assertEquals(1L, number(secondStorage, "insertCalls"))
        assertEquals(2L, staticNumber(REGISTRY, "serviceGetterCalls"))
        assertEquals(Class.forName("gp3.c4"), staticField(REGISTRY, "lastRequestedService"))
    }

    @Test
    fun ordinaryInsertionUsesTheNativeClockWhenAvailable() {
        assertEquals(9137L, api.insertSystemMessage(TALKER, CONTENT, TIME))
        assertEquals(staticNumber(CLOCK, "generatedTime"),
            number(requireNotNull(field(storage, "lastInserted")), "field_createTime"))
        assertEquals(1L, staticNumber(CLOCK, "calls"))
        assertEquals(TIME / 1000L, staticNumber(CLOCK, "lastSeconds"))
    }

    @Test
    fun emptyInputsAndInvalidExactTimesNeverReachStorage() {
        assertEquals(0L, api.insertSystemMessageAt(null, CONTENT, TIME))
        assertEquals(0L, api.insertSystemMessageAt(TALKER, "", TIME))
        assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, 0L))
        assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, -1L))
        assertEquals(0L, number(storage, "insertCalls"))
        assertTrue(errors().isNotEmpty())
    }

    @Test
    fun unavailableBindingsFailWithoutAcknowledgingAnInsert() {
        setField(finder, "bindingsEnabled", false)
        assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
        assertEquals(0L, number(storage, "insertCalls"))
        assertTrue(field(errors().last(), "message").toString().contains("stage=prepare"))
        val selectedProfile = requireNotNull(finder.hostProfile)
        val expectedHost = "host=${selectedProfile.versionName} (${selectedProfile.versionCode})"
        assertTrue(field(errors().last(), "message").toString().contains(expectedHost))

        resetEnvironment()
        api.ensureReady()
        val resolveCalls = number(finder, "resolveCalls")
        setField(finder, "hostProfile", null)
        assertTrue(!api.isAvailable())
        assertEquals(0L, api.insertSystemMessageAt(TALKER, CONTENT, TIME))
        assertEquals(0L, api.getStoredMessageCreateTime(TALKER, SERVER_ID))
        assertEquals(0L, number(storage, "insertCalls"))
        assertEquals(0L, staticNumber(REGISTRY, "serviceGetterCalls"))
        assertEquals(resolveCalls, number(finder, "resolveCalls"))
        assertTrue(errors().all { field(it, "message").toString().contains("host=unknown") })
    }

    private fun resetEnvironment() {
        for (name in listOf(MESSAGE, CLOCK, REGISTRY)) Class.forName(name).getMethod("reset").invoke(null)
        HLog::class.java.getMethod("reset").invoke(null)
        loggerMessages.clear()
        storage = construct(STORAGE)
        setStatic(REGISTRY, "currentService", construct(SERVICE, storage))
        finder = DexFinder::class.java.getDeclaredConstructor().newInstance()
        api = WeChatLocalMessageApi(finder, WeChatLocalMessageApi.Logger { loggerMessages.add(it) })
    }

    private fun storedRow(): Any = construct(MESSAGE).also {
        setField(it, "field_talker", TALKER)
        setField(it, "field_msgSvrId", SERVER_ID)
        setField(it, "field_msgId", 881L)
        setField(it, "field_createTime", TIME)
        setField(it, "shareDisplayTime", TIME + 999_999L)
    }

    private fun assertLoggedCause(stage: String, expected: Throwable) {
        val entry = errors().last()
        assertTrue(field(entry, "message").toString().contains(stage))
        var cause = field(entry, "failure") as Throwable
        while (cause.cause != null) cause = requireNotNull(cause.cause)
        assertSame(expected, cause)
    }

    private fun errors(): List<Any> =
        (HLog::class.java.getField("errors").get(null) as List<*>).filterNotNull()

    private fun construct(name: String, vararg args: Any): Any =
        Class.forName(name).constructors.single { it.parameterCount == args.size }.newInstance(*args)

    private fun field(target: Any, name: String): Any? = target.javaClass.getField(name).get(target)
    private fun setField(target: Any, name: String, value: Any?) = target.javaClass.getField(name).set(target, value)
    private fun number(target: Any, name: String): Long = (field(target, name) as Number).toLong()
    private fun staticField(type: String, name: String): Any? = Class.forName(type).getField(name).get(null)
    private fun setStatic(type: String, name: String, value: Any?) = Class.forName(type).getField(name).set(null, value)
    private fun staticNumber(type: String, name: String): Long = (staticField(type, name) as Number).toLong()

    companion object {
        private const val MESSAGE = "com.tencent.mm.storage.f9"
        private const val STORAGE = "com.tencent.mm.storage.g9"
        private const val SERVICE = "com.tencent.mm.plugin.messenger.foundation.h2"
        private const val REGISTRY = "zp0.j1"
        private const val CLOCK = "w41.ba"
        private const val TALKER = "fixture@chatroom"
        private const val CONTENT = "fixture recall notice"
        private const val TIME = 1_700_000_000_125L
        private const val SERVER_ID = 7_654_321_098_765L
    }
}
