"""Synthetic Android, scheduler and DexKit metadata boundaries; never load native code."""


def all_sources():
    sources = {
        "android/content/Context.java": r"""
package android.content;
public class Context {
    public String versionName = "8.0.synthetic";
    public long versionCode = 1;
    public String clientVersion = "client-1";
    public String apkStamp = "apk-1";
    public volatile String patch = "patch-1";
    public String loaderFingerprint = "loader-1";
}
""",
        "dev/yoo/dexkit/DexBridgeHolder.java": r"""
package dev.yoo.dexkit;
public final class DexBridgeHolder {}
""",
        "dev/yoo/dexkit/DexMethodCache.java": r"""
package dev.yoo.dexkit;
import android.content.Context;
import java.util.concurrent.atomic.AtomicInteger;
public final class DexMethodCache {
    public static final AtomicInteger identityReads = new AtomicInteger();
    public static String runtimeKey(Context context, ClassLoader loader) {
        identityReads.incrementAndGet();
        return context.versionName + "|" + context.versionCode + "|" + context.clientVersion
            + "|" + context.apkStamp + "|" + context.patch + "|" + context.loaderFingerprint
            + "|" + System.identityHashCode(loader);
    }
}
""",
        "dev/yoo/hooks/core/DexInstallScheduler.java": r"""
package dev.yoo.hooks.core;
public final class DexInstallScheduler {
    private static final Object lane = new Object();
    public static void runDexKitTask(Runnable task) { synchronized (lane) { task.run(); } }
    public static boolean isInDexKitTask() { return Thread.holdsLock(lane); }
}
""",
        "dev/yoo/utils/HLog.java": r"""
package dev.yoo.utils;
import java.util.concurrent.atomic.AtomicInteger;
public final class HLog {
    public static final AtomicInteger errors = new AtomicInteger();
    public static void e(String message, Throwable error) { errors.incrementAndGet(); }
}
""",
        "dev/yoo/utils/KavaReflector.java": r"""
package dev.yoo.utils;
public final class KavaReflector {
    public static Class<?> loadClass(String name, ClassLoader loader) {
        try { return Class.forName(name, false, loader); }
        catch (Throwable error) { return null; }
    }
}
""",
        "org/luckypray/dexkit/result/ClassData.java": r"""
package org.luckypray.dexkit.result;
public final class ClassData {
    private final String name;
    public ClassData(String name) { this.name = name; }
    public String getName() { return name; }
}
""",
        "org/luckypray/dexkit/result/MethodData.java": r"""
package org.luckypray.dexkit.result;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
public final class MethodData {
    public static final AtomicInteger methodResolutions = new AtomicInteger();
    public static final AtomicInteger constructorResolutions = new AtomicInteger();
    private final String className, name;
    private final String[] parameterNames;
    public MethodData(String className, String name, String... parameterNames) {
        this.className = className; this.name = name; this.parameterNames = parameterNames.clone();
    }
    public boolean isConstructor() { return name.equals("<init>"); }
    public boolean isMethod() { return !isConstructor() && !name.equals("<clinit>"); }
    public String getClassName() { return className; }
    private Class<?>[] parameters(ClassLoader loader) throws ClassNotFoundException {
        Class<?>[] result = new Class<?>[parameterNames.length];
        for (int i = 0; i < result.length; i++) result[i] = Class.forName(parameterNames[i], false, loader);
        return result;
    }
    public Method getMethodInstance(ClassLoader loader) throws ReflectiveOperationException {
        methodResolutions.incrementAndGet();
        if (!isMethod()) throw new NoSuchMethodException("not a Method: " + name);
        return Class.forName(className, false, loader).getDeclaredMethod(name, parameters(loader));
    }
    public Constructor<?> getConstructorInstance(ClassLoader loader) throws ReflectiveOperationException {
        constructorResolutions.incrementAndGet();
        if (!isConstructor()) throw new NoSuchMethodException("not a Constructor: " + name);
        return Class.forName(className, false, loader).getDeclaredConstructor(parameters(loader));
    }
}
""",
        "org/luckypray/dexkit/result/MethodDataList.java": r"""
package org.luckypray.dexkit.result;
public final class MethodDataList extends java.util.ArrayList<MethodData> {
    public MethodDataList(java.util.Collection<MethodData> values) { super(values); }
}
""",
        "org/luckypray/dexkit/result/ClassDataList.java": r"""
package org.luckypray.dexkit.result;
public final class ClassDataList extends java.util.ArrayList<ClassData> {
    public ClassDataList(java.util.Collection<ClassData> values) { super(values); }
}
""",
        "org/luckypray/dexkit/DexKitBridge.java": r"""
package org.luckypray.dexkit;
import dev.yoo.hooks.core.DexInstallScheduler;
import org.luckypray.dexkit.result.*;
import org.luckypray.dexkit.query.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Function;
public final class DexKitBridge {
    public Function<List<String>, List<MethodData>> methods = key -> Collections.emptyList();
    public Function<List<String>, List<ClassData>> classes = key -> Collections.emptyList();
    private final Map<List<String>, AtomicInteger> methodCalls = new ConcurrentHashMap<>();
    private final Map<List<String>, AtomicInteger> classCalls = new ConcurrentHashMap<>();
    private void called(Map<List<String>, AtomicInteger> calls, List<String> strings) {
        if (!DexInstallScheduler.isInDexKitTask()) throw new AssertionError("query outside shared DexKit lane");
        calls.computeIfAbsent(new ArrayList<>(strings), key -> new AtomicInteger()).incrementAndGet();
    }
    public MethodDataList findMethod(FindMethod query) {
        called(methodCalls, query.strings()); return new MethodDataList(methods.apply(query.strings()));
    }
    public ClassDataList findClass(FindClass query) {
        called(classCalls, query.strings()); return new ClassDataList(classes.apply(query.strings()));
    }
    public int methodCount(String... strings) {
        AtomicInteger value = methodCalls.get(Arrays.asList(strings)); return value == null ? 0 : value.get();
    }
    public int classCount(String... strings) {
        AtomicInteger value = classCalls.get(Arrays.asList(strings)); return value == null ? 0 : value.get();
    }
    public int methodTotal() { return methodCalls.values().stream().mapToInt(AtomicInteger::get).sum(); }
    public int classTotal() { return classCalls.values().stream().mapToInt(AtomicInteger::get).sum(); }
}
""",
        "fixture/SyntheticTargets.java": r"""
package fixture;
public final class SyntheticTargets {
    public static class Owner {
        public Owner() {}
        public Owner(String value) {}
        public void direct(String value) {}
        public String unrelatedZeroArg() { return "unrelated"; }
        private int privateZeroArg() { return 7; }
    }
    public static class Other {
        public Other() {}
        public void other() {}
    }
    public static class ConstructorOwner {
        public ConstructorOwner(String value) {}
    }
}
""",
    }
    for kind in ("Class", "Method"):
        sources[f"org/luckypray/dexkit/query/matchers/{kind}Matcher.java"] = f"""
package org.luckypray.dexkit.query.matchers;
import java.util.*;
public final class {kind}Matcher {{
    private List<String> strings = Collections.emptyList();
    public {kind}Matcher usingStrings(List<String> value) {{ strings = new ArrayList<>(value); return this; }}
    public List<String> strings() {{ return new ArrayList<>(strings); }}
}}
"""
        sources[f"org/luckypray/dexkit/query/Find{kind}.java"] = f"""
package org.luckypray.dexkit.query;
import org.luckypray.dexkit.query.matchers.{kind}Matcher;
import java.util.List;
public final class Find{kind} {{
    private {kind}Matcher matcher;
    public Find{kind} matcher({kind}Matcher value) {{ matcher = value; return this; }}
    public List<String> strings() {{ return matcher.strings(); }}
}}
"""
    sources["fixture/WideTargets.java"] = (
        "package fixture; public final class WideTargets {\n"
        + "\n".join(f"    public void m{index}() {{}}" for index in range(96))
        + "\n}\n"
    )
    return sources
