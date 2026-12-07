package dev.yoo.dexkit

import dev.yoo.compat.GameEmojiContract
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** All scans run on the shared scheduler lane. Sends only use the certified native emoji registry. */
object GameEmojiLocator {
    data class Binding(val key: String, val method: Method, val manager: Method, val root: Method,
                       val storage: Method, val lookup: Method, val task: Method?, val layout: GameEmojiContract.Layout) {
        fun methods() = listOf(method, manager, root, storage, lookup) + listOfNotNull(task)
        fun nativeResult(game: Int, value: Int): Any? {
            val result = GameEmojiContract.result(game, value) ?: return null
            val registry = KavaReflector.invokeOrThrow(root, null) ?: return null
            if (registry.javaClass != storage.declaringClass) return null
            val store = KavaReflector.invokeOrThrow(storage, registry) ?: return null
            if (!lookup.declaringClass.isInstance(store)) return null
            val target = KavaReflector.invokeOrThrow(lookup, store, result.md5) ?: return null
            return layout.copyNativeResult(target, game, value)
        }
    }

    fun key(context: FeatureContext): String = DexMethodCache.runtimeKey(
        context.hostContext(), context.hostClassLoader(), GameEmojiContract.SCHEMA
    )

    fun resolve(context: FeatureContext, expectedKey: String): Binding? {
        if (!DexInstallScheduler.isInDexKitTask() || expectedKey.isBlank() || key(context) != expectedKey) return null
        try {
            val loader = context.hostClassLoader()
            val prefs = DexMethodCache.prefs(context.hostContext(), "Yoo_game_emoji_locator_v2")
            if (prefs.getString("runtime", null) != expectedKey) prefs.edit().clear().putString("runtime", expectedKey).apply()
            fun bind(methods: List<Method>): Binding? {
                if (methods.size !in 5..6) return null
                val (send, manager, root, storage, lookup) = methods
                if (!GameEmojiContract.sendMethod(send) || !GameEmojiContract.managerMethod(manager) ||
                    root.parameterCount != 0 || !Modifier.isStatic(root.modifiers) || root.returnType !== storage.declaringClass ||
                    storage.parameterCount != 0 || Modifier.isStatic(storage.modifiers) || storage.returnType !== lookup.declaringClass ||
                    Modifier.isStatic(lookup.modifiers) || lookup.returnType !== send.parameterTypes[1] ||
                    !lookup.parameterTypes.contentEquals(arrayOf(String::class.java)) ||
                    methods.any { KavaReflector.loadClass(it.declaringClass.name, loader) !== it.declaringClass }) return null
                val task = methods.getOrNull(5)
                if (task != null && (task.returnType != java.lang.Boolean.TYPE || Modifier.isStatic(task.modifiers) ||
                        !task.parameterTypes.contentEquals(send.parameterTypes))) return null
                val layout = GameEmojiContract.layout(send.parameterTypes[1], loader) ?: return null
                return Binding(expectedKey, send, manager, root, storage, lookup, task, layout)
            }
            bind(DexMethodCache.loadList(prefs, expectedKey, loader, "binding"))?.let { return it }
            DexMethodCache.clear(prefs, expectedKey, "binding")
            fun method(data: MethodData): Method? = try {
                if (data.isConstructor) null else data.getMethodInstance(loader)
            } catch (failure: Throwable) { DexInstallScheduler.rethrowIfCancelled(failure); null }
            fun search(vararg strings: String) = context.dexKitBridge().findMethod(
                FindMethod().matcher(MethodMatcher().usingStrings(strings.toList()))
            )
            val send = search("NetSceneUploadEmoji: msgId", "MicroMsg.EmojiFeatureService")
                .mapNotNull(::method).filter(GameEmojiContract::sendMethod).distinct().singleOrNull() ?: return null
            val managers = search("sendEmoji: context is null", "sendEmoji: emoji not found")
                .filter { method(it)?.let(GameEmojiContract::managerMethod) == true }
            val managerData = managers.singleOrNull() ?: return null
            val manager = method(managerData) ?: return null
            val calls = managerData.invokes.mapNotNull(::method).distinct()
            val lookup = calls.filter { !Modifier.isStatic(it.modifiers) && it.returnType === send.parameterTypes[1] &&
                it.parameterTypes.contentEquals(arrayOf(String::class.java)) }.singleOrNull() ?: return null
            val storage = calls.filter { !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 &&
                it.returnType === lookup.declaringClass }.singleOrNull() ?: return null
            val root = calls.filter { Modifier.isStatic(it.modifiers) && it.parameterCount == 0 &&
                it.returnType === storage.declaringClass }.singleOrNull() ?: return null
            // 80 has a parallel task gate. The same chosen private EmojiInfo reaches its task DTO
            // before async dispatch; 78 has no such invoked branch. Never rely on a thread-local later.
            val taskData = managerData.invokes.filter { data ->
                val candidate = method(data) ?: return@filter false
                candidate.returnType == java.lang.Boolean.TYPE && !Modifier.isStatic(candidate.modifiers) &&
                    candidate.parameterTypes.contentEquals(send.parameterTypes)
            }
            val task = if (taskData.isEmpty()) null else {
                val data = taskData.singleOrNull() ?: return null
                if (data.usingStrings.none { it == "trySendEmojiTask failed, fallback legacy" }) return null
                method(data) ?: return null
            }
            val found = bind(listOf(send, manager, root, storage, lookup) + listOfNotNull(task)) ?: return null
            if (key(context) != expectedKey) return null
            DexMethodCache.saveList(prefs, expectedKey, "binding", found.methods())
            return found
        } catch (failure: Throwable) {
            DexInstallScheduler.rethrowIfCancelled(failure)
            HLog.e("[Yoo:GameEmoji] 游戏表情目标定位失败 runtime=$expectedKey", failure)
            return null
        }
    }
}
