package dev.yoo.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/**
 * Legacy seven-member boundary only. The real complete contract/semantic locator is compiled and
 * exercised separately by run_wxenh_local_binding_tests.py; this fixture is not that implementation.
 */
public final class LocalMessageBinding {
    private final WeChatHostProfile profile;
    public Class<?> messageClass;
    public Constructor<?> messageCtor;
    public Method insertMethod, createTimeMethod;
    public Class<?> serviceClass;
    public Method serviceGetterMethod, storageGetterMethod;

    public LocalMessageBinding(WeChatHostProfile profile, Class<?> messageClass, Constructor<?> ctor,
            Method insert, Method clock, Class<?> service, Method registry, Method storage) {
        this.profile = profile;
        this.messageClass = messageClass;
        this.messageCtor = ctor;
        this.insertMethod = insert;
        this.createTimeMethod = clock;
        this.serviceClass = service;
        this.serviceGetterMethod = registry;
        this.storageGetterMethod = storage;
    }

    public boolean isValid() {
        return profile != null && messageClass != null
                && profile.messageClassName.equals(messageClass.getName())
                && messageCtor != null && messageCtor.getDeclaringClass() == messageClass
                && messageCtor.getParameterCount() == 0
                && insertMethod != null && insertMethod.getReturnType() == long.class
                && !Modifier.isStatic(insertMethod.getModifiers()) && !Modifier.isAbstract(insertMethod.getModifiers())
                && profile.storageClassName.equals(insertMethod.getDeclaringClass().getName())
                && profile.messageInsertMethodName.equals(insertMethod.getName())
                && Arrays.equals(insertMethod.getParameterTypes(), new Class<?>[]{messageClass})
                && serviceClass != null && profile.messageServiceClassName.equals(serviceClass.getName())
                && serviceGetterMethod != null && Modifier.isStatic(serviceGetterMethod.getModifiers())
                && profile.messageRegistryClassName.equals(serviceGetterMethod.getDeclaringClass().getName())
                && "v".equals(serviceGetterMethod.getName())
                && Arrays.equals(serviceGetterMethod.getParameterTypes(), new Class<?>[]{Class.class})
                && storageGetterMethod != null && !Modifier.isStatic(storageGetterMethod.getModifiers())
                && !Modifier.isAbstract(storageGetterMethod.getModifiers())
                && profile.messageStorageGetterName.equals(storageGetterMethod.getName())
                && "com.tencent.mm.plugin.messenger.foundation.h2".equals(storageGetterMethod.getDeclaringClass().getName())
                && storageGetterMethod.getParameterCount() == 0
                && profile.storageClassName.equals(storageGetterMethod.getReturnType().getName())
                && serviceClass.isAssignableFrom(storageGetterMethod.getDeclaringClass());
    }
}
