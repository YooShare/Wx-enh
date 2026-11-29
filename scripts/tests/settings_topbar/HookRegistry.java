package dev.yoo.hooks.core;

import java.lang.reflect.Member;
import java.util.ArrayList;
import java.util.List;

import dev.yoo.compat.xposed.XC_MethodHook;

/** Stores and manually dispatches real helper callbacks for JVM-only tests. */
public final class HookRegistry {
    private static final HookRegistry INSTANCE = new HookRegistry();
    public final List<Registration> hooks = new ArrayList<>();
    public int failOnHook;
    public int hookAttempts;

    public static HookRegistry get() { return INSTANCE; }

    public XC_MethodHook.Unhook hook(Member member, XC_MethodHook callback) {
        hookAttempts++;
        if (hookAttempts == failOnHook) throw new IllegalStateException("injected hook failure");
        Registration entry = new Registration(member, callback);
        hooks.add(entry);
        return new XC_MethodHook.Unhook(() -> hooks.remove(entry));
    }

    public void unhook(XC_MethodHook.Unhook handle) { handle.unhook(); }

    public void fireAfter(Member member, Object receiver, Throwable error) throws Throwable {
        for (Registration entry : new ArrayList<>(hooks)) {
            if (entry.member.equals(member)) entry.callback.dispatchAfter(receiver, error);
        }
    }

    public void reset() {
        hooks.clear();
        failOnHook = 0;
        hookAttempts = 0;
    }

    public static final class Registration {
        public final Member member;
        public final XC_MethodHook callback;
        Registration(Member member, XC_MethodHook callback) {
            this.member = member;
            this.callback = callback;
        }
    }
}
