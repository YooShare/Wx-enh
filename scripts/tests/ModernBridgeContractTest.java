package dev.yoo.compat.xposed;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Standalone contract checks against the real API102 interfaces, without Gradle or ART. */
public final class ModernBridgeContractTest {
    private static final FakeRuntime FRAMEWORK = new FakeRuntime();
    private static final List<String> EVENTS = new ArrayList<>();
    private static int assertions;
    private static final List<String> FAILURES = new ArrayList<>();

    public static void main(String[] args) throws Throwable {
        XposedBridge.initialize(FRAMEWORK.api);
        priorityAndSharedExtras();
        earlyReturn();
        throwablePropagationAndRecovery();
        callbackFailureRollback();
        replacements();
        snapshotAndUnhook();
        recursiveFrames();
        originalInvoker();
        reflectionHelpers();
        equal(0, FRAMEWORK.activeCount(), "all native hooks released");
        if (!FAILURES.isEmpty()) throw new AssertionError("Callback assertions failed: " + FAILURES);
        System.out.println("Modern bridge contract PASS: " + assertions + " assertions");
    }

    public static int work(int value) { EVENTS.add("O"); return value * 2; }
    public static int fail() { throw new IllegalStateException("host"); }
    public static int recurse(int depth) throws Throwable {
        EVENTS.add("O" + depth);
        return depth == 0 ? 0 : 1 + (Integer) FRAMEWORK.call(method("recurse", int.class), null, depth - 1);
    }
    public int instance(int value) { return value + 10; }
    public static String overloaded(Number value) { return "number"; }
    public static String overloaded(Integer value) { return "integer"; }
    private static Method method(String name, Class<?>... types) throws Exception {
        return ModernBridgeContractTest.class.getDeclaredMethod(name, types);
    }

    private static void priorityAndSharedExtras() throws Throwable {
        EVENTS.clear();
        XC_MethodHook.MethodHookParam[] first = new XC_MethodHook.MethodHookParam[1];
        XC_MethodHook high = new XC_MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                EVENTS.add("H.b"); first[0] = p; p.args[0] = (Integer) p.args[0] + 1;
                p.setObjectExtra("shared", "value");
            }
            @Override protected void afterHookedMethod(MethodHookParam p) { EVENTS.add("H.a"); }
        };
        XC_MethodHook middle1 = named("M1", 50);
        XC_MethodHook middle2 = named("M2", 50);
        XC_MethodHook low = new XC_MethodHook(-10) {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                EVENTS.add("L.b"); check(p == first[0], "param shared across priority groups");
                equal("value", p.getObjectExtra("shared"), "extras shared across groups");
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                EVENTS.add("L.a"); p.setResult((Integer) p.getResult() + 1);
            }
        };
        List<XC_MethodHook.Unhook> handles = Arrays.asList(
                XposedBridge.hookMethod(method("work", int.class), middle1),
                XposedBridge.hookMethod(method("work", int.class), low),
                XposedBridge.hookMethod(method("work", int.class), high),
                XposedBridge.hookMethod(method("work", int.class), middle2));
        equal(9, FRAMEWORK.call(method("work", int.class), null, 3), "argument/result mutation");
        equal(Arrays.asList("H.b", "M1.b", "M2.b", "L.b", "O", "L.a", "M2.a", "M1.a", "H.a"),
                EVENTS, "priority and reverse after order");
        handles.forEach(XC_MethodHook.Unhook::unhook);
    }

    private static XC_MethodHook named(String name, int priority) {
        return new XC_MethodHook(priority) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { EVENTS.add(name + ".b"); }
            @Override protected void afterHookedMethod(MethodHookParam p) { EVENTS.add(name + ".a"); }
        };
    }

    private static void earlyReturn() throws Throwable {
        EVENTS.clear();
        Method target = method("work", int.class);
        XC_MethodHook.Unhook high = XposedBridge.hookMethod(target, new XC_MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { EVENTS.add("H.b"); }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                EVENTS.add("H.a"); p.setResult((Integer) p.getResult() * 2);
            }
        });
        XC_MethodHook.Unhook early = XposedBridge.hookMethod(target, new XC_MethodHook(50) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { EVENTS.add("E.b"); p.setResult(7); }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                EVENTS.add("E.a"); p.setResult((Integer) p.getResult() + 1);
            }
        });
        XC_MethodHook.Unhook low = XposedBridge.hookMethod(target, named("L", -10));
        equal(16, FRAMEWORK.call(target, null, 2), "early result flows through entered after callbacks");
        equal(Arrays.asList("H.b", "E.b", "E.a", "H.a"), EVENTS, "unentered callbacks skipped");
        high.unhook(); early.unhook(); low.unhook();
    }

    private static void throwablePropagationAndRecovery() throws Throwable {
        Method work = method("work", int.class);
        RuntimeException sentinel = new IllegalArgumentException("explicit");
        XC_MethodHook.Unhook handle = XposedBridge.hookMethod(work, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { p.setThrowable(sentinel); }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                check(p.hasThrowable() && p.getThrowable() == sentinel, "explicit throwable visible in after");
            }
        });
        try { FRAMEWORK.call(work, null, 2); throw new AssertionError("expected explicit throwable"); }
        catch (IllegalArgumentException failure) { check(failure == sentinel, "throwable identity preserved"); }
        handle.unhook();
        Method fail = method("fail");
        XC_MethodHook.Unhook recovery = XposedBridge.hookMethod(fail, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                check(p.getThrowable() instanceof IllegalStateException, "original exception available in after");
                p.setResult(23);
                check(!p.hasThrowable(), "setResult clears throwable");
            }
        });
        equal(23, FRAMEWORK.call(fail, null), "after recovers original exception");
        recovery.unhook();
    }

    private static void callbackFailureRollback() throws Throwable {
        EVENTS.clear();
        Method work = method("work", int.class);
        int logs = FRAMEWORK.logs;
        XC_MethodHook.Unhook handle = XposedBridge.hookMethod(work, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.setResult(999); throw new IllegalStateException("broken before");
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                p.setResult(666); throw new IllegalStateException("broken after");
            }
        });
        equal(8, FRAMEWORK.call(work, null, 4), "broken callbacks restore outcome and still execute original");
        equal(Collections.singletonList("O"), EVENTS, "original executes exactly once");
        equal(logs + 2, FRAMEWORK.logs, "both callback failures logged");
        handle.unhook();
    }

    private static void replacements() throws Throwable {
        Method work = method("work", int.class);
        XC_MethodHook.Unhook constant = XposedBridge.hookMethod(work, XC_MethodReplacement.returnConstant(42));
        equal(42, FRAMEWORK.call(work, null, 1), "constant replacement");
        constant.unhook();
        RuntimeException sentinel = new RuntimeException("replacement");
        XC_MethodHook.Unhook throwing = XposedBridge.hookMethod(work, new XC_MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam p) { throw sentinel; }
        });
        try { FRAMEWORK.call(work, null, 1); throw new AssertionError("expected replacement exception"); }
        catch (RuntimeException failure) { check(failure == sentinel, "replacement failure reaches caller"); }
        throwing.unhook();
    }

    private static void snapshotAndUnhook() throws Throwable {
        Method work = method("work", int.class);
        EVENTS.clear();
        XC_MethodHook.Unhook[] low = new XC_MethodHook.Unhook[1];
        XC_MethodHook highCallback = new XC_MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { low[0].unhook(); }
        };
        XC_MethodHook.Unhook high = XposedBridge.hookMethod(work, highCallback);
        XC_MethodHook.Unhook duplicate = XposedBridge.hookMethod(work, highCallback);
        low[0] = XposedBridge.hookMethod(work, named("L", -10));
        equal(2, FRAMEWORK.activeCount(), "duplicate registration shares the native hook");
        FRAMEWORK.call(work, null, 1);
        equal(Arrays.asList("L.b", "O", "L.a"), EVENTS, "in-flight snapshot survives unhook");
        EVENTS.clear();
        FRAMEWORK.call(work, null, 1);
        equal(Collections.singletonList("O"), EVENTS, "subsequent invocation omits unhooked callback");
        high.unhook(); high.unhook(); duplicate.unhook();
        equal(0, FRAMEWORK.activeCount(), "idempotent final unhook releases native resources");
    }

    private static void recursiveFrames() throws Throwable {
        Method recurse = method("recurse", int.class);
        AtomicInteger calls = new AtomicInteger();
        XC_MethodHook.Unhook high = XposedBridge.hookMethod(recurse, new XC_MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { p.setObjectExtra("depth", p.args[0]); }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                equal(p.args[0], p.getObjectExtra("depth"), "recursive frame extras isolated");
                calls.incrementAndGet();
            }
        });
        XC_MethodHook.Unhook low = XposedBridge.hookMethod(recurse, new XC_MethodHook(-10) {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                equal(p.args[0], p.getObjectExtra("depth"), "recursive lower group joins its own frame");
            }
        });
        equal(3, FRAMEWORK.call(recurse, null, 3), "recursive original result");
        equal(4, calls.get(), "all recursive after callbacks execute");
        high.unhook(); low.unhook();
    }

    private static void originalInvoker() throws Throwable {
        Method instance = method("instance", int.class);
        AtomicInteger calls = new AtomicInteger();
        XC_MethodHook.Unhook handle = XposedBridge.hookMethod(instance, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws Throwable {
                calls.incrementAndGet();
                p.setResult(XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args));
            }
        });
        equal(15, FRAMEWORK.call(instance, new ModernBridgeContractTest(), 5), "original invoker result");
        equal(1, calls.get(), "invokeOriginal bypasses callback re-entry");
        check(FRAMEWORK.lastSpecial, "instance originals use non-virtual invokeSpecial");
        check(FRAMEWORK.lastType == XposedInterface.Invoker.Type.ORIGIN, "original invoker skips every hook");
        handle.unhook();
        XposedBridge.invokeOriginalMethod(method("work", int.class), null, new Object[]{1});
        check(!FRAMEWORK.lastSpecial, "static originals use invoke with null receiver");
    }

    private static void reflectionHelpers() throws Throwable {
        equal(int[][].class, XposedHelpers.findClass("int[][]", null), "primitive array class helper");
        equal("integer", XposedHelpers.callStaticMethod(ModernBridgeContractTest.class,
                "overloaded", Integer.valueOf(1)), "helper chooses exact overload");
        XC_MethodHook.Unhook handle = XposedHelpers.findAndHookMethod(
                ModernBridgeContractTest.class, "work", int.class, XC_MethodReplacement.returnConstant(71));
        equal(71, FRAMEWORK.call(method("work", int.class), null, 1), "findAndHookMethod uses modern bridge");
        handle.unhook();
    }

    private static void check(boolean valid, String label) {
        assertions++;
        if (!valid) {
            FAILURES.add(label);
            throw new AssertionError(label);
        }
    }
    private static void equal(Object expected, Object actual, String label) {
        check(java.util.Objects.equals(expected, actual), label + ": expected=" + expected + ", actual=" + actual);
    }

    private static final class Record {
        Executable executable;
        int priority = 50;
        long order;
        boolean active = true;
        XposedInterface.Hooker hooker;
    }

    private static final class FakeRuntime {
        final List<Record> records = new ArrayList<>();
        final XposedInterface api;
        int logs;
        boolean lastSpecial;
        Object lastType;
        long nextOrder;
        FakeRuntime() {
            api = (XposedInterface) Proxy.newProxyInstance(XposedInterface.class.getClassLoader(),
                    new Class<?>[]{XposedInterface.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "hook": return builder((Executable) args[0]);
                            case "getInvoker": return invoker((Executable) args[0]);
                            case "log": logs++; return null;
                            case "getApiVersion": return 102;
                            case "toString": return "Fake API102";
                            case "hashCode": return System.identityHashCode(proxy);
                            case "equals": return proxy == args[0];
                            default: throw new AssertionError("Unexpected API method: " + method);
                        }
                    });
        }
        private Object builder(Executable executable) {
            Record record = new Record(); record.executable = executable; record.order = nextOrder++;
            return Proxy.newProxyInstance(XposedInterface.HookBuilder.class.getClassLoader(),
                    new Class<?>[]{XposedInterface.HookBuilder.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "setPriority": record.priority = (Integer) args[0]; return proxy;
                            case "setExceptionMode":
                                equal(XposedInterface.ExceptionMode.PASSTHROUGH, args[0], "bridge exception mode");
                                return proxy;
                            case "intercept":
                                record.hooker = (XposedInterface.Hooker) args[0]; records.add(record);
                                return handle(record);
                            default: throw new AssertionError("Unexpected builder method: " + method);
                        }
                    });
        }
        private Object handle(Record record) {
            return Proxy.newProxyInstance(XposedInterface.HookHandle.class.getClassLoader(),
                    new Class<?>[]{XposedInterface.HookHandle.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "unhook": record.active = false; return null;
                            case "getExecutable": return record.executable;
                            default: throw new AssertionError("Unexpected handle method: " + method);
                        }
                    });
        }
        private Object invoker(Executable executable) {
            Class<?> contract = executable instanceof Constructor<?>
                    ? XposedInterface.CtorInvoker.class : XposedInterface.Invoker.class;
            return Proxy.newProxyInstance(contract.getClassLoader(), new Class<?>[]{contract},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "setType": lastType = args[0]; return proxy;
                            case "invoke": case "invokeSpecial":
                                lastSpecial = method.getName().equals("invokeSpecial");
                                return ((Method) executable).invoke(args[0], (Object[]) args[1]);
                            default: throw new AssertionError("Unexpected invoker method: " + method);
                        }
                    });
        }
        Object call(Executable executable, Object receiver, Object... args) throws Throwable {
            List<Record> snapshot = new ArrayList<>();
            for (Record record : records) if (record.active && record.executable.equals(executable)) snapshot.add(record);
            snapshot.sort(Comparator.<Record>comparingInt(record -> record.priority).reversed()
                    .thenComparingLong(record -> record.order));
            return next(snapshot, 0, executable, receiver, args);
        }
        private Object next(List<Record> snapshot, int index, Executable executable,
                            Object receiver, Object[] args) throws Throwable {
            if (index == snapshot.size()) {
                try { return ((Method) executable).invoke(receiver, args); }
                catch (InvocationTargetException failure) { throw failure.getCause(); }
            }
            XposedInterface.Chain chain = (XposedInterface.Chain) Proxy.newProxyInstance(
                    XposedInterface.Chain.class.getClassLoader(), new Class<?>[]{XposedInterface.Chain.class},
                    (proxy, method, values) -> {
                        switch (method.getName()) {
                            case "getExecutable": return executable;
                            case "getThisObject": return receiver;
                            case "getArgs": return Collections.unmodifiableList(Arrays.asList(args.clone()));
                            case "getArg": return args[(Integer) values[0]];
                            case "proceed": return next(snapshot, index + 1, executable, receiver,
                                    values == null || values.length == 0 ? args : (Object[]) values[0]);
                            case "proceedWith": return next(snapshot, index + 1, executable, values[0],
                                    values.length == 1 ? args : (Object[]) values[1]);
                            default: throw new AssertionError("Unexpected chain method: " + method);
                        }
                    });
            return snapshot.get(index).hooker.intercept(chain);
        }
        int activeCount() {
            int active = 0;
            for (Record record : records) if (record.active) active++;
            return active;
        }
    }
}
