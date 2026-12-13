package de.robv.android.xposed;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Records synthetic installations without hooking the JVM or any Android process. */
public final class XposedBridge {
    public static final List<Unhook> hooks = new ArrayList<>();
    public static final class Unhook {
        public final Method method;
        public final XC_MethodHook callback;
        public int unhookCount;
        Unhook(Method method, XC_MethodHook callback) { this.method = method; this.callback = callback; }
        public void unhook() { unhookCount++; }
    }
    public static Object hookMethod(Method method, XC_MethodHook callback) {
        Unhook handle = new Unhook(method, callback);
        hooks.add(handle);
        return handle;
    }
}
