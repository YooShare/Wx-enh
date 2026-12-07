package dev.yoo.compat;

import dev.yoo.utils.KavaReflector;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Immutable reflection contract for the native local-notice path. Validation never constructs a
 * message, resolves an account service or inserts anything. No Android or version-name dependency.
 * Shape validation is necessary but not a semantic locator: unknown hosts additionally need the
 * system-message business anchors, invocation edges and setter field-write evidence.
 */
public final class LocalMessageBinding {
    public final Class<?> messageClass;
    public final Constructor<?> messageCtor;
    public final Method insertMethod;
    public final Method createTimeMethod;
    public final Class<?> serviceClass;
    public final Method serviceGetterMethod;
    public final Method storageGetterMethod;
    public final Method sendSetterMethod;
    public final Method talkerSetterMethod;
    public final Method statusSetterMethod;
    public final Method contentSetterMethod;
    public final Method timeSetterMethod;
    public final Method typeSetterMethod;
    public final Method flagGetterMethod;
    public final Method flagSetterMethod;
    /** Optional, independently proven server-ID lookup; never selected by signature alone. */
    public final Method messageLookupMethod;

    public LocalMessageBinding(Class<?> messageClass, Constructor<?> messageCtor, Method insertMethod,
            Method createTimeMethod, Class<?> serviceClass, Method serviceGetterMethod,
            Method storageGetterMethod, Method sendSetterMethod, Method talkerSetterMethod,
            Method statusSetterMethod, Method contentSetterMethod, Method timeSetterMethod,
            Method typeSetterMethod, Method flagGetterMethod, Method flagSetterMethod,
            Method messageLookupMethod) {
        this.messageClass = messageClass;
        this.messageCtor = messageCtor;
        this.insertMethod = insertMethod;
        this.createTimeMethod = createTimeMethod;
        this.serviceClass = serviceClass;
        this.serviceGetterMethod = serviceGetterMethod;
        this.storageGetterMethod = storageGetterMethod;
        this.sendSetterMethod = sendSetterMethod;
        this.talkerSetterMethod = talkerSetterMethod;
        this.statusSetterMethod = statusSetterMethod;
        this.contentSetterMethod = contentSetterMethod;
        this.timeSetterMethod = timeSetterMethod;
        this.typeSetterMethod = typeSetterMethod;
        this.flagGetterMethod = flagGetterMethod;
        this.flagSetterMethod = flagSetterMethod;
        this.messageLookupMethod = messageLookupMethod;
    }

    public boolean isValid() {
        if (!isMessageShape(messageClass) || messageCtor == null
                || messageCtor.getDeclaringClass() != messageClass
                || messageCtor.getParameterTypes().length != 0
                || !isInsertMethod(insertMethod, messageClass)
                || serviceClass == null || !serviceClass.isInterface()
                || !isServiceGetter(serviceGetterMethod)
                || !serviceGetterMethod.getReturnType().isAssignableFrom(serviceClass)
                || !isStorageGetter(storageGetterMethod, insertMethod.getDeclaringClass())
                || !serviceClass.isAssignableFrom(storageGetterMethod.getDeclaringClass())) return false;
        if (!isSetter(sendSetterMethod, messageClass, int.class)
                || !isSetter(talkerSetterMethod, messageClass, String.class)
                || !isSetter(statusSetterMethod, messageClass, int.class)
                || !isSetter(contentSetterMethod, messageClass, String.class)
                || !isSetter(timeSetterMethod, messageClass, long.class)
                || !isSetter(typeSetterMethod, messageClass, int.class)
                || !isSetter(flagSetterMethod, messageClass, int.class)
                || !isFlagGetter(flagGetterMethod, messageClass)) return false;
        Set<Method> setters = new LinkedHashSet<>();
        setters.add(sendSetterMethod);
        setters.add(talkerSetterMethod);
        setters.add(statusSetterMethod);
        setters.add(contentSetterMethod);
        setters.add(timeSetterMethod);
        setters.add(typeSetterMethod);
        setters.add(flagSetterMethod);
        return setters.size() == 7
                && (createTimeMethod == null || isCreateTimeMethod(createTimeMethod))
                && (messageLookupMethod == null || isLookupMethod(messageLookupMethod,
                        storageGetterMethod.getReturnType(), messageClass));
    }

    public static boolean isMessageShape(Class<?> type) {
        if (!concrete(type) || KavaReflector.findConstructor(type) == null) return false;
        return field(type, "field_msgId", long.class) && field(type, "field_msgSvrId", long.class)
                && field(type, "field_createTime", long.class) && field(type, "field_talker", String.class)
                && field(type, "field_content", String.class) && field(type, "field_isSend", int.class)
                && field(type, "field_status", int.class) && field(type, "field_type", int.class)
                && field(type, "field_flag", int.class);
    }

    public static boolean isInsertMethod(Method method, Class<?> message) {
        return executableInstance(method) && concrete(method.getDeclaringClass())
                && method.getReturnType() == long.class && parameters(method, message);
    }

    public static boolean isServiceGetter(Method method) {
        return method != null && Modifier.isStatic(method.getModifiers())
                && !Modifier.isAbstract(method.getModifiers()) && !Modifier.isNative(method.getModifiers())
                && method.getReturnType().isInterface() && parameters(method, Class.class);
    }

    public static boolean isStorageGetter(Method method, Class<?> storage) {
        return executableInstance(method) && concrete(method.getDeclaringClass())
                && concrete(storage) && method.getReturnType() == storage && parameters(method);
    }

    public static boolean isSetter(Method method, Class<?> message, Class<?> parameter) {
        return executableInstance(method) && message != null
                && method.getDeclaringClass().isAssignableFrom(message)
                && method.getReturnType() == void.class && parameters(method, parameter);
    }

    public static boolean isFlagGetter(Method method, Class<?> message) {
        return executableInstance(method) && message != null
                && method.getDeclaringClass().isAssignableFrom(message)
                && method.getReturnType() == int.class && parameters(method);
    }

    public static boolean isCreateTimeMethod(Method method) {
        return method != null && Modifier.isStatic(method.getModifiers())
                && !Modifier.isAbstract(method.getModifiers()) && !Modifier.isNative(method.getModifiers())
                && method.getReturnType() == long.class && parameters(method, String.class, long.class);
    }

    public static boolean isLookupMethod(Method method, Class<?> storage, Class<?> message) {
        return executableInstance(method) && storage != null
                && method.getDeclaringClass().isAssignableFrom(storage)
                && method.getReturnType() == message && parameters(method, String.class, long.class);
    }

    /** A registry token can only be inferred when exactly one direct interface fits its base type. */
    public static Class<?> uniqueServiceInterface(Class<?> owner, Method serviceGetter) {
        if (!concrete(owner) || !isServiceGetter(serviceGetter)) return null;
        Set<Class<?>> candidates = new LinkedHashSet<>();
        for (Class<?> type : owner.getInterfaces()) {
            if (type != serviceGetter.getReturnType()
                    && serviceGetter.getReturnType().isAssignableFrom(type)) candidates.add(type);
        }
        return candidates.size() == 1 ? candidates.iterator().next() : null;
    }

    /** Duplicate observations of one contract are allowed; distinct complete candidates fail closed. */
    public static LocalMessageBinding unique(Collection<LocalMessageBinding> candidates) {
        LocalMessageBinding only = null;
        if (candidates == null) return null;
        for (LocalMessageBinding candidate : candidates) {
            if (candidate == null || !candidate.isValid()) continue;
            if (only != null && !only.sameContract(candidate)) return null;
            only = candidate;
        }
        return only;
    }

    public boolean sameContract(LocalMessageBinding other) {
        return other != null && messageClass == other.messageClass && messageCtor.equals(other.messageCtor)
                && serviceClass == other.serviceClass
                && java.util.Objects.equals(insertMethod, other.insertMethod)
                && java.util.Objects.equals(createTimeMethod, other.createTimeMethod)
                && java.util.Objects.equals(serviceGetterMethod, other.serviceGetterMethod)
                && java.util.Objects.equals(storageGetterMethod, other.storageGetterMethod)
                && java.util.Objects.equals(sendSetterMethod, other.sendSetterMethod)
                && java.util.Objects.equals(talkerSetterMethod, other.talkerSetterMethod)
                && java.util.Objects.equals(statusSetterMethod, other.statusSetterMethod)
                && java.util.Objects.equals(contentSetterMethod, other.contentSetterMethod)
                && java.util.Objects.equals(timeSetterMethod, other.timeSetterMethod)
                && java.util.Objects.equals(typeSetterMethod, other.typeSetterMethod)
                && java.util.Objects.equals(flagGetterMethod, other.flagGetterMethod)
                && java.util.Objects.equals(flagSetterMethod, other.flagSetterMethod)
                && java.util.Objects.equals(messageLookupMethod, other.messageLookupMethod);
    }

    private static boolean field(Class<?> owner, String name, Class<?> type) {
        Field field = KavaReflector.findFieldRecursive(owner, name);
        return field != null && field.getType() == type && !Modifier.isStatic(field.getModifiers())
                && !Modifier.isFinal(field.getModifiers());
    }

    private static boolean concrete(Class<?> type) {
        return type != null && !type.isPrimitive() && !type.isArray() && !type.isInterface()
                && !Modifier.isAbstract(type.getModifiers());
    }

    private static boolean executableInstance(Method method) {
        return method != null && !Modifier.isStatic(method.getModifiers())
                && !Modifier.isAbstract(method.getModifiers()) && !Modifier.isNative(method.getModifiers())
                && !method.isBridge() && !method.isSynthetic();
    }

    private static boolean parameters(Method method, Class<?>... types) {
        return java.util.Arrays.equals(method.getParameterTypes(), types);
    }
}
