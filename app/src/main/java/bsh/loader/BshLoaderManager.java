package bsh.loader;

// Wx-enh modification: thread-safe, deduplicated loader registration during concurrent callbacks.
import java.util.concurrent.CopyOnWriteArrayList;

public class BshLoaderManager {
    private final CopyOnWriteArrayList<ClassLoader> loaders = new CopyOnWriteArrayList<>();

    public void addClassLoader(ClassLoader loader) {
        if (loader != null) loaders.addIfAbsent(loader);
    }

    public Class<?> getLoaderClass(String name) {
        for (ClassLoader loader : loaders) {
            try {
                return loader.loadClass(name);
            } catch (ClassNotFoundException ignored) {
            }
        }
        return null;
    }
}
