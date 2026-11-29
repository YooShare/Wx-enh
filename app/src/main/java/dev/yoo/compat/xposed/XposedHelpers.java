package dev.yoo.compat.xposed;

import dev.yoo.utils.KavaReflector;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/** Reflection helpers resolve members through the project's KavaRef wrapper. */
public final class XposedHelpers {
    private XposedHelpers() {}

    public static Class<?> findClass(String name, ClassLoader loader) {
        name = bshrs.PluginCompatibility.className(name);
        switch (name) {
            case "boolean": return boolean.class;
            case "byte": return byte.class;
            case "char": return char.class;
            case "short": return short.class;
            case "int": return int.class;
            case "long": return long.class;
            case "float": return float.class;
            case "double": return double.class;
            case "void": return void.class;
            default:
                if (name.endsWith("[]")) {
                    return Array.newInstance(findClass(name.substring(0, name.length() - 2), loader), 0)
                            .getClass();
                }
                Class<?> result = KavaReflector.loadClass(name, loader);
                if (result == null) throw new ClassNotFoundError(name);
                return result;
        }
    }

    public static Class<?> findClassIfExists(String name, ClassLoader loader) {
        try { return findClass(name, loader); }
        catch (ClassNotFoundError ignored) { return null; }
    }

    public static XC_MethodHook.Unhook findAndHookMethod(
            String className, ClassLoader loader, String methodName, Object... parametersAndCallback) {
        return findAndHookMethod(findClass(className, loader), methodName, parametersAndCallback);
    }

    public static XC_MethodHook.Unhook findAndHookMethod(
            Class<?> type, String methodName, Object... parametersAndCallback) {
        XC_MethodHook callback = callback(parametersAndCallback);
        Class<?>[] parameters = parameterTypes(type.getClassLoader(),
                Arrays.copyOf(parametersAndCallback, parametersAndCallback.length - 1));
        return XposedBridge.hookMethod(findMethodExact(type, methodName, parameters), callback);
    }

    public static XC_MethodHook.Unhook findAndHookConstructor(
            Class<?> type, Object... parametersAndCallback) {
        XC_MethodHook callback = callback(parametersAndCallback);
        Class<?>[] parameters = parameterTypes(type.getClassLoader(),
                Arrays.copyOf(parametersAndCallback, parametersAndCallback.length - 1));
        return XposedBridge.hookMethod(findConstructorExact(type, parameters), callback);
    }

    public static XC_MethodHook.Unhook findAndHookConstructor(
            String name, ClassLoader loader, Object... parametersAndCallback) {
        return findAndHookConstructor(findClass(name, loader), parametersAndCallback);
    }

    private static XC_MethodHook callback(Object[] values) {
        if (values.length == 0 || !(values[values.length - 1] instanceof XC_MethodHook)) {
            throw new IllegalArgumentException("Last argument must be a module-owned XC_MethodHook");
        }
        return (XC_MethodHook) values[values.length - 1];
    }

    private static Class<?>[] parameterTypes(ClassLoader loader, Object[] values) {
        Class<?>[] types = new Class<?>[values.length];
        for (int i = 0; i < values.length; i++) {
            if (values[i] instanceof Class<?>) types[i] = (Class<?>) values[i];
            else if (values[i] instanceof String) types[i] = findClass((String) values[i], loader);
            else throw new IllegalArgumentException("Expected a Class or class name at parameter " + i);
        }
        return types;
    }

    public static Method findMethodExact(Class<?> type, String name, Class<?>... parameterTypes) {
        Method method = KavaReflector.findDeclaredMethod(type, name, parameterTypes);
        if (method == null) throw new NoSuchMethodError(type.getName() + "#" + name
                + Arrays.toString(parameterTypes));
        return method;
    }

    public static Constructor<?> findConstructorExact(Class<?> type, Class<?>... parameterTypes) {
        Constructor<?> constructor = KavaReflector.findConstructor(type, parameterTypes);
        if (constructor == null) throw new NoSuchMethodError(type.getName()
                + Arrays.toString(parameterTypes));
        return constructor;
    }

    public static Field findField(Class<?> type, String name) {
        Field field = KavaReflector.findFieldRecursive(type, name);
        if (field == null) throw new NoSuchFieldError(type.getName() + "#" + name);
        return field;
    }

    public static Object callMethod(Object receiver, String name, Object... args) {
        if (receiver == null) throw new NullPointerException("receiver");
        return invoke(bestMethod(receiver.getClass(), name, false, args), receiver, args);
    }

    public static Object callMethod(Object receiver, String name, Class<?>[] types, Object... args) {
        if (receiver == null) throw new NullPointerException("receiver");
        Method method = KavaReflector.findMethodRecursive(receiver.getClass(), name, types);
        if (method == null) throw new NoSuchMethodError(receiver.getClass().getName() + "#" + name);
        return invoke(method, receiver, args);
    }

    public static Object callStaticMethod(Class<?> type, String name, Object... args) {
        return invoke(bestMethod(type, name, true, args), null, args);
    }

    public static Object callStaticMethod(Class<?> type, String name, Class<?>[] types, Object... args) {
        Method method = KavaReflector.findMethodRecursive(type, name, types);
        if (method == null || !Modifier.isStatic(method.getModifiers())) {
            throw new NoSuchMethodError(type.getName() + "#" + name);
        }
        return invoke(method, null, args);
    }

    private static Method bestMethod(Class<?> type, String name, boolean staticOnly, Object[] args) {
        Method best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : KavaReflector.declaredMethods(current)) {
                if (!method.getName().equals(name)
                        || staticOnly && !Modifier.isStatic(method.getModifiers())) continue;
                int score = score(method.getParameterTypes(), args);
                if (score < bestScore) { bestScore = score; best = method; }
            }
        }
        if (best == null) throw new NoSuchMethodError(type.getName() + "#" + name);
        return best;
    }

    public static Object newInstance(Class<?> type, Object... args) {
        Constructor<?> best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Constructor<?> constructor : KavaReflector.declaredConstructors(type)) {
            int score = score(constructor.getParameterTypes(), args);
            if (score < bestScore) { bestScore = score; best = constructor; }
        }
        if (best == null) throw new NoSuchMethodError(type.getName() + " constructor");
        try { return best.newInstance(args); }
        catch (InvocationTargetException failure) { throw new InvocationTargetError(failure.getCause()); }
        catch (InstantiationException failure) { throw new InstantiationError(failure.toString()); }
        catch (IllegalAccessException failure) { throw new IllegalAccessError(failure.toString()); }
    }

    private static int score(Class<?>[] parameters, Object[] args) {
        if (parameters.length != args.length) return Integer.MAX_VALUE;
        int score = 0;
        for (int index = 0; index < parameters.length; index++) {
            Class<?> parameter = parameters[index];
            Object argument = args[index];
            if (argument == null) {
                if (parameter.isPrimitive()) return Integer.MAX_VALUE;
                score += 32;
            } else if (parameter == argument.getClass()) {
                // exact reference match
            } else if (parameter.isPrimitive()) {
                int widening = primitiveDistance(argument.getClass(), parameter);
                if (widening < 0) return Integer.MAX_VALUE;
                score += 1 + widening;
            } else if (parameter.isInstance(argument)) {
                int distance = 1;
                Class<?> current = argument.getClass();
                while (current != null && current != parameter) {
                    current = current.getSuperclass();
                    distance++;
                }
                score += distance;
            } else return Integer.MAX_VALUE;
        }
        return score;
    }

    private static int primitiveDistance(Class<?> actual, Class<?> expected) {
        if (actual == Boolean.class) return expected == boolean.class ? 0 : -1;
        if (actual == Character.class) {
            if (expected == char.class) return 0;
            actual = Integer.class;
        }
        Class<?>[] boxed = {Byte.class, Short.class, Integer.class, Long.class, Float.class, Double.class};
        Class<?>[] primitive = {byte.class, short.class, int.class, long.class, float.class, double.class};
        int from = -1, to = -1;
        for (int i = 0; i < boxed.length; i++) {
            if (actual == boxed[i]) from = i;
            if (expected == primitive[i]) to = i;
        }
        return from >= 0 && to >= from ? to - from : -1;
    }

    private static Object invoke(Method method, Object receiver, Object[] args) {
        try { return method.invoke(receiver, args); }
        catch (InvocationTargetException failure) { throw new InvocationTargetError(failure.getCause()); }
        catch (IllegalAccessException failure) { throw new IllegalAccessError(failure.toString()); }
    }

    public static Object getObjectField(Object receiver, String name) {
        return read(findField(receiver.getClass(), name), receiver);
    }
    public static Object getStaticObjectField(Class<?> type, String name) {
        return read(findField(type, name), null);
    }
    public static void setObjectField(Object receiver, String name, Object value) {
        write(findField(receiver.getClass(), name), receiver, value);
    }
    public static void setStaticObjectField(Class<?> type, String name, Object value) {
        write(findField(type, name), null, value);
    }
    public static int getIntField(Object receiver, String name) {
        return ((Number) getObjectField(receiver, name)).intValue();
    }
    public static long getLongField(Object receiver, String name) {
        return ((Number) getObjectField(receiver, name)).longValue();
    }
    public static boolean getBooleanField(Object receiver, String name) {
        return (Boolean) getObjectField(receiver, name);
    }
    public static void setIntField(Object receiver, String name, int value) {
        setObjectField(receiver, name, value);
    }
    public static void setLongField(Object receiver, String name, long value) {
        setObjectField(receiver, name, value);
    }
    public static void setBooleanField(Object receiver, String name, boolean value) {
        setObjectField(receiver, name, value);
    }
    private static Object read(Field field, Object receiver) {
        try { return field.get(receiver); }
        catch (IllegalAccessException failure) { throw new IllegalAccessError(failure.toString()); }
    }
    private static void write(Field field, Object receiver, Object value) {
        try { field.set(receiver, value); }
        catch (IllegalAccessException failure) { throw new IllegalAccessError(failure.toString()); }
    }

    public static final class ClassNotFoundError extends Error {
        public ClassNotFoundError(String message) { super(message); }
    }
    public static final class InvocationTargetError extends Error {
        public InvocationTargetError(Throwable cause) { super(cause); }
    }
}
