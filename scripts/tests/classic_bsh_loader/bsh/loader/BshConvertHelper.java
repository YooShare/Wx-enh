package bsh.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** The only production dependency replaced: Android DEX conversion becomes JVM definition. */
public final class BshConvertHelper {
    public enum Outcome { SUCCESS, THROW, NULL, MISSING }

    private static final Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private static final Map<String, Outcome> next = new ConcurrentHashMap<>();

    public static void reset() {
        counts.clear();
        next.clear();
    }

    public static int count(String kind) {
        AtomicInteger count = counts.get(kind);
        return count == null ? 0 : count.get();
    }

    public static void failNext(String kind, Outcome outcome) {
        next.put(kind, outcome);
    }

    private static Outcome begin(String kind) throws IOException {
        counts.computeIfAbsent(kind, ignored -> new AtomicInteger()).incrementAndGet();
        Outcome outcome = next.remove(kind);
        if (outcome == Outcome.THROW) throw new IOException("fixture conversion failure: " + kind);
        return outcome == null ? Outcome.SUCCESS : outcome;
    }

    public ClassLoader convertClassToLoader(String name, byte[] code, ClassLoader parent) throws IOException {
        Outcome outcome = begin("class");
        if (outcome == Outcome.NULL) return null;
        if (outcome == Outcome.MISSING) return new ClassLoader(parent) {};
        return new DefiningLoader(parent, name, code);
    }

    public ClassLoader convertDexToLoader(String path, ClassLoader parent) throws IOException {
        return archive("dex", path, parent);
    }

    public ClassLoader convertJarToLoader(String path, ClassLoader parent) throws IOException {
        return archive("jar", path, parent);
    }

    public ClassLoader convertAarToLoader(String path, ClassLoader parent) throws IOException {
        return archive("aar", path, parent);
    }

    private ClassLoader archive(String kind, String path, ClassLoader parent) throws IOException {
        Outcome outcome = begin(kind);
        if (outcome == Outcome.NULL) return null;
        // Fixture archive paths contain a .class byte array. No JAR/AAR/DEX conversion is claimed.
        return new DefiningLoader(parent, "fixture.LoaderProbe", Files.readAllBytes(Paths.get(path)));
    }

    private static final class DefiningLoader extends ClassLoader {
        private final String name;
        private final byte[] code;

        private DefiningLoader(ClassLoader parent, String name, byte[] code) {
            super(parent);
            this.name = name;
            this.code = code;
        }

        @Override
        protected Class<?> findClass(String requested) throws ClassNotFoundException {
            if (!name.equals(requested)) throw new ClassNotFoundException(requested);
            return defineClass(name, code, 0, code.length);
        }
    }
}
