package dev.yoo.hooks.items.shortvideo

import android.os.Looper
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.compat.FinderDetailContract
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class FinderFeedDetailResolver private constructor(
    val runtimeKey: String,
    private val requestConstructor: Constructor<*>,
    private val contract: FinderDetailContract,
    private val dispatchMethod: Method?
) {
    private val cache = ConcurrentHashMap<String, CachedFeed>()

    fun resolve(objectId: String, objectNonceId: String, commentScene: Int): Any? {
        if (objectId.isBlank() || objectNonceId.isBlank()) return null
        if (Looper.myLooper() == Looper.getMainLooper()) {
            HLog.e("$TAG 不能在主线程等待视频号详情: objectId=$objectId")
            return null
        }
        val cacheKey = "$objectId|$objectNonceId"
        cache[cacheKey]?.takeIf { System.currentTimeMillis() - it.savedAt < CACHE_TTL_MS }?.let {
            return it.finderObject
        }
        cache.remove(cacheKey)

        val feedId = parseObjectId(objectId) ?: run {
            HLog.e("$TAG 视频号 objectId 无效: $objectId")
            return null
        }
        val scene = runCatching {
            val args = contract.arguments(feedId, objectNonceId,
                commentScene.takeIf { it > 0 } ?: DEFAULT_COMMENT_SCENE, System.identityHashCode(this))
            KavaReflector.newInstanceOrThrow(requestConstructor, *args)
        }.onFailure { HLog.e("$TAG 创建视频号详情请求失败: ${requestConstructor.toGenericString()}", it) }
            .getOrNull() ?: return null
        val request = PendingRequest(feedId)
        pending[scene] = request
        val sent = runCatching {
            if (contract.usesCgi) {
                // 8.0.80 uses FinderCgi.run(), not the removed four-argument NetScene queue path.
                KavaReflector.invokeOrThrow(requireNotNull(dispatchMethod), scene) != null
            } else WeChatApis.network()?.sendRequest(scene) == true
        }
            .onFailure { request.failure = it }
            .getOrDefault(false)
        if (!sent) {
            pending.remove(scene)
            HLog.e("$TAG 发送视频号详情请求失败: ${contract.cacheVersion} objectId=$objectId", request.failure)
            return null
        }
        val finished = runCatching {
            request.completed.await(DETAIL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }.getOrElse {
            Thread.currentThread().interrupt()
            false
        }
        if (!finished) {
            pending.remove(scene)
            HLog.e("$TAG 等待视频号详情超时: objectId=$objectId")
            return null
        }
        request.failure?.let {
            HLog.e("$TAG 获取视频号详情失败: objectId=$objectId ${it.message}", it)
            return null
        }
        return request.finderObject?.also {
            cache[cacheKey] = CachedFeed(it, System.currentTimeMillis())
        }
    }

    private fun parseObjectId(value: String): Long? {
        return runCatching {
            if (value.startsWith('-')) value.toLong() else java.lang.Long.parseUnsignedLong(value)
        }.getOrNull()
    }

    private data class CachedFeed(val finderObject: Any, val savedAt: Long)

    companion object {
        private const val TAG = "[Yoo:FinderDetail]"
        private const val PREFS_NAME = "Yoo_finder_feed_detail_cache"
        private const val CACHE_CONSTRUCTOR = "request_constructor_v3"
        private const val CACHE_CALLBACK = "request_callback_v3"
        private const val CACHE_DISPATCH = "request_dispatch_v3"
        private const val FINDER_OBJECT_CLASS = "com.tencent.mm.protocal.protobuf.FinderObject"
        private const val FEED_OBJECT_FIELD_INDEX = 2
        private const val REF_OBJECT_LIST_FIELD_INDEX = 10
        private const val DEFAULT_COMMENT_SCENE = 20
        private const val DETAIL_TIMEOUT_SECONDS = 20L
        private const val CACHE_TTL_MS = 10 * 60_000L
        private val pending = ConcurrentHashMap<Any, PendingRequest>()
        private val hookedCallbacks = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())
        private val unavailableRuntimes = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

        fun locate(context: FeatureContext): FinderFeedDetailResolver? {
            val hostContext = context.hostContext()
            val classLoader = context.hostClassLoader()
            val runtimeKey = DexMethodCache.runtimeKey(hostContext, classLoader)
            val contract = FinderDetailContract.forHost(context.dexFinder().hostProfile) ?: run {
                // The URI occurs on both legacy NetScene and modern CGI constructors.
                // It cannot prove argument meanings or a Kotlin default mask. Do not
                // turn a discovered-but-unverified request into a real network probe.
                if (unavailableRuntimes.add(runtimeKey)) {
                    HLog.e("$TAG 当前宿主的视频号详情请求参数语义未经验证，仅停用此项主动查询；不套用8.0.80参数")
                }
                return null
            }
            val prefs = DexMethodCache.prefs(hostContext, PREFS_NAME)
            if (!DexMethodCache.ensureSchema(prefs, FinderDetailContract.CACHE_SCHEMA)) {
                HLog.e("$TAG 视频号详情缓存schema不可用")
                return null
            }
            var constructor = DexMethodCache.loadConstructor(
                prefs,
                runtimeKey,
                classLoader,
                CACHE_CONSTRUCTOR
            )?.takeIf { contract.matchesConstructor(it) }
            var callback = DexMethodCache.load(prefs, runtimeKey, classLoader, CACHE_CALLBACK)
                ?.takeIf { contract.matchesCallback(it) && it.declaringClass == constructor?.declaringClass }
            if (constructor == null || callback == null) {
                DexMethodCache.clear(prefs, runtimeKey, CACHE_CONSTRUCTOR)
                DexMethodCache.clear(prefs, runtimeKey, CACHE_CALLBACK)
                val owner = KavaReflector.loadClass(contract.requestClassName, classLoader) ?: return null
                constructor = KavaReflector.declaredConstructors(owner).singleOrNull { contract.matchesConstructor(it) }
                callback = KavaReflector.declaredMethods(owner).singleOrNull { contract.matchesCallback(it) }
            }
            val resolvedConstructor = constructor ?: run {
                HLog.e("$TAG ${contract.cacheVersion} 请求构造签名缺失: ${contract.requestClassName}")
                return null
            }
            val resolvedCallback = callback ?: run {
                HLog.e("$TAG ${contract.cacheVersion} 响应回调签名缺失: ${contract.requestClassName}")
                return null
            }
            val dispatch = if (contract.usesCgi) {
                DexMethodCache.load(prefs, runtimeKey, classLoader, CACHE_DISPATCH)
                    ?.takeIf { contract.matchesDispatch(it) && it.declaringClass == resolvedConstructor.declaringClass }
                    ?: KavaReflector.declaredMethods(resolvedConstructor.declaringClass)
                        .singleOrNull { contract.matchesDispatch(it) }
                    ?: return null.also { HLog.e("$TAG ${contract.cacheVersion} CGI发送入口签名缺失") }
            } else null
            if (!contract.matchesBundle(resolvedConstructor, resolvedCallback, dispatch)) {
                DexMethodCache.clear(prefs, runtimeKey, CACHE_CONSTRUCTOR)
                DexMethodCache.clear(prefs, runtimeKey, CACHE_CALLBACK)
                DexMethodCache.clear(prefs, runtimeKey, CACHE_DISPATCH)
                HLog.e("$TAG ${contract.cacheVersion} 请求/回调/发送入口不属于同一宿主合同")
                return null
            }
            if (!installCallbackHook(resolvedCallback, contract)) return null
            DexMethodCache.saveConstructor(prefs, runtimeKey, CACHE_CONSTRUCTOR, resolvedConstructor)
            DexMethodCache.save(prefs, runtimeKey, CACHE_CALLBACK, resolvedCallback)
            if (dispatch != null) DexMethodCache.save(prefs, runtimeKey, CACHE_DISPATCH, dispatch)
            else DexMethodCache.clear(prefs, runtimeKey, CACHE_DISPATCH)
            return FinderFeedDetailResolver(runtimeKey, resolvedConstructor, contract, dispatch)
        }

        private fun installCallbackHook(method: Method, contract: FinderDetailContract): Boolean {
            if (!hookedCallbacks.add(method)) return true
            return runCatching {
                checkNotNull(HookRegistry.get().hook(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val scene = param.thisObject ?: return
                        val request = pending.remove(scene) ?: return
                        try {
                        val errType = (param.args.getOrNull(contract.errorTypeIndex()) as? Number)?.toInt() ?: -1
                        val errCode = (param.args.getOrNull(contract.errorCodeIndex()) as? Number)?.toInt() ?: -1
                        if (param.hasThrowable()) {
                            request.failure = param.throwable
                        } else if (errType == 0 && errCode == 0) {
                            request.finderObject = extractFinderObject(
                                scene,
                                param.args.getOrNull(contract.responseIndex()),
                                param.args.getOrNull(contract.rawResponseIndex()) as? ByteArray,
                                request.feedId
                            )
                            if (request.finderObject == null) {
                                request.failure = IllegalStateException("Finder detail response has no FinderObject")
                            }
                        } else {
                            request.failure = IllegalStateException(
                                "Finder detail request failed: errType=$errType errCode=$errCode"
                            )
                        }
                        } catch (failure: Throwable) {
                            request.failure = failure
                        } finally {
                            request.completed.countDown()
                        }
                    }
                })) { "视频号详情响应Hook没有返回句柄" }
                true
            }.getOrElse {
                hookedCallbacks.remove(method)
                HLog.e("$TAG Hook视频号详情响应失败: ${it.message}", it)
                false
            }
        }

        private fun extractFinderObject(
            scene: Any,
            callbackResponse: Any?,
            rawResponse: ByteArray?,
            feedId: Long
        ): Any? {
            val responseObjects = sequenceOf(
                scene,
                callbackResponse
            ).filterNotNull()
                .flatMap { root ->
                    sequenceOf(root) + hierarchyFields(root.javaClass)
                        .filter { !KavaReflector.isStatic(it) }
                        .mapNotNull { field -> KavaReflector.readField(field, root) }
                }
                .distinctBy { it.javaClass.name + "@" + System.identityHashCode(it) }
                .toList()
            responseObjects.firstNotNullOfOrNull { findFinderObject(it, feedId) }?.let { return it }

            val responseBytes = rawResponse ?: return null
            if (responseBytes.isEmpty()) return null
            responseObjects.asSequence()
                .filter { hasProtobufParser(it.javaClass) }
                .mapNotNull { response -> parseResponse(response.javaClass, responseBytes) }
                .firstNotNullOfOrNull { findFinderObject(it, feedId) }
                ?.let { return it }
            return null
        }

        private fun parseResponse(responseClass: Class<*>, rawResponse: ByteArray): Any? {
            val constructor = KavaReflector.declaredConstructors(responseClass)
                .firstOrNull { it.parameterTypes.isEmpty() }
                ?: return null
            val parsed = KavaReflector.newInstance(constructor) ?: return null
            return KavaReflector.invokeMethod(parsed, "parseFrom", rawResponse) ?: parsed
        }

        private fun hasProtobufParser(clazz: Class<*>): Boolean {
            return KavaReflector.findMethodRecursive(clazz, "parseFrom", ByteArray::class.java) != null
        }

        private fun findFinderObject(response: Any, feedId: Long): Any? {
            return findFinderObject(
                response,
                feedId,
                depth = 4,
                visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
            )
        }

        private fun findFinderObject(
            response: Any,
            feedId: Long,
            depth: Int,
            visited: MutableSet<Any>
        ): Any? {
            if (depth < 0 || !visited.add(response)) return null
            if (isTargetFinderObject(response, feedId, allowUnknownId = false)) return response

            val feedObject = sequenceOf(
                KavaReflector.invokeMethod(response, "getCustom", FEED_OBJECT_FIELD_INDEX),
                KavaReflector.invokeMethod(response, "getOrDefault", FEED_OBJECT_FIELD_INDEX),
                KavaReflector.invokeMethod(response, "getFeedObject"),
                KavaReflector.readField(response, "feedObject")
            ).firstOrNull { value ->
                isTargetFinderObject(value, feedId, allowUnknownId = true)
            }
            if (feedObject != null) return feedObject

            val referenceObjects = sequenceOf(
                KavaReflector.invokeMethod(response, "getList", REF_OBJECT_LIST_FIELD_INDEX),
                KavaReflector.invokeMethod(response, "getCommonList", REF_OBJECT_LIST_FIELD_INDEX),
                KavaReflector.invokeMethod(response, "getLinkedList", REF_OBJECT_LIST_FIELD_INDEX),
                KavaReflector.invokeMethod(response, "getOrDefault", REF_OBJECT_LIST_FIELD_INDEX)
            )
            referenceObjects.forEach { value ->
                findFinderObjectInValue(value, feedId, depth - 1, visited)?.let { return it }
            }
            if (depth == 0) return null

            for (field in hierarchyFields(response.javaClass)) {
                if (KavaReflector.isStatic(field)) continue
                val value = KavaReflector.readField(field, response) ?: continue
                findFinderObjectInValue(value, feedId, depth - 1, visited)?.let { return it }
            }
            return null
        }

        private fun findFinderObjectInValue(
            value: Any?,
            feedId: Long,
            depth: Int,
            visited: MutableSet<Any>
        ): Any? {
            if (value == null) return null
            if (isFinderObject(value)) {
                return value.takeIf { isTargetFinderObject(it, feedId, allowUnknownId = false) }
            }
            if (depth < 0 || isTerminalValue(value)) return null
            when (value) {
                is Iterable<*> -> value.forEach { item ->
                    findFinderObjectInValue(item, feedId, depth, visited)?.let { return it }
                }
                is Map<*, *> -> value.values.forEach { item ->
                    findFinderObjectInValue(item, feedId, depth, visited)?.let { return it }
                }
                else -> return findFinderObject(value, feedId, depth, visited)
            }
            return null
        }

        private fun isTargetFinderObject(value: Any?, feedId: Long, allowUnknownId: Boolean): Boolean {
            if (!isFinderObject(value)) return false
            val rawId = KavaReflector.invokeMethod(value, "getId")
                ?: KavaReflector.readField(value, "id")
            val objectId = (rawId as? Number)?.toLong()
            return objectId?.let { it == feedId } ?: allowUnknownId
        }

        private fun isTerminalValue(value: Any): Boolean {
            return value is String ||
                value is Number ||
                value is Boolean ||
                value is Char ||
                value is ByteArray ||
                value.javaClass.isEnum ||
                value.javaClass.isArray
        }

        private fun isFinderObject(value: Any?): Boolean {
            val name = value?.javaClass?.name ?: return false
            return name == FINDER_OBJECT_CLASS || name.endsWith(".FinderObject")
        }

        private fun hierarchyFields(start: Class<*>?): Sequence<java.lang.reflect.Field> = sequence {
            var current = start
            while (current != null && current != Any::class.java) {
                yieldAll(KavaReflector.declaredFields(current))
                current = current.superclass
            }
        }

        private class PendingRequest(val feedId: Long) {
            val completed = CountDownLatch(1)
            @Volatile var finderObject: Any? = null
            @Volatile var failure: Throwable? = null
        }
    }
}
