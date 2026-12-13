package bsh.loader;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

public class BshLoaderHelper {
    private static final WeakLoaderCache<Class<?>> clazzMap = new WeakLoaderCache<>();
    private static final WeakLoaderCache<ClassLoader> loaderMap = new WeakLoaderCache<>();

    /** Neither cache keys nor values may keep an otherwise unused plugin alive. */
    private static final class LoaderKey extends WeakReference<ClassLoader> {
        private final String type;
        private final String digest;
        private final boolean bootstrap;
        private final int hash;

        private LoaderKey(String type, String digest, ClassLoader parent,
                ReferenceQueue<ClassLoader> queue) {
            super(parent, queue);
            this.type = type;
            this.digest = digest;
            bootstrap = parent == null;
            hash = 31 * (31 * type.hashCode() + digest.hashCode())
                + System.identityHashCode(parent);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof LoaderKey)) return false;
            LoaderKey key = (LoaderKey) other;
            if (bootstrap != key.bootstrap || !type.equals(key.type)
                    || !digest.equals(key.digest)) return false;
            ClassLoader parent = get();
            return bootstrap || (parent != null && parent == key.get());
        }
    }

    private static final class LoaderValue<T> extends WeakReference<T> {
        private final LoaderKey key;

        private LoaderValue(LoaderKey key, T value, ReferenceQueue<T> queue) {
            super(value, queue);
            this.key = key;
        }
    }

    private static final class WeakLoaderCache<T> {
        private final ConcurrentMap<LoaderKey, LoaderValue<T>> entries = new ConcurrentHashMap<>();
        private final ReferenceQueue<ClassLoader> parents = new ReferenceQueue<>();
        private final ReferenceQueue<T> values = new ReferenceQueue<>();

        private void clean() {
            Reference<? extends ClassLoader> parent;
            while ((parent = parents.poll()) != null) entries.remove(parent);
            Reference<? extends T> value;
            while ((value = values.poll()) != null) {
                LoaderValue<?> stale = (LoaderValue<?>) value;
                // A queued old value must not remove its replacement.
                entries.remove(stale.key, stale);
            }
        }

        private T get(String type, String digest, ClassLoader parent, Supplier<T> creator) {
            clean();
            LoaderKey key = new LoaderKey(type, digest, parent, parents);
            // Keep a hit/new value strongly reachable until it is returned to the caller.
            Object[] result = new Object[1];
            entries.compute(key, (storedKey, reference) -> {
                T value = reference == null ? null : reference.get();
                if (value == null) value = creator.get();
                result[0] = value;
                if (value == null) return null;
                if (reference != null && reference.get() == value) return reference;
                // compute supplies the lookup key; an existing entry keeps its original key.
                LoaderKey retainedKey = reference == null ? storedKey : reference.key;
                return new LoaderValue<>(retainedKey, value, values);
            });
            @SuppressWarnings("unchecked")
            T value = (T) result[0];
            return value;
        }
    }

    public static Class<?> getClassByCode(String name, byte[] code, ClassLoader parentLoader) {
        final String md5 = DataUtil.getMd5ByBytes(code);
        if (md5 == null) return null;
        return clazzMap.get(name, md5, parentLoader, () -> {
            try {
                ClassLoader classLoader = new BshConvertHelper().convertClassToLoader(name, code, parentLoader);
                return classLoader.loadClass(name);
            } catch (Exception e) {
                System.err.println("[BeanShell] getClassByCode: " + e);
                return null;
            }
        });
    }

    public static Class<?> getClassByCode(String name, byte[] code) {
        return getClassByCode(name, code, BshLoaderHelper.class.getClassLoader());
    }

    public static ClassLoader getLoaderByDex(String dexPath, ClassLoader parentLoader) {
        final String md5 = DataUtil.getMd5ByFilePath(dexPath);
        if (md5 == null) return null;
        return loaderMap.get("dex", md5, parentLoader, () -> {
            try {
                return new BshConvertHelper().convertDexToLoader(dexPath, parentLoader);
            } catch (Exception e) {
                System.err.println("[BeanShell] GetLoaderByDex: " + e);
                return null;
            }
        });
    }

    public static ClassLoader getLoaderByJar(String jarPath, ClassLoader parentLoader) {
        final String md5 = DataUtil.getMd5ByFilePath(jarPath);
        if (md5 == null) return null;
        return loaderMap.get("jar", md5, parentLoader, () -> {
            try {
                return new BshConvertHelper().convertJarToLoader(jarPath, parentLoader);
            } catch (Exception e) {
                System.err.println("[BeanShell] GetLoaderByJar: " + e);
                return null;
            }
        });
    }

    public static ClassLoader getLoaderByAar(String aarPath, ClassLoader parentLoader) {
        final String md5 = DataUtil.getMd5ByFilePath(aarPath);
        if (md5 == null) return null;
        return loaderMap.get("aar", md5, parentLoader, () -> {
            try {
                return new BshConvertHelper().convertAarToLoader(aarPath, parentLoader);
            } catch (Exception e) {
                System.err.println("[BeanShell] GetLoaderByAar: " + e);
                return null;
            }
        });
    }
}
