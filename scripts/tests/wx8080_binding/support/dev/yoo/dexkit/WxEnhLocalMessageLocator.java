package dev.yoo.dexkit;

import dev.yoo.compat.LocalMessageBinding;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.utils.KavaReflector;
import java.lang.reflect.Method;

/** Counted locator boundary for the legacy profile/sync-field harness; no DexKit query is simulated. */
public final class WxEnhLocalMessageLocator {
    public static int calls;
    public static LocalMessageBinding resolve(Object bridge, ClassLoader loader, WeChatHostProfile profile,
            Object context, String key) throws Exception {
        calls++;
        if (profile == null) return null;
        Class<?> message = KavaReflector.loadClass(profile.messageClassName, loader);
        Class<?> storage = KavaReflector.loadClass(profile.storageClassName, loader);
        Class<?> service = KavaReflector.loadClass(profile.messageServiceClassName, loader);
        Class<?> owner = KavaReflector.loadClass("com.tencent.mm.plugin.messenger.foundation.h2", loader);
        Class<?> registry = KavaReflector.loadClass(profile.messageRegistryClassName, loader);
        Class<?> clockOwner = KavaReflector.loadClass(profile.messageClockClassName, loader);
        Method clock = KavaReflector.findDeclaredMethod(clockOwner, profile.messageClockMethodName, String.class, long.class);
        if (clock != null && (clock.getReturnType() != long.class || !KavaReflector.isStatic(clock)
                || KavaReflector.isAbstract(clock))) clock = null;
        LocalMessageBinding binding = new LocalMessageBinding(profile, message, KavaReflector.findConstructor(message),
                KavaReflector.findDeclaredMethod(storage, profile.messageInsertMethodName, message), clock, service,
                KavaReflector.findDeclaredMethod(registry, "v", Class.class),
                KavaReflector.findDeclaredMethod(owner, profile.messageStorageGetterName));
        return binding.isValid() ? binding : null;
    }
}
