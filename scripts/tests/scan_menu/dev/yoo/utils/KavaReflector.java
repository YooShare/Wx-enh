package dev.yoo.utils;

import fixture.MenuProbe;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

/** Synthetic API boundary with the exact production @JvmStatic signatures used here. */
public final class KavaReflector {
    public static List<Field> declaredFields(Class<?> type) {
        Field[] values = MenuProbe.fields(type);
        for (Field field : values) field.setAccessible(true);
        return Arrays.asList(values);
    }
    public static List<Constructor<?>> declaredConstructors(Class<?> type) {
        Constructor<?>[] values = MenuProbe.constructors(type);
        for (Constructor<?> constructor : values) constructor.setAccessible(true);
        return Arrays.asList(values);
    }
    public static Object readField(Field field, Object receiver) {
        try { return MenuProbe.read(field, receiver); }
        catch (Throwable ignored) { return null; }
    }
    public static Object newInstanceOrThrow(Constructor<?> constructor, Object... args) throws Exception {
        constructor.setAccessible(true);
        return constructor.newInstance(args);
    }
}
