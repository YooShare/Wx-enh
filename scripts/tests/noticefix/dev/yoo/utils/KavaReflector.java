package dev.yoo.utils;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Standard-reflection boundary fixture; invokeOrThrow preserves InvocationTargetException. */
public final class KavaReflector {
    public static Object newInstance(Constructor<?> constructor, Object... args) {
        try {
            constructor.trySetAccessible();
            return constructor.newInstance(args);
        } catch (Exception failure) { return null; }
    }
    public static Method findMethodRecursive(Class<?> type, String name, Class<?>... parameters) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod(name, parameters);
                method.trySetAccessible();
                return method;
            } catch (NoSuchMethodException ignored) {}
        }
        return null;
    }
    public static Object invokeOrThrow(Method method, Object receiver, Object... args) throws Exception {
        if (method == null) throw new NoSuchMethodException("method is null");
        method.trySetAccessible();
        return method.invoke(receiver, args);
    }
    public static Object readField(Object receiver, String name) {
        if (receiver == null) return null;
        for (Class<?> type = receiver.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.trySetAccessible();
                return field.get(receiver);
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException failure) { return null; }
        }
        return null;
    }
}
