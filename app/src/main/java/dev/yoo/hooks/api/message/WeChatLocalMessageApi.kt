package dev.yoo.hooks.api.message

import dev.yoo.dexkit.DexFinder
import dev.yoo.hooks.api.model.WeChatMessageTypes
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector

/**
 * Local system messages using the complete native contract published by the background finder.
 * Exact placement writes the original row's sorting timestamp directly: no clock hook,
 * Unsafe listener allocation, speculative setter names or void-method success sentinel.
 */
class WeChatLocalMessageApi(
    private val dexFinder: DexFinder?,
    private val logger: Logger?
) {
    fun interface Logger {
        fun log(message: String)
    }

    fun isAvailable(): Boolean = dexFinder?.let { it.hasLocalMessageApi() && it.localMessageBinding?.isValid == true } == true

    fun ensureReady() {
        // Compatibility entry point. The shared background lane publishes the complete binding;
        // callbacks and API calls only consume that snapshot and never start a DexKit query.
    }

    @Deprecated("Exact insertion sets the verified native timestamp directly; use ensureReady")
    fun installCreateTimeHook(): Boolean {
        ensureReady()
        return isAvailable()
    }

    fun insertSystemMessage(talker: String?, content: String?, createTime: Long = System.currentTimeMillis()): Long =
        insertSystemMessage(talker, content, createTime, useWechatCreateTime = true)

    fun insertSystemMessageAt(talker: String?, content: String?, createTime: Long): Long =
        insertSystemMessage(talker, content, createTime, useWechatCreateTime = false)

    private fun insertSystemMessage(
        talker: String?,
        content: String?,
        createTime: Long,
        useWechatCreateTime: Boolean
    ): Long {
        if (talker.isNullOrEmpty() || content.isNullOrEmpty()) {
            log("插入系统消息失败: talker/content 为空")
            return 0L
        }
        val finder = dexFinder ?: return 0L.also { log("插入系统消息失败: 本地消息API为空") }
        var stage = "prepare"
        return try {
            val binding = requireNotNull(finder.localMessageBinding) { "原生本地消息合同未就绪" }
            check(finder.hasLocalMessageApi() && binding.isValid) { "原生本地消息API未就绪" }
            val insert = binding.insertMethod
            val msg = KavaReflector.newInstance(binding.messageCtor)
                ?: error("${binding.messageClass.name} 构造失败")
            var timestamp = normalizeCreateTimeMillis(createTime)
            require(timestamp > 0L) { "消息排序时间必须为正数" }
            if (useWechatCreateTime) {
                binding.createTimeMethod?.let { clock ->
                    stage = "createTime ${clock.toGenericString()}"
                    val generated = KavaReflector.invokeOrThrow(clock, null, talker, timestamp / 1000L)
                    timestamp = (generated as? Number)?.toLong()?.takeIf { it > 0L }
                        ?: error("原生时间生成器未返回有效时间")
                }
            }
            stage = "fill MsgInfo"
            // Use the verified native setters, preserving overrides and ORM dirty flags.
            set(msg, binding.sendSetterMethod, 0)
            set(msg, binding.talkerSetterMethod, talker)
            set(msg, binding.statusSetterMethod, 6)
            set(msg, binding.contentSetterMethod, content)
            set(msg, binding.timeSetterMethod, timestamp)
            set(msg, binding.typeSetterMethod, WeChatMessageTypes.SYSTEM)
            val flags = (KavaReflector.invokeOrThrow(binding.flagGetterMethod, msg) as? Number)?.toInt()
                ?: error("${binding.messageClass.name} flag读取失败")
            set(msg, binding.flagSetterMethod, flags or 8)

            // Resolve the current account's service/storage for every insertion. Do not retain
            // an account-bound storage instance or invoke an unrelated contact-creation helper.
            stage = "service ${binding.serviceGetterMethod.toGenericString()}"
            val service = KavaReflector.invokeOrThrow(
                binding.serviceGetterMethod, null, binding.serviceClass
            ) ?: error("微信消息服务尚未就绪")
            val storageGetter = binding.storageGetterMethod
            check(storageGetter.declaringClass.isInstance(service)) { "微信消息服务类型不匹配" }
            stage = "storage ${storageGetter.toGenericString()}"
            val storage = KavaReflector.invokeOrThrow(storageGetter, service)
                ?: error("微信消息存储尚未就绪")
            check(insert.declaringClass.isInstance(storage)) { "微信消息存储类型不匹配" }
            stage = "insert ${insert.toGenericString()}"
            val rowId = (KavaReflector.invokeOrThrow(insert, storage, msg) as? Number)?.toLong()
                ?: error("原生消息存储未返回消息ID")
            check(rowId > 0L) { "原生消息存储拒绝插入: result=$rowId" }
            // Keep the native insertion path and its acknowledgement/notification behavior.
            rowId
        } catch (failure: Throwable) {
            log("插入系统消息失败: stage=$stage", failure)
            0L
        }
    }

    /** Read the original row's storage sort time, never a share-message display timestamp. */
    fun getStoredMessageCreateTime(talker: String, serverId: Long): Long {
        if (talker.isBlank() || serverId <= 0L) return 0L
        val finder = dexFinder ?: return 0L
        var lookupDescription = "unavailable"
        return try {
            val binding = finder.localMessageBinding ?: return 0L
            if (!finder.hasLocalMessageApi() || !binding.isValid) return 0L
            // This optional binding has server-ID business evidence; same-signature msgSeq
            // queries are never tried when it is missing.
            val lookup = binding.messageLookupMethod ?: return 0L
            lookupDescription = lookup.toGenericString()
            val service = KavaReflector.invokeOrThrow(
                binding.serviceGetterMethod, null, binding.serviceClass
            ) ?: return 0L
            if (!binding.storageGetterMethod.declaringClass.isInstance(service)) return 0L
            val storage = KavaReflector.invokeOrThrow(binding.storageGetterMethod, service) ?: return 0L
            if (!lookup.declaringClass.isInstance(storage)) return 0L
            val message = KavaReflector.invokeOrThrow(lookup, storage, talker, serverId) ?: return 0L
            val actualTalker = KavaReflector.readField(message, "field_talker") as? String
            val actualServerId = (KavaReflector.readField(message, "field_msgSvrId") as? Number)?.toLong()
            val actualLocalId = (KavaReflector.readField(message, "field_msgId") as? Number)?.toLong() ?: 0L
            if (actualTalker != talker || actualServerId != serverId || actualLocalId <= 0L) return 0L
            (KavaReflector.readField(message, "field_createTime") as? Number)?.toLong()
                ?.takeIf { it > 0L } ?: 0L
        } catch (failure: Throwable) {
            log("读取原消息排序时间失败: $lookupDescription", failure)
            0L
        }
    }

    private fun set(message: Any, method: java.lang.reflect.Method, value: Any) {
        KavaReflector.invokeOrThrow(method, message, value)
    }

    private fun normalizeCreateTimeMillis(createTime: Long): Long =
        if (createTime > 0L && createTime < 10_000_000_000L) createTime * 1000L else createTime

    private fun log(message: String, failure: Throwable? = null) {
        val host = dexFinder?.hostProfile?.let { "${it.versionName} (${it.versionCode})" } ?: "unknown"
        val detail = "host=$host $message"
        HLog.e("$TAG $detail", failure)
        logger?.log("[WeChatLocalMessageApi] $detail: ${failure?.message.orEmpty()}")
    }

    companion object {
        private const val TAG = "[Yoo:LocalMessage]"
    }
}
