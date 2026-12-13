package bsh;

import bsh.classpath.ClassManagerImpl;
import bsh.org.objectweb.asm.ClassWriter;
import bsh.org.objectweb.asm.MethodVisitor;
import bsh.org.objectweb.asm.Opcodes;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic sources only. The class manager, generator, namespaces and caches are production code. */
public final class GenerationFixture {
    private static int checks;

    public static final class Sentinel {
        public String ping() { return "ok"; }
    }

    public abstract static class HookBase {
        private final int seed;
        public HookBase(int seed) { this.seed = seed; }
        protected abstract String after(String value);
        public String call(String value) { return seed + ":" + after(value); }
    }

    public static PluginContext callbackContext() { return PluginContext.current(); }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + ": expected " + expected + ", got " + actual);
    }

    private static Object memberEntry() { return BshClassManager.memberCache.get(Sentinel.class); }

    private static byte[] plainCode(String name, int version) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name.replace('.', '/'), null, "java/lang/Object", null);
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "version", "()I", null, null);
        method.visitCode();
        method.visitLdcInsn(version);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(1, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Object plainVersion(Class<?> type) throws Exception {
        return type.getMethod("version").invoke(null);
    }

    private static Interpreter interpreter() throws EvalError {
        Interpreter interpreter = new Interpreter();
        check(interpreter.getClassManager().getClass() == ClassManagerImpl.class, "real production class manager");
        interpreter.eval("import bsh.GenerationFixture;");
        return interpreter;
    }

    private static void anonymousIsolation(int expectedInvalidations) throws Exception {
        Interpreter worker = interpreter();
        Interpreter foreground = interpreter();
        foreground.set("sentinel", new Sentinel());
        equal("ok", foreground.eval("return sentinel.ping();"), "foreground cache is warm");
        PluginContext context = new PluginContext();
        worker.setPluginContext(context);
        worker.eval("Object makeHook(int seed, String captured) { "
                + "return new GenerationFixture.HookBase(seed) { "
                + "protected String after(String value) { "
                + "if (GenerationFixture.callbackContext() != ownerContext) throw new RuntimeException(\"context mismatch\"); "
                + "return captured + \":\" + value; } }; }");
        worker.set("ownerContext", context);
        Set<Class<?>> generated = new HashSet<>();
        Set<ClassLoader> loaders = new HashSet<>();
        List<HookBase> hooks = new ArrayList<>();
        int invalidations = 0;
        for (int i = 0; i < 8; i++) {
            Object before = memberEntry();
            HookBase hook = (HookBase) worker.eval("return makeHook(" + i + ", \"capture" + i + "\");");
            generated.add(hook.getClass());
            loaders.add(hook.getClass().getClassLoader());
            hooks.add(hook);
            if (before != memberEntry()) invalidations++;
            equal(i + ":capture" + i + ":now", hook.call("now"), "constructor, capture and protected override");
            equal(null, PluginContext.current(), "callback restores previous context");
            foreground.eval("sentinel.ping();");
        }
        for (int i = hooks.size() - 1; i >= 0; i--)
            equal(i + ":capture" + i + ":late", hooks.get(i).call("late"), "later allocations do not overwrite closure");
        equal(8, generated.size(), "anonymous allocations have unique classes");
        equal(8, loaders.size(), "anonymous allocations keep independent class loaders");
        equal(expectedInvalidations, invalidations, "cross-interpreter member cache invalidations");
        System.out.println("PASS anonymous_allocations=8 unique_classes=" + generated.size()
                + " unique_loaders=" + loaders.size() + " sentinel_invalidations=" + invalidations
                + " closures_constructor_protected_context=8/8");
    }

    private static void freshNameVisibility() throws Exception {
        Interpreter interpreter = interpreter();
        BshClassManager manager = interpreter.getClassManager();
        manager.cacheClassInfo("fixture.KeepPositive", Sentinel.class);
        check(manager.classForName("FreshGeneration") == null, "initial lookup misses");
        check(manager.absoluteNonClasses.contains("FreshGeneration"), "miss is negatively cached");
        manager.cacheClassInfo("FreshGeneration.Inner", null);
        AtomicInteger notifications = new AtomicInteger();
        BshClassManager.Listener listener = notifications::incrementAndGet;
        manager.addListener(listener);
        Object sentinel = memberEntry();
        Object value = interpreter.eval("class FreshGeneration { public int version() { return 7; } } return new FreshGeneration().version();");
        equal(7, value, "new class resolves after cached miss");
        check(manager.classForName("FreshGeneration") != null, "manager resolves new class");
        check(!manager.absoluteNonClasses.contains("FreshGeneration"), "new class miss invalidated");
        check(!manager.absoluteNonClasses.contains("FreshGeneration.Inner"), "alternate negative names invalidated");
        check(manager.absoluteClassCache.get("fixture.KeepPositive") == Sentinel.class, "fresh definition preserves other positive names");
        check(sentinel == memberEntry(), "fresh named class preserves shared member entry");
        check(notifications.get() > 0, "fresh definition notifies namespace listeners");
        System.out.println("PASS fresh_name cached_miss_visible=true unrelated_positive_preserved=true namespace_notified=true");
    }

    private static void interpreterPartition() throws Exception {
        Interpreter first = interpreter();
        Interpreter second = interpreter();
        PluginContext contextA = new PluginContext(), contextB = new PluginContext();
        first.setPluginContext(contextA);
        second.setPluginContext(contextB);
        first.set("ownerContext", contextA);
        second.set("ownerContext", contextB);
        first.set("marker", "first");
        second.set("marker", "second");
        String definition = "class SharedGeneration { public String value() { "
                + "if (GenerationFixture.callbackContext() != ownerContext) throw new RuntimeException(\"context mismatch\"); "
                + "return marker; } } return new SharedGeneration();";
        Object a = first.eval(definition);
        Object b = second.eval(definition);
        first.set("instance", a);
        second.set("instance", b);
        check(a.getClass() != b.getClass(), "same simple name has separate classes across managers");
        check(a.getClass().getClassLoader() != b.getClass().getClassLoader(), "same simple name has separate loaders");
        equal("SharedGeneration", a.getClass().getName(), "first simple name");
        equal(a.getClass().getName(), b.getClass().getName(), "both interpreters use same binary name");
        equal("first", first.eval("return instance.value();"), "first class static namespace stays isolated");
        equal("second", second.eval("return instance.value();"), "second class static namespace stays isolated");
        equal(null, PluginContext.current(), "interpreter context restored");
        System.out.println("PASS same_simple_name interpreter_classes=2 independent_loaders=2 contexts_isolated=true");
    }

    private static void redefinitionAndReload() throws Exception {
        Interpreter interpreter = interpreter();
        BshClassManager manager = interpreter.getClassManager();
        equal(1, interpreter.eval("class VersionedGeneration { public int version() { return 1; } } return new VersionedGeneration().version();"), "version one");
        Class<?> first = manager.classForName("VersionedGeneration");
        Object before = memberEntry();
        equal(2, interpreter.eval("class VersionedGeneration { public int version() { return 2; } } return new VersionedGeneration().version();"), "same-name version two resolves");
        Class<?> second = manager.classForName("VersionedGeneration");
        check(first != second, "same-name definition creates replacement class");
        check(first.getClassLoader() != second.getClassLoader(), "redefinition uses replacement loader");
        check(before != memberEntry(), "same-name definition keeps global member invalidation");

        // Plain bytecode has no one-shot scripted static-This initialization context.
        // It verifies reload class-source selection without altering that existing behavior.
        Class<?> plainFirst = manager.defineClass("PlainGeneration", plainCode("PlainGeneration", 1));
        equal(1, plainVersion(plainFirst), "plain first version");
        before = memberEntry();
        Class<?> plainSecond = manager.defineClass("PlainGeneration", plainCode("PlainGeneration", 2));
        equal(2, plainVersion(plainSecond), "plain same-name definition resolves newest source");
        check(before != memberEntry(), "plain redefinition keeps global invalidation");
        before = memberEntry();
        manager.reloadClasses(new String[] {"PlainGeneration"});
        Class<?> reloaded = manager.classForName("PlainGeneration");
        check(plainSecond != reloaded, "explicit reload replaces class");
        check(before != memberEntry(), "explicit reload keeps global member invalidation");
        equal(2, plainVersion(reloaded), "explicit reload resolves latest bytecode source");
        System.out.println("PASS same_name_redefine global_invalidations=1 latest_version=2 explicit_reload global_invalidations=1 latest_version=2");
    }

    private static void existingNameGuards() throws Exception {
        Interpreter interpreter = interpreter();
        BshClassManager manager = interpreter.getClassManager();
        manager.cacheClassInfo("PositiveGeneration", Sentinel.class);
        Object before = memberEntry();
        equal(3, plainVersion(manager.defineClass("PositiveGeneration", plainCode("PositiveGeneration", 3))), "positive name replacement resolves");
        check(before != memberEntry(), "existing positive name uses reload invalidation");

        // This entry has no base class source, overlay mapping or absolute lookup cache.
        manager.loadGeneratedClass("DirectGeneration", plainCode("DirectGeneration", 1));
        before = memberEntry();
        equal(4, plainVersion(manager.defineClass("DirectGeneration", plainCode("DirectGeneration", 4))), "direct-loaded name replacement resolves");
        check(before != memberEntry(), "direct-loaded name uses reload invalidation");

        interpreter.eval("class AssociatedGeneration { public int version() { return 1; } }");
        Class<?> associated = manager.classForName("AssociatedGeneration");
        manager.associateClass(associated);
        manager.setClassPath(new URL[0]);
        manager.absoluteClassCache.clear();
        before = memberEntry();
        Class<?> replaced = manager.defineClass("AssociatedGeneration", plainCode("AssociatedGeneration", 5));
        equal(5, plainVersion(replaced), "previously associated name replacement resolves");
        check(before != memberEntry(), "name retained after classpath reset uses reload invalidation");
        System.out.println("PASS existing_name_guards positive=true direct_generated=true classpath_reset_association=true");
    }

    public static void main(String[] args) throws Exception {
        int expectedInvalidations = args.length == 0 ? 0 : Integer.parseInt(args[0]);
        anonymousIsolation(expectedInvalidations);
        if (expectedInvalidations != 0) {
            System.out.println("PASS pre-fix invalidation reproduction: " + checks + " assertions");
            return;
        }
        freshNameVisibility();
        interpreterPartition();
        redefinitionAndReload();
        existingNameGuards();
        System.out.println("PASS generation isolated regression: " + checks + " assertions");
    }
}
