package dev.yoo.dexkit;

import dev.yoo.compat.LocalMessageBinding;
import dev.yoo.compat.WeChatHostProfile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Explicit publication boundary, NOT the production locator/cache. Constructor setup represents
 * completed background installation; API callbacks must consume its already-built full binding.
 * The legacy fixture control flags select prebuilt snapshots without scanning or host invocation.
 */
public class DexFinder {
    public WeChatHostProfile hostProfile = WeChatHostProfile.WX_8080;
    public volatile LocalMessageBinding localMessageBinding;
    public Class<?> localMessageClass;
    public Constructor<?> localMessageCtor;
    public Method localSystemMessageMethod;
    public Method localMessageInsertMethod;
    public Method localMessageCreateTimeMethod;
    public Class<?> localMessageServiceClass;
    public Method localMessageServiceGetterMethod;
    public Method localMessageStorageGetterMethod;
    public boolean clockEnabled = true;
    public boolean bindingsEnabled = true;
    public int resolveCalls;
    private LocalMessageBinding withClock, withoutClock;

    public DexFinder() {
        resolveLocalMessageApi();
    }

    public void resolveLocalMessageApi() {
        resolveCalls++;
        // This classpath only supplies the 8.0.80 f9-message/g9-storage shape.
        try {
            localMessageClass = com.tencent.mm.storage.f9.class;
            localMessageCtor = localMessageClass.getDeclaredConstructor();
            localMessageInsertMethod = com.tencent.mm.storage.g9.class.getDeclaredMethod("Zb", localMessageClass);
            localMessageServiceClass = gp3.c4.class;
            localMessageServiceGetterMethod = zp0.j1.class.getDeclaredMethod("v", Class.class);
            localMessageStorageGetterMethod =
                    com.tencent.mm.plugin.messenger.foundation.h2.class.getDeclaredMethod("Oj");
            Method clock = w41.ba.class.getDeclaredMethod("o", String.class, long.class);
            withClock = binding(clock);
            withoutClock = binding(null);
            if (!withClock.isValid() || !withoutClock.isValid()) {
                throw new AssertionError("Incomplete noticefix publication fixture");
            }
            hasLocalMessageApi();
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Broken noticefix signature fixture", failure);
        }
    }

    private LocalMessageBinding binding(Method clock) throws ReflectiveOperationException {
        return new LocalMessageBinding(localMessageClass, localMessageCtor, localMessageInsertMethod,
                clock, localMessageServiceClass, localMessageServiceGetterMethod, localMessageStorageGetterMethod,
                localMessageClass.getDeclaredMethod("j1", int.class),
                localMessageClass.getDeclaredMethod("t1", String.class),
                localMessageClass.getDeclaredMethod("s1", int.class),
                localMessageClass.getDeclaredMethod("a1", String.class),
                localMessageClass.getDeclaredMethod("d1", long.class),
                localMessageClass.getDeclaredMethod("setType", int.class),
                localMessageClass.getDeclaredMethod("s0"),
                localMessageClass.getDeclaredMethod("f1", int.class),
                com.tencent.mm.storage.g9.class.getDeclaredMethod("U3", String.class, long.class));
    }

    public boolean hasLocalMessageApi() {
        // Changing fixture profile invalidates its prebuilt known-host snapshot. This is NOT a
        // production version gate: unknown-profile positive binding is exercised by the new suite.
        localMessageBinding = bindingsEnabled && hostProfile == WeChatHostProfile.WX_8080
                ? clockEnabled ? withClock : withoutClock : null;
        localMessageCreateTimeMethod = localMessageBinding == null ? null : localMessageBinding.createTimeMethod;
        return localMessageBinding != null && localMessageBinding.isValid();
    }
}
