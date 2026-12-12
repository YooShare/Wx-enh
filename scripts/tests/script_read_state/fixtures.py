"""Counted Android/database/DexKit boundaries for the real ScriptReadState Kotlin source."""
KOTLIN = {
    'android/content/Context.kt': '''package android.content
import android.app.NotificationManager
open class Context {
    open val applicationContext: Context? get() = this
    val notifications = NotificationManager()
    open fun getSystemService(name: String): Any? = notifications
    companion object { const val NOTIFICATION_SERVICE = "notification" }
}
class ContentValues {
    val values = linkedMapOf<String, Any?>()
    fun put(name: String, value: String) { values[name] = value }
    fun put(name: String, value: Int) { values[name] = value }
}
''',
    'android/app/NotificationManager.kt': '''package android.app
class NotificationManager {
    var calls = 0
    var failure: Throwable? = null
    fun cancelAll() { calls++; failure?.let { throw it } }
}
''',
    'android/os/Handler.kt': '''package android.os
class Looper { companion object { fun getMainLooper() = Looper() } }
class Handler(looper: Looper) { fun post(action: Runnable) { action.run() } }
''',
    'android/widget/Toast.kt': '''package android.widget
import android.content.Context
class Toast {
    fun show() {}
    companion object {
        const val LENGTH_SHORT = 0
        fun makeText(context: Context, text: String, duration: Int) = Toast()
    }
}
''',
    'dev/yoo/hooks/core/FeatureContext.kt': '''package dev.yoo.hooks.core
import android.content.Context
import dev.yoo.tests.DexBridge
class FeatureContext(val app: Context, var loader: ClassLoader, val bridge: DexBridge) {
    fun hostContext() = app
    fun hostClassLoader() = loader
    fun dexKitBridge() = bridge
}
object DexInstallScheduler {
    var calls = 0
    var inLane = false
    fun runDexKitTask(task: Runnable) {
        calls++
        check(!inLane)
        inLane = true
        try { task.run() } finally { inLane = false }
    }
    fun rethrowIfCancelled(error: Throwable) {
        var cause: Throwable? = error
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        while (cause != null && seen.add(cause)) {
            if (cause is java.util.concurrent.CancellationException) throw cause
            if (cause is InterruptedException) {
                Thread.currentThread().interrupt()
                throw java.util.concurrent.CancellationException("interrupted").apply { initCause(error) }
            }
            cause = cause.cause
        }
    }
}
''',
    'dev/yoo/dexkit/DexMethodCache.kt': '''package dev.yoo.dexkit
import android.content.Context
import dev.yoo.hooks.core.DexInstallScheduler
import java.lang.reflect.Method
object DexMethodCache {
    var key = "runtime-A"
    var prefsCalls = 0
    var keyCalls = 0
    var loads = 0
    var saves = 0
    var clears = 0
    val entries = mutableMapOf<Pair<String, ClassLoader>, Method>()
    fun prefs(context: Context, name: String): Any { check(DexInstallScheduler.inLane); prefsCalls++; return this }
    fun runtimeKey(context: Context, loader: ClassLoader): String { check(DexInstallScheduler.inLane); keyCalls++; return key }
    fun load(prefs: Any, key: String, loader: ClassLoader, name: String): Method? {
        check(DexInstallScheduler.inLane); loads++; return entries[key to loader]
    }
    fun save(prefs: Any, key: String, name: String, method: Method) {
        check(DexInstallScheduler.inLane); saves++
        entries[key to dev.yoo.tests.Environment.context.loader] = method
    }
    fun clear(prefs: Any, key: String, name: String) { check(DexInstallScheduler.inLane); clears++ }
}
''',
    'org/luckypray/dexkit/query/FindMethod.kt': '''package org.luckypray.dexkit.query
import org.luckypray.dexkit.query.matchers.MethodMatcher
class FindMethod {
    lateinit var criteria: MethodMatcher
    fun matcher(value: MethodMatcher) { criteria = value }
}
''',
    'org/luckypray/dexkit/query/matchers/MethodMatcher.kt': '''package org.luckypray.dexkit.query.matchers
class MethodMatcher {
    var anchors = listOf<String>()
    fun usingEqStrings(vararg values: String) { anchors = values.toList() }
}
''',
    'dev/yoo/utils/Reflection.kt': '''package dev.yoo.utils
import java.lang.reflect.Method
import java.lang.reflect.Modifier
object HLog { val errors = mutableListOf<String>(); fun e(text: String, error: Throwable? = null) { errors += text } }
object KavaReflector {
    fun isStatic(method: Method) = Modifier.isStatic(method.modifiers)
    fun invokeOrThrow(method: Method, target: Any, vararg args: Any?): Any? = method.invoke(target, *args)
}
''',
    'dev/yoo/hooks/api/model/WeChatMessage.kt': '''package dev.yoo.hooks.api.model
class WeChatMessage(val msgId: Long, var content: String, val type: Int = 34, val incoming: Boolean = true) {
    fun isVoice() = WeChatMessageTypes.isVoice(type)
    fun isIncoming() = incoming
}
object WeChatMessageTypes { fun isVoice(type: Int) = type and 65535 == 34 }
''',
    'dev/yoo/hooks/api/core/WeChatApis.kt': '''package dev.yoo.hooks.api.core
import dev.yoo.hooks.api.model.WeChatMessage
import dev.yoo.hooks.api.runtime.WeChatDatabaseApi
object WeChatApis {
    var databaseCalls = 0
    var db: WeChatDatabaseApi? = null
    val messages = MessageStore()
    fun database(): WeChatDatabaseApi? { databaseCalls++; return db }
    fun messageStore(): MessageStore? = messages
    fun message() = this
    fun conversations() = this
    fun getTotalUnreadCount(): Int = db?.rows?.values?.sumOf { (it["unReadCount"] as? Int) ?: 0 } ?: -1
}
class MessageStore {
    val messages = mutableMapOf<String, List<WeChatMessage>>()
    fun getRecentMessages(talker: String, limit: Int) = messages[talker].orEmpty().take(limit)
    fun getMessageById(id: Long) = messages.values.flatten().firstOrNull { it.msgId == id }
}
''',
    'dev/yoo/hooks/api/runtime/WeChatDatabaseApi.kt': '''package dev.yoo.hooks.api.runtime
import android.content.ContentValues
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.api.core.WeChatApis
import java.lang.reflect.Method
class WeChatDatabaseApi {
    var isReady = true
    var storage: Any? = null
    var storageCalls = 0
    var queries = 0
    var nativeVoiceSucceeds = true
    var fallbackSucceeds = true
    val failedTables = mutableSetOf<String>()
    val rows = linkedMapOf<String, MutableMap<String, Any?>>()
    data class Update(val table: String, val values: Map<String, Any?>, val where: String, val args: List<String>)
    val updates = mutableListOf<Update>()
    fun storageObjectForMethod(method: Method): Any? {
        check(DexInstallScheduler.inLane); storageCalls++
        return storage?.takeIf { method.declaringClass.isInstance(it) }
    }
    fun query(sql: String, args: Array<String>?): List<Map<String, Any?>> {
        queries++
        return if (args == null) rows.values.toList() else listOfNotNull(rows[args[0]])
    }
    fun update(table: String, values: ContentValues, where: String, args: Array<String>): Int {
        updates += Update(table, values.values.toMap(), where, args.toList())
        if (table == "rconversation") {
            val row = rows[args[0]] ?: return 0
            if (args.size > 1 && row["content"] != args[1]) return 0
            row.putAll(values.values)
            return 1
        }
        if (!fallbackSucceeds || table in failedTables) return 0
        val message = WeChatApis.messages.getMessageById(args[0].toLong()) ?: return 0
        if (message.content != args[1]) return 0
        message.content = values.values["content"] as String
        return 1
    }
    fun nativeMessageById(id: Long): Any? = WeChatApis.messages.getMessageById(id)
    fun updateNativeMessageContent(id: Long, content: String, message: Any): Boolean {
        if (!nativeVoiceSucceeds) return false
        WeChatApis.messages.getMessageById(id)?.content = content
        return true
    }
    fun messageTableForTalker(talker: String) = "message_shard"
    fun queryFirstString(sql: String, args: Array<String>, column: String) = rows[args[0]]?.get(column)?.toString().orEmpty()
}
''',
    'dev/yoo/tests/Environment.kt': '''package dev.yoo.tests
import android.content.Context
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import java.lang.reflect.Method
import org.luckypray.dexkit.query.FindMethod
class MethodResult(val method: Method) { fun getMethodInstance(loader: ClassLoader) = method }
class DexBridge {
    var calls = 0
    var methods = listOf<Method>()
    var failure: Throwable? = null
    fun findMethod(query: FindMethod): List<MethodResult> {
        check(DexInstallScheduler.inLane)
        check(query.criteria.anchors == listOf("updateUnreadByTalker %s", "unReadMuteCount", "atCount"))
        calls++; failure?.let { throw it }
        return methods.map(::MethodResult)
    }
}
open class NativeStorage {
    var calls = 0
    var success = true
    var failure: Throwable? = null
    fun markRead(talker: String): Boolean {
        calls++; failure?.let { throw it }
        if (success) WeChatApis.db?.rows?.get(talker)?.apply {
            this["unReadCount"] = 0; this["unReadMuteCount"] = 0; this["atCount"] = 0
            this["attrflag"] = ((this["attrflag"] as? Int) ?: 0) and 0x00100000.inv()
        }
        return success
    }
    fun anotherRead(talker: String): Boolean = markRead(talker)
    fun invalidRead(talker: String): Int = 1
}
object Environment {
    val bridge = DexBridge()
    val context = FeatureContext(Context(), object : ClassLoader() {}, bridge)
    val nativeMethod = NativeStorage::class.java.getDeclaredMethod("markRead", String::class.java)
}
'''
}
