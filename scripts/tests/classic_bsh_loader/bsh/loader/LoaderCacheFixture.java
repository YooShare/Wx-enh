package bsh.loader;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Executes the real BshLoaderHelper and DataUtil with deterministic reference boundaries. */
public final class LoaderCacheFixture {
    private static final String NAME = "fixture.LoaderProbe";
    private static int checks;
    private static byte[] code;
    private static String archive;

    private static final class EqualParent extends ClassLoader {
        EqualParent() { super(LoaderCacheFixture.class.getClassLoader()); }
        @Override public boolean equals(Object ignored) { return true; }
        @Override public int hashCode() { return 7; }
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + ": expected " + expected + ", got " + actual);
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static Object cache(String name) throws Exception {
        Field field = BshLoaderHelper.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> entries(String name) throws Exception {
        return (Map<Object, Object>) field(cache(name), "entries");
    }

    private static void reset() throws Exception {
        entries("clazzMap").clear();
        entries("loaderMap").clear();
        BshConvertHelper.reset();
    }

    private static Class<?> generated(ClassLoader parent) {
        return BshLoaderHelper.getClassByCode(NAME, code, parent);
    }

    private static ClassLoader archive(String kind, String path, ClassLoader parent) {
        switch (kind) {
            case "dex": return BshLoaderHelper.getLoaderByDex(path, parent);
            case "jar": return BshLoaderHelper.getLoaderByJar(path, parent);
            case "aar": return BshLoaderHelper.getLoaderByAar(path, parent);
            default: throw new AssertionError(kind);
        }
    }

    private static <T> List<T> concurrently(Supplier<T> operation) throws Exception {
        int workers = 24;
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers), start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < workers; i++) futures.add(executor.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("start timeout");
                return operation.get();
            }));
            check(ready.await(10, TimeUnit.SECONDS), "workers reached barrier");
            start.countDown();
            List<T> values = new ArrayList<>();
            for (Future<T> future : futures) values.add(future.get(15, TimeUnit.SECONDS));
            check(values.get(0) != null, "concurrent result is non-null");
            for (T value : values) check(value == values.get(0), "concurrent live result has one identity");
            return values;
        } finally {
            start.countDown();
            executor.shutdownNow();
            check(executor.awaitTermination(10, TimeUnit.SECONDS), "executor stopped");
        }
    }

    private static void liveReuseAndConcurrency() throws Exception {
        reset();
        ClassLoader parent = new EqualParent();
        List<Class<?>> values = concurrently(() -> generated(parent));
        equal(1, BshConvertHelper.count("class"), "one conversion for concurrent identical class");
        equal(41, values.get(0).getMethod("value").invoke(null), "JVM definition is callable");
        check(values.get(0).getClassLoader().getParent() == parent, "converter receives original parent");
        check(generated(parent) == values.get(0), "live generated class reused");
        Class<?> defaultParent = BshLoaderHelper.getClassByCode(NAME, code);
        check(defaultParent == generated(BshLoaderHelper.class.getClassLoader()), "default parent overload preserved");
        for (String kind : new String[] {"dex", "jar", "aar"}) {
            List<ClassLoader> loaders = concurrently(() -> archive(kind, archive, parent));
            equal(1, BshConvertHelper.count(kind), "one " + kind + " conversion");
            check(loaders.get(0).getParent() == parent, kind + " original parent preserved");
            check(archive(kind, archive, parent) == loaders.get(0), kind + " live loader reused");
        }
        equal(3, entries("loaderMap").size(), "dex/jar/aar keys have separate namespaces");
        System.out.println("PASS loader_live_reuse concurrent_workers=24 kinds=class,dex,jar,aar definitions_per_key=1");
    }

    private static void realParentIdentity() throws Exception {
        reset();
        ClassLoader first = new EqualParent(), second = new EqualParent();
        check(first.equals(second) && first.hashCode() == second.hashCode(), "parents deliberately compare equal");
        Class<?> a = generated(first), b = generated(second), bootstrap = generated(null);
        check(a != b && a != bootstrap && b != bootstrap, "different actual parents stay isolated");
        check(generated(first) == a && generated(second) == b && generated(null) == bootstrap, "each parent reuses its own class");
        check(bootstrap.getClassLoader().getParent() == null, "bootstrap parent preserved");
        for (String kind : new String[] {"dex", "jar", "aar"}) {
            ClassLoader left = archive(kind, archive, first), right = archive(kind, archive, second);
            check(left != right, kind + " distinguishes equal parents");
            check(left.getParent() == first && right.getParent() == second, kind + " keeps parent identities");
        }

        // A forced hash collision proves equality checks referents, beyond identityHashCode's hash.
        Class<?> keyType = Class.forName("bsh.loader.BshLoaderHelper$LoaderKey");
        Constructor<?> ctor = keyType.getDeclaredConstructor(String.class, String.class, ClassLoader.class, ReferenceQueue.class);
        ctor.setAccessible(true);
        ReferenceQueue<ClassLoader> queue = new ReferenceQueue<>();
        Object keyA = ctor.newInstance("class", "digest", first, queue);
        Object keyB = ctor.newInstance("class", "digest", second, queue);
        Field hash = keyType.getDeclaredField("hash");
        hash.setAccessible(true);
        hash.setInt(keyB, keyA.hashCode());
        check(keyA.hashCode() == keyB.hashCode(), "fixture forces identical key hash");
        check(!keyA.equals(keyB) && !keyB.equals(keyA), "hash collision cannot merge parent identities");
        Object same = ctor.newInstance("class", "digest", first, queue);
        check(keyA.equals(same) && same.equals(keyA), "same live parent keys compare equal");
        ((Reference<?>) keyA).clear();
        ((Reference<?>) keyB).clear();
        check(!keyA.equals(keyB), "cleared unrelated parent keys do not compare equal");
        check(keyA.equals(keyA), "cleared key still removes itself");
        Object bootA = ctor.newInstance("class", "digest", null, queue);
        Object bootB = ctor.newInstance("class", "digest", null, queue);
        check(bootA.equals(bootB) && !bootA.equals(keyA), "bootstrap distinct from cleared parent");
        for (Field item : keyType.getDeclaredFields())
            check(!ClassLoader.class.isAssignableFrom(item.getType()), "key has no strong loader field");
        Class<?> valueType = Class.forName("bsh.loader.BshLoaderHelper$LoaderValue");
        for (Field item : valueType.getDeclaredFields())
            check(item.getType() == keyType, "value stores only weak parent key metadata");
        System.out.println("PASS parent_identity equal_overrides=true forced_key_hash_collision=true bootstrap_distinct=true");
    }

    private static void failuresRetry() throws Exception {
        for (BshConvertHelper.Outcome outcome : new BshConvertHelper.Outcome[] {
                BshConvertHelper.Outcome.THROW, BshConvertHelper.Outcome.NULL, BshConvertHelper.Outcome.MISSING}) {
            reset();
            ClassLoader parent = new EqualParent();
            BshConvertHelper.failNext("class", outcome);
            equal(null, generated(parent), "class failure returns null: " + outcome);
            equal(0, entries("clazzMap").size(), "class failure not cached");
            Class<?> retry = generated(parent);
            check(retry != null && generated(parent) == retry, "class retry succeeds then reuses");
            equal(2, BshConvertHelper.count("class"), "failed class retried once");
        }
        for (String kind : new String[] {"dex", "jar", "aar"})
            for (BshConvertHelper.Outcome outcome : new BshConvertHelper.Outcome[] {
                    BshConvertHelper.Outcome.THROW, BshConvertHelper.Outcome.NULL}) {
                reset();
                ClassLoader parent = new EqualParent();
                BshConvertHelper.failNext(kind, outcome);
                equal(null, archive(kind, archive, parent), kind + " failure returns null");
                equal(0, entries("loaderMap").size(), kind + " failure not cached");
                ClassLoader retry = archive(kind, archive, parent);
                check(retry != null && archive(kind, archive, parent) == retry, kind + " retry and reuse");
                equal(2, BshConvertHelper.count(kind), kind + " failed conversion retried");
            }
        reset();
        equal(null, BshLoaderHelper.getClassByCode(NAME, null, null), "invalid code digest returns null");
        equal(0, BshConvertHelper.count("class"), "invalid code never converts");
        String missing = archive + ".missing";
        for (String kind : new String[] {"dex", "jar", "aar"}) {
            equal(null, archive(kind, missing, null), "missing " + kind + " returns null");
            equal(0, BshConvertHelper.count(kind), "missing " + kind + " never converts");
        }
        System.out.println("PASS failure_retry class=throw,null,load_miss archives=throw,null invalid_digest_not_cached=true");
    }

    private static void weakQueuesAndReplacement() throws Exception {
        reset();
        ClassLoader parent = new EqualParent();
        Class<?> first = generated(parent);
        Map<Object, Object> classes = entries("clazzMap");
        Object firstKey = classes.keySet().iterator().next();
        Reference<?> oldValue = (Reference<?>) classes.get(firstKey);
        check(firstKey instanceof WeakReference && oldValue instanceof WeakReference, "class cache uses weak key/value");
        check(((Reference<?>) firstKey).get() == parent && oldValue.get() == first, "weak referents are actual parent/class");
        oldValue.clear();
        Class<?> replacement = generated(parent);
        check(replacement != first, "cleared value rebuilt under live parent");
        equal(2, BshConvertHelper.count("class"), "cleared class converts again");
        check(oldValue.enqueue(), "enqueue stale value after replacement");
        check(generated(parent) == replacement, "stale queued value does not evict replacement");
        equal(2, BshConvertHelper.count("class"), "stale cleanup caused no extra definition");
        Reference<?> currentValue = (Reference<?>) classes.values().iterator().next();
        check(currentValue.get() == replacement, "replacement is weakly held");
        check(field(currentValue, "key") == classes.keySet().iterator().next(), "replacement retains actual map key for parent cleanup");
        currentValue.clear();
        check(currentValue.enqueue(), "enqueue dead current class");
        List<Class<?>> rebuiltValues = concurrently(() -> generated(parent));
        Class<?> rebuilt = rebuiltValues.get(0);
        check(rebuilt != replacement, "queued current value removed then rebuilt");
        equal(3, BshConvertHelper.count("class"), "concurrent cleared class rebuilt once");
        equal(1, classes.size(), "value cleanup has one replacement");
        Reference<?> parentKey = (Reference<?>) classes.keySet().iterator().next();
        parentKey.clear();
        check(parentKey.enqueue(), "enqueue dead parent key");
        Class<?> afterParent = generated(parent);
        check(afterParent != rebuilt, "queued parent entry removed");
        equal(1, classes.size(), "parent cleanup has one replacement");

        for (String kind : new String[] {"dex", "jar", "aar"}) {
            reset();
            ClassLoader loader = archive(kind, archive, parent);
            Map<Object, Object> loaders = entries("loaderMap");
            Object key = loaders.keySet().iterator().next();
            Reference<?> value = (Reference<?>) loaders.get(key);
            check(key instanceof WeakReference && value instanceof WeakReference, kind + " weak key/value");
            check(value.get() == loader, kind + " value points at loader");
            value.clear();
            ClassLoader newer = archive(kind, archive, parent);
            check(loader != newer, kind + " weakly cleared loader rebuilt");
            check(value.enqueue(), kind + " stale value queued");
            check(archive(kind, archive, parent) == newer, kind + " stale queue preserves replacement");
            Reference<?> newerValue = (Reference<?>) loaders.values().iterator().next();
            check(field(newerValue, "key") == loaders.keySet().iterator().next(), kind + " replacement retains actual map key");
            newerValue.clear();
            check(newerValue.enqueue(), kind + " current value queued");
            List<ClassLoader> newestValues = concurrently(() -> archive(kind, archive, parent));
            ClassLoader newest = newestValues.get(0);
            check(newest != newer, kind + " current queue allows rebuild");
            equal(3, BshConvertHelper.count(kind), kind + " concurrent cleared value rebuilt once");
            Reference<?> parentRef = (Reference<?>) loaders.keySet().iterator().next();
            parentRef.clear();
            check(parentRef.enqueue(), kind + " parent queued");
            check(archive(kind, archive, parent) != newest, kind + " parent queue allows rebuild");
            equal(1, loaders.size(), kind + " no stale queued entries");
        }
        System.out.println("PASS weak_reference_boundaries kinds=class,dex,jar,aar parent_queue=true value_queue=true stale_replacement_safe=true gc_timing_assertions=0");
    }

    public static void main(String[] args) throws Exception {
        Path probe = Paths.get(args[0]);
        code = Files.readAllBytes(probe);
        archive = probe.toString();
        liveReuseAndConcurrency();
        realParentIdentity();
        failuresRetry();
        weakQueuesAndReplacement();
        System.out.println("PASS real production loader helper regression: " + checks + " assertions");
    }
}
