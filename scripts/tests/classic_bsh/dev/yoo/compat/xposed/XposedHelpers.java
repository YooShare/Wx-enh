package dev.yoo.compat.xposed;
public final class XposedHelpers {
    public static Class<?> findClass(String name, ClassLoader loader) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }
    public static Class<?> findClassIfExists(String name, ClassLoader loader) {
        try { return findClass(name, loader); } catch (ClassNotFoundException error) { return null; }
    }
}
