package dev.yoo.utils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Small JVM stand-in; this does not test the actual KavaRef/ART implementation. */
public final class KavaReflector {
    private KavaReflector() {}

    public static Method findMethodRecursive(Class<?> owner, String name, Class<?>... parameters) {
        for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod(name, parameters);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    public static boolean isStatic(Method method) { return Modifier.isStatic(method.getModifiers()); }
    public static boolean isAbstract(Method method) { return Modifier.isAbstract(method.getModifiers()); }

    public static Object invokeOrThrow(Method method, Object receiver, Object... args) throws Exception {
        return method.invoke(receiver, args);
    }
}
