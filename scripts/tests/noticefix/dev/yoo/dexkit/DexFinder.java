package dev.yoo.dexkit;

import dev.yoo.compat.WeChatHostProfile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Explicit field-binding stub, NOT the production locator or a cache-regression test.
 * The API and delivery helper under test are the real production Kotlin sources.
 */
public class DexFinder {
    public WeChatHostProfile hostProfile = WeChatHostProfile.WX_8080;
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
        // This classpath contains only the 8.0.80 f9-message/g9-storage shape.
        if (!bindingsEnabled || hostProfile != WeChatHostProfile.WX_8080) {
            localMessageInsertMethod = null;
            return;
        }
        try {
            localMessageClass = com.tencent.mm.storage.f9.class;
            localMessageCtor = localMessageClass.getDeclaredConstructor();
            localMessageInsertMethod = com.tencent.mm.storage.g9.class.getDeclaredMethod(
                    "Zb", localMessageClass);
            localMessageServiceClass = gp3.c4.class;
            localMessageServiceGetterMethod = zp0.j1.class.getDeclaredMethod("v", Class.class);
            localMessageStorageGetterMethod =
                    com.tencent.mm.plugin.messenger.foundation.h2.class.getDeclaredMethod("Oj");
            localMessageCreateTimeMethod = clockEnabled
                    ? w41.ba.class.getDeclaredMethod("o", String.class, long.class) : null;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Broken noticefix signature fixture", failure);
        }
    }
    public boolean hasLocalMessageApi() {
        return hostProfile == WeChatHostProfile.WX_8080
                && localMessageClass != null && localMessageCtor != null
                && localMessageInsertMethod != null && localMessageServiceClass != null
                && localMessageServiceGetterMethod != null && localMessageStorageGetterMethod != null;
    }
}
