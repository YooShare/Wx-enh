package dev.yoo.hooks.api.sns

import android.content.Context
import android.os.Looper
import dev.yoo.compat.DynamicFeatureContracts
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.matchers.ClassMatcher
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class SnsInteractionLocator(
    private val context: Context,
    private val classLoader: ClassLoader,
    private val dexKitBridge: DexKitBridge?,
    private val logger: (String) -> Unit
) {
    private val prefs = DexMethodCache.prefs(context, PREFS_NAME)

    @Volatile
    private var likeMethod: Pair<String, Method>? = null

    @Volatile
    private var commentMethod: Pair<String, Method>? = null

    @Volatile
    private var commentGuardMethods: Pair<String, List<Method>>? = null

    @Volatile
    private var refreshConstructor: Pair<String, Constructor<*>>? = null

    fun nativeLikeMethod(): Method? {
        val runtimeKey = DexMethodCache.runtimeKey(context, classLoader)
        likeMethod?.takeIf { runtimeKey.isNotBlank() && it.first == runtimeKey }?.second
            ?.takeIf(::isNativeLikeMethod)?.let { return it }
        DexMethodCache.load(prefs, runtimeKey, classLoader, CACHE_LIKE)
            ?.takeIf(::isNativeLikeMethod)
            ?.let {
                likeMethod = runtimeKey to it
                return it
            }
        val bridge = dexKitBridge ?: return null
        return runDexQuery { runCatching {
            bridge.findClass(
                FindClass().apply {
                    matcher(
                        ClassMatcher().apply {
                            usingEqStrings("MicroMsg.SnsService", "can not add Comment")
                        }
                    )
                }
            ).asSequence()
                .mapNotNull { KavaReflector.loadClass(it.name, classLoader) }
                .flatMap { KavaReflector.declaredMethods(it).asSequence() }
                .firstOrNull(::isNativeLikeMethod)
                ?.also {
                    likeMethod = runtimeKey to it
                    DexMethodCache.save(prefs, runtimeKey, CACHE_LIKE, it)
                }
        }.onFailure {
            DynamicFeatureContracts.rethrowCancellation(it)
            logger("定位朋友圈原生点赞方法失败: ${it.message}")
        }.getOrNull() }
    }

    fun nativeCommentMethod(): Method? {
        val runtimeKey = DexMethodCache.runtimeKey(context, classLoader)
        commentMethod?.takeIf { runtimeKey.isNotBlank() && it.first == runtimeKey }?.second
            ?.takeIf(::isNativeCommentMethod)?.let { return it }
        DexMethodCache.load(prefs, runtimeKey, classLoader, CACHE_COMMENT)
            ?.takeIf(::isNativeCommentMethod)
            ?.let {
                commentMethod = runtimeKey to it
                return it
            }
        val bridge = dexKitBridge ?: return null
        return runDexQuery { runCatching {
            bridge.findClass(
                FindClass().apply {
                    matcher(
                        ClassMatcher().apply {
                            usingEqStrings("MicroMsg.SnsService", "can not add Comment")
                        }
                    )
                }
            ).asSequence()
                .mapNotNull { KavaReflector.loadClass(it.name, classLoader) }
                .flatMap { KavaReflector.declaredMethods(it).asSequence() }
                .firstOrNull(::isNativeCommentMethod)
                ?.also {
                    commentMethod = runtimeKey to it
                    DexMethodCache.save(prefs, runtimeKey, CACHE_COMMENT, it)
                }
        }.onFailure {
            DynamicFeatureContracts.rethrowCancellation(it)
            logger("定位朋友圈原生评论方法失败: ${it.message}")
        }.getOrNull() }
    }

    fun interactionNodeClass(): Class<*>? {
        return nativeCommentMethod()?.returnType?.takeUnless {
            it == Void.TYPE || it.isPrimitive || it == Any::class.java
        }
    }

    fun nativeCommentGuardMethods(): List<Method> {
        val runtimeKey = DexMethodCache.runtimeKey(context, classLoader)
        commentGuardMethods?.takeIf { runtimeKey.isNotBlank() && it.first == runtimeKey }?.second
            ?.takeIf(::hasCompleteCommentGuardSet)?.let { return it }
        DexMethodCache.loadList(prefs, runtimeKey, classLoader, CACHE_COMMENT_GUARDS)
            .filter(::isNativeCommentGuardMethod)
            .distinctBy { it.toGenericString() }
            .takeIf(::hasCompleteCommentGuardSet)
            ?.let {
                commentGuardMethods = runtimeKey to it
                return it
            }
        val owner = nativeCommentMethod()?.declaringClass ?: return emptyList()
        val methods = KavaReflector.declaredMethods(owner)
            .filter(::isNativeCommentGuardMethod)
            .distinctBy { it.toGenericString() }
        if (!hasCompleteCommentGuardSet(methods)) {
            DexMethodCache.clear(prefs, runtimeKey, CACHE_COMMENT_GUARDS)
            logger("朋友圈评论保护入口不完整: count=${methods.size}")
            commentGuardMethods = null
            return emptyList()
        }
        DexMethodCache.saveList(prefs, runtimeKey, CACHE_COMMENT_GUARDS, methods)
        commentGuardMethods = runtimeKey to methods
        return methods
    }

    fun timelineRefreshConstructor(): Constructor<*>? {
        val runtimeKey = DexMethodCache.runtimeKey(context, classLoader)
        refreshConstructor?.takeIf { runtimeKey.isNotBlank() && it.first == runtimeKey }?.second
            ?.takeIf(::isTimelineRefreshConstructor)?.let { return it }
        DexMethodCache.loadConstructor(prefs, runtimeKey, classLoader, CACHE_REFRESH)
            ?.takeIf(::isTimelineRefreshConstructor)
            ?.let {
                refreshConstructor = runtimeKey to it
                return it
            }
        val bridge = dexKitBridge ?: return null
        return runDexQuery { runCatching {
            bridge.findClass(
                FindClass().apply {
                    matcher(
                        ClassMatcher().apply {
                            usingEqStrings("MicroMsg.NetSceneSnsTimeLine")
                        }
                    )
                }
            ).asSequence()
                .mapNotNull { KavaReflector.loadClass(it.name, classLoader) }
                .flatMap { KavaReflector.declaredConstructors(it).asSequence() }
                .firstOrNull(::isTimelineRefreshConstructor)
                ?.also {
                    refreshConstructor = runtimeKey to it
                    DexMethodCache.saveConstructor(prefs, runtimeKey, CACHE_REFRESH, it)
                }
        }.onFailure {
            DynamicFeatureContracts.rethrowCancellation(it)
            logger("定位朋友圈原生刷新请求失败: ${it.message}")
        }.getOrNull() }
    }

    private fun <T> runDexQuery(query: () -> T?): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        var result: T? = null
        DexInstallScheduler.runDexKitTask(Runnable { result = query() })
        return result
    }

    private fun isNativeLikeMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return Modifier.isStatic(method.modifiers) &&
            method.returnType != Void.TYPE &&
            types.size == 4 &&
            types[0].name == SNS_INFO_CLASS &&
            types[1] == Integer.TYPE &&
            !types[2].isPrimitive &&
            types[3] == Integer.TYPE
    }

    private fun isNativeCommentMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return Modifier.isStatic(method.modifiers) &&
            method.returnType != Void.TYPE &&
            types.size == 7 &&
            types[0].name == SNS_INFO_CLASS &&
            types[1] == Integer.TYPE &&
            types[2] == String::class.java &&
            types[3] == java.lang.Long.TYPE &&
            types[4] == String::class.java &&
            types[5] == java.lang.Boolean.TYPE &&
            types[6] == Integer.TYPE
    }

    private fun isNativeCommentGuardMethod(method: Method): Boolean {
        return isNativeCommentMethod(method) || isNativeCommentNodeMethod(method)
    }

    private fun isNativeCommentNodeMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return Modifier.isStatic(method.modifiers) &&
            method.returnType != Void.TYPE &&
            (types.size == 7 || types.size == 8) &&
            types[0].name == SNS_INFO_CLASS &&
            types[1] == Integer.TYPE &&
            !types[2].isPrimitive &&
            !types[3].isPrimitive &&
            types[3] == method.returnType &&
            types[4] == java.lang.Boolean.TYPE &&
            types[5] == Integer.TYPE &&
            types[6] == Integer.TYPE &&
            (types.size == 7 || types[7] == String::class.java)
    }

    private fun hasCompleteCommentGuardSet(methods: List<Method>): Boolean {
        return methods.any(::isNativeCommentMethod) && methods.any(::isNativeCommentNodeMethod)
    }

    private fun isTimelineRefreshConstructor(constructor: Constructor<*>): Boolean {
        val types = constructor.parameterTypes
        return types.size == 3 &&
            types[0] == java.lang.Long.TYPE &&
            types[1] == java.lang.Long.TYPE &&
            types[2] == Integer.TYPE
    }

    companion object {
        const val SNS_INFO_CLASS = "com.tencent.mm.plugin.sns.storage.SnsInfo"

        private const val PREFS_NAME = "Yoo_sns_interaction_method_cache"
        private const val CACHE_LIKE = "native_like_v1"
        private const val CACHE_COMMENT = "native_comment_v1"
        private const val CACHE_COMMENT_GUARDS = "native_comment_guards_v2"
        private const val CACHE_REFRESH = "timeline_refresh_v1"
    }
}
