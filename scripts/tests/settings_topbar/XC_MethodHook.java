package dev.yoo.compat.xposed;

/** Callback fixture only: does not install a JVM or Xposed method interceptor. */
public abstract class XC_MethodHook {
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}

    public final void dispatchAfter(Object receiver, Throwable error) throws Throwable {
        MethodHookParam param = new MethodHookParam();
        param.thisObject = receiver;
        param.throwable = error;
        afterHookedMethod(param);
    }

    public static final class MethodHookParam {
        public Object thisObject;
        private Throwable throwable;
        public boolean hasThrowable() { return throwable != null; }
    }

    public static final class Unhook {
        private final Runnable removal;
        public Unhook(Runnable removal) { this.removal = removal; }
        public void unhook() { removal.run(); }
    }
}
