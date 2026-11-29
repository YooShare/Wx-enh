package plugincompat;

import dev.yoo.compat.xposed.XposedBridge;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Real production hook facade over a synthetic API102 chain: no ART hooks or WeChat. */
public final class SyntheticHookHost {
    private static final List<Record> RECORDS = new ArrayList<>();
    private static boolean initialized;
    private static long order;
    private SyntheticHookHost() {}

    public static synchronized void initialize() {
        if (initialized) return;
        XposedInterface api = (XposedInterface) Proxy.newProxyInstance(
                XposedInterface.class.getClassLoader(), new Class<?>[]{XposedInterface.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "hook": return builder((Executable) args[0]);
                        case "getApiVersion": return 102;
                        case "log": throw new AssertionError("Production hook callback logged a failure: " + Arrays.toString(args));
                        case "toString": return "Synthetic API102 plugin fixture";
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == args[0];
                        default: throw new AssertionError("Unexpected synthetic runtime API: " + method);
                    }
                });
        XposedBridge.initialize(api);
        initialized = true;
    }

    public static Method target() throws NoSuchMethodException {
        return SyntheticHookHost.class.getMethod("work", int.class);
    }
    public static int work(int value) { return value * 2; }
    public static int activeCount() {
        int active = 0;
        for (Record record : RECORDS) if (record.active) active++;
        return active;
    }
    public static Object call(int value) throws Throwable {
        Method method = target();
        List<Record> snapshot = new ArrayList<>();
        for (Record record : RECORDS) {
            if (record.active && record.executable.equals(method)) snapshot.add(record);
        }
        snapshot.sort(Comparator.<Record>comparingInt(record -> record.priority).reversed()
                .thenComparingLong(record -> record.order));
        return next(snapshot, 0, method, null, new Object[]{value});
    }
    private static Object builder(Executable executable) {
        Record record = new Record();
        record.executable = executable;
        record.order = order++;
        return Proxy.newProxyInstance(XposedInterface.HookBuilder.class.getClassLoader(),
                new Class<?>[]{XposedInterface.HookBuilder.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setPriority": record.priority = (Integer) args[0]; return proxy;
                        case "setExceptionMode":
                            if (args[0] != XposedInterface.ExceptionMode.PASSTHROUGH)
                                throw new AssertionError("Production facade must use PASSTHROUGH");
                            return proxy;
                        case "intercept":
                            record.hooker = (XposedInterface.Hooker) args[0];
                            RECORDS.add(record);
                            return handle(record);
                        default: throw new AssertionError("Unexpected synthetic hook builder: " + method);
                    }
                });
    }
    private static Object handle(Record record) {
        return Proxy.newProxyInstance(XposedInterface.HookHandle.class.getClassLoader(),
                new Class<?>[]{XposedInterface.HookHandle.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "unhook": record.active = false; return null;
                        case "getExecutable": return record.executable;
                        default: throw new AssertionError("Unexpected synthetic hook handle: " + method);
                    }
                });
    }
    private static Object next(List<Record> snapshot, int index, Executable executable,
                               Object receiver, Object[] args) throws Throwable {
        if (index == snapshot.size()) {
            try { return ((Method) executable).invoke(receiver, args); }
            catch (InvocationTargetException error) { throw error.getCause(); }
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
                        default: throw new AssertionError("Unexpected synthetic chain: " + method);
                    }
                });
        return snapshot.get(index).hooker.intercept(chain);
    }
    private static final class Record {
        Executable executable;
        int priority = 50;
        long order;
        boolean active = true;
        XposedInterface.Hooker hooker;
    }
}
