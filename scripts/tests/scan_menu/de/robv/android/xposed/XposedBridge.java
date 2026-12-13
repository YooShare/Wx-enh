package de.robv.android.xposed;

import java.lang.reflect.Method;

public final class XposedBridge {
    public static XC_MethodHook last;
    public static Object hookMethod(Method method, XC_MethodHook hook) { last = hook; return hook; }
}
