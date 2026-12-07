package dev.yoo.dexkit

import dev.yoo.compat.DynamicFeatureContracts as Contract
import dev.yoo.compat.FinderDetailContract
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/** URI + native invocation semantics, independent of host profile and obfuscated aliases. */
object WxEnhFinderDetailLocator {
    private const val SCHEMA = "finder-detail-native-v2"
    private const val URI = "/cgi-bin/micromsg-bin/findergetcommentdetail"
    private const val CGI_PACKAGE = "com.tencent.mm.modelbase."
    private const val CONSTRUCTOR = "constructor_v2"
    private const val CALLBACK = "callback_v2"
    private const val DISPATCH = "dispatch_v2"
    private const val NATIVE_CALLER = "native_caller_v2"
    private const val CALLBACK_ROUTE = "callback_route_v2"
    private val slots = listOf(CONSTRUCTOR, CALLBACK, DISPATCH, NATIVE_CALLER, CALLBACK_ROUTE)
    private val constructorAnchors = setOf(URI, "feedUsername", "username", "encryptedObjectId", "clientUdfKv",
        "getIdScene scene:", "CgiGetFinderFeedComment init pullScene:")
    private val nativeAnchors = setOf("tryGetFinderObject ", "requestFinderObject wait ", "requestFinderObject notify ")
    private val callbackAnchors = setOf("[onCgiBack] errType=", " errCode=", "[onCgiBack] feedId=", "FinderFeedCgi")

    data class Binding(val constructor: Constructor<*>, val callback: Method,
                       val contract: FinderDetailContract, val dispatch: Method? = null)
    private data class Proven(val binding: Binding, val nativeCaller: Method? = null, val callbackRoute: Method? = null)

    fun locate(context: FeatureContext): Binding? {
        var result: Binding? = null
        DexInstallScheduler.runDexKitTask(Runnable {
            result = try { locateSerial(context) } catch (failure: Throwable) {
                Contract.rethrowCancellation(failure)
                HLog.e("[Yoo:FinderDetail] 动态详情能力定位失败", failure)
                null
            }
        })
        return result
    }

    private fun locateSerial(context: FeatureContext): Binding? {
        val loader = context.hostClassLoader()
        val base = context.dexFinder().protobufNetSceneBaseClass ?: return null
        val prefs = DexMethodCache.prefs(context.hostContext(), "Yoo_$SCHEMA")
        val key = DexMethodCache.runtimeKey(context.hostContext(), loader)
            .takeIf { it.isNotBlank() }?.let { "$it|$SCHEMA" }.orEmpty()
        val constructor = DexMethodCache.loadConstructor(prefs, key, loader, CONSTRUCTOR)
        val callback = DexMethodCache.load(prefs, key, loader, CALLBACK)
        val dispatch = DexMethodCache.load(prefs, key, loader, DISPATCH)
        val nativeCaller = DexMethodCache.load(prefs, key, loader, NATIVE_CALLER)
        val route = DexMethodCache.load(prefs, key, loader, CALLBACK_ROUTE)
        if (dispatch == null && nativeCaller == null && route == null) {
            FinderDetailContract.forDynamicLegacy(constructor, callback, base)?.let {
                return Binding(requireNotNull(constructor), requireNotNull(callback), it)
            }
        } else {
            FinderDetailContract.forDynamicCgi(constructor, callback, dispatch, nativeCaller, route, base)?.let {
                if (validOverrides(requireNotNull(callback), requireNotNull(dispatch), requireNotNull(route))) {
                    return Binding(requireNotNull(constructor), callback, it, dispatch)
                }
            }
        }
        slots.forEach { DexMethodCache.clear(prefs, key, it) }
        val candidates = context.dexKitBridge().findMethod(FindMethod().matcher(MethodMatcher().usingEqStrings(URI)))
            .filter { it.isConstructor }.flatMap { data ->
                val request = try { data.getConstructorInstance(loader) } catch (failure: Throwable) {
                    Contract.rethrowCancellation(failure); null
                } ?: return@flatMap emptyList()
                val legacy = KavaReflector.declaredMethods(request.declaringClass).mapNotNull { response ->
                    FinderDetailContract.forDynamicLegacy(request, response, base)?.let {
                        Proven(Binding(request, response, it))
                    }
                }
                legacy + modern(context, data, request, base)
            }.distinctBy { listOf(it.binding.constructor, it.binding.callback, it.binding.dispatch, it.nativeCaller, it.callbackRoute) }
        val proven = Contract.unique(candidates)
        if (proven == null) {
            HLog.e("[Yoo:FinderDetail] 详情URI/构造/回调/原生参数证据缺失或不唯一，跳过此项: count=${candidates.size}")
            return null
        }
        val binding = proven.binding
        DexMethodCache.saveConstructor(prefs, key, CONSTRUCTOR, binding.constructor)
        DexMethodCache.save(prefs, key, CALLBACK, binding.callback)
        binding.dispatch?.let { DexMethodCache.save(prefs, key, DISPATCH, it) }
        proven.nativeCaller?.let { DexMethodCache.save(prefs, key, NATIVE_CALLER, it) }
        proven.callbackRoute?.let { DexMethodCache.save(prefs, key, CALLBACK_ROUTE, it) }
        return binding
    }

    private fun modern(context: FeatureContext, data: MethodData, constructor: Constructor<*>, base: Class<*>): List<Proven> {
        if (!FinderDetailContract.dynamicCgiConstructor(constructor) || !data.usingStrings.containsAll(constructorAnchors)) return emptyList()
        val owner = constructor.declaringClass
        val methods = KavaReflector.declaredMethods(owner)
        val callbacks = methods.filter { method ->
            method.returnType == Void.TYPE && Contract.instance(method) &&
                method.parameterTypes.contentEquals(arrayOf(Integer.TYPE, Integer.TYPE, String::class.java,
                    KavaReflector.loadClass("com.tencent.mm.protobuf.f", context.hostClassLoader()), base))
        }.filter { method ->
            val evidence = context.dexKitBridge().getMethodData(method) ?: return@filter false
            evidence.usingStrings.containsAll(callbackAnchors) && evidence.invokes.any {
                WxEnhFinderDetailLocator.method(context, it)?.let { parent -> overrides(method, parent) } == true
            }
        }
        val dispatches = methods.filter { method ->
            Contract.instance(method) && method.parameterCount == 0 && Contract.hostReference(method.returnType)
        }.filter { method ->
            val root = rootMethod(method) ?: return@filter false
            context.dexKitBridge().getMethodData(root)?.usingStrings?.contains("RunCgi NetSceneQueue not ready!") == true &&
                context.dexKitBridge().getMethodData(method)?.invokes?.any {
                    WxEnhFinderDetailLocator.method(context, it)?.let { parent -> overrides(method, parent) } == true
                } == true
        }
        val callers = data.callers.mapNotNull { caller ->
            val native = method(context, caller) ?: return@mapNotNull null
            if (Contract.instance(native) && Contract.hostReference(native.returnType) &&
                native.parameterTypes.contentEquals(arrayOf(java.lang.Long.TYPE, String::class.java, Integer.TYPE)) &&
                caller.usingStrings.containsAll(nativeAnchors)) native else null
        }.distinct()
        val candidates = mutableListOf<Proven>()
        for (callback in callbacks) for (dispatch in dispatches) {
            val routes = hierarchy(owner.superclass).flatMap { KavaReflector.declaredMethods(it).asSequence() }
                .filter { route -> route.name != callback.name && Contract.instance(route) && route.returnType == Void.TYPE &&
                    route.parameterTypes.contentEquals(callback.parameterTypes) && rootMethod(route) != null }
                .filter { route -> reachesCallback(context, route, callback) }.toList()
            for (route in routes) for (caller in callers) {
                val contract = FinderDetailContract.forDynamicCgi(constructor, callback, dispatch, caller, route, base) ?: continue
                if (!validOverrides(callback, dispatch, route)) continue
                // Reads only the caller's actual loader DEX containers; never executes a host constructor as a probe.
                if (!FinderCgiDexEvidenceReader.prove(caller, constructor, dispatch, contract)) {
                    HLog.e("[Yoo:FinderDetail] 实际加载代码的参数角色/默认mask/同对象发送证书不足，跳过详情补全: ${caller.toGenericString()}")
                    continue
                }
                candidates += Proven(Binding(constructor, callback, contract, dispatch), caller, route)
            }
        }
        return candidates
    }

    private fun validOverrides(callback: Method, dispatch: Method, route: Method): Boolean =
        hierarchy(callback.declaringClass.superclass).flatMap { KavaReflector.declaredMethods(it).asSequence() }
            .any { overrides(callback, it) } && rootMethod(dispatch) != null && rootMethod(route) != null

    private fun rootMethod(method: Method): Method? = hierarchy(method.declaringClass)
        .filter { it.name.startsWith(CGI_PACKAGE) }.mapNotNull { root ->
            KavaReflector.declaredMethods(root).singleOrNull {
                Contract.instance(it) && it.name == method.name && it.returnType == method.returnType &&
                    it.parameterTypes.contentEquals(method.parameterTypes)
            }
        }.lastOrNull()

    private fun overrides(child: Method, parent: Method): Boolean = Contract.instance(parent) &&
        parent.declaringClass != child.declaringClass && parent.declaringClass.isAssignableFrom(child.declaringClass) &&
        child.name == parent.name && child.returnType == parent.returnType && child.parameterTypes.contentEquals(parent.parameterTypes)

    /** Framework callback -> optional boolean bridge -> virtual Finder callback, all within the CGI hierarchy. */
    private fun reachesCallback(context: FeatureContext, route: Method, callback: Method): Boolean {
        fun walk(current: Method, depth: Int, seen: Set<Method>): Boolean {
            if (depth < 0 || current in seen) return false
            val invoked = context.dexKitBridge().getMethodData(current)?.invokes.orEmpty().mapNotNull { method(context, it) }
            return invoked.any { target ->
                if (!Contract.instance(target) || !target.declaringClass.isAssignableFrom(callback.declaringClass) ||
                    target.returnType != Void.TYPE) false
                else if (target.name == callback.name && target.parameterTypes.contentEquals(callback.parameterTypes)) true
                else {
                    val p = target.parameterTypes
                    p.size == callback.parameterCount + 1 && p.last() == java.lang.Boolean.TYPE &&
                        p.dropLast(1).toTypedArray().contentEquals(callback.parameterTypes) && walk(target, depth - 1, seen + current)
                }
            }
        }
        return walk(route, 2, emptySet())
    }

    private fun hierarchy(type: Class<*>?): Sequence<Class<*>> = generateSequence(type) { it.superclass }.takeWhile { it != Any::class.java }
    private fun method(context: FeatureContext, data: MethodData): Method? = try {
        if (data.isConstructor) null else data.getMethodInstance(context.hostClassLoader())
    } catch (failure: Throwable) { Contract.rethrowCancellation(failure); null }
}
