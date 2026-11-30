package dev.yoo.hooks.api.message

import dev.yoo.dexkit.DexFinder
import dev.yoo.hooks.api.model.WeChatMessageTypes
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector

/**
 * Local system messages using the exact 8.0.78/8.0.80 native host profile.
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

    fun isAvailable(): Boolean = dexFinder?.let { it.hostProfile != null && it.hasLocalMessageApi() } == true

    fun ensureReady() {
        // This bounded resolver only repairs verified reflection bindings, without DexKit scans.
        dexFinder?.resolveLocalMessageApi()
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
            val profile = requireNotNull(finder.hostProfile) { "宿主版本未匹配已验证配置" }
            ensureReady()
            check(finder.hasLocalMessageApi()) { "${profile.versionName} 原生本地消息API未就绪" }
            val insert = requireNotNull(finder.localMessageInsertMethod)
            val msg = KavaReflector.newInstance(requireNotNull(finder.localMessageCtor))
                ?: error("${profile.messageClassName} 构造失败")
            var timestamp = normalizeCreateTimeMillis(createTime)
            require(timestamp > 0L) { "消息排序时间必须为正数" }
            if (useWechatCreateTime) {
                finder.localMessageCreateTimeMethod?.let { clock ->
                    stage = "createTime ${clock.toGenericString()}"
                    val generated = KavaReflector.invokeOrThrow(clock, null, talker, timestamp / 1000L)
                    timestamp = (generated as? Number)?.toLong()?.takeIf { it > 0L }
                        ?: error("原生时间生成器未返回有效时间")
                }
            }
            stage = "fill MsgInfo"
            // Select one APK-verified profile; never probe another version's setter names.
            set(msg, profile.messageSendSetterName, Int::class.javaPrimitiveType!!, 0)
            set(msg, profile.messageTalkerSetterName, String::class.java, talker)
            set(msg, profile.messageStatusSetterName, Int::class.javaPrimitiveType!!, 6)
            set(msg, profile.messageContentSetterName, String::class.java, content)
            set(msg, profile.messageTimeSetterName, Long::class.javaPrimitiveType!!, timestamp)
            set(msg, "setType", Int::class.javaPrimitiveType!!, WeChatMessageTypes.SYSTEM)
            val readFlag = KavaReflector.findMethodRecursive(msg.javaClass, profile.messageFlagGetterName)
                ?: error("${profile.messageClassName}.${profile.messageFlagGetterName}()缺失")
            val flags = (KavaReflector.invokeOrThrow(readFlag, msg) as? Number)?.toInt()
                ?: error("${profile.messageClassName} flag读取失败")
            set(msg, "f1", Int::class.javaPrimitiveType!!, flags or 8)

            // Resolve the current account's service/storage for every insertion. Do not retain
            // an account-bound storage instance or invoke an unrelated contact-creation helper.
            stage = "service ${finder.localMessageServiceGetterMethod?.toGenericString()}"
            val service = KavaReflector.invokeOrThrow(
                requireNotNull(finder.localMessageServiceGetterMethod), null,
                requireNotNull(finder.localMessageServiceClass)
            ) ?: error("微信消息服务尚未就绪")
            val storageGetter = requireNotNull(finder.localMessageStorageGetterMethod)
            check(storageGetter.declaringClass.isInstance(service)) { "微信消息服务类型不匹配" }
            stage = "storage ${storageGetter.toGenericString()}"
            val storage = KavaReflector.invokeOrThrow(storageGetter, service)
                ?: error("微信消息存储尚未就绪")
            check(insert.declaringClass.isInstance(storage)) { "微信消息存储类型不匹配" }
            stage = "insert ${insert.toGenericString()}"
            val rowId = (KavaReflector.invokeOrThrow(insert, storage, msg) as? Number)?.toLong()
                ?: error("原生消息存储未返回消息ID")
            check(rowId > 0L) { "原生消息存储拒绝插入: result=$rowId" }
            // Keep the profile's native insertion path; no raw SQL or fake refresh.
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
            val profile = requireNotNull(finder.hostProfile) { "宿主版本未匹配已验证配置" }
            lookupDescription = "${profile.storageClassName}.${profile.messageLookupMethodName}(String,long)"
            ensureReady()
            if (!finder.hasLocalMessageApi()) return 0L
            val service = KavaReflector.invokeOrThrow(
                requireNotNull(finder.localMessageServiceGetterMethod), null,
                requireNotNull(finder.localMessageServiceClass)
            ) ?: return 0L
            val storage = KavaReflector.invokeOrThrow(
                requireNotNull(finder.localMessageStorageGetterMethod), service
            ) ?: return 0L
            // The profile selects the server-ID getter; 8.0.80 O3 instead queries msgSeq.
            val lookup = KavaReflector.findMethodRecursive(
                storage.javaClass, profile.messageLookupMethodName,
                String::class.java, Long::class.javaPrimitiveType!!
            ) ?: return 0L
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

    private fun set(message: Any, name: String, type: Class<*>, value: Any) {
        val method = KavaReflector.findMethodRecursive(message.javaClass, name, type)
            ?: error("MsgInfo setter缺失: ${message.javaClass.name}.$name(${type.name})")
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
