package dev.yoo.compat;

import android.content.ContentValues;
import android.database.Cursor;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Verified owners retain their exact contract; discovery requires an independent full shape. */
public final class DatabaseWrapperContract {
    private DatabaseWrapperContract() {}

    public static String className(WeChatHostProfile profile) {
        if (profile == WeChatHostProfile.WX_8078) return "kh5.b0";
        if (profile == WeChatHostProfile.WX_8080) return "ai5.d0";
        return null;
    }

    public static boolean accepts(Class<?> owner, WeChatHostProfile profile) {
        String expected = className(profile);
        if (owner == null || expected == null || !expected.equals(owner.getName())
                || owner.isInterface() || Modifier.isAbstract(owner.getModifiers())) return false;
        boolean insert = false, update = false;
        for (Method method : dev.yoo.utils.KavaReflector.declaredMethods(owner)) {
            if (Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers())) continue;
            Class<?>[] p = method.getParameterTypes();
            if (method.getReturnType() == long.class && p.length == 3
                    && p[0] == String.class && p[1] == String.class
                    && "android.content.ContentValues".equals(p[2].getName())) insert = true;
            if (method.getReturnType() == int.class && p.length == 4
                    && p[0] == String.class && "android.content.ContentValues".equals(p[1].getName())
                    && p[2] == String.class && p[3] == String[].class) update = true;
        }
        return insert && update;
    }

    /**
     * Shape check for owners discovered by the SqliteDB class-level string anchors.
     * This deliberately does not discover an owner by name or by suffix. Callers must
     * retain the current-DEX anchor evidence and reject multiple matching owners.
     */
    public static boolean acceptsDiscovered(Class<?> owner) {
        if (owner == null || owner.isInterface() || owner.isArray() || owner.isPrimitive()
                || Modifier.isAbstract(owner.getModifiers())) return false;
        boolean insert = false, update = false;
        java.util.Set<String> queries = new java.util.HashSet<>();
        try {
            for (Class<?> current = owner; current != null && current != Object.class;
                 current = current.getSuperclass()) {
                for (Method method : dev.yoo.utils.KavaReflector.declaredMethods(current)) {
                    Class<?>[] p = method.getParameterTypes();
                    boolean executableInstance = !Modifier.isStatic(method.getModifiers())
                            && !Modifier.isAbstract(method.getModifiers());
                    if (method.getReturnType() == Cursor.class && p.length == 2
                            && p[0] == String.class && p[1] == String[].class) {
                        // The database API also scans inherited methods. More than one
                        // differently named query would reintroduce its name-priority guess.
                        if (!executableInstance) return false;
                        queries.add(method.getName());
                    }
                    if (!executableInstance) continue;
                    if (method.getReturnType() == long.class && p.length == 3
                            && p[0] == String.class && p[1] == String.class
                            && p[2] == ContentValues.class) insert = true;
                    if (method.getReturnType() == int.class && p.length == 4
                            && p[0] == String.class && p[1] == ContentValues.class
                            && p[2] == String.class && p[3] == String[].class) update = true;
                }
            }
            return insert && update && queries.size() == 1;
        } catch (Throwable unavailableType) {
            return false;
        }
    }

    /** Returns one validated owner, never the first of several valid candidates. */
    public static Class<?> uniqueDiscovered(Iterable<Class<?>> candidates) {
        if (candidates == null) return null;
        Class<?> selected = null;
        for (Class<?> candidate : candidates) {
            if (!acceptsDiscovered(candidate)) continue;
            if (selected != null && selected != candidate) return null;
            selected = candidate;
        }
        return selected;
    }
}
