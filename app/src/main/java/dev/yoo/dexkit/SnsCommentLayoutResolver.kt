package dev.yoo.dexkit

import dev.yoo.compat.SnsCommentLayout
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Modifier
import java.util.LinkedList

/** Comment-only resolver. Hook callbacks can read ready fields or enqueue a Class, never run a probe. */
class SnsCommentLayoutResolver(private val context: FeatureContext) {
    private data class Snapshot(val key: String, val loader: ClassLoader, val layout: SnsCommentLayout)
    private data class Request(val key: String, val loader: ClassLoader, val observed: Class<*>?)

    @Volatile private var snapshot: Snapshot? = null
    @Volatile private var open = true
    @Volatile private var request: Request? = null
    private var sequence = 0L
    private var attemptedKey = ""
    private var attemptedLoader: ClassLoader? = null
    private val attemptedTypes = HashSet<Class<*>>()
    private val lock = Any()

    fun warmup() { enqueue(currentKey(), null) }

    fun ready(): SnsCommentLayout? {
        val key = currentKey()
        val current = snapshot
        if (open && key.isNotBlank() && current?.key == key && current.loader === context.hostClassLoader()) {
            return current.layout
        }
        enqueue(key, null)
        return null
    }

    /** Caller has already established a unique concrete type in SnsObject.CommentUserList. No node is retained. */
    fun observeCommentClass(type: Class<*>) { enqueue(currentKey(), type) }

    fun close() = synchronized(lock) {
        open = false
        snapshot = null
        request = null
        attemptedTypes.clear()
    }

    private fun currentKey(): String = if (!open) "" else
        DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader(), SnsCommentLayout.SCHEMA)

    private fun enqueue(key: String, observed: Class<*>?) = synchronized(lock) {
        if (!open || key.isBlank()) return@synchronized
        val loader = context.hostClassLoader()
        snapshot?.let { if (it.key == key && it.loader === loader) return@synchronized }
        val previous = request
        if (previous?.key == key && previous.loader === loader &&
            (observed == null || previous.observed === observed)) return@synchronized
        val next = Request(key, loader, observed)
        request = next
        // Each new request can restore its cache even after a runtime changes away and back.
        sequence++
        val taskKey = "sns_anti_recall:comment_layout:${System.identityHashCode(this)}:$sequence:$key"
        DexInstallScheduler.schedule(taskKey, "朋友圈评论字段布局") { resolve(next) }
    }

    private fun resolve(expected: Request): Boolean {
        if (!isCurrent(expected)) return false
        var probingType: Class<*>? = null
        try {
            val snsClass = KavaReflector.loadClass(SNS_OBJECT, expected.loader) ?: return false
            val generic = genericCommentClass(snsClass)
            if (generic != null && expected.observed != null && generic !== expected.observed) return false
            val wanted = generic ?: expected.observed
            val prefs = DexMethodCache.prefs(context.hostContext(), "Yoo_sns_comment_layout_v2")
            val entry = DexCacheIdentity.entryKey(expected.key, "layout")
            val descriptor = prefs.getString(entry, null)
            val restored = SnsCommentLayout.restore(descriptor, expected.loader)?.takeIf {
                wanted == null || it.nodeClass() === wanted
            }
            if (restored != null) return publish(expected, restored)
            if (descriptor != null && isCurrent(expected)) prefs.edit().remove(entry).apply()
            // Both supplied APKs preserve the CommentUserList generic. A stripped future APK may only
            // supply its concrete Class through the existing list callback; that first write is skipped.
            val type = wanted ?: return false
            if (KavaReflector.loadClass(type.name, expected.loader) !== type) return false
            val firstAttempt = synchronized(lock) {
                if (!isCurrent(expected)) return@synchronized false
                if (attemptedKey != expected.key || attemptedLoader !== expected.loader) {
                    attemptedKey = expected.key
                    attemptedLoader = expected.loader
                    attemptedTypes.clear()
                }
                attemptedTypes.add(type)
            }
            if (!firstAttempt) return false
            probingType = type
            // A null semantic proof is terminal for this runtime/type; scheduler retries stay empty.
            val layout = SnsCommentLayout.probe(type) ?: return false
            if (!isCurrent(expected)) return false
            prefs.edit().putString(entry, layout.descriptor()).apply()
            return publish(expected, layout)
        } catch (failure: Throwable) {
            // A thrown serializer/budget failure may be transient. Reuse only the scheduler's finite retry.
            synchronized(lock) {
                if (attemptedKey == expected.key && attemptedLoader === expected.loader) {
                    probingType?.let { attemptedTypes.remove(it) }
                }
            }
            DexInstallScheduler.rethrowIfCancelled(failure)
            HLog.e("[Yoo:SnsCommentLayout] 评论协议字段验证失败", failure)
            return false
        }
    }

    private fun publish(expected: Request, layout: SnsCommentLayout): Boolean = synchronized(lock) {
        if (!isCurrent(expected)) return@synchronized false
        snapshot = Snapshot(expected.key, expected.loader, layout)
        true
    }

    private fun isCurrent(expected: Request): Boolean = open && request === expected &&
        context.hostClassLoader() === expected.loader && currentKey() == expected.key

    private fun genericCommentClass(snsClass: Class<*>): Class<*>? {
        val field = KavaReflector.findDeclaredField(snsClass, "CommentUserList") ?: return null
        if (field.declaringClass !== snsClass || Modifier.isStatic(field.modifiers) || field.type != LinkedList::class.java) return null
        val signature = field.genericType as? ParameterizedType ?: return null
        if (signature.rawType != LinkedList::class.java || signature.actualTypeArguments.size != 1) return null
        return signature.actualTypeArguments.single() as? Class<*>
    }

    companion object {
        private const val SNS_OBJECT = "com.tencent.mm.protocal.protobuf.SnsObject"
    }
}
