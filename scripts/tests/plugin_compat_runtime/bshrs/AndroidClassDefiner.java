package bshrs;
/** Unused boundary on HotSpot; the production Bridge chooses defineClass on this host. */
final class AndroidClassDefiner {
    static Class<?> define(String name, byte[] bytes, ClassLoader loader) {
        throw new AssertionError("ART class definition is outside the JVM fixture");
    }
}
