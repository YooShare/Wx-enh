package dev.yoo.utils;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Standard reflection boundary with counters; all loaded classes are test fixtures. */
public final class KavaReflector {
    public static int loadClassCalls;
    public static int declaredMethodCalls;
    public static int constructorCalls;

    private KavaReflector() {}

    public static Class<?> loadClass(String name, ClassLoader loader) throws ClassNotFoundException {
        loadClassCalls++;
        return Class.forName(name, false, loader);
    }
    public static Method findDeclaredMethod(Class<?> type, String name, Class<?>... parameters) {
        declaredMethodCalls++;
        try {
            Method method = type.getDeclaredMethod(name, parameters);
            method.trySetAccessible();
            return method;
        } catch (ReflectiveOperationException failure) {
            return null;
        }
    }
    public static Constructor<?> findConstructor(Class<?> type, Class<?>... parameters) {
        constructorCalls++;
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(parameters);
            constructor.trySetAccessible();
            return constructor;
        } catch (ReflectiveOperationException failure) {
            return null;
        }
    }
    public static boolean isStatic(Method method) {
        return method != null && Modifier.isStatic(method.getModifiers());
    }
    public static boolean isAbstract(Method method) {
        return method != null && Modifier.isAbstract(method.getModifiers());
    }
    public static void resetCounters() {
        loadClassCalls = 0;
        declaredMethodCalls = 0;
        constructorCalls = 0;
    }
}
