package bshrs;

import cachefixture.Controls;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import me.yun.bsh.rust.BshEngine;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Offline fixture: real Bridge/JNI, generated data, no Android/user plugins. */
public final class ReflectionCandidateCacheSuite {
    private static final AtomicInteger ASSERTIONS = new AtomicInteger();
    private static final AtomicLong NEXT_CONTEXT = new AtomicLong(-900000);
    private static final int SEMANTIC_TESTS = 7;
    private static final int CACHE_TESTS = 6;
    private static final int ITEM_COUNT = 82;
    private static boolean cached;

    @FunctionalInterface private interface Action<T> { T run() throws Throwable; }

    private static void require(boolean condition, String label) {
        ASSERTIONS.incrementAndGet();
        if (!condition) throw new AssertionError(label);
    }
    private static void equal(Object expected, Object actual, String label) {
        require(Objects.equals(expected, actual), label + ": expected=" + expected + "; actual=" + actual);
    }
    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
    @SuppressWarnings("unchecked") private static Map<Long, Object> engines() throws Exception {
        Field field = Bridge.class.getDeclaredField("ENGINES");
        field.setAccessible(true);
        return (Map<Long, Object>) field.get(null);
    }
    @SuppressWarnings("unchecked") private static Map<Class<?>, Object> cache(Object context) throws Exception {
        return (Map<Class<?>, Object>) field(context, "reflectionCandidates");
    }
    @SuppressWarnings("unchecked") private static Map<String, List<Method>> methods(Object entry) throws Exception {
        return (Map<String, List<Method>>) field(entry, "methodsByName");
    }

    private static final class Context implements AutoCloseable {
        final long id = NEXT_CONTEXT.getAndDecrement();
        final Object context;
        boolean closed;
        Context() throws Exception { Bridge.registerEngine(id); context = engines().get(id); }
        <T> T run(Action<T> action) throws Throwable {
            Long previous = Bridge.enter(id);
            try { return action.run(); }
            finally { Bridge.exit(previous); }
        }
        @Override public void close() {
            if (closed) return;
            Runnable unlock = Bridge.lockForClose(id);
            try { Bridge.releaseEngine(id); closed = true; }
            finally { unlock.run(); }
        }
    }

    public static class ParentChoice {
        private String hidden(String value) { return "private:" + value; }
        protected String choice(CharSequence value) { return "CharSequence"; }
    }
    public static final class Choice extends ParentChoice {
        public String choice(String value) { return "String"; }
        public String choice(Object value) { return "Object"; }
        public String choice(Number value) { return "Number"; }
        public String choice(int value) { return "int"; }
        public String choice(long value) { return "long"; }
        public static String shared(String value) { return "static:" + value; }
        public String getValue() { return "getter"; }
        public boolean isReady() { return true; }
        public String join(String prefix, String... rest) { return prefix + ":" + String.join(",", rest); }
        public void explode() { throw FAILURE; }
    }
    public static final class ConstructorChoice {
        public final String selected;
        public ConstructorChoice(String value) { selected = "String"; }
        public ConstructorChoice(Object value) { selected = "Object"; }
        public ConstructorChoice(long value) { selected = "long"; }
        public ConstructorChoice(String value, int second, int... rest) { selected = "varargs"; }
    }
    public interface Generic<T> { T echo(T value); }
    public static final class GenericString implements Generic<String> {
        public String echo(String value) { return value; }
    }
    private static final RuntimeException FAILURE = new IllegalStateException("synthetic invocation failure");

    private static List<Method> originalMethods(Class<?> type, String name) {
        List<Method> all = new ArrayList<>();
        for (Method method : type.getMethods()) if (method.getName().equals(name)) all.add(method);
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass())
            for (Method method : c.getDeclaredMethods()) if (method.getName().equals(name)) all.add(method);
        return all;
    }
    // Reference traversal is the frozen pre-cache algorithm. The runner also
    // checks that score/scoreOne/scoreVarargs/normalization source is unchanged.
    private static Method originalSelect(Class<?> type, String name, Object[] args, boolean onlyStatic) {
        Method best = null;
        int bestScore = -1;
        for (Method method : originalMethods(type, name)) {
            if (onlyStatic && !Modifier.isStatic(method.getModifiers())) continue;
            if (!Bridge.matchesArity(method.isVarArgs(), method.getParameterCount(), args.length)) continue;
            int score = method.isVarArgs() ? Bridge.scoreVarargs(method.getParameterTypes(), args)
                    : Bridge.score(method.getParameterTypes(), args);
            if (score > bestScore) { best = method; bestScore = score; }
        }
        return best;
    }
    private static Constructor<?> originalConstructor(Class<?> type, Object[] args) {
        Constructor<?> best = null;
        int bestScore = -1;
        for (Constructor<?> ctor : type.getDeclaredConstructors()) {
            if (!Bridge.matchesArity(ctor.isVarArgs(), ctor.getParameterCount(), args.length)) continue;
            int score = ctor.isVarArgs() ? Bridge.scoreVarargs(ctor.getParameterTypes(), args)
                    : Bridge.score(ctor.getParameterTypes(), args);
            if (score > bestScore) { best = ctor; bestScore = score; }
        }
        return best;
    }
    private static String[][] originalOverloads(Class<?> type, String name, int argc, boolean onlyStatic) {
        List<String[]> signatures = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Method method : originalMethods(type, name)) {
            if (method.isBridge() || method.isSynthetic()) continue;
            if (onlyStatic && !Modifier.isStatic(method.getModifiers())) continue;
            if (!Bridge.matchesArity(method.isVarArgs(), method.getParameterCount(), argc)) continue;
            String[] parameters = Bridge.typeNames(method.getParameterTypes());
            if (seen.add(Arrays.toString(parameters))) signatures.add(parameters);
        }
        return signatures.toArray(new String[0][]);
    }

    private static final class FixtureLoader extends ClassLoader {
        final String isolated;
        final boolean hideConstructorType;
        FixtureLoader(String isolated, boolean hideConstructorType) {
            super(ReflectionCandidateCacheSuite.class.getClassLoader());
            this.isolated = isolated; this.hideConstructorType = hideConstructorType;
        }
        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (hideConstructorType && name.equals("cachefixture.MissingConstructorType"))
                throw new ClassNotFoundException("deliberately absent constructor signature type");
            if (!name.equals(isolated)) return super.loadClass(name, resolve);
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                String resource = name.replace('.', '/') + ".class";
                try (InputStream input = getParent().getResourceAsStream(resource)) {
                    if (input == null) throw new ClassNotFoundException(resource);
                    byte[] bytes = input.readAllBytes();
                    loaded = defineClass(name, bytes, 0, bytes.length);
                } catch (java.io.IOException error) { throw new ClassNotFoundException(name, error); }
            }
            if (resolve) resolveClass(loaded);
            return loaded;
        }
    }
    private static Class<?> loaderTarget() throws Exception {
        return new FixtureLoader("cachefixture.LoaderTarget", false).loadClass("cachefixture.LoaderTarget");
    }

    private static void semantic_argument_shapes_and_original_ties() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> {
                Object[][] cases = {{"中文🙂"}, {new StringBuilder("text")}, {Integer.valueOf(7)},
                        {Long.valueOf(8)}, {Double.valueOf(9)}, {new Object()}, {null}, {}};
                for (int round = 0; round < 4; round++) for (Object[] args : cases) {
                    for (boolean onlyStatic : new boolean[]{false, true}) {
                        equal(originalSelect(Choice.class, "choice", args, onlyStatic),
                                Bridge.selectMethod(Choice.class, "choice", args, onlyStatic), "actual argument rescoring");
                        equal(originalSelect(Choice.class, "shared", args, onlyStatic),
                                Bridge.selectMethod(Choice.class, "shared", args, onlyStatic), "static filtering unchanged");
                    }
                }
                equal(String.class, Bridge.selectMethod(Choice.class, "choice", new Object[]{"exact"}, false)
                        .getParameterTypes()[0], "exact String remains preferred");
                require(Bridge.selectMethod(Choice.class, "choice", new Object[]{Integer.valueOf(7)}, false)
                        .getParameterTypes()[0] != String.class, "changed actual type is not stale String selection");
                equal(String.class, Bridge.selectMethod(Choice.class, "choice", new Object[]{"again"}, false)
                        .getParameterTypes()[0], "changed-back argument is rescored");
                return null;
            });
        }
    }

    private static void semantic_constructor_selection_and_varargs() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> {
                for (Object[] args : new Object[][]{{"s"}, {new Object()}, {Long.valueOf(2)}, {null}, {"p", 1, 2}, {}}) {
                    Constructor<?> actual;
                    try { actual = Bridge.selectCtor(ConstructorChoice.class, args); }
                    catch (NoSuchMethodException absent) { actual = null; }
                    equal(originalConstructor(ConstructorChoice.class, args), actual, "constructor order and scores");
                }
                ConstructorChoice made = (ConstructorChoice) Bridge.newInstance(ConstructorChoice.class.getName(), new Object[]{"文字🙂"});
                equal("String", made.selected, "constructor invocation uses exact overload");
                Choice choice = new Choice();
                equal("p:a,b", Bridge.call(choice, "join", new Object[]{"p", "a", "b"}), "expanded varargs");
                equal("p:a,b", Bridge.call(choice, "join", new Object[]{"p", new String[]{"a", "b"}}), "explicit varargs array");
                equal("p:", Bridge.call(choice, "join", new Object[]{"p"}), "empty varargs");
                return null;
            });
        }
    }

    private static void semantic_getters_private_interface_and_exceptions() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> {
                Choice choice = new Choice();
                equal("getter", Bridge.call(choice, "value", new Object[0]), "getter fallback");
                equal(Boolean.TRUE, Bridge.call(choice, "ready", new Object[0]), "is getter fallback");
                equal("private:x", Bridge.call(choice, "hidden", new Object[]{"x"}), "inherited private candidate");
                equal("static:x", Bridge.call(choice, "shared", new Object[]{"x"}), "original instance-to-static behavior");
                equal(Integer.valueOf(1), Bridge.call(Collections.unmodifiableList(List.of("x")), "size", new Object[0]),
                        "non-public implementation uses public interface fallback");
                try { Bridge.call(choice, "explode", new Object[0]); throw new AssertionError("exception swallowed"); }
                catch (Throwable error) { require(error == FAILURE, "invocation cause remains unwrapped"); }
                try { Bridge.call(choice, "missingSyntheticMethod", new Object[0]); throw new AssertionError("missing method accepted"); }
                catch (NoSuchMethodException expected) { require(true, "missing method still throws"); }
                return null;
            });
        }
    }

    private static void semantic_method_overloads_public_declared_order() throws Throwable {
        try (Context context = new Context()) {
            for (Class<?> type : new Class<?>[]{Choice.class, GenericString.class, Controls.Button.class}) {
                Object target = type.getConstructor().newInstance();
                for (String name : new String[]{"choice", "shared", "join", "echo", "setText", "missing"})
                    for (int argc : new int[]{0, 1, 2, 3}) for (boolean onlyStatic : new boolean[]{false, true}) {
                        String[][] actual = Bridge.methodOverloadsEngine(context.id, target, type.getName(), name, argc, onlyStatic);
                        require(Arrays.deepEquals(originalOverloads(type, name, argc, onlyStatic), actual),
                                "complete ordered overload signatures incl bridge/synthetic filtering");
                    }
            }
        }
    }

    private static void semantic_same_name_different_loaders() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> {
                Class<?> one = loaderTarget(), two = loaderTarget();
                require(one != two && one.getName().equals(two.getName()), "fixture loader classes differ by identity");
                Object first = one.getConstructor().newInstance(), second = two.getConstructor().newInstance();
                for (int i = 0; i < 5; i++) {
                    equal(one, Bridge.selectMethod(one, "identity", new Object[0], false).getDeclaringClass(), "first loader metadata");
                    equal(two, Bridge.selectMethod(two, "identity", new Object[0], false).getDeclaringClass(), "second loader metadata");
                    require(Bridge.call(first, "identity", new Object[0]) == one, "first invocation class identity");
                    require(Bridge.call(second, "identity", new Object[0]) == two, "second invocation class identity");
                }
                return null;
            });
        }
    }

    private static void semantic_constructor_only_missing_type_stays_lazy() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> {
                Class<?> type = new FixtureLoader("cachefixture.ConstructorBoundary", true)
                        .loadClass("cachefixture.ConstructorBoundary");
                require(Bridge.selectMethod(type, "ping", new Object[0], false) != null,
                        "method-only reflection does not resolve constructor-only type");
                try { Bridge.selectCtor(type, new Object[]{null}); throw new AssertionError("missing constructor type not probed"); }
                catch (LinkageError expected) { require(true, "constructor lookup retains original linkage failure"); }
                require(Bridge.selectMethod(type, "ping", new Object[0], false) != null,
                        "failed constructor enumeration does not poison method metadata");
                return null;
            });
        }
    }

    private static void parallelUse(Context context, boolean inspectCache) throws Throwable {
        ExecutorService workers = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int thread = 0; thread < 4; thread++) futures.add(workers.submit(() -> {
                try {
                    require(start.await(10, TimeUnit.SECONDS), "parallel start signal");
                    return context.run(() -> {
                        Object reused = null;
                        for (int i = 0; i < 200; i++) {
                            Object[] args = {i % 2 == 0 ? "parallel" : Integer.valueOf(i)};
                            equal(originalSelect(Choice.class, "choice", args, false),
                                    Bridge.selectMethod(Choice.class, "choice", args, false), "parallel candidate selection");
                            if (inspectCache) {
                                Object snapshot;
                                synchronized (context.context) {
                                    snapshot = methods(cache(context.context).get(Choice.class));
                                }
                                if (reused == null) reused = snapshot;
                                else require(reused == snapshot, "published metadata snapshot remains stable");
                            }
                        }
                        return null;
                    });
                } catch (Throwable failure) { throw new AssertionError("parallel fixture failure", failure); }
            }));
            start.countDown();
            for (Future<?> future : futures) future.get(30, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
            require(workers.awaitTermination(10, TimeUnit.SECONDS), "parallel workers terminated");
        }
    }
    private static void semantic_parallel_same_context() throws Throwable {
        try (Context context = new Context()) { parallelUse(context, false); }
    }

    private static void cache_lazy_metadata_and_exact_duplicate_order() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> {
                Bridge.selectCtor(Controls.Shape.class, new Object[0]);
                Object shape = cache(context.context).get(Controls.Shape.class);
                require(methods(shape) == null, "constructor-only lookup does not enumerate methods");
                Bridge.selectMethod(Controls.Button.class, "setText", new Object[]{"x"}, false);
                Object entry = cache(context.context).get(Controls.Button.class);
                require(field(entry, "constructors") == null, "method-only lookup does not enumerate constructors");
                Map<String, List<Method>> snapshot = methods(entry);
                equal(originalMethods(Controls.Button.class, "setText"), snapshot.get("setText"),
                        "cached public/declared order and duplicate Methods retained");
                int originalNames = snapshot.size();
                for (int i = 0; i < ITEM_COUNT; i++) {
                    Bridge.selectMethod(Controls.Button.class, "setText", new Object[]{i % 2 == 0 ? "x" : Integer.valueOf(i)}, false);
                    Bridge.selectMethod(Controls.Button.class, "absentSyntheticName" + i, new Object[0], false);
                    require(snapshot == methods(cache(context.context).get(Controls.Button.class)), "82 repeated calls reuse snapshot");
                }
                equal(originalNames, snapshot.size(), "arbitrary misses cannot grow method-name cache");
                Bridge.selectCtor(Controls.Button.class, new Object[0]);
                Object constructors = field(entry, "constructors");
                Bridge.selectCtor(Controls.Button.class, new Object[]{"x"});
                require(constructors == field(entry, "constructors"), "constructor snapshot reused across actual types");
                equal(2, cache(context.context).size(), "metadata cache stores classes, not calls or rows");
                return null;
            });
        }
    }

    private static void cache_bounded_identity_lru_and_eviction() throws Throwable {
        Field limitField = Bridge.class.getDeclaredField("REFLECTION_CLASS_CACHE_LIMIT");
        limitField.setAccessible(true);
        int limit = limitField.getInt(null);
        equal(64, limit, "explicit class-count budget");
        try (Context context = new Context()) {
            context.run(() -> {
                List<Class<?>> classes = new ArrayList<>();
                for (int i = 0; i < limit; i++) {
                    Class<?> type = loaderTarget(); classes.add(type);
                    Bridge.selectMethod(type, "identity", new Object[0], false);
                    require(cache(context.context).size() <= limit, "cache bound while populating distinct loaders");
                }
                Bridge.selectMethod(classes.get(0), "identity", new Object[0], false);
                Class<?> extra = loaderTarget();
                Bridge.selectMethod(extra, "identity", new Object[0], false);
                Map<Class<?>, Object> map = cache(context.context);
                equal(limit, map.size(), "bound after overflow");
                require(map.containsKey(classes.get(0)), "recently touched first class survives LRU");
                require(!map.containsKey(classes.get(1)), "least recently used class is evicted");
                require(map.containsKey(extra), "new class inserted");
                equal(classes.get(1), Bridge.selectMethod(classes.get(1), "identity", new Object[0], false).getDeclaringClass(),
                        "evicted metadata re-enumerates correctly");
                equal(limit, map.size(), "repopulation remains bounded");
                return null;
            });
        }
    }

    private static void cache_engine_isolation_close_and_id_reuse() throws Throwable {
        try (Context first = new Context(); Context second = new Context()) {
            first.run(() -> { Bridge.selectMethod(Choice.class, "choice", new Object[]{"x"}, false); return null; });
            equal(1, cache(first.context).size(), "first engine populated");
            equal(0, cache(second.context).size(), "second engine remains cold");
            second.run(() -> { Bridge.selectMethod(Controls.Button.class, "setText", new Object[]{"y"}, false); return null; });
            require(cache(first.context) != cache(second.context), "engine maps never shared");
            Object heldContext = first.context;
            first.close();
            require(cache(heldContext).isEmpty(), "close clears retained context's metadata map");
            equal(1, cache(second.context).size(), "closing first does not clear second");
            try { Bridge.enter(first.id); throw new AssertionError("closed context entered"); }
            catch (IllegalStateException expected) { require(true, "closed engine remains rejected"); }
            Bridge.registerEngine(first.id);
            try {
                Object fresh = engines().get(first.id);
                require(fresh != heldContext && cache(fresh).isEmpty(), "reused numeric id gets fresh metadata");
            } finally { Bridge.releaseEngine(first.id); }
        }
    }

    private static void cache_loader_add_clears_without_duplicate_clear() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> { Bridge.selectMethod(Choice.class, "choice", new Object[]{"x"}, false); return null; });
            ClassLoader loader = new FixtureLoader("cachefixture.LoaderTarget", false);
            Bridge.addScriptLoader(context.id, loader);
            require(cache(context.context).isEmpty(), "new loader clears old candidate metadata");
            context.run(() -> { Bridge.selectMethod(Choice.class, "choice", new Object[]{"x"}, false); return null; });
            Object snapshot = cache(context.context).get(Choice.class);
            Bridge.addScriptLoader(context.id, loader);
            require(snapshot == cache(context.context).get(Choice.class), "adding identical loader is still a no-op");
        }
    }

    private static void cache_metadata_contains_no_receiver_or_arguments() throws Throwable {
        try (Context context = new Context()) {
            context.run(() -> {
                Choice receiver = new Choice();
                Bridge.call(receiver, "choice", new Object[]{"合成参数🙂"});
                Bridge.selectCtor(ConstructorChoice.class, new Object[]{new Object()});
                for (Map.Entry<Class<?>, Object> entry : cache(context.context).entrySet()) {
                    require(entry.getKey() instanceof Class<?>, "metadata key is actual Class identity");
                    int fields = 0;
                    for (Field f : entry.getValue().getClass().getDeclaredFields()) {
                        require(!Modifier.isStatic(f.getModifiers()), "no global metadata owner");
                        require(f.getName().equals("methodsByName") || f.getName().equals("constructors"),
                                "entry has only method/constructor metadata");
                        fields++;
                    }
                    equal(2, fields, "no added receiver/args/results fields");
                    Map<String, List<Method>> byName = methods(entry.getValue());
                    if (byName != null) for (Map.Entry<String, List<Method>> group : byName.entrySet())
                        for (Method method : group.getValue()) equal(group.getKey(), method.getName(), "metadata-only method bucket");
                    Object ctors = field(entry.getValue(), "constructors");
                    require(ctors == null || ctors instanceof Constructor<?>[], "constructor metadata only");
                }
                return null;
            });
        }
    }

    private static void cache_concurrent_publication() throws Throwable {
        try (Context context = new Context()) {
            parallelUse(context, true);
            equal(1, cache(context.context).size(), "parallel calls publish one class entry");
        }
    }

    private static List<String> runTests(String prefix, int expected) throws Throwable {
        List<Method> tests = new ArrayList<>();
        for (Method method : ReflectionCandidateCacheSuite.class.getDeclaredMethods())
            if (method.getName().startsWith(prefix) && method.getParameterCount() == 0) tests.add(method);
        tests.sort(Comparator.comparing(Method::getName));
        equal(expected, tests.size(), "strict " + prefix + " inventory");
        List<String> ran = new ArrayList<>();
        for (Method method : tests) {
            try { method.invoke(null); }
            catch (java.lang.reflect.InvocationTargetException failure) { throw failure.getCause(); }
            ran.add(method.getName());
        }
        equal(expected, ran.size(), "all declared " + prefix + " tests ran");
        return ran;
    }

    private static String syntheticName(int index, int revision) { return "合成预设" + index + "🙂修订" + revision; }
    private static String syntheticDescription(int index, int revision) {
        return "这是第" + index + "条完整合成描述。\n中文、emoji🧪与引号\"全部保留；修订" + revision + "。";
    }
    private static String payload(int revision) {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < ITEM_COUNT; i++) rows.put(new JSONObject()
                .put("name", syntheticName(i, revision)).put("desc", syntheticDescription(i, revision)));
        return rows.toString();
    }
    private static final String LIST_SCRIPT = """
        import org.json.*;
        import cachefixture.Controls.Button;
        import cachefixture.Controls.Shape;
        import cachefixture.Controls.LayoutParams;
        import cachefixture.Controls.ClickListener;
        void buildSyntheticList(String source) {
            container.removeAllViews();
            JSONArray presets = new JSONArray(source);
            for (int i = 0; i < presets.length(); i++) {
                JSONObject row = presets.getJSONObject(i);
                Button button = new Button();
                button.setText(row.getString("name"));
                button.setDescription(row.getString("desc"));
                button.setTextColor(6293013);
                button.setTextSize(14);
                button.getPaint().setFakeBoldText(true);
                Shape shape = new Shape();
                shape.setColor(16709111);
                shape.setCornerRadius(30);
                button.setBackground(shape);
                button.setStateListAnimator(null);
                button.setElevation(0f);
                LayoutParams lp = new LayoutParams(-1, 100);
                lp.setMargins(0, 10, 0, 10);
                button.setLayoutParams(lp);
                button.setPadding(0, 0, 0, 0);
                button.setTag(String.valueOf(i));
                button.setOnClickListener(new ClickListener() {
                    public void onClick(Button clicked) { sink.record(clicked); }
                });
                container.addView(button);
            }
        }
        """;

    private static long engineId(RustScriptInterpreter interpreter) throws Exception {
        return ((Number) field(field(interpreter, "engine"), "handle")).longValue();
    }
    private static final class ListEnvironment implements AutoCloseable {
        final RustScriptInterpreter interpreter = new RustScriptInterpreter();
        final Controls.Container container = new Controls.Container();
        final Controls.Sink sink = new Controls.Sink();
        final Object context;
        ListEnvironment() throws Exception {
            try {
                interpreter.addClassLoader(ReflectionCandidateCacheSuite.class.getClassLoader());
                interpreter.set("container", container);
                interpreter.set("sink", sink);
                interpreter.eval(LIST_SCRIPT);
                context = engines().get(engineId(interpreter));
            } catch (Throwable failure) { interpreter.close(); throw failure; }
        }
        long build(String source) {
            interpreter.set("fixturePayload", source);
            long start = System.nanoTime();
            interpreter.eval("buildSyntheticList(fixturePayload);");
            return System.nanoTime() - start;
        }
        void check(int revision, boolean click) throws Exception {
            equal(ITEM_COUNT, container.children.size(), "all 82 children eagerly built");
            for (int i = 0; i < ITEM_COUNT; i++) {
                Controls.Button button = container.children.get(i);
                equal(syntheticName(i, revision), button.text, "complete name and order " + i);
                equal(syntheticDescription(i, revision), button.description, "complete description " + i);
                equal(String.valueOf(i), button.tag, "matching item tag " + i);
                require(button.listener != null && button.paint.bold, "listener and paint binding " + i);
                require(button.background != null && button.background.radius == 30f, "background shape " + i);
                require(button.layout != null && button.layout.width == -1 && button.layout.height == 100
                        && button.layout.top == 10 && button.layout.bottom == 10, "layout binding " + i);
            }
            if (click) {
                sink.clicks.clear();
                for (int i : new int[]{0, 41, 81}) container.children.get(i).click();
                equal(List.of("0|" + syntheticName(0, revision), "41|" + syntheticName(41, revision),
                        "81|" + syntheticName(81, revision)), sink.clicks, "real JNI listeners for first/middle/last item");
            }
        }
        @Override public void close() {
            interpreter.close();
            if (cached) {
                try { require(cache(context).isEmpty(), "real RustScriptInterpreter close clears candidates"); }
                catch (Exception failure) { throw new AssertionError("close cache inspection failed", failure); }
            }
        }
    }

    private static JSONObject timings(List<Long> samples) {
        List<Long> sorted = new ArrayList<>(samples);
        Collections.sort(sorted);
        int n = sorted.size();
        double median = n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) / 2.0 + sorted.get(n / 2) / 2.0);
        long p95 = sorted.get((int) Math.ceil(n * 0.95) - 1);
        return new JSONObject().put("samples_ns", samples).put("sample_count", n)
                .put("median_ms", median / 1_000_000.0).put("p95_ms", p95 / 1_000_000.0);
    }
    private static JSONObject benchmark(int coldSamples, int warmups, int iterations) throws Exception {
        String source = payload(0);
        List<Long> cold = new ArrayList<>(), warm = new ArrayList<>();
        for (int i = 0; i < coldSamples; i++) try (ListEnvironment environment = new ListEnvironment()) {
            cold.add(environment.build(source));
            environment.check(0, i == 0);
        }
        try (ListEnvironment environment = new ListEnvironment()) {
            for (int i = 0; i < warmups; i++) { environment.build(source); environment.check(0, false); }
            for (int i = 0; i < iterations; i++) {
                warm.add(environment.build(source));
                environment.check(0, i == iterations - 1);
            }
            environment.build(payload(1));
            environment.check(1, true);
            environment.build(source);
            environment.check(0, true);
        }
        try (ListEnvironment reopened = new ListEnvironment()) {
            reopened.build(payload(1));
            reopened.check(1, true);
        }
        String digest = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(source.getBytes(StandardCharsets.UTF_8)));
        return new JSONObject().put("item_count", ITEM_COUNT).put("payload_sha256", digest)
                .put("payload_utf8_bytes", source.getBytes(StandardCharsets.UTF_8).length)
                .put("operation", "real JNI: parse JSON and eagerly construct/bind 82 synthetic controls")
                .put("cold_engine_first_list", timings(cold)).put("warm_engine_list", timings(warm))
                .put("warmup_iterations", warmups).put("changed_payload_and_reopen_checked", true)
                .put("includes_file_io_or_android_rendering", false);
    }

    public static void main(String[] args) throws Throwable {
        if (args.length != 5) throw new IllegalArgumentException("native, baseline/current, cold-samples, warmups, iterations required");
        cached = args[1].equals("current");
        require(cached || args[1].equals("baseline"), "explicit A/B variant");
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        List<String> semantic = runTests("semantic_", SEMANTIC_TESTS);
        List<String> cacheTests = cached ? runTests("cache_", CACHE_TESTS) : List.of();
        JSONObject performance = benchmark(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
        JSONObject report = new JSONObject().put("variant", args[1]).put("semantic_tests", semantic)
                .put("cache_tests", cacheTests).put("cache_tests_applicable", cached)
                .put("assertions", ASSERTIONS.get()).put("benchmark", performance)
                .put("boundaries", "HOST JVM + real Rust JNI; no Android UI, real plugin, user data, network, or sending");
        System.out.println("REFLECTION_CACHE_RESULT=" + report);
    }
}
