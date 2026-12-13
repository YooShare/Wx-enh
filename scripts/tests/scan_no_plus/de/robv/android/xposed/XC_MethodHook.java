package de.robv.android.xposed;

public abstract class XC_MethodHook {
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}
    public final void invokeAfter(MethodHookParam param) throws Throwable { afterHookedMethod(param); }
    public static class MethodHookParam {}
}
