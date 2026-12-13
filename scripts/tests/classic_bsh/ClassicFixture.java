import bsh.Interpreter;
import bsh.ScriptSyntaxValidator;
import dev.yoo.hooks.items.script.engine.ClassicScriptInterpreter;
import dev.yoo.hooks.items.script.engine.ClassicScriptSnapshot;
import dev.yoo.hooks.items.script.engine.RustScriptSnapshot;
import dev.yoo.hooks.items.script.engine.preprocess.YooNamespacePreprocess;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

public final class ClassicFixture {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static void equal(Object expected, Object actual, String message) {
        check(java.util.Objects.equals(expected, actual), message + ": " + actual);
    }
    interface Action { void run() throws Exception; }
    interface Dangerous { void run() throws Throwable; }
    private static void rejects(Action action, String fragment) throws Exception {
        try { action.run(); } catch (Exception error) {
            check(error.toString().contains(fragment), "expected " + fragment + ", got " + error);
            return;
        }
        throw new AssertionError("did not reject: " + fragment);
    }
    private static void propagatesError(Dangerous action) throws Exception {
        try { action.run(); }
        catch (AssertionError expected) { check(true, "VM Error propagates through callback"); return; }
        catch (Throwable error) { throw new AssertionError("Wrong callback exception", error); }
        throw new AssertionError("callback swallowed VM Error");
    }
    public static void invokeNow(Runnable callback) { callback.run(); }
    public static class ProtectedBase {
        protected String decorate(String value) { return "base:" + value; }
        public String call(String value) { return decorate(value); }
    }
    public static void hold(CountDownLatch entered, CountDownLatch release) throws InterruptedException {
        entered.countDown();
        if (!release.await(8, TimeUnit.SECONDS)) throw new AssertionError("fixture worker was not released");
    }
    private static Thread start(Runnable callback, String name, AtomicReference<Throwable> failure) {
        Thread thread = new Thread(() -> {
            try { callback.run(); } catch (Throwable error) { failure.compareAndSet(null, error); }
        }, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    public static void main(String[] args) throws Exception {
        Path base = Files.createTempDirectory(Path.of("."), "classic-fixture-").toAbsolutePath().normalize();
        try (ClassicScriptInterpreter engine = new ClassicScriptInterpreter()) {
            equal("classic", engine.engineId(), "engine id");
            check(engine.scriptObject() instanceof Interpreter, "real classic interpreter binding");
            check(engine.get("__yoo_interpreter") == engine.scriptObject(), "raw binding");
            check(engine.get("__hchat_interpreter") == engine.scriptObject(), "raw legacy binding");
            engine.set("__hchat_test", "alias");
            equal("alias", engine.get("__yoo_test"), "reserved alias mirror");
            engine.unset("__yoo_test");
            equal(null, engine.get("__hchat_test"), "reserved alias unset");
            engine.set("bsh.cwd", base.toString());
            engine.set("pluginDir", base.toString());
            equal(base.toString(), engine.eval("return pluginDir.getAbsolutePath();"), "absolute String File method");
            equal(base.toString(), engine.eval("return pluginDir.absolutePath;"), "absolute String File property");
            equal(base.toString().length(), engine.eval("return pluginDir.length();"), "real String method wins over File.length");
            equal(base.toString() + "-data", engine.eval("return pluginDir.concat(\"-data\");"), "String remains String");
            rejects(() -> engine.eval("return \"relative/path\".getAbsolutePath();"), "Error in method invocation");
            rejects(() -> new Interpreter().eval("return \"/raw/path\".getAbsolutePath();"), "Error in method invocation");
            equal("current-api", engine.eval("import h.Hchat.FixtureApi; return FixtureApi.value();"), "legacy import");
            equal(dev.yoo.FixtureApi.class, engine.eval("return Class.forName(\"h.Hchat.FixtureApi\");"), "Class.forName argument");
            engine.set("fixtureLoader", ClassicFixture.class.getClassLoader());
            equal(dev.yoo.FixtureApi.class, engine.eval("return fixtureLoader.loadClass(\"dev.wxenh.FixtureApi\");"), "ClassLoader argument");
            equal(dev.yoo.FixtureApi.class, engine.eval("import de.robv.android.xposed.XposedHelpers; return XposedHelpers.findClass(\"h.Hchat.FixtureApi\", fixtureLoader);"), "XposedHelpers source and class argument");
            equal("h.Hchat.FixtureApi", engine.eval("return \"h.Hchat.FixtureApi\";"), "ordinary class-name String unchanged");
            equal(null, engine.eval("return XposedHelpers.findClassIfExists(\"de.robv.android.xposed.UnknownClass\", fixtureLoader);"), "unknown Xposed owner not fabricated");
            equal(3, engine.eval("return new ArrayList(Arrays.asList(1, 2, 3)).size();"), "upstream default imports");

            Path sourced = base.resolve("source.java");
            String source = "import h.Hchat.FixtureApi; return FixtureApi.value();";
            Files.writeString(sourced, source, StandardCharsets.UTF_8);
            equal("current-api", engine.source("source.java"), "adapter source");
            equal("current-api", engine.eval("return source(\"source.java\");"), "nested source bridge");
            equal(source, Files.readString(sourced), "source file unchanged");
            equal("current-api", engine.scriptObject().eval("import dev.wxenh.FixtureApi; return FixtureApi.value();"), "raw eval namespace gate");
            equal("current-api", engine.scriptObject().source(sourced.toFile()), "raw source namespace gate");

            ProtectedBase anonymous = (ProtectedBase) engine.eval("return new ClassicFixture.ProtectedBase() { protected String decorate(String value) { return \"anonymous:\" + value; } }; ");
            equal("anonymous:x", anonymous.call("x"), "protected anonymous override");
            equal("named:x", engine.eval("class ClassicNamed extends ClassicFixture.ProtectedBase { protected String decorate(String value) { return \"named:\" + value; } } return new ClassicNamed().call(\"x\");"), "implicit default constructor and named override");
            equal(9, engine.eval("int add(int a, int b = 4) { return a + b; } return add(5);"), "upstream default arguments");
            check(engine.methods().contains("add"), "method enumeration");

            CountDownLatch entered = new CountDownLatch(2), release = new CountDownLatch(1);
            engine.set("entered", entered); engine.set("release", release);
            Runnable worker = (Runnable) engine.eval("return new Runnable() { void run() { ClassicFixture.hold(entered, release); } }; ");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread first = start(worker, "classic-worker-1", failure), second = start(worker, "classic-worker-2", failure);
            try {
                check(entered.await(3, TimeUnit.SECONDS), "two real Java calls enter concurrently");
                long before = System.nanoTime();
                equal(37, engine.eval("return 37;"), "eval returns during long Runnable");
                check(System.nanoTime() - before < TimeUnit.SECONDS.toNanos(1), "no global callback lock");
            } finally {
                release.countDown(); first.join(3000); second.join(3000);
            }
            check(!first.isAlive() && !second.isAlive() && failure.get() == null, "concurrent Runnable completion: " + failure.get());

            Object monitor = new Object();
            CountDownLatch waiting = new CountDownLatch(2), finished = new CountDownLatch(2);
            engine.set("monitor", monitor); engine.set("waiting", waiting); engine.set("finished", finished);
            Runnable waiter = (Runnable) engine.eval("return new Runnable() { void run() { synchronized(monitor) { waiting.countDown(); monitor.wait(5000); } finished.countDown(); } }; ");
            Thread waiter1 = start(waiter, "classic-monitor-1", failure), waiter2 = start(waiter, "classic-monitor-2", failure);
            check(waiting.await(3, TimeUnit.SECONDS), "two threads reach real monitor.wait");
            engine.eval("synchronized(monitor) { if (!Thread.holdsLock(monitor)) throw new RuntimeException(\"no monitor\"); monitor.notifyAll(); }");
            check(finished.await(3, TimeUnit.SECONDS), "real monitor.notifyAll resumes both callbacks");
            waiter1.join(3000); waiter2.join(3000);
            check(failure.get() == null, "monitor workers succeed: " + failure.get());

            AtomicReference<Throwable> callbackRoot = new AtomicReference<>();
            engine.setCallbackErrorHandler((name, error) -> callbackRoot.set(error));
            Runnable bad = (Runnable) engine.eval("return new Runnable() { void run() { throw new IllegalArgumentException(\"classic-callback-root\"); } }; ");
            bad.run();
            check(callbackRoot.get() instanceof IllegalArgumentException, "TargetError root reaches handler");
            check(dev.yoo.utils.HLog.last.get() instanceof IllegalArgumentException, "callback failure logged");
            Runnable lambdaBad = (Runnable) engine.eval("return (Runnable) () -> { throw new IllegalArgumentException(\"lambda-root\"); };");
            lambdaBad.run();
            check(callbackRoot.get() instanceof IllegalArgumentException, "lambda error reaches handler");
            engine.set("badCallback", bad);
            rejects(() -> engine.eval("ClassicFixture.invokeNow(badCallback);"), "classic-callback-root");
            Runnable fatal = (Runnable) engine.eval("return new Runnable() { void run() { throw new AssertionError(\"fatal-marker\"); } };");
            propagatesError(fatal::run);
            Runnable lambdaFatal = (Runnable) engine.eval("return (Runnable) () -> { throw new AssertionError(\"lambda-fatal\"); };");
            propagatesError(lambdaFatal::run);

            engine.configurePluginDataDirectory(base.toFile());
            equal("NONE", engine.pluginDataPathStatus(), "concrete data-directory status");
            engine.set("snapshotSideEffects", new AtomicInteger());
            Path input = base.resolve("snapshot.java"), encrypted = base.resolve("script.bshc");
            Files.writeString(input, "snapshotSideEffects.incrementAndGet(); return 71;");
            SecretKey key = new SecretKeySpec(new byte[16], "AES");
            engine.compileSnapshot(input.toString(), encrypted.toString(), key);
            equal(0, ((AtomicInteger) engine.get("snapshotSideEffects")).get(), "snapshot compile does not execute source");
            byte[] encoded = Files.readAllBytes(encrypted);
            equal(71, engine.evalSnapshot(encrypted.toString(), key), "snapshot path roundtrip");
            equal(71, engine.evalSnapshot(new ByteArrayInputStream(encoded), key), "snapshot stream roundtrip");
            equal(71, engine.evalSnapshot(encoded, key), "snapshot bytes roundtrip");
            check(!Arrays.equals(encoded, ClassicScriptSnapshot.encode("snapshotSideEffects.incrementAndGet(); return 71;", key)), "random AES-GCM nonce");
            byte[] changed = encoded.clone(); changed[changed.length - 1] ^= 1;
            rejects(() -> engine.evalSnapshot(changed, key), "认证失败");
            byte[] wrong = new byte[16]; wrong[0] = 1;
            rejects(() -> engine.evalSnapshot(encoded, new SecretKeySpec(wrong, "AES")), "认证失败");
            rejects(() -> engine.evalSnapshot(RustScriptSnapshot.encode(new byte[]{1}, key), key), "不能读取 Rust");
            rejects(() -> RustScriptSnapshot.decode(encoded, key), "Rust 快照头无效");
            rejects(() -> engine.evalSnapshot(new byte[]{'B','S','H','S',1}, key), "旧 BSHS v1");
            rejects(() -> engine.evalSnapshot(Arrays.copyOf(encoded, encoded.length - 1), key), "长度无效");
            engine.scriptObject().compileSnapshot(input.toString(), encrypted.toString(), key);
            equal((byte) 'C', Files.readAllBytes(encrypted)[3], "raw compile uses engine-tagged classic format");
            equal(71, engine.scriptObject().evalSnapshot(encrypted.toString(), key), "raw snapshot dispatch");

            if (args.length > 0) {
                String scan = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
                ScriptSyntaxValidator.Result parsed = ScriptSyntaxValidator.validate(YooNamespacePreprocess.rewrite(scan));
                check(parsed.error == null, "external scan source parses without execution: " + parsed.error);
                System.out.println("PASS scan source parsed without execution (" + scan.length() + " chars)");
            }

            CountDownLatch longEntered = new CountDownLatch(1), longRelease = new CountDownLatch(1);
            engine.set("entered", longEntered); engine.set("release", longRelease);
            Thread active = start(worker, "classic-close-active", failure);
            check(longEntered.await(3, TimeUnit.SECONDS), "worker active during close");
            long beforeClose = System.nanoTime();
            engine.close();
            check(System.nanoTime() - beforeClose < TimeUnit.SECONDS.toNanos(1), "close does not wait for long callback");
            worker.run(); // A late void callback after close must not escape onto a host/UI thread.
            lambdaBad.run();
            rejects(() -> engine.eval("return 1;"), "已关闭");
            longRelease.countDown(); active.join(3000);
            check(!active.isAlive() && failure.get() == null, "in-flight callback finishes naturally");
        }
        System.out.println("PASS classic isolated regression: " + checks + " assertions");
    }
}
