package h.Hchat.dexkit;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Explicit field-binding stub, NOT the production locator or a cache-regression test.
 * The API and delivery helper under test are the real production Kotlin sources.
 */
public class DexFinder {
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

    public void resolveLocalMessageApi() {
        resolveCalls++;
        if (!bindingsEnabled) {
            localMessageInsertMethod = null;
            return;
        }
        try {
            localMessageClass = com.tencent.mm.storage.e9.class;
            localMessageCtor = localMessageClass.getDeclaredConstructor();
            localMessageInsertMethod = com.tencent.mm.storage.f9.class.getDeclaredMethod(
                    "yb", localMessageClass);
            localMessageServiceClass = tn3.c4.class;
            localMessageServiceGetterMethod = gp0.j1.class.getDeclaredMethod("v", Class.class);
            localMessageStorageGetterMethod =
                    com.tencent.mm.plugin.messenger.foundation.h2.class.getDeclaredMethod("lj");
            localMessageCreateTimeMethod = clockEnabled
                    ? b41.aa.class.getDeclaredMethod("n", String.class, long.class) : null;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Broken noticefix signature fixture", failure);
        }
    }
    public boolean hasLocalMessageApi() {
        return localMessageClass != null && localMessageCtor != null
                && localMessageInsertMethod != null && localMessageServiceClass != null
                && localMessageServiceGetterMethod != null && localMessageStorageGetterMethod != null;
    }
}
