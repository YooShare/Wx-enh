package dev.yoo.hooks.items.momentsfake

import android.content.ContentValues
import android.os.Handler
import android.os.Looper
import android.view.View
import dev.yoo.compat.xposed.XC_MethodHook
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.sns.SnsContextMenuTarget
import dev.yoo.hooks.api.sns.SnsLocalPostIdentity
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.preferences.YooStorage
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Collections
import java.util.IdentityHashMap
import java.util.LinkedList
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

internal object MomentsFakeForwardRuntimeRegistry {
    @Volatile private var runtime: MomentsFakeForwardRuntime? = null

    fun attach(value: MomentsFakeForwardRuntime) {
        runtime = value
    }

    fun detach(value: MomentsFakeForwardRuntime) {
        if (runtime === value) runtime = null
    }

    fun clearAll(onComplete: (Boolean) -> Unit): Boolean {
        return runtime?.clearAll(onComplete) == true
    }

    fun reloadTimelineAdapter(adapter: Any?): Boolean {
        return runtime?.reloadTimelineAdapter(adapter) == true
    }
}

private data class TimelineIdPlacement(
    val id: Long,
    val olderOrEqualId: Long?,
    val newerId: Long?
)

internal class MomentsFakeForwardRuntime(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val prefs = YooStorage.preferences(context.hostContext(), MomentsFakeInteractionSettings.PREFS_NAME)
    private val cachePrefs = DexMethodCache.prefs(context.hostContext(), CACHE_PREFS)
    @Volatile private var ready = false
    @Volatile private var deleteGuardInstalled = false
    @Volatile private var sourceTypeGuardInstalled = false
    @Volatile private var timelineLocalReloadMethod: Method? = null
    @Volatile private var improveTimelineRefreshMethod: Method? = null
    @Volatile private var improveTimelineActive = false
    @Volatile private var timelineAdapterTrackerInstalled = false
    @Volatile private var timelineAdapterRef = WeakReference<Any>(null)

    fun warmup(): Boolean {
        ready = WeChatApis.snsApi()?.warmupCachedPostLocalWrite() == true &&
            installDeleteGuard() && installSourceTypeGuard()
        locateTimelineLocalReloadMethod()?.let(::installTimelineAdapterTracker)
        if (ready) {
            repairRegisteredSourceTypes()
        }
        return ready
    }

    fun isReady(): Boolean = ready

    fun clearAll(onComplete: (Boolean) -> Unit): Boolean {
        val ids = prefs.getStringSet(
            MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS,
            emptySet()
        ).orEmpty().toSet()
        if (ids.isEmpty()) {
            Handler(Looper.getMainLooper()).post { onComplete(true) }
            return true
        }
        Thread({
            val snsApi = WeChatApis.snsApi()
            val remaining = linkedSetOf<String>()
            var changed = false
            ids.forEach { id ->
                val numericId = runCatching { java.lang.Long.parseUnsignedLong(id) }.getOrNull()
                if (numericId == null || snsApi == null) {
                    remaining += id
                    return@forEach
                }
                val exists = snsApi.cachedNativeSnsInfoLookup(id).nativeInfo != null
                if (!exists || snsApi.deleteCachedNativeSnsInfo(numericId)) {
                    changed = true
                } else {
                    remaining += id
                }
            }
            val saved = prefs.edit().putStringSet(
                MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS,
                remaining
            ).commit()
            Handler(Looper.getMainLooper()).post {
                val reloaded = !changed || reloadCurrentTimeline()
                onComplete(saved && remaining.isEmpty() && reloaded)
            }
        }, "Yoo-MomentsFakeForwardClear").apply { isDaemon = true }.start()
        return true
    }

    fun create(target: SnsContextMenuTarget, textOverride: String?, timeMillis: Long): Boolean {
        val text = textOverride.orEmpty()
        return runCatching {
            val source = target.nativeInfo ?: return fail("读取源 SnsInfo", "nativeInfo 为空")
            val self = WeChatApis.users()?.selfWxId().orEmpty()
            if (self.isBlank()) return fail("读取当前账号", "selfWxId 为空")
            val maxTimeMillis = Int.MAX_VALUE.toLong() * 1000L
            if (timeMillis !in 1000L..maxTimeMillis) {
                return fail("校验显示时间", "timeMillis 超出朋友圈秒级时间范围")
            }
            val seconds = (timeMillis / 1000L).toInt()
            val native = cloneInfo(source) ?: return false
            if ((target.snsId?.let { raw ->
                    raw.toLongOrNull() ?: runCatching { java.lang.Long.parseUnsignedLong(raw) }.getOrNull()
                } ?: (KavaReflector.readField(source, "field_snsId") as? Number)?.toLong()) == null
            ) {
                return fail("读取源 SNS ID", "源记录没有有效 snsId")
            }
            val placement = nextId(seconds)
                ?: return fail("生成本地专用 ID", "无法取得与目标时间匹配且明确未占用的分页序列 ID")
            val id = placement.id
            val idText = java.lang.Long.toUnsignedString(id)
            val sourceTimeline = KavaReflector.invokeMethod(source, "getTimeLine")
                ?: return fail("读取 TimeLineObject", "getTimeLine 返回空")
            val timeline = cloneProto(sourceTimeline, "TimeLineObject") ?: return false
            if (!KavaReflector.writeField(timeline, "Id", idText)) return fail("改写 TimeLineObject.Id")
            if (!KavaReflector.writeField(timeline, "UserName", self)) return fail("改写 TimeLineObject.UserName")
            if (!KavaReflector.writeField(timeline, "CreateTime", seconds)) return fail("改写 TimeLineObject.CreateTime")
            if (textOverride != null && !KavaReflector.writeField(timeline, "ContentDesc", text)) {
                return fail("改写 TimeLineObject.ContentDesc")
            }
            val setTimeline = KavaReflector.findCompatibleMethod(native.javaClass, "setTimeLine", timeline)
                ?: return fail("写回 TimeLineObject", "setTimeLine 方法未找到")
            if (!KavaReflector.invokeSuccessfully(setTimeline, native, timeline)) return fail("写回 TimeLineObject", "调用失败")
            if (!invokeRequired(native, "setSnsId", id)) return fail("改写 SnsInfo.snsId")
            val rewrittenSeq = KavaReflector.readField(native, "field_stringSeq")?.toString().orEmpty()
            val seqMatchesId = rewrittenSeq.toBigIntegerOrNull() == BigInteger(idText)
            val aboveOlder = placement.olderOrEqualId == null ||
                java.lang.Long.compareUnsigned(id, placement.olderOrEqualId) > 0
            val belowNewer = placement.newerId == null ||
                java.lang.Long.compareUnsigned(id, placement.newerId) < 0
            if (!seqMatchesId || !aboveOlder || !belowNewer) {
                return fail("校验分页序列", "stringSeq 与目标时间区间不一致")
            }
            if (!invokeRequired(native, "setUserName", self)) return fail("改写 SnsInfo.userName")
            if (!KavaReflector.writeField(native, "field_createTime", seconds)) return fail("改写 SnsInfo.createTime")
            if (!KavaReflector.writeField(native, "field_sourceType", TIMELINE_SOURCE_TYPE)) {
                return fail("改写 SnsInfo.sourceType")
            }
            val rewrittenSourceType = (KavaReflector.readField(native, "field_sourceType") as? Number)?.toInt()
            if (rewrittenSourceType != TIMELINE_SOURCE_TYPE) {
                return fail("校验 SnsInfo.sourceType", "期望=$TIMELINE_SOURCE_TYPE 实际=${rewrittenSourceType ?: "unknown"}")
            }
            val dateHead = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(seconds.toLong() * 1000L)).toInt()
            if (!invokeRequired(native, "setHead", dateHead)) return fail("改写 SnsInfo.head")
            if (!invokeRequired(native, "setLocalFlag", 0)) return fail("清理 SnsInfo.localFlag")
            if (!invokeRequired(native, "setLikeFlag", 0)) return fail("清理 SnsInfo.likeFlag")
            if (!invokeRequired(native, "setPravited", 0)) return fail("清理 SnsInfo.privateFlag")
            if (!invokeRequired(native, "unLocalPrivate")) return fail("清理 SnsInfo.localPrivate")
            if (!rewriteSnsObject(native, id, self, seconds)) return false
            val ids = prefs.getStringSet(MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS, emptySet())
                .orEmpty().toMutableSet()
            ids += idText
            if (!prefs.edit().putStringSet(MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS, ids).commit()) {
                return fail("登记本地专用 ID", "SharedPreferences.commit 返回 false")
            }
            val snsApi = WeChatApis.snsApi() ?: run {
                removeFakeId(idText)
                return fail("取得朋友圈 API", "snsApi 为空，已撤销 ID 登记")
            }
            if (!snsApi.insertCachedNativeSnsInfo(native)) {
                removeFakeId(idText)
                return fail("写入朋友圈本地数据库", "insertCachedNativeSnsInfo 返回 false，已撤销 ID 登记")
            }
            val idLookupHit = snsApi.cachedNativeSnsInfoLookup(idText).nativeInfo != null
            if (!idLookupHit) {
                return fail("校验朋友圈本地查询", "按唯一 ID 回查未命中")
            }
            true
        }.getOrElse {
            logger("朋友圈伪转发创建异常: ${it.javaClass.simpleName}: ${it.message}", it)
            false
        }
    }

    private fun fail(stage: String, detail: String = "反射字段或方法不可用"): Boolean {
        logger("朋友圈伪转发创建失败 [$stage]: $detail", null)
        return false
    }

    private fun invokeRequired(receiver: Any, methodName: String, vararg args: Any?): Boolean {
        val method = KavaReflector.findCompatibleMethod(receiver.javaClass, methodName, *args) ?: return false
        return KavaReflector.invokeSuccessfully(method, receiver, *args)
    }

    private fun cloneInfo(source: Any): Any? {
        val sourceValues = KavaReflector.invokeMethod(source, "convertTo")
            ?: return null.also { fail("克隆 SnsInfo.convertTo", "调用返回空") }
        val values = (sourceValues as? ContentValues)?.let(::ContentValues)
            ?: return null.also { fail("克隆 SnsInfo.convertTo", "返回值不是 ContentValues: ${sourceValues.javaClass.name}") }
        values.remove("rowid")
        val ctor = KavaReflector.findConstructor(source.javaClass)
            ?: return null.also { fail("克隆 SnsInfo 构造", "无参构造方法未找到") }
        val copy = KavaReflector.newInstance(ctor)
            ?: return null.also { fail("克隆 SnsInfo 构造", "创建实例失败") }
        val convert = KavaReflector.findMethodRecursive(source.javaClass, "convertFrom", ContentValues::class.java)
            ?: return null.also { fail("克隆 SnsInfo.convertFrom", "convertFrom(ContentValues) 未找到") }
        return runCatching {
            KavaReflector.invokeOrThrow(convert, copy, values)
            copy
        }.onFailure { logger("朋友圈伪转发创建失败 [克隆 SnsInfo.convertFrom]: ${it.message}", it) }.getOrNull()
    }

    private fun cloneProto(source: Any?, label: String): Any? {
        source ?: return null.also { fail("克隆 $label", "源对象为空") }
        val rawBytes = KavaReflector.invokeMethod(source, "toByteArray")
            ?: return null.also { fail("克隆 $label.toByteArray", "调用返回空") }
        val bytes = rawBytes as? ByteArray
            ?: return null.also { fail("克隆 $label.toByteArray", "返回值不是 ByteArray: ${rawBytes.javaClass.name}") }
        val ctor = KavaReflector.findConstructor(source.javaClass)
            ?: return null.also { fail("克隆 $label 构造", "无参构造方法未找到") }
        val copy = KavaReflector.newInstance(ctor)
            ?: return null.also { fail("克隆 $label 构造", "创建实例失败") }
        val parse = KavaReflector.findCompatibleMethod(copy.javaClass, "parseFrom", bytes)
            ?: return null.also { fail("克隆 $label.parseFrom", "parseFrom(ByteArray) 未找到") }
        if (!KavaReflector.invokeSuccessfully(parse, copy, bytes)) {
            return null.also { fail("克隆 $label.parseFrom", "调用失败") }
        }
        return copy
    }

    private fun rewriteSnsObject(native: Any, id: Long, self: String, seconds: Int): Boolean {
        val rawAttr = KavaReflector.readField(native, "field_attrBuf")
            ?: return fail("读取 SnsInfo.field_attrBuf", "字段为空")
        val bytes = rawAttr as? ByteArray
            ?: return fail("读取 SnsInfo.field_attrBuf", "字段不是 ByteArray: ${rawAttr.javaClass.name}")
        if (bytes.isEmpty()) return fail("读取 SnsInfo.field_attrBuf", "字节数组为空")
        val clazz = KavaReflector.loadClass("com.tencent.mm.protocal.protobuf.SnsObject", context.hostClassLoader())
            ?: return fail("加载 SnsObject", "类未找到")
        val ctor = KavaReflector.findConstructor(clazz) ?: return fail("构造 SnsObject", "无参构造方法未找到")
        val obj = KavaReflector.newInstance(ctor) ?: return fail("构造 SnsObject", "创建实例失败")
        val parse = KavaReflector.findCompatibleMethod(obj.javaClass, "parseFrom", bytes)
            ?: return fail("解析 SnsObject.attrBuf", "parseFrom(ByteArray) 未找到")
        if (!KavaReflector.invokeSuccessfully(parse, obj, bytes)) return fail("解析 SnsObject.attrBuf", "调用失败")
        if (!KavaReflector.writeField(obj, "Id", id)) return fail("改写 SnsObject.Id")
        if (!KavaReflector.writeField(obj, "Username", self)) return fail("改写 SnsObject.Username")
        val nickname = WeChatApis.users()?.displayName(self).orEmpty()
        if (!KavaReflector.writeField(obj, "Nickname", nickname)) return fail("改写 SnsObject.Nickname")
        if (!KavaReflector.writeField(obj, "CreateTime", seconds)) return fail("改写 SnsObject.CreateTime")
        for (name in arrayOf(
            "LikeFlag", "LikeCount", "LikeUserListCount", "CommentCount", "CommentUserListCount",
            "WithUserCount", "WithUserListCount", "GroupCount", "BlackListCount", "GroupUserCount",
            "DeleteFlag"
        )) {
            if (!KavaReflector.writeField(obj, name, 0)) return fail("清理 SnsObject.$name")
        }
        for (name in arrayOf("LikeUserList", "CommentUserList", "WithUserList", "GroupList", "BlackList", "GroupUser")) {
            if (!KavaReflector.writeField(obj, name, LinkedList<Any>())) return fail("清理 SnsObject.$name")
        }
        val rawRewritten = KavaReflector.invokeMethod(obj, "toByteArray")
            ?: return fail("序列化 SnsObject", "toByteArray 返回空")
        val rewritten = rawRewritten as? ByteArray
            ?: return fail("序列化 SnsObject", "返回值不是 ByteArray: ${rawRewritten.javaClass.name}")
        if (!invokeRequired(native, "setAttrBuf", rewritten)) return fail("写回 SnsInfo.attrBuf")
        return true
    }

    private fun nextId(seconds: Int): TimelineIdPlacement? {
        val snsApi = WeChatApis.snsApi() ?: return null
        val timelinePosts = snsApi.getSnsPostList(ID_POSITION_QUERY_LIMIT)
        if (timelinePosts.isEmpty()) {
            return null
        }
        val registered = prefs.getStringSet(
            MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS,
            emptySet()
        ).orEmpty()
        val realPosts = timelinePosts.mapNotNull { post ->
            val idText = post.getSnsId()
            if (registered.contains(idText)) return@mapNotNull null
            parseUnsignedId(idText)?.takeUnless(SnsLocalPostIdentity::isLegacyLocalOnly)
                ?.let { it to post.getCreateTimeSeconds() }
        }
        if (realPosts.isEmpty()) return null
        val olderOrEqualId = realPosts.asSequence()
            .filter { it.second <= seconds.toLong() }
            .map { it.first }
            .maxWithOrNull { left, right -> java.lang.Long.compareUnsigned(left, right) }
        val newerId = realPosts.asSequence()
            .filter { it.second > seconds.toLong() }
            .map { it.first }
            .minWithOrNull { left, right -> java.lang.Long.compareUnsigned(left, right) }
        if (olderOrEqualId != null && newerId != null &&
            java.lang.Long.compareUnsigned(olderOrEqualId, newerId) >= 0
        ) {
            return null
        }
        repeat(MAX_ID_GENERATION_ATTEMPTS) {
            val offset = ThreadLocalRandom.current().nextLong(1L, ID_OFFSET_BOUND)
            val value = SnsLocalPostIdentity.createInTimelineRange(olderOrEqualId, newerId, offset)
                ?: return@repeat
            val key = java.lang.Long.toUnsignedString(value)
            if (registered.contains(key)) return@repeat
            val lookup = snsApi.cachedNativeSnsInfoLookup(key)
            if (!lookup.querySucceeded) {
                return null
            }
            if (lookup.nativeInfo == null) {
                return TimelineIdPlacement(value, olderOrEqualId, newerId)
            }
        }
        return null
    }

    private fun reloadCurrentTimeline(): Boolean {
        val mvvmListClass = KavaReflector.loadClass(IMPROVE_MVVM_LIST_CLASS, context.hostClassLoader())
        if (mvvmListClass != null) {
            val mvvmList = findCurrentTimelineAdapter(mvvmListClass)
            if (mvvmList != null && refreshImproveMvvmList(mvvmList)) return true
        }
        if (improveTimelineActive) return true
        val method = timelineLocalReloadMethod ?: locateTimelineLocalReloadMethod()
            ?: return true
        installTimelineAdapterTracker(method)
        val adapter = timelineAdapterRef.get() ?: findCurrentTimelineAdapter(method.declaringClass)
            ?: return true
        return KavaReflector.invokeSuccessfully(method, adapter, "")
    }

    private fun parseUnsignedId(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        return value.toLongOrNull() ?: runCatching { java.lang.Long.parseUnsignedLong(value) }.getOrNull()
    }

    fun reloadTimelineAdapter(adapter: Any?): Boolean {
        if (reloadImproveTimeline(adapter)) return true
        if (improveTimelineActive) return true
        val method = timelineLocalReloadMethod ?: locateTimelineLocalReloadMethod() ?: return false
        installTimelineAdapterTracker(method)
        val tracked = timelineAdapterRef.get()
        val target = when {
            method.declaringClass.isInstance(adapter) -> adapter
            method.declaringClass.isInstance(tracked) -> tracked
            else -> findNestedTimelineAdapter(adapter, method.declaringClass)
                ?: findCurrentTimelineAdapter(method.declaringClass)
        } ?: return false
        return KavaReflector.invokeSuccessfully(method, target, "")
    }

    private fun reloadImproveTimeline(adapter: Any?): Boolean {
        adapter ?: return false
        val mvvmListClass = KavaReflector.loadClass(IMPROVE_MVVM_LIST_CLASS, context.hostClassLoader())
            ?: return false
        val mvvmList = findNestedTimelineAdapter(adapter, mvvmListClass) ?: return false
        return refreshImproveMvvmList(mvvmList)
    }

    private fun refreshImproveMvvmList(mvvmList: Any): Boolean {
        val mvvmListClass = mvvmList.javaClass
        val method = improveTimelineRefreshMethod?.takeIf { isImproveTimelineRefreshMethod(it, mvvmListClass) }
            ?: locateImproveTimelineRefreshMethod(mvvmListClass)
            ?: return false
        val refreshed = if (Modifier.isStatic(method.modifiers)) {
            KavaReflector.invokeSuccessfully(method, null, mvvmList, null, 1, null)
        } else {
            KavaReflector.invokeSuccessfully(method, mvvmList)
        }
        if (refreshed) {
            improveTimelineActive = true
        }
        return refreshed
    }

    @Synchronized
    private fun locateImproveTimelineRefreshMethod(mvvmListClass: Class<*>): Method? {
        improveTimelineRefreshMethod?.takeIf { isImproveTimelineRefreshMethod(it, mvvmListClass) }
            ?.let { return it }
        val runtimeKey = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
        DexMethodCache.load(cachePrefs, runtimeKey, context.hostClassLoader(), CACHE_IMPROVE_TIMELINE_REFRESH)
            ?.takeIf { isImproveTimelineRefreshMethod(it, mvvmListClass) }
            ?.let {
                improveTimelineRefreshMethod = it
                return it
            }
        val method = runCatching {
            context.dexKitBridge().findMethod(FindMethod().apply {
                matcher(MethodMatcher().declaredClass(IMPROVE_MVVM_LIST_CLASS).usingStrings("submitRefreshAll"))
            }).mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
                .filter { isImproveTimelineRefreshMethod(it, mvvmListClass) }
                .singleOrNull()
        }.onFailure { logger("朋友圈 Improve 本地数据重载入口定位失败", it) }.getOrNull() ?: return null
        DexMethodCache.save(cachePrefs, runtimeKey, CACHE_IMPROVE_TIMELINE_REFRESH, method)
        improveTimelineRefreshMethod = method
        return method
    }

    private fun isImproveTimelineRefreshMethod(method: Method, mvvmListClass: Class<*>): Boolean {
        if (method.declaringClass != mvvmListClass || method.returnType != Void.TYPE) return false
        if (!Modifier.isStatic(method.modifiers)) return method.parameterTypes.isEmpty()
        val types = method.parameterTypes
        return types.size == 4 && types[0] == mvvmListClass &&
            types[2] == Integer.TYPE && types[3] == Any::class.java
    }

    private fun findCurrentTimelineAdapter(expectedClass: Class<*>): Any? {
        val activity = WeChatApis.currentActivity()?.currentActivity() ?: return null
        findNestedTimelineAdapter(activity, expectedClass)?.let { return it }
        var type: Class<*>? = activity.javaClass
        while (type != null && type != Any::class.java) {
            KavaReflector.declaredFields(type).forEach { field ->
                val value = KavaReflector.readField(field, activity)
                if (expectedClass.isInstance(value)) return value
            }
            type = type.superclass
        }
        return null
    }

    private fun findNestedTimelineAdapter(root: Any?, expectedClass: Class<*>): Any? {
        root ?: return null
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        fun visit(value: Any?, depth: Int): Any? {
            value ?: return null
            if (expectedClass.isInstance(value)) return value
            if (depth >= MAX_ADAPTER_SEARCH_DEPTH || !visited.add(value)) return null
            val name = value.javaClass.name
            if (!name.startsWith("com.tencent.mm.") &&
                !name.startsWith("androidx.recyclerview.") &&
                !name.startsWith("android.widget.")) {
                return null
            }
            var type: Class<*>? = value.javaClass
            while (type != null && type != Any::class.java) {
                for (field in KavaReflector.declaredFields(type)) {
                    if (Modifier.isStatic(field.modifiers)) continue
                    val nested = KavaReflector.readField(field, value)
                    if (expectedClass.isInstance(nested)) return nested
                    visit(nested, depth + 1)?.let { return it }
                }
                type = type.superclass
            }
            return null
        }
        return visit(root, 0)
    }

    @Synchronized
    private fun locateTimelineLocalReloadMethod(): Method? {
        timelineLocalReloadMethod?.takeIf(::isTimelineLocalReloadMethod)?.let { return it }
        val runtimeKey = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
        DexMethodCache.load(cachePrefs, runtimeKey, context.hostClassLoader(), CACHE_TIMELINE_LOCAL_RELOAD)
            ?.takeIf(::isTimelineLocalReloadMethod)
            ?.let {
                timelineLocalReloadMethod = it
                return it
            }
        val method = runCatching {
            context.dexKitBridge().findMethod(FindMethod().apply {
                matcher(MethodMatcher().usingStrings("onNotifyChange", "SnsTimeLineVendingAdapter"))
            }).mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
                .filter(::isTimelineLocalReloadMethod)
                .singleOrNull()
        }.onFailure { logger("朋友圈本地 Cursor 重载入口定位失败", it) }.getOrNull() ?: return null
        DexMethodCache.save(cachePrefs, runtimeKey, CACHE_TIMELINE_LOCAL_RELOAD, method)
        timelineLocalReloadMethod = method
        return method
    }

    private fun isTimelineLocalReloadMethod(method: Method): Boolean {
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE &&
            method.parameterTypes.contentEquals(arrayOf(String::class.java)) &&
            android.widget.BaseAdapter::class.java.isAssignableFrom(method.declaringClass)
    }

    @Synchronized
    private fun installTimelineAdapterTracker(method: Method): Boolean {
        if (timelineAdapterTrackerInstalled) return true
        if (!isTimelineLocalReloadMethod(method)) return false
        return runCatching {
            HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val adapter = param.thisObject ?: return
                    if (method.declaringClass.isInstance(adapter)) {
                        timelineAdapterRef = WeakReference(adapter)
                    }
                }
            })
            timelineAdapterTrackerInstalled = true
            true
        }.onFailure { logger("朋友圈本地 Cursor Adapter 跟踪安装失败", it) }.getOrDefault(false)
    }

    @Synchronized
    private fun installSourceTypeGuard(): Boolean {
        if (sourceTypeGuardInstalled) return true
        val snsInfoClass = KavaReflector.loadClass(
            "com.tencent.mm.plugin.sns.storage.SnsInfo",
            context.hostClassLoader()
        ) ?: return false
        val method = KavaReflector.findMethodRecursive(
            snsInfoClass,
            "removeSourceFlag",
            Integer.TYPE
        ) ?: return false
        if (method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)) return false
        return runCatching {
            HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val rawId = KavaReflector.readField(param.thisObject, "field_snsId") ?: return
                    val id = normalizeId(rawId.toString()) ?: return
                    if (!isFakeId(id)) return
                    val requested = (param.args.getOrNull(0) as? Number)?.toInt() ?: return
                    val effective = requested and TIMELINE_SOURCE_TYPE.inv()
                    if (effective == 0) {
                        param.result = null
                    } else {
                        param.args[0] = effective
                    }
                }
            })
            sourceTypeGuardInstalled = true
            true
        }.onFailure { logger("朋友圈伪转发 sourceType 保护安装失败", it) }.getOrDefault(false)
    }

    private fun repairRegisteredSourceTypes() {
        val ids = prefs.getStringSet(
            MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS,
            emptySet()
        ).orEmpty()
        if (ids.isEmpty()) return
        val snsApi = WeChatApis.snsApi() ?: return
        ids.forEach { id ->
            val info = snsApi.cachedNativeSnsInfo(id) ?: return@forEach
            val current = (KavaReflector.readField(info, "field_sourceType") as? Number)?.toInt()
                ?: return@forEach
            val expected = current or TIMELINE_SOURCE_TYPE
            if (current == expected) return@forEach
            if (KavaReflector.writeField(info, "field_sourceType", expected)) {
                snsApi.updateCachedNativeSnsInfo(info, notifyObservers = false)
            }
        }
    }

    @Synchronized
    private fun installDeleteGuard(): Boolean {
        if (deleteGuardInstalled) return true
        val runtimeKey = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
        val cached = DexMethodCache.load(cachePrefs, runtimeKey, context.hostClassLoader(), CACHE_DELETE_CALLBACK)
        val method = cached?.takeIf(::isDeleteCallback) ?: runCatching {
            context.dexKitBridge().findMethod(FindMethod().apply {
                matcher(MethodMatcher().usingStrings("delete by server", "onItemDelClick:"))
            }).mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
                .filter(::isDeleteCallback).firstOrNull()
        }.getOrNull() ?: return false
        DexMethodCache.save(cachePrefs, runtimeKey, CACHE_DELETE_CALLBACK, method)
        return runCatching {
            HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val id = findTaggedId(param.thisObject) ?: return
                    if (!isFakeId(id)) return
                    val info = WeChatApis.snsApi()?.cachedNativeSnsInfo(id) ?: return
                    KavaReflector.invokeMethod(info, "setItemDie")
                    if (WeChatApis.snsApi()?.updateCachedNativeSnsInfo(info) == true) {
                        removeFakeId(id)
                        return
                    }
                    // Never let a failed local mark fall through to WeChat's server-delete branch.
                    param.result = null
                    val numericId = runCatching { java.lang.Long.parseUnsignedLong(id) }.getOrNull()
                    if (numericId != null && WeChatApis.snsApi()?.deleteCachedNativeSnsInfo(numericId) == true) {
                        removeFakeId(id)
                        WeChatApis.snsApi()?.refreshTimeline()
                    } else {
                        logger("朋友圈伪转发本地删除失败，已阻止服务端删除", null)
                    }
                }
            })
            deleteGuardInstalled = true
            true
        }.onFailure { logger("朋友圈伪转发本地删除保护安装失败", it) }.getOrDefault(false)
    }

    private fun isDeleteCallback(method: Method): Boolean = method.parameterTypes.contentEquals(
        arrayOf(java.lang.Boolean.TYPE, String::class.java)
    ) && method.returnType == Void.TYPE &&
        method.declaringClass.name.startsWith("com.tencent.mm.plugin.sns.ui.listener.")

    private fun findTaggedId(owner: Any?): String? {
        var type = owner?.javaClass
        while (owner != null && type != null && type != Any::class.java) {
            for (field in KavaReflector.declaredFields(type)) {
                val view = KavaReflector.readField(field, owner) as? View ?: continue
                val tag = view.tag as? String ?: continue
                return normalizeId(tag)
            }
            type = type.superclass
        }
        return null
    }

    private fun normalizeId(raw: String): String? {
        val value = raw.trim().removePrefix("sns_table_").removePrefix("ad_table_")
        value.toLongOrNull()?.let { return java.lang.Long.toUnsignedString(it) }
        return runCatching { java.lang.Long.parseUnsignedLong(value) }.getOrNull()?.let(java.lang.Long::toUnsignedString)
    }

    private fun isFakeId(id: String): Boolean = prefs.getStringSet(
        MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS, emptySet()
    ).orEmpty().contains(id)

    private fun removeFakeId(id: String) {
        val ids = prefs.getStringSet(MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS, emptySet()).orEmpty().toMutableSet()
        if (ids.remove(id)) prefs.edit().putStringSet(MomentsFakeInteractionSettings.KEY_FAKE_FORWARD_IDS, ids).commit()
    }

    companion object {
        private const val TIMELINE_SOURCE_TYPE = 6
        private const val ID_POSITION_QUERY_LIMIT = 2000
        private const val MAX_ADAPTER_SEARCH_DEPTH = 4
        private const val MAX_ID_GENERATION_ATTEMPTS = 64
        private const val ID_OFFSET_BOUND = 0x10000L
        private const val CACHE_PREFS = "Yoo_moments_fake_forward_cache"
        private const val CACHE_DELETE_CALLBACK = "fake_forward_delete_callback_v1"
        private const val CACHE_TIMELINE_LOCAL_RELOAD = "fake_forward_timeline_local_reload_v1"
        private const val CACHE_IMPROVE_TIMELINE_REFRESH = "fake_forward_improve_timeline_refresh_v1"
        private const val IMPROVE_MVVM_LIST_CLASS = "com.tencent.mm.plugin.mvvmlist.MvvmList"
    }
}
