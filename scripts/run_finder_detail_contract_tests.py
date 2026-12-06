#!/usr/bin/env python3
"""Offline contracts for the COMPLETE production FinderFeedDetailResolver Kotlin source.

Directly compiles production WeChatHostProfile.java, FinderDetailContract.java and
FinderFeedDetailResolver.kt; no copied/extracted resolver or contract implementation.
Only Android, cache/reflection/hook/network boundaries and host signature fixtures are
replaced. The cache/schema boundary is an in-memory test map, NOT production
DexMethodCache or Android SharedPreferences. Hooks are manually delivered mock
after-callbacks, NOT ART/Xposed hooks.

All generated sources/classes are temporary. No Gradle, network, SDK, app execution,
user script or APK access. Requires an existing JDK and cached Kotlin compiler/stdlib.
JAVA/JAVAC accept wrapper arguments. No JUnit or statically printed PASS count.

Scope: exact 78/80 contracts, arguments/mask, pending before sync/async delivery,
feed identity/error handling, no unrelated interception, constructor errors, descriptor
cache validation/reuse and hook handle failure/retry. Does NOT establish real APK ABI,
ART behavior, actual network responses, accounts, databases, Finder UI or persistence.
"""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path.home() / '.gradle/caches/modules-2/files-2.1'
PRODUCTION = ROOT / 'app/src/main/java'
# Independent fixed fixture ABI: do not derive these names/types from production contract.
MODERN_TYPES = [
    'long', 'java.lang.String', 'int', 'int', 'java.lang.String', 'boolean',
    'com.tencent.mm.protobuf.g', 'com.tencent.mm.plugin.finder.storage.yn0', 'long',
    'java.lang.String', 'boolean', 'boolean', 'java.lang.String', 'gd5.z03', 'int',
    'gd5.r92', 'boolean', 'gd5.ho6', 'com.tencent.mm.protobuf.g', 'java.lang.String',
    'gd5.bb4', 'java.lang.String', 'int', 'int', 'java.lang.String', 'java.lang.Integer',
    'com.tencent.mm.protobuf.g', 'gd5.c33', 'boolean', 'java.lang.String', 'gd5.jq2',
    'gd5.rq2', 'int', 'kotlin.jvm.internal.j',
]
CALLBACK_80 = ['int', 'int', 'java.lang.String', 'com.tencent.mm.protobuf.f',
               'com.tencent.mm.modelbase.n1']
CALLBACK_78 = ['int', 'int', 'int', 'java.lang.String', 'com.tencent.mm.network.y0', 'byte[]']
VARIANTS = ('valid', 'wrong-owner', 'bad-signature', 'static', 'abstract', 'wrong-return')


def cached(group, artifact, version=None, required=True):
    base = CACHE / group / artifact
    jars = sorted((base / version).glob('*/*.jar')) if version else sorted(base.glob('*/*/*.jar'))
    jars = [p for p in jars if not p.name.endswith(('-sources.jar', '-javadoc.jar'))]
    if jars:
        return jars[-1]
    if required:
        raise SystemExit(f'Missing local Kotlin dependency: {group}:{artifact}:{version or "*"}; offline only')
    return None


def put(root, name, text):
    path = root / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf-8')
    return path


COMMON = {
'android/os/Looper.java': r'''
package android.os;
public final class Looper {
    private static final Looper MAIN = new Looper();
    private static final ThreadLocal<Looper> LOCAL = new ThreadLocal<>();
    public static Looper myLooper() { return LOCAL.get(); }
    public static Looper getMainLooper() { return MAIN; }
    public static void setMainForCurrentThread(boolean main) { if (main) LOCAL.set(MAIN); else LOCAL.remove(); }
}
''',
'dev/yoo/utils/HLog.java': r'''
package dev.yoo.utils;
import java.util.ArrayList;
import java.util.List;
public final class HLog {
    public static final List<Throwable> failures = new ArrayList<>();
    public static final List<String> messages = new ArrayList<>();
    public static void e(String message) { e(message, null); }
    public static synchronized void e(String message, Throwable failure) { messages.add(message); if (failure != null) failures.add(failure); }
    public static void reset() { messages.clear(); failures.clear(); }
}
''',
'dev/yoo/utils/KavaReflector.java': r'''
package dev.yoo.utils;
import java.lang.reflect.*;
public final class KavaReflector {
    public static int classLoads, methodScans, constructorScans;
    public static Class<?> loadClass(String name, ClassLoader loader) {
        classLoads++;
        try { return Class.forName(name, false, loader); } catch (ClassNotFoundException failure) { return null; }
    }
    public static java.util.List<Constructor<?>> declaredConstructors(Class<?> type) { constructorScans++; return java.util.Arrays.asList(type.getDeclaredConstructors()); }
    public static java.util.List<Method> declaredMethods(Class<?> type) { methodScans++; return java.util.Arrays.asList(type.getDeclaredMethods()); }
    public static java.util.List<Field> declaredFields(Class<?> type) { return java.util.Arrays.asList(type.getDeclaredFields()); }
    public static boolean isStatic(Field field) { return Modifier.isStatic(field.getModifiers()); }
    public static boolean isStatic(Method method) { return Modifier.isStatic(method.getModifiers()); }
    public static Object newInstanceOrThrow(Constructor<?> constructor, Object... arguments) throws Exception {
        if (constructor == null) throw new NoSuchMethodException("constructor is null");
        constructor.setAccessible(true); return constructor.newInstance(arguments);
    }
    public static Object newInstance(Constructor<?> constructor, Object... arguments) {
        try { return newInstanceOrThrow(constructor, arguments); } catch (Exception failure) { return null; }
    }
    public static Object invokeOrThrow(Method method, Object receiver, Object... args) throws Exception {
        if (method == null) throw new NoSuchMethodException("method is null");
        method.setAccessible(true); return method.invoke(receiver, args);
    }
    public static Method findMethodRecursive(Class<?> type, String name, Class<?>... parameters) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try { Method method = current.getDeclaredMethod(name, parameters); method.trySetAccessible(); return method; }
            catch (ReflectiveOperationException ignored) {}
        } return null;
    }
    public static Object invokeMethod(Object receiver, String name, Object... args) {
        if (receiver == null) return null;
        for (Class<?> current = receiver.getClass(); current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
                try { method.trySetAccessible(); return method.invoke(receiver, args); } catch (Exception ignored) {}
            }
        } return null;
    }
    public static Object readField(Field field, Object receiver) {
        try { return field.trySetAccessible() ? field.get(receiver) : null; } catch (Exception failure) { return null; }
    }
    public static Object readField(Object receiver, String name) {
        if (receiver == null) return null;
        for (Class<?> current = receiver.getClass(); current != null; current = current.getSuperclass()) {
            try { return readField(current.getDeclaredField(name), receiver); } catch (NoSuchFieldException ignored) {}
        } return null;
    }
    public static void reset() { classLoads = methodScans = constructorScans = 0; }
}
''',
'dev/yoo/compat/xposed/XC_MethodHook.java': r'''
package dev.yoo.compat.xposed;
public abstract class XC_MethodHook {
    public static class MethodHookParam {
        public Object thisObject;
        public Object[] args;
        public Object result;
        public Throwable throwable;
        public boolean hasThrowable() { return throwable != null; }
    }
    public static class Unhook {}
    protected void afterHookedMethod(MethodHookParam parameter) throws Throwable {}
    public final void deliverAfter(MethodHookParam parameter) throws Throwable { afterHookedMethod(parameter); }
}
''',
'dev/yoo/hooks/core/HookRegistry.java': r'''
package dev.yoo.hooks.core;
import dev.yoo.compat.xposed.XC_MethodHook;
import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;
public final class HookRegistry {
    private static final HookRegistry INSTANCE = new HookRegistry();
    private static final ConcurrentHashMap<Method, XC_MethodHook> callbacks = new ConcurrentHashMap<>();
    public static boolean returnHandle = true;
    public static int hookCalls, deliveries, interceptions;
    public static HookRegistry get() { return INSTANCE; }
    public XC_MethodHook.Unhook hook(Method method, XC_MethodHook callback) {
        hookCalls++;
        if (!returnHandle) return null;
        callbacks.put(method, callback); return new XC_MethodHook.Unhook();
    }
    public static void fire(Object scene, Object[] args, Throwable failure) throws Throwable {
        for (var entry : callbacks.entrySet()) {
            if (entry.getKey().getDeclaringClass() != scene.getClass()) continue;
            XC_MethodHook.MethodHookParam parameter = new XC_MethodHook.MethodHookParam();
            parameter.thisObject = scene; parameter.args = args; parameter.throwable = failure;
            Object original = new Object(); parameter.result = original;
            entry.getValue().deliverAfter(parameter); deliveries++;
            if (parameter.result != original || parameter.throwable != failure) interceptions++;
        }
    }
    public static void reset() { callbacks.clear(); returnHandle = true; hookCalls = deliveries = interceptions = 0; }
}
''',
'dev/yoo/dexkit/DexFinder.java': r'''
package dev.yoo.dexkit;
import dev.yoo.compat.WeChatHostProfile;
public final class DexFinder {
    public final WeChatHostProfile hostProfile;
    public DexFinder(WeChatHostProfile profile) { hostProfile = profile; }
}
''',
'dev/yoo/hooks/core/FeatureContext.java': r'''
package dev.yoo.hooks.core;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.dexkit.DexFinder;
public final class FeatureContext {
    private final ClassLoader loader;
    private final DexFinder finder;
    private final Object context = new Object();
    public FeatureContext(WeChatHostProfile profile, ClassLoader loader) { finder = new DexFinder(profile); this.loader = loader; }
    public DexFinder dexFinder() { return finder; }
    public ClassLoader hostClassLoader() { return loader; }
    public Object hostContext() { return context; }
}
''',
'dev/yoo/dexkit/DexMethodCache.java': r'''
package dev.yoo.dexkit;
import java.lang.reflect.*;
import java.util.concurrent.ConcurrentHashMap;
public final class DexMethodCache {
    // Explicit CACHE BOUNDARY: fixture maps do not execute production preferences,
    // descriptor decoding, runtime identity comparison, locking, commit or persistence.
    // Only one resolver-owned preference namespace participates in this fixture.
    private static final ConcurrentHashMap<String,Object> entries = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Object,String> schemas = new ConcurrentHashMap<>();
    public static int saves, clears, runtimeKeys, schemaChecks, schemaClears;
    public static boolean schemaAccepted = true;
    public static String runtimeKey(Object context, ClassLoader loader) { runtimeKeys++; return "fixture:" + System.identityHashCode(loader); }
    public static Object prefs(Object context, String name) { return name; }
    public static boolean ensureSchema(Object prefs, String schema) {
        schemaChecks++;
        if (!schemaAccepted || schema == null || schema.isBlank()) return false;
        if (schema.equals(schemas.get(prefs))) return true;
        entries.clear(); schemas.put(prefs, schema); schemaClears++; return true;
    }
    public static Constructor<?> loadConstructor(Object prefs, String key, ClassLoader loader, String name) {
        Object value = entries.get(key + "|" + name); return value instanceof Constructor ? (Constructor<?>) value : null;
    }
    public static Method load(Object prefs, String key, ClassLoader loader, String name) {
        Object value = entries.get(key + "|" + name); return value instanceof Method ? (Method) value : null;
    }
    public static void saveConstructor(Object prefs, String key, String name, Constructor<?> value) { saves++; entries.put(key + "|" + name, value); }
    public static void save(Object prefs, String key, String name, Method value) { saves++; entries.put(key + "|" + name, value); }
    public static void clear(Object prefs, String key, String name) { clears++; entries.remove(key + "|" + name); }
    public static void seed(ClassLoader loader, String name, Object value) { entries.put("fixture:" + System.identityHashCode(loader) + "|" + name, value); }
    public static void reset() {
        entries.clear(); schemas.clear(); schemaAccepted = true;
        saves = clears = runtimeKeys = schemaChecks = schemaClears = 0;
    }
}
''',
'dev/yoo/hooks/api/core/WeChatApis.java': r'''
package dev.yoo.hooks.api.core;
import dev.yoo.test.HostSignals;
public final class WeChatApis {
    private static final Network NETWORK = new Network();
    public static Network network() { return NETWORK; }
    public static final class Network {
        public boolean sendRequest(Object scene) throws Exception { return HostSignals.sendNetwork(scene); }
    }
}
''',
'com/tencent/mm/protocal/protobuf/FinderObject.java': r'''
package com.tencent.mm.protocal.protobuf;
public class FinderObject {
    public long id;
    public FinderObject(long id) { this.id = id; }
    public long getId() { return id; }
}
''',
'com/tencent/mm/protobuf/f.java': r'''
package com.tencent.mm.protobuf;
import com.tencent.mm.protocal.protobuf.FinderObject;
public class f {
    public FinderObject feedObject;
    public f() {}
    public f(FinderObject object) { feedObject = object; }
    public FinderObject getFeedObject() { return feedObject; }
}
''',
'com/tencent/mm/network/y0.java': r'''
package com.tencent.mm.network;
import com.tencent.mm.protocal.protobuf.FinderObject;
public class y0 extends com.tencent.mm.protobuf.f {
    public y0(FinderObject object) { super(object); }
}
''',
'dev/yoo/test/HostSignals.java': r'''
package dev.yoo.test;
import dev.yoo.hooks.core.HookRegistry;
import com.tencent.mm.protocal.protobuf.FinderObject;
public final class HostSignals {
    public static Object lastScene;
    public static Object[] lastArguments;
    public static int constructed, networkCalls, cgiCalls;
    public static int errType, errCode;
    public static boolean asynchronous, sendAccepted = true, nullFuture;
    public static long responseFeedId = Long.MIN_VALUE;
    public static RuntimeException constructorFailure;
    public static Throwable callbackFailure, deliveryFailure;
    private static Thread deliveryThread;
    public static void constructed(Object scene, Object[] arguments) {
        if (constructorFailure != null) throw constructorFailure;
        constructed++; lastScene = scene; lastArguments = arguments;
    }
    public static boolean sendNetwork(Object scene) throws Exception {
        networkCalls++; if (sendAccepted) deliver(scene, false); return sendAccepted;
    }
    public static f06.g runCgi(Object scene) throws Exception {
        cgiCalls++; if (!nullFuture) deliver(scene, true); return nullFuture ? null : new f06.g();
    }
    private static void deliver(Object scene, boolean modern) throws Exception {
        Runnable action = () -> {
            try {
                long expected = ((Number) lastArguments[0]).longValue();
                FinderObject object = new FinderObject(responseFeedId == Long.MIN_VALUE ? expected : responseFeedId);
                Object response = modern ? new com.tencent.mm.protobuf.f(object) : new com.tencent.mm.network.y0(object);
                Object[] args = modern ? new Object[]{errType, errCode, "fixture", response, null}
                    : new Object[]{12345, errType, errCode, "fixture", response, new byte[]{1,2,3}};
                HookRegistry.fire(scene, args, callbackFailure);
            } catch (Throwable failure) { deliveryFailure = failure; }
        };
        if (asynchronous) {
            deliveryThread = new Thread(action, "mock-finder-after-callback"); deliveryThread.start();
        } else action.run();
    }
    public static void awaitDelivery() throws Exception {
        if (deliveryThread != null) { deliveryThread.join(5000); if (deliveryThread.isAlive()) throw new AssertionError("callback fixture did not finish"); }
        if (deliveryFailure != null) throw new AssertionError("callback fixture failed", deliveryFailure);
    }
    public static void reset() throws Exception {
        awaitDelivery(); deliveryThread = null; lastScene = null; lastArguments = null;
        constructed = networkCalls = cgiCalls = errType = errCode = 0;
        asynchronous = nullFuture = false; sendAccepted = true; responseFeedId = Long.MIN_VALUE;
        constructorFailure = null; callbackFailure = deliveryFailure = null;
    }
}
''',
}


def host_source(modern, variant):
    owner = 'th2.g4' if modern else 'js3.m'
    if variant == 'wrong-owner':
        owner = 'fixture.Wrong80' if modern else 'fixture.Wrong78'
    package, name = owner.rsplit('.', 1)
    constructor = list(MODERN_TYPES) if modern else ['long', 'java.lang.String', 'int', 'int']
    callback = list(CALLBACK_80 if modern else CALLBACK_78)
    if variant == 'bad-signature':
        constructor[0] = 'int'; callback[0] = 'long'
    parameters = ', '.join(f'{type_} p{index}' for index, type_ in enumerate(constructor))
    values = ', '.join(f'p{i}' for i in range(len(constructor)))
    callback_params = ', '.join(f'{type_} c{index}' for index, type_ in enumerate(callback))
    callback_name = 'A' if modern else 'onGYNetEnd'
    modifier = 'public abstract' if variant == 'abstract' else 'public'
    callback_mod = 'public static' if variant == 'static' else 'public'
    callback_return = 'int' if variant == 'wrong-return' else 'void'
    callback_body = '{ return 0; }' if variant == 'wrong-return' else '{}'
    if variant == 'abstract':
        callback_mod = 'public abstract'; callback_body = ';'
    dispatch = ''
    if modern:
        dispatch_mod = 'public static' if variant == 'static' else 'public'
        dispatch_return = 'Object' if variant == 'wrong-return' else 'f06.g'
        dispatch_args = 'int wrong' if variant == 'bad-signature' else ''
        dispatch_body = '{ return new Object(); }' if variant == 'wrong-return' else '{ return dev.yoo.test.HostSignals.runCgi(this); }'
        if variant == 'static': dispatch_body = '{ return new f06.g(); }'
        if variant == 'abstract': dispatch_mod = 'public abstract'; dispatch_body = ';'
        dispatch = f'{dispatch_mod} {dispatch_return} k({dispatch_args}) throws Exception {dispatch_body}'
    source = f'''package {package};
{modifier} class {name} {{
    public {name}({parameters}) {{ dev.yoo.test.HostSignals.constructed(this, new Object[]{{{values}}}); }}
    {callback_mod} {callback_return} {callback_name}({callback_params}) {callback_body}
    {dispatch}
}}
'''
    return owner.replace('.', '/') + '.java', source


KOTLIN_SUITE = r'''
package dev.yoo.hooks.items.shortvideo

import android.os.Looper
import dev.yoo.compat.FinderDetailContract
import dev.yoo.compat.WeChatHostProfile
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.test.HostSignals
import dev.yoo.utils.HLog
import dev.yoo.utils.KavaReflector
import com.tencent.mm.protocal.protobuf.FinderObject
import java.net.URLClassLoader
import java.nio.file.Path

private var assertions = 0
private fun ensure(value: Boolean, message: String) {
    assertions++
    if (!value) throw AssertionError(message)
}
private fun equal(expected: Any?, actual: Any?, message: String) = ensure(expected == actual, "$message expected=$expected actual=$actual")
private fun reset() {
    HostSignals.reset(); HookRegistry.reset(); DexMethodCache.reset(); KavaReflector.reset(); HLog.reset()
    Looper.setMainForCurrentThread(false)
}
private fun loader(root: String, version: String, variant: String = "valid") =
    URLClassLoader(arrayOf(Path.of(root, version, variant).toUri().toURL()), FinderDetailContract::class.java.classLoader)
private fun profile(modern: Boolean) = if (modern) WeChatHostProfile.WX_8080 else WeChatHostProfile.WX_8078
private fun version(modern: Boolean) = if (modern) "80" else "78"
private fun owner(modern: Boolean) = if (modern) "th2.g4" else "js3.m"
private fun primeSchema(schema: String = FinderDetailContract.CACHE_SCHEMA) {
    ensure(DexMethodCache.ensureSchema("Yoo_finder_feed_detail_cache", schema), "prepare fixture-only cache schema")
}

private fun contractTests(root: String, modern: Boolean) {
    val p = profile(modern)
    val c = FinderDetailContract.forHost(p)!!
    equal(modern, c.usesCgi, "transport profile")
    equal(owner(modern), c.requestClassName, "independent request class")
    equal(if (modern) "wx8080-cgi-v3" else "wx8078-netscene-v3", c.cacheVersion, "versioned descriptors")
    equal(if (modern) "A" else "onGYNetEnd", c.callbackName, "exact callback name")
    equal(if (modern) "k" else "", c.dispatchName, "exact dispatch name")
    equal(if (modern) 0 else 1, c.errorTypeIndex(), "errType index")
    equal(if (modern) 1 else 2, c.errorCodeIndex(), "errCode index")
    equal(if (modern) 3 else 4, c.responseIndex(), "response index")
    equal(if (modern) -1 else 5, c.rawResponseIndex(), "raw response index")
    ensure(!c.matchesConstructor(null) && !c.matchesCallback(null) && !c.matchesDispatch(null), "null descriptors rejected")
    val expected = if (modern) arrayOf<Any?>(77L, "nonce", 21, 2, "", true, null, null, 0L,
        null, false, false, null, null, 0, null, false, null, null, null, null, null, 0, 0,
        null, null, null, null, false, null, null, null, -8256, null)
        else arrayOf<Any?>(77L, "nonce", 21, 912345)
    val actual = c.arguments(77L, "nonce", 21, 912345)
    equal(expected.size, actual.size, "argument count")
    expected.indices.forEach { equal(expected[it], actual[it], "independent argument slot $it modern=$modern") }
    loader(root, version(modern)).use { cl ->
        val clazz = cl.loadClass(owner(modern))
        val ctor = clazz.declaredConstructors.single()
        val callback = clazz.declaredMethods.single { it.name == c.callbackName }
        ensure(c.matchesConstructor(ctor), "exact real-shaped ctor accepted")
        ensure(c.matchesCallback(callback), "exact real-shaped callback accepted")
        val expectedTypes = if (modern) listOf(__MODERN_TYPES__) else listOf("long", "java.lang.String", "int", "int")
        equal(expectedTypes, ctor.parameterTypes.map { it.name }, "independently locked constructor ABI")
        val dispatch = if (modern) clazz.getDeclaredMethod("k") else null
        if (modern) {
            equal("f06.g", dispatch!!.returnType.name, "independent dispatch return type")
            ensure(c.matchesDispatch(dispatch), "exact CGI dispatch accepted")
        } else ensure(!c.matchesDispatch(callback), "legacy has no CGI dispatch")
        ensure(c.matchesBundle(ctor, callback, dispatch), "same actual owner request bundle accepted")
        ensure(!c.matchesBundle(null, callback, dispatch), "bundle requires constructor")
        ensure(!c.matchesBundle(ctor, null, dispatch), "bundle requires callback")
        if (modern) ensure(!c.matchesBundle(ctor, callback, null), "CGI bundle requires dispatch")
        else ensure(!c.matchesBundle(ctor, callback, callback), "legacy bundle rejects stray dispatch")
        loader(root, version(modern)).use { foreign ->
            val sameName = foreign.loadClass(owner(modern))
            ensure(clazz != sameName && clazz.name == sameName.name, "independent loader owns identical binary name")
            val foreignCtor = sameName.declaredConstructors.single()
            val foreignCallback = sameName.declaredMethods.single { it.name == c.callbackName }
            ensure(c.matchesConstructor(foreignCtor) && c.matchesCallback(foreignCallback), "individual same-name ABI still matches")
            ensure(!c.matchesBundle(ctor, foreignCallback, dispatch), "mixed-loader callback bundle rejected")
            ensure(!c.matchesBundle(foreignCtor, callback, dispatch), "mixed-loader constructor bundle rejected")
            if (modern) {
                val foreignDispatch = sameName.getDeclaredMethod("k")
                ensure(c.matchesDispatch(foreignDispatch), "foreign dispatch independently has full known ABI")
                ensure(!c.matchesBundle(ctor, callback, foreignDispatch), "mixed-loader dispatch bundle rejected")
            }
        }
    }
    for (variant in listOf("wrong-owner", "bad-signature", "static", "abstract", "wrong-return")) {
        loader(root, version(modern), variant).use { cl ->
            val className = if (variant == "wrong-owner") (if (modern) "fixture.Wrong80" else "fixture.Wrong78") else owner(modern)
            val clazz = cl.loadClass(className)
            if (variant in listOf("wrong-owner", "bad-signature", "abstract"))
                ensure(!c.matchesConstructor(clazz.declaredConstructors.single()), "reject $variant constructor modern=$modern")
            ensure(!c.matchesCallback(clazz.declaredMethods.single { it.name == c.callbackName }), "reject $variant callback modern=$modern")
            if (modern) ensure(!c.matchesDispatch(clazz.declaredMethods.single { it.name == "k" }), "reject $variant dispatch")
        }
    }
}

private fun integration(root: String, modern: Boolean, asynchronous: Boolean) {
    reset()
    loader(root, version(modern)).use { cl ->
        val context = FeatureContext(profile(modern), cl)
        val resolver = FinderFeedDetailResolver.locate(context)
        ensure(resolver != null, "locate production resolver modern=$modern")
        val scans = KavaReflector.classLoads + KavaReflector.methodScans + KavaReflector.constructorScans
        val repeated = FinderFeedDetailResolver.locate(context)
        ensure(repeated != null, "cached locate succeeds")
        equal(scans, KavaReflector.classLoads + KavaReflector.methodScans + KavaReflector.constructorScans, "cached descriptors avoid rescan")
        equal(1, HookRegistry.hookCalls, "cached callback does not duplicate hook")
        equal(2, DexMethodCache.schemaChecks, "production resolver consults schema boundary on each locate")
        equal(1, DexMethodCache.schemaClears, "matching schema does not clear reusable fixture descriptors")
        HostSignals.asynchronous = asynchronous
        val result = resolver!!.resolve("123456789", "nonce-value", 31)
        HostSignals.awaitDelivery()
        ensure(result is FinderObject && result.id == 123456789L, "actual resolver returns matching feed sync/async")
        equal(if (modern) 0 else 1, HostSignals.networkCalls, "legacy-only network dispatch")
        equal(if (modern) 1 else 0, HostSignals.cgiCalls, "modern-only k dispatch")
        equal(123456789L, HostSignals.lastArguments[0], "request feed id")
        equal("nonce-value", HostSignals.lastArguments[1], "request nonce")
        equal(31, HostSignals.lastArguments[2], "request comment scene")
        if (modern) {
            equal(34, HostSignals.lastArguments.size, "34-argument synthetic constructor")
            equal(2, HostSignals.lastArguments[3], "native getIdScene is 2 not identity hash")
            equal("", HostSignals.lastArguments[4], "native empty string")
            equal(true, HostSignals.lastArguments[5], "native boolean true")
            equal(null, HostSignals.lastArguments[13], "native null context")
            equal(-8256, HostSignals.lastArguments[32], "native default mask")
            equal(null, HostSignals.lastArguments[33], "native null marker")
        } else equal(4, HostSignals.lastArguments.size, "legacy four-argument constructor")
        ensure(resolver.resolve("123456789", "nonce-value", 31) === result, "successful result cache returns original object")
        equal(1, HostSignals.constructed, "successful result cache avoids new request")
        equal(0, HookRegistry.interceptions, "after hook never changes request result/throwable")
        // The callback is hooked, but an unrelated request has no pending entry and is untouched.
        val ctor = cl.loadClass(owner(modern)).declaredConstructors.single()
        val unrelated = ctor.newInstance(*FinderDetailContract.forHost(profile(modern))!!.arguments(99L, "other", 20, 7))
        HookRegistry.fire(unrelated, emptyArray<Any?>(), null)
        equal(0, HookRegistry.interceptions, "unrelated callback untouched")
    }
}

private fun failures(root: String, modern: Boolean) {
    for (mode in listOf("mismatch", "error", "err-type", "callback-throw", "constructor-throw", "send-fail", "main-thread", "invalid-id")) {
        reset()
        loader(root, version(modern)).use { cl ->
            val resolver = FinderFeedDetailResolver.locate(FeatureContext(profile(modern), cl))!!
            val originalFailure = IllegalArgumentException("fixture-original-constructor-failure")
            when (mode) {
                "mismatch" -> HostSignals.responseFeedId = 999L
                "error" -> HostSignals.errCode = 1
                "err-type" -> HostSignals.errType = 2
                "callback-throw" -> HostSignals.callbackFailure = IllegalStateException("native callback error")
                "constructor-throw" -> HostSignals.constructorFailure = originalFailure
                "send-fail" -> if (modern) HostSignals.nullFuture = true else HostSignals.sendAccepted = false
                "main-thread" -> Looper.setMainForCurrentThread(true)
            }
            val result = resolver.resolve(if (mode == "invalid-id") "not-a-number" else "77", "nonce", 0)
            HostSignals.awaitDelivery()
            ensure(result == null, "actual resolver fails closed mode=$mode modern=$modern")
            equal(0, HookRegistry.interceptions, "failure callback not intercepted")
            if (mode == "constructor-throw") {
                ensure(HLog.failures.any { it === originalFailure || it.cause === originalFailure }, "original constructor failure retained in logged cause")
                equal(0, HostSignals.networkCalls + HostSignals.cgiCalls, "constructor failure sends nothing")
            }
            if (mode in listOf("main-thread", "invalid-id")) equal(0, HostSignals.constructed, "preflight failure creates no request")
        }
    }
    Looper.setMainForCurrentThread(false)
}

private fun cacheAndHandleFailures(root: String, modern: Boolean) {
    for (badEntry in listOf("constructor", "callback")) {
        reset()
        loader(root, version(modern)).use { good ->
            loader(root, version(modern), "wrong-owner").use { wrong ->
                val wrongName = if (modern) "fixture.Wrong80" else "fixture.Wrong78"
                val valid = good.loadClass(owner(modern))
                val invalid = wrong.loadClass(wrongName)
                val constructorOwner = if (badEntry == "constructor") invalid else valid
                val callbackOwner = if (badEntry == "callback") invalid else valid
                primeSchema() // Keep seeded poison alive until production member validation.
                DexMethodCache.seed(good, "request_constructor_v3", constructorOwner.declaredConstructors.single())
                DexMethodCache.seed(good, "request_callback_v3", callbackOwner.declaredMethods.single { it.name == (if (modern) "A" else "onGYNetEnd") })
                if (modern) DexMethodCache.seed(good, "request_dispatch_v3", valid.getDeclaredMethod("k"))
                val resolver = FinderFeedDetailResolver.locate(FeatureContext(profile(modern), good))
                ensure(resolver != null, "wrong-owner cached $badEntry repaired")
                ensure(KavaReflector.classLoads > 0 && DexMethodCache.clears >= 2, "invalid cached $badEntry independently forces scan")
                ensure(resolver!!.resolve("55", "repaired", 20) is FinderObject, "repaired descriptor runs production path")
            }
        }
    }
    reset()
    loader(root, version(modern)).use { cl ->
        val context = FeatureContext(profile(modern), cl)
        HookRegistry.returnHandle = false
        ensure(FinderFeedDetailResolver.locate(context) == null, "missing hook handle rejects installation")
        equal(0, DexMethodCache.saves, "failed install does not save success descriptors")
        HookRegistry.returnHandle = true
        ensure(FinderFeedDetailResolver.locate(context) != null, "hook failure remains retryable")
        equal(2, HookRegistry.hookCalls, "failed hook not marked installed")
    }
    if (modern) {
        reset()
        loader(root, "80").use { good -> loader(root, "80", "wrong-return").use { bad ->
            val clazz = good.loadClass("th2.g4")
            primeSchema()
            DexMethodCache.seed(good, "request_constructor_v3", clazz.declaredConstructors.single())
            DexMethodCache.seed(good, "request_callback_v3", clazz.declaredMethods.single { it.name == "A" })
            DexMethodCache.seed(good, "request_dispatch_v3", bad.loadClass("th2.g4").getDeclaredMethod("k"))
            ensure(FinderFeedDetailResolver.locate(FeatureContext(profile(true), good)) != null, "bad cached dispatch repaired")
            equal(0, KavaReflector.classLoads, "valid cached constructor and callback not rescanned")
            ensure(KavaReflector.methodScans > 0, "invalid dispatch triggers exact method validation")
        } }
    }
}

private fun mixedLoaderCache(root: String, modern: Boolean) {
    val entries = if (modern) listOf("constructor", "callback", "dispatch") else listOf("constructor", "callback")
    for (entry in entries) {
        reset()
        loader(root, version(modern)).use { good -> loader(root, version(modern)).use { foreign ->
            val valid = good.loadClass(owner(modern))
            val other = foreign.loadClass(owner(modern))
            ensure(valid != other && valid.name == other.name, "poison uses distinct actual owners with identical names")
            primeSchema()
            DexMethodCache.seed(good, "request_constructor_v3", (if (entry == "constructor") other else valid).declaredConstructors.single())
            DexMethodCache.seed(good, "request_callback_v3", (if (entry == "callback") other else valid).declaredMethods.single {
                it.name == (if (modern) "A" else "onGYNetEnd")
            })
            if (modern) DexMethodCache.seed(good, "request_dispatch_v3", (if (entry == "dispatch") other else valid).getDeclaredMethod("k"))
            val resolver = FinderFeedDetailResolver.locate(FeatureContext(profile(modern), good))
            ensure(resolver != null, "same-name foreign $entry repaired")
            if (entry == "dispatch") {
                equal(0, KavaReflector.classLoads, "dispatch poison preserves valid constructor/callback")
                ensure(KavaReflector.methodScans > 0, "foreign dispatch cannot bypass concrete-owner rescan")
            } else {
                ensure(KavaReflector.classLoads > 0 && DexMethodCache.clears >= 2, "foreign $entry invalidates the request member pair")
            }
            ensure(resolver!!.resolve("56", "same-name-repair", 20) is FinderObject, "repaired mixed-loader cache remains usable")
            equal(valid, HostSignals.lastScene.javaClass, "request created by current fixture-loader owner")
            equal(1, HookRegistry.hookCalls, "foreign cache does not install additional owner hook")
        } }
    }
}

private fun schemaBoundary(root: String, modern: Boolean) {
    reset()
    loader(root, version(modern)).use { good ->
        val clazz = good.loadClass(owner(modern))
        primeSchema("fixture-old-schema")
        DexMethodCache.seed(good, "request_constructor_v3", clazz.declaredConstructors.single())
        DexMethodCache.seed(good, "request_callback_v3", clazz.declaredMethods.single { it.name == (if (modern) "A" else "onGYNetEnd") })
        if (modern) DexMethodCache.seed(good, "request_dispatch_v3", clazz.getDeclaredMethod("k"))
        ensure(FinderFeedDetailResolver.locate(FeatureContext(profile(modern), good)) != null, "production caller replaces old schema via boundary")
        equal(2, DexMethodCache.schemaClears, "old fixture schema clears descriptors rather than validating old slots")
        ensure(KavaReflector.classLoads > 0, "schema change forces actual resolver's member bind")
    }
    reset()
    loader(root, version(modern)).use { good ->
        DexMethodCache.schemaAccepted = false
        ensure(FinderFeedDetailResolver.locate(FeatureContext(profile(modern), good)) == null, "failed schema boundary stops this resolver")
        equal(0, KavaReflector.classLoads + KavaReflector.methodScans + KavaReflector.constructorScans, "schema failure does not bind targets")
        equal(0, HookRegistry.hookCalls + DexMethodCache.saves, "schema failure publishes neither hook nor descriptors")
        equal(0, HostSignals.constructed + HostSignals.networkCalls + HostSignals.cgiCalls, "schema failure never probes a request")
    }
}

fun main(arguments: Array<String>) {
    val root = arguments.single()
    equal("finder-detail-v4-verified-request-bundle", FinderDetailContract.CACHE_SCHEMA, "independent feature cache schema")
    ensure(FinderDetailContract.forHost(null) == null, "unknown/null profile contract fails closed")
    ensure(WeChatHostProfile.forVersion("8.0.79", 3200L) == null, "unknown host profile")
    reset()
    loader(root, "80").use { cl ->
        val context = FeatureContext(null, cl)
        ensure(FinderFeedDetailResolver.locate(context) == null, "unknown profile cannot fabricate an active request contract")
        equal(0, KavaReflector.classLoads + KavaReflector.methodScans + KavaReflector.constructorScans, "unknown request contract performs no scans")
        equal(0, HookRegistry.hookCalls, "unknown request contract installs no hooks")
        equal(0, HostSignals.constructed + HostSignals.networkCalls + HostSignals.cgiCalls, "unknown request contract sends no probing request")
        equal(0, DexMethodCache.schemaChecks + DexMethodCache.saves, "unknown request contract does not publish verified cache state")
        ensure(HLog.messages.single().contains("仅停用此项主动查询"), "unknown active-query limitation is explicit")
        ensure(FinderFeedDetailResolver.locate(context) == null, "unknown active query remains unavailable on repeat")
        equal(1, HLog.messages.size, "unknown runtime reports the limitation only once")
    }
    for (modern in listOf(false, true)) {
        contractTests(root, modern)
        integration(root, modern, false)
        integration(root, modern, true)
        failures(root, modern)
        cacheAndHandleFailures(root, modern)
        mixedLoaderCache(root, modern)
        schemaBoundary(root, modern)
    }
    HostSignals.awaitDelivery()
    println("FinderDetailContract + complete production FinderFeedDetailResolver assertions=$assertions")
    println("BOUNDARY: schema checks use an in-memory map stub, not production DexMethodCache or Android prefs")
}
'''


def main():
    production_java = [PRODUCTION / 'dev/yoo/compat/WeChatHostProfile.java',
                       PRODUCTION / 'dev/yoo/compat/FinderDetailContract.java']
    production_kotlin = PRODUCTION / 'dev/yoo/hooks/items/shortvideo/FinderFeedDetailResolver.kt'
    for source in production_java + [production_kotlin]:
        if not source.is_file():
            raise SystemExit(f'Missing actual production source: {source}')
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable'))
    compiler_version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = (cached('org.jetbrains.kotlin', artifact, compiler_version, False)
               or cached('org.jetbrains.kotlin', artifact, required=False))
        if jar:
            compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar:
            compiler.append(jar)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', compiler_version)]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    print('Compiling complete actual Finder resolver + actual Java contracts; offline mock boundaries.', flush=True)
    print('Manual after-callbacks are not evidence of ART hooks, native network, ABI or persistence.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-finder-detail-contract-') as temporary:
        temporary = Path(temporary)
        sources = temporary / 'source'
        classes = temporary / 'classes'
        classes.mkdir()
        common = [put(sources, name, text) for name, text in COMMON.items()]
        placeholders = set(MODERN_TYPES + CALLBACK_80 + ['f06.g'])
        placeholders -= {'long', 'int', 'boolean', 'java.lang.String', 'java.lang.Integer', 'com.tencent.mm.protobuf.f'}
        for name in sorted(placeholders):
            package, class_name = name.rsplit('.', 1)
            common.append(put(sources, name.replace('.', '/') + '.java',
                              f'package {package}; public class {class_name} {{}}\n'))
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '-source', '17', '-target', '17',
                                '-classpath', cp, '-d', str(classes)]
                       + list(map(str, production_java + common)), check=True, timeout=120)
        fixture_root = temporary / 'hosts'
        for modern in (False, True):
            version = '80' if modern else '78'
            for variant in VARIANTS:
                name, text = host_source(modern, variant)
                source = put(temporary / 'fixture-source' / version / variant, name, text)
                output = fixture_root / version / variant
                output.mkdir(parents=True)
                subprocess.run(javac + ['-encoding', 'UTF-8', '-source', '17', '-target', '17',
                                        '-classpath', cp, '-d', str(output), str(source)],
                               check=True, timeout=120)
        expected_types = ', '.join('"' + name + '"' for name in MODERN_TYPES)
        suite = put(sources, 'FinderDetailContractSuite.kt',
                    KOTLIN_SUITE.replace('__MODERN_TYPES__', expected_types))
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                               '-jvm-target', '17', '-module-name', 'finder_detail_contract',
                               '-classpath', cp, '-d', str(classes), str(production_kotlin), str(suite)],
                       check=True, timeout=180)
        subprocess.run(java + ['-cp', cp, 'dev.yoo.hooks.items.shortvideo.FinderDetailContractSuiteKt',
                               str(fixture_root)], check=True, timeout=180)


if __name__ == '__main__':
    main()
