package bsh.loader;

/** JVM-only replacement for the Android DEX loader; all class generation stays production code. */
public final class BshLoaderHelper {
    private static final class Bytes extends ClassLoader {
        Bytes(ClassLoader parent) { super(parent); }
        Class<?> define(String name, byte[] bytes) { return defineClass(name, bytes, 0, bytes.length); }
    }
    public static Class<?> getClassByCode(String name, byte[] code, ClassLoader parent) {
        return new Bytes(parent).define(name, code);
    }
    public static Class<?> getClassByCode(String name, byte[] code) {
        return getClassByCode(name, code, BshLoaderHelper.class.getClassLoader());
    }
    public static ClassLoader getLoaderByDex(String path, ClassLoader parent) { throw new UnsupportedOperationException("JVM fixture has no DEX loader"); }
    public static ClassLoader getLoaderByJar(String path, ClassLoader parent) { throw new UnsupportedOperationException("JVM fixture does not load user JARs"); }
    public static ClassLoader getLoaderByAar(String path, ClassLoader parent) { throw new UnsupportedOperationException("JVM fixture does not load user AARs"); }
}
