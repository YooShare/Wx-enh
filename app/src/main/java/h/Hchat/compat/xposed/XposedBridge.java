package h.Hchat.compat.xposed;

import android.util.Log;
import h.Hchat.utils.HLog;
import h.Hchat.utils.KavaReflector;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Module-owned compatibility facade over libxposed API 102.
 * One native interceptor per executable/priority preserves priority relative to other modules.
 * Each invocation has a shared param/extras object; recursive calls get independent frames.
 */
public final class XposedBridge {
    private static final String TAG = "Hchat:ModernBridge";
    private static volatile XposedInterface runtime;
    private static final Object LOCK = new Object();
    private static final Map<Member, Map<Integer, Group>> GROUPS = new HashMap<>();
    private static final ThreadLocal<ArrayDeque<Frame>> FRAMES =
            ThreadLocal.withInitial(ArrayDeque::new);

    private XposedBridge() {}

    public static void initialize(XposedInterface module) {
        Objects.requireNonNull(module, "module");
        synchronized (LOCK) {
            if (runtime != null && runtime != module) {
                throw new IllegalStateException("Modern bridge already initialized");
            }
            runtime = module;
        }
    }

    private static XposedInterface runtime() {
        XposedInterface module = runtime;
        if (module == null) throw new IllegalStateException("Modern entry has not initialized the bridge");
        return module;
    }

    public static XC_MethodHook.Unhook hookMethod(Member member, XC_MethodHook callback) {
        Objects.requireNonNull(callback, "callback");
        if (!(member instanceof Executable)) {
            throw new IllegalArgumentException("Only methods and constructors can be hooked: " + member);
        }
        Executable executable = (Executable) member;
        if (Modifier.isAbstract(executable.getModifiers())) {
            throw new IllegalArgumentException("Abstract executable: " + executable);
        }
        synchronized (LOCK) {
            Map<Integer, Group> priorities = GROUPS.get(member);
            Group group = priorities != null ? priorities.get(callback.priority) : null;
            if (group == null) {
                Group created = new Group(executable, callback.priority, callback);
                // Callback failures are handled below. Explicit setThrowable MUST reach the caller.
                created.handle = runtime().hook(executable)
                        .setPriority(callback.priority)
                        .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                        .intercept(chain -> intercept(created, chain));
                if (priorities == null) {
                    priorities = new HashMap<>();
                    GROUPS.put(member, priorities);
                }
                priorities.put(callback.priority, created);
            } else {
                boolean exists = false;
                for (XC_MethodHook registered : group.callbacks) {
                    if (registered == callback) { exists = true; break; }
                }
                if (!exists) {
                    ArrayList<XC_MethodHook> updated = new ArrayList<>();
                    Collections.addAll(updated, group.callbacks);
                    updated.add(callback);
                    Collections.sort(updated);
                    group.callbacks = updated.toArray(new XC_MethodHook[0]);
                }
            }
            return callback.new Unhook(member);
        }
    }

    public static void unhookMethod(Member member, XC_MethodHook callback) {
        synchronized (LOCK) {
            Map<Integer, Group> priorities = GROUPS.get(member);
            Group group = priorities != null ? priorities.get(callback.priority) : null;
            if (group == null) return;
            ArrayList<XC_MethodHook> updated = new ArrayList<>();
            boolean found = false;
            for (XC_MethodHook registered : group.callbacks) {
                if (registered == callback) found = true;
                else updated.add(registered);
            }
            if (!found) return;
            if (updated.isEmpty()) {
                // Keep the old snapshot usable by calls already in progress.
                group.handle.unhook();
                priorities.remove(group.priority);
                if (priorities.isEmpty()) GROUPS.remove(member);
            } else {
                group.callbacks = updated.toArray(new XC_MethodHook[0]);
            }
        }
    }

    public static Set<XC_MethodHook.Unhook> hookAllMethods(
            Class<?> type, String methodName, XC_MethodHook callback) {
        Set<XC_MethodHook.Unhook> handles = new LinkedHashSet<>();
        try {
            for (Method method : KavaReflector.declaredMethods(type)) {
                if (method.getName().equals(methodName)) handles.add(hookMethod(method, callback));
            }
            return handles;
        } catch (Throwable failure) {
            for (XC_MethodHook.Unhook handle : handles) handle.unhook();
            throw failure;
        }
    }

    public static Set<XC_MethodHook.Unhook> hookAllConstructors(
            Class<?> type, XC_MethodHook callback) {
        Set<XC_MethodHook.Unhook> handles = new LinkedHashSet<>();
        try {
            for (Constructor<?> constructor : KavaReflector.declaredConstructors(type)) {
                handles.add(hookMethod(constructor, callback));
            }
            return handles;
        } catch (Throwable failure) {
            for (XC_MethodHook.Unhook handle : handles) handle.unhook();
            throw failure;
        }
    }

    public static Object invokeOriginalMethod(Member member, Object receiver, Object[] args)
            throws InvocationTargetException, IllegalAccessException {
        Object[] actualArgs = args != null ? args : new Object[0];
        if (member instanceof Method) {
            Method method = (Method) member;
            XposedInterface.Invoker<?, Method> invoker = runtime().getInvoker(method)
                    .setType(XposedInterface.Invoker.Type.ORIGIN);
            return Modifier.isStatic(method.getModifiers())
                    ? invoker.invoke(null, actualArgs)
                    : invoker.invokeSpecial(receiver, actualArgs);
        }
        if (member instanceof Constructor<?>) {
            return runtime().getInvoker((Constructor<?>) member)
                    .setType(XposedInterface.Invoker.Type.ORIGIN)
                    .invokeSpecial(receiver, actualArgs);
        }
        throw new IllegalArgumentException("Only methods and constructors have originals: " + member);
    }

    private static Object intercept(Group group, XposedInterface.Chain chain) throws Throwable {
        ArrayDeque<Frame> frames = FRAMES.get();
        Frame frame = frames.peek();
        // A real recursive invocation starts at the same/higher priority, or in before/after.
        boolean owner = frame == null || !frame.proceeding
                || !frame.param.method.equals(chain.getExecutable())
                || frame.running.isEmpty() || group.priority >= frame.running.peek().priority;
        if (owner) {
            frame = new Frame(chain);
            synchronized (LOCK) {
                Map<Integer, Group> priorities = GROUPS.get(chain.getExecutable());
                if (priorities != null) {
                    for (Group current : priorities.values()) {
                        frame.snapshots.put(current, current.callbacks);
                    }
                }
            }
            frames.push(frame);
        } else {
            // The modern chain can contain interceptors belonging to other modules.
            frame.param.thisObject = chain.getThisObject();
            frame.param.args = chain.getArgs().toArray();
        }
        XC_MethodHook[] callbacks = frame.snapshots.get(group);
        if (callbacks == null) callbacks = group.callbacks;
        XC_MethodHook.MethodHookParam param = frame.param;
        boolean previousProceeding = frame.proceeding;
        frame.proceeding = false;
        frame.running.push(group);
        try {
            int beforeCount = 0;
            for (XC_MethodHook callback : callbacks) {
                beforeCount++;
                try {
                    callback.beforeHookedMethod(param);
                } catch (Throwable callbackFailure) {
                    HLog.e("[Hchat:ModernBridge] before callback failed: " + param.method, callbackFailure);
                    // A broken callback does not turn its partial result into an early return.
                    param.outcome(null, null, false);
                }
                if (param.returnEarly) break;
            }
            if (!param.returnEarly) {
                frame.proceeding = true;
                try {
                    Object result = Modifier.isStatic(group.executable.getModifiers())
                            ? chain.proceed(param.args)
                            : chain.proceedWith(param.thisObject, param.args);
                    param.outcome(result, null, param.returnEarly);
                } catch (Throwable originalFailure) {
                    param.outcome(null, originalFailure, param.returnEarly);
                } finally {
                    frame.proceeding = false;
                }
            }
            for (int index = beforeCount - 1; index >= 0; index--) {
                Object lastResult = param.getResult();
                Throwable lastThrowable = param.getThrowable();
                boolean lastEarly = param.returnEarly;
                try {
                    callbacks[index].afterHookedMethod(param);
                } catch (Throwable callbackFailure) {
                    HLog.e("[Hchat:ModernBridge] after callback failed: " + param.method, callbackFailure);
                    param.outcome(lastResult, lastThrowable, lastEarly);
                }
            }
            return param.getResultOrThrowable();
        } finally {
            frame.running.pop();
            frame.proceeding = previousProceeding;
            if (owner) {
                frames.pop();
                if (frames.isEmpty()) FRAMES.remove();
            }
        }
    }

    public static void log(String message) {
        XposedInterface module = runtime;
        if (module != null) module.log(Log.INFO, TAG, String.valueOf(message));
        else Log.i(TAG, String.valueOf(message));
    }

    public static void log(Throwable throwable) {
        XposedInterface module = runtime;
        if (module != null) module.log(Log.ERROR, TAG, String.valueOf(throwable), throwable);
        else Log.e(TAG, String.valueOf(throwable), throwable);
    }

    private static final class Group {
        final Executable executable;
        final int priority;
        volatile XC_MethodHook[] callbacks;
        XposedInterface.HookHandle handle;
        Group(Executable executable, int priority, XC_MethodHook callback) {
            this.executable = executable;
            this.priority = priority;
            this.callbacks = new XC_MethodHook[]{callback};
        }
    }

    private static final class Frame {
        final XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
        final Map<Group, XC_MethodHook[]> snapshots = new IdentityHashMap<>();
        final ArrayDeque<Group> running = new ArrayDeque<>();
        boolean proceeding;
        Frame(XposedInterface.Chain chain) {
            param.method = chain.getExecutable();
            param.thisObject = chain.getThisObject();
            param.args = chain.getArgs().toArray();
        }
    }
}
