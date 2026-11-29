package dev.yoo.compat.xposed;

/** A replacement deliberately skips Chain.proceed(), including lower-priority callbacks. */
public abstract class XC_MethodReplacement extends XC_MethodHook {
    public XC_MethodReplacement() { super(); }
    public XC_MethodReplacement(int priority) { super(priority); }
    protected abstract Object replaceHookedMethod(MethodHookParam param) throws Throwable;

    @Override protected final void beforeHookedMethod(MethodHookParam param) {
        try { param.setResult(replaceHookedMethod(param)); }
        catch (Throwable throwable) { param.setThrowable(throwable); }
    }
    @Override protected final void afterHookedMethod(MethodHookParam param) {}

    public static final XC_MethodReplacement DO_NOTHING = returnConstant(null);
    public static XC_MethodReplacement returnConstant(Object result) {
        return returnConstant(PRIORITY_DEFAULT, result);
    }
    public static XC_MethodReplacement returnConstant(int priority, Object result) {
        return new XC_MethodReplacement(priority) {
            @Override protected Object replaceHookedMethod(MethodHookParam param) { return result; }
        };
    }
}
