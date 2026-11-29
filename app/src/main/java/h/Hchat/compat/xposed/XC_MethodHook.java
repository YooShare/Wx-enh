package h.Hchat.compat.xposed;

import java.lang.reflect.Member;
import h.Hchat.compat.xposed.callbacks.XCallback;

/** Before/after callback adapted exclusively through the modern interceptor chain. */
public abstract class XC_MethodHook extends XCallback {
    public XC_MethodHook() { super(); }
    public XC_MethodHook(int priority) { super(priority); }
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}

    public static final class MethodHookParam extends XCallback.Param {
        public Member method;
        public Object thisObject;
        public Object[] args;
        private Object result;
        private Throwable throwable;
        boolean returnEarly;

        public Object getResult() { return result; }
        public void setResult(Object result) {
            this.result = result;
            this.throwable = null;
            this.returnEarly = true;
        }
        public Throwable getThrowable() { return throwable; }
        public boolean hasThrowable() { return throwable != null; }
        public void setThrowable(Throwable throwable) {
            this.throwable = throwable;
            this.result = null;
            this.returnEarly = true;
        }
        public Object getResultOrThrowable() throws Throwable {
            if (throwable != null) throw throwable;
            return result;
        }
        void outcome(Object result, Throwable throwable, boolean early) {
            this.result = result;
            this.throwable = throwable;
            this.returnEarly = early;
        }
    }

    public final class Unhook {
        private final Member hookedMethod;
        Unhook(Member hookedMethod) { this.hookedMethod = hookedMethod; }
        public Member getHookedMethod() { return hookedMethod; }
        public XC_MethodHook getCallback() { return XC_MethodHook.this; }
        public void unhook() { XposedBridge.unhookMethod(hookedMethod, XC_MethodHook.this); }
    }
}
