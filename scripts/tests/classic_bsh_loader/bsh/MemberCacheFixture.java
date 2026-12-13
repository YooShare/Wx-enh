package bsh;

import bsh.loader.BshLoaderHelper;
import bsh.org.objectweb.asm.ClassWriter;
import bsh.org.objectweb.asm.MethodVisitor;
import bsh.org.objectweb.asm.Opcodes;
import bsh.util.ValueReferenceMap;
import java.lang.ref.Reference;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Production core, real loader helper and generated callbacks; only converter is JVM-specific. */
public final class MemberCacheFixture {
    private static int checks;
    private static boolean initialized;

    public static final class Sentinel {
        public String ping() { return "ok"; }
    }

    public abstract static class HookBase {
        private final int seed;
        protected HookBase(int seed) { this.seed = seed; }
        protected abstract String after(String value);
        public String call(String value) { return seed + ":" + after(value); }
    }

    public static final class LazyGenerated implements GeneratedClass {
        static { initialized = true; }
        public String ping() { return "lazy"; }
    }

    public static final class InvocationHost {
        public static String consume(Object callback, int value) {
            return ((HookBase) callback).call("accepted" + value);
        }

        public static String blocking(Object callback, CountDownLatch entered,
                CountDownLatch release, String value) throws InterruptedException {
            entered.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("host release timeout");
            return ((HookBase) callback).call(value);
        }
    }

    public static PluginContext currentContext() { return PluginContext.current(); }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + ": expected " + expected + ", got " + actual);
    }

    private static Object field(Object target, Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    @SuppressWarnings("unchecked")
    private static Map<Class<?>, Reference<?>> weakMembers() throws Exception {
        Object value = field(BshClassManager.memberCache, BshClassManager.memberCache.getClass(), "unloadable");
        check(value instanceof WeakHashMap, "unloadable class keys use WeakHashMap");
        return (Map<Class<?>, Reference<?>>) value;
    }

    @SuppressWarnings("unchecked")
    private static Map<Class<?>, Reference<?>> hostMembers() throws Exception {
        return (Map<Class<?>, Reference<?>>) field(BshClassManager.memberCache, ValueReferenceMap.class, "map");
    }

    @SuppressWarnings("unchecked")
    private static Map<Reference<?>, Class<?>> hostReverse() throws Exception {
        return (Map<Reference<?>, Class<?>>) field(BshClassManager.memberCache, ValueReferenceMap.class, "reverse");
    }

    private static byte[] plainCode(String name, int version) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name.replace('.', '/'), null, "java/lang/Object", null);
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "version", "()I", null, null);
        method.visitCode();
        method.visitLdcInsn(version);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(1, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void invocationArgumentsReleased(HookBase callback) throws Exception {
        BshClassManager.MemberCache host = BshClassManager.memberCache.get(InvocationHost.class);
        Invocable consume = host.findMethod("consume", Object.class, int.class);
        check(hostMembers().get(InvocationHost.class) instanceof SoftReference, "argument fixture uses cached host member");
        check(consume != null, "host consume member found");
        equal("0:capture0:accepted7", Primitive.unwrap(consume.invoke(null, callback, 7)), "normal host call receives generated callback");
        check(consume.parameters.isEmpty(), "cached host member clears callback arguments after normal call");
        boolean failed = false;
        try {
            consume.invoke(null, callback, new Object());
        } catch (InvocationTargetException expected) {
            failed = true;
            check(expected.getCause() != null, "second argument coercion failure reported");
        }
        check(failed, "invalid second argument fails coercion after first callback collection");
        check(consume.parameters.isEmpty(), "failed coercion clears partially collected callback arguments");

        Invocable blocking = host.findMethod("blocking", Object.class, CountDownLatch.class,
                CountDownLatch.class, String.class);
        check(blocking != null, "blocking host member found");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Object> first = executor.submit(() -> Primitive.unwrap(blocking.invoke(null,
                    callback, entered, release, "blocked")));
            check(entered.await(5, TimeUnit.SECONDS), "first call entered host target");
            synchronized (blocking) {
                check(blocking.parameters.isEmpty(), "blocked invocation retains callback only in its local argument copy");
            }
            Future<Object> second = executor.submit(() -> Primitive.unwrap(blocking.invoke(null,
                    callback, new CountDownLatch(0), new CountDownLatch(0), "concurrent")));
            equal("0:capture0:concurrent", second.get(5, TimeUnit.SECONDS), "second same host member call completes while first blocked");
            check(!first.isDone(), "first call still blocked while unrelated call completes");
            synchronized (blocking) {
                check(blocking.parameters.isEmpty(), "shared collector empty after concurrent call");
            }
            release.countDown();
            equal("0:capture0:blocked", first.get(5, TimeUnit.SECONDS), "first local argument copy survives collector clear and concurrent use");
            check(blocking.parameters.isEmpty(), "shared collector empty after blocking call completion");
        } finally {
            release.countDown();
            executor.shutdownNow();
            check(executor.awaitTermination(10, TimeUnit.SECONDS), "host invocation workers stopped");
        }
        System.out.println("PASS cached_host_invocable normal_arguments_cleared=true failed_coercion_cleared=true blocked_local_copy_valid=true concurrent_call_finishes=true");
    }

    private static void cachePolicyAndNoInitialization() throws Exception {
        BshClassManager.memberCache.clear();
        Object sentinel = BshClassManager.memberCache.get(Sentinel.class);
        Object platform = BshClassManager.memberCache.get(String.class);
        check(hostMembers().get(Sentinel.class) instanceof SoftReference, "host retains soft cache");
        check(hostMembers().get(String.class) instanceof SoftReference, "platform retains soft cache");
        check(BshClassManager.memberCache.get(Sentinel.class) == sentinel, "host cache reuses live entry");
        check(BshClassManager.memberCache.get(String.class) == platform, "platform cache reuses live entry");

        Class<?> lazy = Class.forName("bsh.MemberCacheFixture$LazyGenerated", false, MemberCacheFixture.class.getClassLoader());
        check(!initialized, "marker class initially uninitialized");
        Object lazyEntry = BshClassManager.memberCache.get(lazy);
        check(!initialized, "member policy and reflection do not initialize generated class");
        check(weakMembers().get(lazy) instanceof WeakReference, "host-loaded marker class uses weak partition");
        check(weakMembers().get(lazy).get() == lazyEntry, "marker value is actual member cache");
        check(!hostMembers().containsKey(lazy) && !hostReverse().containsValue(lazy), "marker class absent from strong key and reverse maps");

        ClassLoader parent = new ClassLoader(MemberCacheFixture.class.getClassLoader()) {};
        Class<?> custom = BshLoaderHelper.getClassByCode("FixtureCustomLoader", plainCode("FixtureCustomLoader", 3), parent);
        check(!Reflect.isGeneratedClass(custom), "custom loader fixture has no generated marker");
        Object customEntry = BshClassManager.memberCache.get(custom);
        Reference<?> customReference = weakMembers().get(custom);
        check(customReference instanceof WeakReference && customReference.get() == customEntry, "nonhost class uses weak members");
        check(!hostMembers().containsKey(custom) && !hostReverse().containsValue(custom), "custom class absent from inherited strong maps");
        Class<?> changed = BshLoaderHelper.getClassByCode("FixtureCustomLoader", plainCode("FixtureCustomLoader", 4), parent);
        check(changed != custom, "same parent and name with different code have separate cache entries");
        equal(4, changed.getMethod("version").invoke(null), "changed bytecode was independently defined");
        customReference.clear();
        Object rebuilt = BshClassManager.memberCache.get(custom);
        check(rebuilt != customEntry, "weak member entry can rebuild under live class");
        equal(3, custom.getMethod("version").invoke(null), "custom class remains callable after weak member clear");
        check(BshClassManager.memberCache.get(Sentinel.class) == sentinel, "weak rebuild preserves host sentinel");
        check(BshClassManager.memberCache.remove(custom), "remove weak entry reports true");
        check(!weakMembers().containsKey(custom), "remove deletes weak partition entry");
        check(!BshClassManager.memberCache.remove(custom), "second weak removal reports false");
        check(BshClassManager.memberCache.remove(Sentinel.class), "remove host entry reports true");
        check(!hostMembers().containsKey(Sentinel.class), "remove deletes host partition entry");
        equal(weakMembers().size() + hostMembers().size(), BshClassManager.memberCache.size(), "size includes both partitions");
        BshClassManager.memberCache.clear();
        equal(0, BshClassManager.memberCache.size(), "clear empties both partitions");
        equal(0, hostReverse().size(), "clear empties inherited reverse map");
        System.out.println("PASS member_policy host_soft=true generated_weak_key_value=true nonhost_weak=true static_initialization=false remove_clear_size=true");
    }

    private static void generatedCallbacksRemainLive() throws Exception {
        Interpreter interpreter = new Interpreter();
        PluginContext owner = new PluginContext();
        interpreter.setPluginContext(owner);
        interpreter.set("owner", owner);
        interpreter.eval("import bsh.MemberCacheFixture; Object makeHook(int seed, String captured) { "
                + "return new MemberCacheFixture.HookBase(seed) { protected String after(String value) { "
                + "if (MemberCacheFixture.currentContext() != owner) throw new RuntimeException(\"wrong context\"); "
                + "return captured + \":\" + value; } }; }");
        Object sentinel = BshClassManager.memberCache.get(Sentinel.class);
        List<HookBase> callbacks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            HookBase callback = (HookBase) interpreter.eval("return makeHook(" + i + ", \"capture" + i + "\");");
            callbacks.add(callback);
            Class<?> type = callback.getClass();
            check(Reflect.isGeneratedClass(type), "callback is production generated class");
            Object members = BshClassManager.memberCache.get(type);
            Reference<?> reference = weakMembers().get(type);
            check(reference instanceof WeakReference && reference.get() == members, "generated member cache only weakly held");
            check(!hostMembers().containsKey(type) && !hostReverse().containsValue(type), "generated class has no global strong member key");
            equal(i + ":capture" + i + ":now", callback.call("now"), "constructor, capture and context preserved");
            reference.clear();
            Object rebuilt = BshClassManager.memberCache.get(type);
            check(rebuilt != members, "live callback class recreates cleared member entry");
            equal(i + ":capture" + i + ":rebuilt", callback.call("rebuilt"), "callback survives weak member rebuild");
            check(BshClassManager.memberCache.get(Sentinel.class) == sentinel, "fresh callback does not invalidate host sentinel");
            equal(null, PluginContext.current(), "callback restores context");
        }
        for (int i = callbacks.size() - 1; i >= 0; i--)
            equal(i + ":capture" + i + ":late", callbacks.get(i).call("late"), "later classes preserve earlier captures");
        invocationArgumentsReleased(callbacks.get(0));

        interpreter.eval("class LoaderCacheVersion { public int version() { return 1; } }");
        sentinel = BshClassManager.memberCache.get(Sentinel.class);
        interpreter.eval("class LoaderCacheVersion { public int version() { return 2; } }");
        check(BshClassManager.memberCache.get(Sentinel.class) != sentinel, "same-name definition keeps global invalidation");
        System.out.println("PASS live_generated_callbacks=8 captures_context_constructor=true weak_member_rebuilds=8 sentinel_invalidations=0 same_name_reload_invalidates=true");
    }

    public static void main(String[] args) throws Exception {
        cachePolicyAndNoInitialization();
        generatedCallbacksRemainLive();
        System.out.println("PASS real core plus real loader member regression: " + checks + " assertions");
    }
}
