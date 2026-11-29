package h.Hchat.hooks.api.message

import h.Hchat.dexkit.DexFinder
import h.Hchat.hooks.api.model.WeChatMessageTypes
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector

/**
 * Local system messages for the verified WeChat 8.0.78 (3180) native storage path.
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

    fun isAvailable(): Boolean = dexFinder?.hasLocalMessageApi() == true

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
            ensureReady()
            check(finder.hasLocalMessageApi()) { "8.0.78 原生本地消息API未就绪" }
            val insert = requireNotNull(finder.localMessageInsertMethod)
            val msg = KavaReflector.newInstance(requireNotNull(finder.localMessageCtor))
                ?: error("8.0.78 MsgInfo构造失败")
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
            // APK-native sequence from xw3.l.a. These setters also set ORM dirty flags.
            set(msg, "k1", Int::class.javaPrimitiveType!!, 0)
            set(msg, "u1", String::class.java, talker)
            set(msg, "t1", Int::class.javaPrimitiveType!!, 6)
            set(msg, "b1", String::class.java, content)
            set(msg, "e1", Long::class.javaPrimitiveType!!, timestamp)
            set(msg, "setType", Int::class.javaPrimitiveType!!, WeChatMessageTypes.SYSTEM)
            val readFlag = KavaReflector.findMethodRecursive(msg.javaClass, "r0")
                ?: error("8.0.78 MsgInfo.r0()缺失")
            val flags = (KavaReflector.invokeOrThrow(readFlag, msg) as? Number)?.toInt()
                ?: error("8.0.78 MsgInfo flag读取失败")
            set(msg, "f1", Int::class.javaPrimitiveType!!, flags or 8)

            // Resolve the current account's service/storage for every insertion. Do not retain
            // an account-bound storage instance or go through aa.y's contact-creation side effects.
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
            // f9.yb -> Bb performs the native notifications itself; no raw SQL or fake refresh.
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
        return try {
            ensureReady()
            if (!finder.hasLocalMessageApi()) return 0L
            val service = KavaReflector.invokeOrThrow(
                requireNotNull(finder.localMessageServiceGetterMethod), null,
                requireNotNull(finder.localMessageServiceClass)
            ) ?: return 0L
            val storage = KavaReflector.invokeOrThrow(
                requireNotNull(finder.localMessageStorageGetterMethod), service
            ) ?: return 0L
            val lookup = KavaReflector.findMethodRecursive(
                storage.javaClass, "O3", String::class.java, Long::class.javaPrimitiveType!!
            ) ?: return 0L
            val message = KavaReflector.invokeOrThrow(lookup, storage, talker, serverId) ?: return 0L
            val actualTalker = KavaReflector.readField(message, "field_talker") as? String
            val actualServerId = (KavaReflector.readField(message, "field_msgSvrId") as? Number)?.toLong()
            val actualLocalId = (KavaReflector.readField(message, "field_msgId") as? Number)?.toLong() ?: 0L
            if (actualTalker != talker || actualServerId != serverId || actualLocalId <= 0L) return 0L
            (KavaReflector.readField(message, "field_createTime") as? Number)?.toLong()
                ?.takeIf { it > 0L } ?: 0L
        } catch (failure: Throwable) {
            log("读取原消息排序时间失败: f9.O3(String,long)", failure)
            0L
        }
    }

    private fun set(message: Any, name: String, type: Class<*>, value: Any) {
        val method = KavaReflector.findMethodRecursive(message.javaClass, name, type)
            ?: error("8.0.78 MsgInfo setter缺失: $name(${type.name})")
        KavaReflector.invokeOrThrow(method, message, value)
    }

    private fun normalizeCreateTimeMillis(createTime: Long): Long =
        if (createTime > 0L && createTime < 10_000_000_000L) createTime * 1000L else createTime

    private fun log(message: String, failure: Throwable? = null) {
        HLog.e("$TAG $message", failure)
        logger?.log("[WeChatLocalMessageApi] $message: ${failure?.message.orEmpty()}")
    }

    companion object {
        private const val TAG = "[Hchat:LocalMessage]"
    }
}
