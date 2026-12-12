package dev.yoo.hooks.items.script

import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.model.WeChatMessage
import dev.yoo.hooks.api.runtime.WeChatDatabaseApi
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.tests.Environment
import dev.yoo.tests.NativeStorage
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CancellationException

private var checks = 0
private fun verify(value: Boolean, message: String) {
    checks++
    check(value) { message }
}

private fun nextRuntime(): WeChatDatabaseApi {
    DexMethodCache.key = "runtime-${checks}-${DexMethodCache.keyCalls}"
    val database = WeChatDatabaseApi()
    database.storage = NativeStorage()
    WeChatApis.db = database
    WeChatApis.messages.messages.clear()
    Environment.bridge.methods = listOf(Environment.nativeMethod)
    Environment.bridge.failure = null
    return database
}

private fun WeChatDatabaseApi.conversation(
    talker: String, unread: Int = 1, content: String = "text", type: Int = 1,
    attr: Int = 0, redPacket: Int = 0
) {
    rows[talker] = linkedMapOf(
        "username" to talker, "unReadCount" to unread, "unReadMuteCount" to 0,
        "atCount" to 0, "attrflag" to attr, "hbMarkRed" to redPacket,
        "msgType" to type, "isSend" to 0, "content" to content
    )
}

private fun cancellation(action: () -> Any?, expected: CancellationException, message: String) {
    var thrown: Throwable? = null
    try { action() } catch (error: Throwable) { thrown = error }
    verify(thrown === expected, message)
}

fun main() {
    val context = Environment.context
    ScriptReadState.bind(context)
    ScriptReadState.bind(context)
    verify(DexMethodCache.prefsCalls == 0 && DexMethodCache.keyCalls == 0 &&
        DexInstallScheduler.calls == 0 && WeChatApis.databaseCalls == 0 &&
        Environment.bridge.calls == 0, "binding performs no cache, runtime, lane, DB or DEX work")
    val wa = WaReadContract()
    verify(!wa.clearUnread(null) && !wa.clearUnread(" "), "bridge rejects blank talkers")
    verify(WeChatApis.databaseCalls == 0, "blank bridge request performs no DB work")
    verify(!wa.clearUnread("alice"), "unavailable DB preserves false")
    var database = nextRuntime()
    database.isReady = false
    verify(!wa.clearUnread("alice"), "unready DB preserves false")
    verify(Environment.bridge.calls == 0, "unavailable and unready DB do not scan")
    database.isReady = true
    verify(wa.clearAllUnread(), "empty all-read preserves true when total is zero")
    verify(Environment.bridge.calls == 0, "empty all-read does not scan")

    database.conversation("alice")
    val firstStorage = database.storage as NativeStorage
    verify(wa.clearUnread(" alice "), "first explicit operation locates and invokes native entry")
    verify(firstStorage.calls == 1 && Environment.bridge.calls == 1 && DexMethodCache.saves == 1,
        "one explicit operation makes one lane-owned anchored scan and cache save")
    val loads = DexMethodCache.loads
    val storageCalls = database.storageCalls
    verify(wa.clearUnread("alice"), "second operation reuses native entry")
    verify(DexMethodCache.loads == loads && database.storageCalls == storageCalls && Environment.bridge.calls == 1,
        "same runtime reuses method and storage without preferences or scan")

    database = nextRuntime()
    database.conversation("bob")
    val secondStorage = database.storage as NativeStorage
    verify(wa.clearUnread("bob"), "runtime change locates current entry")
    verify(secondStorage.calls == 1 && firstStorage.calls == 2 && database.storageCalls == 1,
        "runtime change discards the previous storage even with identical declaring class")
    val scans = Environment.bridge.calls
    val savedKey = DexMethodCache.key + "|quick_mark_read_native_v1"
    context.loader = object : ClassLoader() {}
    DexMethodCache.entries[savedKey to context.loader] = Environment.nativeMethod
    val thirdStorage = NativeStorage()
    database.storage = thirdStorage
    verify(wa.clearUnread("bob"), "new loader restores matching descriptor cache")
    verify(Environment.bridge.calls == scans && thirdStorage.calls == 1 && secondStorage.calls == 1,
        "loader identity change discards old method/storage and restores cache without scan")

    database = nextRuntime()
    database.conversation("bad-cache")
    DexMethodCache.entries[(DexMethodCache.key + "|quick_mark_read_native_v1") to context.loader] =
        NativeStorage::class.java.getDeclaredMethod("invalidRead", String::class.java)
    val clears = DexMethodCache.clears
    verify(wa.clearUnread("bad-cache") && DexMethodCache.clears == clears + 1,
        "invalid cached shape is evicted before native method scan")

    database = nextRuntime()
    database.conversation("ambiguous")
    Environment.bridge.methods = listOf(Environment.nativeMethod,
        NativeStorage::class.java.getDeclaredMethod("anotherRead", String::class.java))
    val beforeAmbiguous = Environment.bridge.calls
    verify(!wa.clearUnread("ambiguous"), "ambiguous candidates fail closed")
    verify(Environment.bridge.calls == beforeAmbiguous + 1 && (database.storage as NativeStorage).calls == 0,
        "ambiguous entry never invokes storage")
    Environment.bridge.methods = listOf(Environment.nativeMethod)
    verify(wa.clearUnread("ambiguous"), "a later explicit request can retry a prior miss")
    verify(Environment.bridge.calls == beforeAmbiguous + 2, "retry occurs only on the next request")

    database = nextRuntime()
    database.conversation("error")
    Environment.bridge.failure = IllegalStateException("fixture scan failure")
    val beforeFailure = Environment.bridge.calls
    verify(!wa.clearUnread("error") && Environment.bridge.calls == beforeFailure + 1,
        "ordinary scan error returns false after one attempt")
    Environment.bridge.failure = null
    verify(wa.clearUnread("error"), "ordinary scan error leaves explicit retry possible")
    database = nextRuntime()
    database.conversation("cancel")
    val cancelled = CancellationException("cancel fixture")
    Environment.bridge.failure = InvocationTargetException(cancelled)
    cancellation({ wa.clearUnread("cancel") }, cancelled, "wrapped DexKit cancellation propagates unchanged")
    Environment.bridge.failure = null
    verify(wa.clearUnread("cancel"), "cancellation does not publish an unusable method")
    (database.storage as NativeStorage).failure = InvocationTargetException(cancelled)
    cancellation({ wa.clearUnread("cancel") }, cancelled, "reflection-wrapped native cancellation propagates unchanged")
    (database.storage as NativeStorage).failure = null
    database = nextRuntime()
    database.conversation("interrupt")
    Environment.bridge.failure = InvocationTargetException(InterruptedException("fixture interrupted"))
    var interrupted = false
    try { wa.clearUnread("interrupt") } catch (expected: CancellationException) { interrupted = Thread.currentThread().isInterrupted }
    verify(interrupted, "interruption becomes cancellation and restores interrupt flag")
    Thread.interrupted()

    database = nextRuntime()
    val voice = "sender:5000:0:\r\n"
    database.conversation("alerts", content = voice, type = 34, attr = 0x01100000, redPacket = 1)
    WeChatApis.messages.messages["alerts"] = listOf(WeChatMessage(42, voice))
    verify(wa.clearUnread("alerts"), "single read handles native unread, voice and conversation alerts")
    verify(database.rows["alerts"]?.get("hbMarkRed") == 0 && database.rows["alerts"]?.get("attrflag") == 0,
        "red packet, group collection and at-alert flags clear")
    verify(WeChatApis.messages.getMessageById(42)?.content == "sender:5000:1:\r\n" &&
        database.rows["alerts"]?.get("content") == "sender:5000:1:\r\n",
        "voice playback marker and conversation content change together, preserving CRLF")

    database = nextRuntime()
    database.nativeVoiceSucceeds = false
    database.failedTables += "message_shard"
    database.conversation("fallback", content = voice, type = 34)
    WeChatApis.messages.messages["fallback"] = listOf(WeChatMessage(43, voice))
    verify(wa.clearUnread("fallback"), "voice fallback tries shard then legacy message table")
    verify(database.updates.map { it.table }.take(2) == listOf("message_shard", "message") &&
        database.updates.take(2).all { it.where == "msgId=? AND content=?" && it.args == listOf("43", voice) },
        "voice fallback retains msgId plus original content compare-and-set contract")

    database = nextRuntime()
    database.nativeVoiceSucceeds = false
    database.fallbackSucceeds = false
    database.conversation("voice-fails", content = voice, type = 34)
    WeChatApis.messages.messages["voice-fails"] = listOf(WeChatMessage(44, voice))
    verify(!wa.clearUnread("voice-fails"), "voice failure keeps single-read false despite native success")

    database = nextRuntime()
    database.conversation("one")
    database.conversation("two")
    val notificationCalls = context.app.notifications.calls
    verify(wa.clearAllUnread(), "bridge all-read still checks zero total unread after native operations")
    verify((database.storage as NativeStorage).calls == 2 && context.app.notifications.calls == notificationCalls + 1,
        "all-read processes both targets and cancels host notifications once")
    database = nextRuntime()
    database.conversation("native-fails")
    (database.storage as NativeStorage).success = false
    verify(!wa.clearAllUnread(), "native failure preserves all-read false")
    verify(context.app.notifications.calls == notificationCalls + 1, "failed all-read does not clear notifications")
    database = nextRuntime()
    database.conversation("notification-cancel")
    context.app.notifications.failure = InvocationTargetException(cancelled)
    cancellation({ wa.clearAllUnread() }, cancelled, "notification cancellation is not swallowed")
    context.app.notifications.failure = null

    verify(ScriptReadState.playedVoiceContent("sender:5000:0") == "sender:5000:1", "voice marker without suffix")
    verify(ScriptReadState.playedVoiceContent("sender:5000:0:\n") == "sender:5000:1:\n", "voice marker preserves newline")
    verify(ScriptReadState.playedVoiceContent("sender:bad:0:") == null &&
        ScriptReadState.playedVoiceContent("sender:5000:1:") == null, "invalid duration and played voice stay unchanged")
    println("ScriptReadStateTest: PASS $checks assertions (real helper and extracted bridge methods; counted JVM boundaries)")
}
