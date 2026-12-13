package bsh;

import bsh.loader.BshLoaderHelper;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TimerTask;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntSupplier;

/** Synthetic scripts only; parser, generator, class manager, This and PluginContext are production. */
public final class GeneratedCallbackFixture {
    private static int checks;
    private static final String OLD = "(Ljava/lang/String;[Ljava/lang/Object;Z)Ljava/lang/Object;";
    private static final String NEW = "(Ljava/lang/String;[Ljava/lang/Object;ZZ)Ljava/lang/Object;";
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static void equal(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + ": expected " + expected + ", got " + actual);
    }
    interface Action { void run() throws Throwable; }
    private static Throwable failure(Action action, String message) throws Throwable {
        try { action.run(); } catch (Throwable error) {
            if (error instanceof InvocationTargetException) error = error.getCause();
            check(true, message);
            return error;
        }
        throw new AssertionError("Expected propagation: " + message);
    }
    private static void root(Throwable expected, Action action, String message) throws Throwable {
        Throwable error = failure(action, message);
        check(PluginContext.callbackCause(error) == expected, message + ": " + error);
        equal(null, PluginContext.current(), message + " restores context");
    }

    public abstract static class CallbackBase {
        public abstract void dispatch();
        public abstract int dispatch(int value);
        public abstract String dispatch(String value);
        public abstract void checked() throws IOException;
        protected abstract void protectedCallback();
        public final void callProtected() { protectedCallback(); }
    }
    public interface CheckedCallback { void call() throws IOException; }
    public static void callNow(TimerTask callback) { callback.run(); }
    public static void observe(PluginContext owner, AtomicInteger calls) {
        if (PluginContext.current() != owner) throw new AssertionError("wrong callback context");
        calls.incrementAndGet();
    }
    public static void hold(CountDownLatch entered, CountDownLatch release) throws InterruptedException {
        entered.countDown();
        if (!release.await(8, TimeUnit.SECONDS)) throw new AssertionError("worker release timeout");
    }

    private static class Engine {
        final Interpreter interpreter;
        final PluginContext context;
        final AtomicInteger calls = new AtomicInteger();
        final List<Throwable> errors = new ArrayList<>();
        final RuntimeException runtime = new IllegalArgumentException("generated-runtime");
        final Error fatal = new AssertionError("generated-fatal");
        final IOException checked = new IOException("generated-checked");
        Engine() throws Exception { this(new Interpreter(), new PluginContext()); }
        Engine(Interpreter interpreter, PluginContext context) throws Exception {
            this.interpreter = interpreter;
            this.context = context;
            interpreter.setPluginContext(context);
            context.setCallbackErrorHandler((name, error) -> errors.add(error));
            interpreter.set("ownerContext", context);
            interpreter.set("calls", calls);
            interpreter.set("runtimeFailure", runtime);
            interpreter.set("fatalFailure", fatal);
            interpreter.set("checkedFailure", checked);
            interpreter.eval("import bsh.GeneratedCallbackFixture; import java.util.TimerTask;");
        }
        TimerTask timer(String body) throws EvalError {
            return (TimerTask) interpreter.eval("return new TimerTask() { public void run() { " + body + " } };");
        }
        CallbackBase base(String voidBody, String intBody, String checkedBody) throws EvalError {
            return (CallbackBase) interpreter.eval("return new GeneratedCallbackFixture.CallbackBase() { "
                    + "public void dispatch() { " + voidBody + " } "
                    + "public int dispatch(int value) { " + intBody + " } "
                    + "public String dispatch(String value) { return \"text:\" + value; } "
                    + "public void checked() { " + checkedBody + " } "
                    + "protected void protectedCallback() { GeneratedCallbackFixture.observe(ownerContext, calls); } };");
        }
    }

    private static void skipAttributes(DataInputStream input) throws IOException {
        int count = input.readUnsignedShort();
        for (int i = 0; i < count; i++) { input.readUnsignedShort(); input.skipNBytes(input.readInt()); }
    }

    private static void bytecode(Class<?> type, boolean unfixed) throws IOException {
        byte[] bytes = BshLoaderHelper.generated.get(type.getName());
        check(bytes != null, "actual generated class bytes recorded");
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
        equal(0xcafebabe, input.readInt(), "generated class file magic");
        input.skipNBytes(4);
        Object[] pool = new Object[input.readUnsignedShort()];
        int[] tags = new int[pool.length];
        for (int i = 1; i < pool.length; i++) {
            int tag = tags[i] = input.readUnsignedByte();
            switch (tag) {
                case 1: pool[i] = input.readUTF(); break;
                case 3: case 4: input.skipNBytes(4); break;
                case 5: case 6: input.skipNBytes(8); i++; break;
                case 7: case 8: case 16: pool[i] = input.readUnsignedShort(); break;
                case 9: case 10: case 11: case 12: case 18:
                    pool[i] = new int[] {input.readUnsignedShort(), input.readUnsignedShort()}; break;
                case 15: input.skipNBytes(3); break;
                default: throw new IOException("unexpected constant pool tag " + tag);
            }
        }
        input.skipNBytes(6);
        input.skipNBytes(2L * input.readUnsignedShort());
        int fields = input.readUnsignedShort();
        for (int i = 0; i < fields; i++) { input.skipNBytes(6); skipAttributes(input); }
        int methods = input.readUnsignedShort(), stubs = 0;
        for (int i = 0; i < methods; i++) {
            input.readUnsignedShort();
            String name = (String) pool[input.readUnsignedShort()];
            String descriptor = (String) pool[input.readUnsignedShort()];
            int attributes = input.readUnsignedShort();
            for (int attr = 0; attr < attributes; attr++) {
                String attribute = (String) pool[input.readUnsignedShort()];
                byte[] data = input.readNBytes(input.readInt());
                if (!attribute.equals("Code")) continue;
                DataInputStream codeInput = new DataInputStream(new ByteArrayInputStream(data));
                codeInput.skipNBytes(4);
                byte[] code = codeInput.readNBytes(codeInput.readInt());
                for (int offset = 1; offset < code.length - 2; offset++) {
                    if ((code[offset] & 255) != 182) continue;
                    int index = (code[offset + 1] & 255) * 256 + (code[offset + 2] & 255);
                    if (index >= pool.length || tags[index] != 10) continue;
                    int[] reference = (int[]) pool[index];
                    if (!pool[(int) pool[reference[0]]].equals("bsh/This")) continue;
                    int[] member = (int[]) pool[reference[1]];
                    if (!pool[member[0]].equals("invokeMethod")) continue;
                    stubs++;
                    equal(unfixed ? OLD : NEW, pool[member[1]], name + descriptor + " delegates to callback entry");
                    if (!unfixed) equal(descriptor.endsWith(")V") ? 4 : 3, (int) code[offset - 1],
                            name + descriptor + " passes its actual void return type");
                }
            }
        }
        check(stubs > 0, "real generated delegator visited");
    }

    private static void baseline() throws Throwable {
        Engine engine = new Engine();
        TimerTask timer = engine.timer("GeneratedCallbackFixture.observe(ownerContext, calls);");
        timer.run();
        equal(1, engine.calls.get(), "baseline real TimerTask invokes script");
        bytecode(timer.getClass(), true);
        engine.context.close();
        Throwable error = failure(timer::run, "original late void escapes to host");
        check(error instanceof EvalException, "late void originally wraps closed entry in EvalException");
        check(PluginContext.callbackCause(error) instanceof IllegalStateException, "late void root is closed context");
        equal(1, engine.calls.get(), "closed callback does not execute script");
        System.out.println("PASS unfixed reproduction: real TimerTask late void throws EvalException -> IllegalStateException");
    }

    private static void generatedBoundaries() throws Throwable {
        Engine engine = new Engine();
        TimerTask good = engine.timer("GeneratedCallbackFixture.observe(ownerContext, calls);");
        good.run();
        equal(1, engine.calls.get(), "active generated TimerTask runs");
        equal(null, PluginContext.current(), "TimerTask restores empty context");
        PluginContext previous = new PluginContext();
        try (PluginContext.Scope ignored = PluginContext.enter(previous)) {
            good.run();
            check(PluginContext.current() == previous, "callback restores another plugin context");
        }
        CallbackBase base = engine.base("GeneratedCallbackFixture.observe(ownerContext, calls);", "return value + 7;", "throw checkedFailure;");
        base.dispatch(); base.callProtected();
        equal(4, engine.calls.get(), "void and protected parent stubs execute");
        equal(12, base.dispatch(5), "primitive overloaded callback unwrapped");
        equal("text:x", base.dispatch("x"), "reference overloaded callback returned");
        bytecode(good.getClass(), false);
        bytecode(base.getClass(), false);

        TimerTask bad = engine.timer("throw runtimeFailure;");
        int count = engine.errors.size();
        bad.run();
        equal(count + 1, engine.errors.size(), "external generated void reports exactly once");
        check(engine.errors.get(count) == engine.runtime, "generated void reports original runtime root");
        TimerTask evalBad = engine.timer("int impossible = \"not an int\";");
        count = engine.errors.size();
        evalBad.run();
        equal(count + 1, engine.errors.size(), "external generated void evaluation error isolated and reported once");
        check(PluginContext.isolatedVoidFailure(engine.errors.get(count)), "evaluation error is an isolatable script failure");
        TimerTask fatal = engine.timer("throw fatalFailure;");
        count = engine.errors.size();
        check(failure(fatal::run, "generated Error propagates") == engine.fatal, "generated Error remains exact object");
        equal(count + 1, engine.errors.size(), "generated Error reported once");
        root(engine.checked, base::checked, "generated checked exception remains in EvalException chain");
        CallbackBase nonvoidBad = engine.base("throw runtimeFailure;", "throw runtimeFailure;", "throw checkedFailure;");
        root(engine.runtime, () -> nonvoidBad.dispatch(1), "external nonvoid runtime propagates");

        engine.interpreter.set("badTimer", bad);
        count = engine.errors.size();
        root(engine.runtime, () -> engine.interpreter.eval("GeneratedCallbackFixture.callNow(badTimer);"), "synchronous Java-to-generated-void call propagates");
        equal(count + 1, engine.errors.size(), "synchronous generated failure reports once");
        equal(true, engine.interpreter.eval("try { GeneratedCallbackFixture.callNow(badTimer); } catch (IllegalArgumentException e) { return e == runtimeFailure; } return false;"), "script can catch synchronous runtime failure");
        engine.interpreter.set("checkedBase", base);
        equal(true, engine.interpreter.eval("try { checkedBase.checked(); } catch (java.io.IOException e) { return e == checkedFailure; } return false;"), "script can catch checked generated failure");
        engine.interpreter.set("fatalTimer", fatal);
        equal(true, engine.interpreter.eval("try { GeneratedCallbackFixture.callNow(fatalTimer); } catch (AssertionError e) { return e == fatalFailure; } return false;"), "script can catch generated Error");

        This ths = Reflect.getClassInstanceThis(base, base.getClass().getSimpleName());
        Method legacy = This.class.getMethod("invokeMethod", String.class, Object[].class, boolean.class);
        equal(Object.class, legacy.getReturnType(), "old triple API signature retained");
        equal(10, ths.invokeMethod("dispatch", new Object[] {new Primitive(3)}, true), "old triple API unwraps primitive return");
        This badThis = Reflect.getClassInstanceThis(nonvoidBad, nonvoidBad.getClass().getSimpleName());
        root(engine.runtime, () -> badThis.invokeMethod("dispatch", Reflect.ZERO_ARGS, true), "old triple does not gain external void isolation");
        engine.context.close();
        count = engine.errors.size();
        int calls = engine.calls.get();
        good.run(); bad.run(); fatal.run(); base.dispatch(); base.callProtected(); base.checked();
        equal(calls, engine.calls.get(), "late generated void callbacks do not execute");
        equal(count, engine.errors.size(), "late generated void callbacks do not log");
        check(failure(() -> base.dispatch(1), "closed primitive callback rejects") instanceof IllegalStateException, "late nonvoid primitive rejected before unbox");
        check(failure(() -> base.dispatch("x"), "closed reference callback rejects") instanceof IllegalStateException, "late nonvoid reference rejected before cast");
        Throwable oldClosed = failure(() -> ths.invokeMethod("dispatch", Reflect.ZERO_ARGS, true), "legacy triple close still rejects");
        check(oldClosed instanceof EvalException && PluginContext.callbackCause(oldClosed) instanceof IllegalStateException, "legacy triple close wrapping retained");
        equal(null, PluginContext.current(), "generated failures and close leave context clean");
        System.out.println("PASS actual TimerTask/abstract parent: void/nonvoid/protected/overloads/runtime/EvalError/Error/checked/synchronous/legacy/close");
    }

    private static void staticAndClosures() throws Throwable {
        Engine engine = new Engine();
        Class<?> type = (Class<?>) engine.interpreter.eval("class GeneratedStaticCallbacks { "
                + "public static void ping() { GeneratedCallbackFixture.observe(ownerContext, calls); } "
                + "public static int ping(int value) { return value + 9; } "
                + "public static String ping(String value) { return \"static:\" + value; } "
                + "public static void fail() { throw runtimeFailure; } } return GeneratedStaticCallbacks.class;");
        Method ping = type.getMethod("ping"), value = type.getMethod("ping", int.class), text = type.getMethod("ping", String.class);
        ping.invoke(null);
        equal(11, value.invoke(null, 2), "static primitive overload returns");
        equal("static:a", text.invoke(null, "a"), "static reference overload returns");
        type.getMethod("fail").invoke(null);
        equal(1, engine.errors.size(), "static external void runtime isolated once");
        bytecode(type, false);
        engine.interpreter.set("seen", new AtomicReference<String>());
        engine.interpreter.eval("TimerTask capture(String value) { return new TimerTask() { public void run() { seen.set(value); } }; }");
        TimerTask first = (TimerTask) engine.interpreter.eval("return capture(\"first\");");
        TimerTask second = (TimerTask) engine.interpreter.eval("return capture(\"second\");");
        first.run(); equal("first", ((AtomicReference<?>) engine.interpreter.get("seen")).get(), "first generated closure retained");
        second.run(); equal("second", ((AtomicReference<?>) engine.interpreter.get("seen")).get(), "second generated closure retained");
        first.run(); equal("first", ((AtomicReference<?>) engine.interpreter.get("seen")).get(), "later creation does not overwrite prior closure");
        check(first.getClass() != second.getClass(), "closures still use independent generated classes");
        engine.context.close();
        ping.invoke(null); type.getMethod("fail").invoke(null);
        equal(1, engine.calls.get(), "closed static void no-op");
        check(failure(() -> value.invoke(null, 2), "closed static nonvoid rejects") instanceof IllegalStateException, "static nonvoid close rejects");
        System.out.println("PASS static generated overload descriptors and independent closure instances");
    }

    /** Closes on the nested entry lookup, after the new callback precheck read an open context. */
    private static final class RaceInterpreter extends Interpreter {
        private int remaining;
        void arm() { remaining = 2; }
        @Override public PluginContext getPluginContext() {
            PluginContext context = super.getPluginContext();
            if (remaining > 0 && --remaining == 0) context.close();
            return context;
        }
    }
    private static void closeRace() throws Throwable {
        RaceInterpreter interpreter = new RaceInterpreter();
        Engine engine = new Engine(interpreter, new PluginContext());
        TimerTask timer = engine.timer("GeneratedCallbackFixture.observe(ownerContext, calls);");
        // eval creates a child interpreter. Inject only the context-read seam on
        // the real generated object's This so the exact precheck/enter race is forced.
        Reflect.getClassInstanceThis(timer, timer.getClass().getSimpleName()).declaringInterpreter = interpreter;
        interpreter.arm(); timer.run();
        check(!engine.context.isOpen(), "close raced between callback precheck and enter");
        equal(0, engine.calls.get(), "racing external void does not execute");
        equal(0, engine.errors.size(), "closed race is not logged");
        RaceInterpreter nestedInterpreter = new RaceInterpreter();
        Engine nested = new Engine(nestedInterpreter, new PluginContext());
        TimerTask nestedTimer = nested.timer("calls.incrementAndGet();");
        Reflect.getClassInstanceThis(nestedTimer, nestedTimer.getClass().getSimpleName()).declaringInterpreter = nestedInterpreter;
        try (PluginContext.Scope ignored = PluginContext.enter(nested.context)) {
            nestedInterpreter.arm();
            Throwable error = failure(nestedTimer::run, "synchronous close race propagates");
            check(PluginContext.callbackCause(error) instanceof IllegalStateException, "same-context close race not isolated");
            check(PluginContext.current() == nested.context, "same-context race keeps caller scope");
        }
        equal(null, PluginContext.current(), "race contexts restored");
        System.out.println("PASS deterministic close-versus-enter race: external void isolated; synchronous propagation retained");
    }

    private static void interfaceBoundaries() throws Throwable {
        Engine engine = new Engine();
        Runnable proxy = (Runnable) engine.interpreter.eval("return new Runnable() { public void run() { throw runtimeFailure; } };");
        Runnable lambda = (Runnable) engine.interpreter.eval("return (Runnable) () -> { throw runtimeFailure; };");
        proxy.run(); lambda.run();
        equal(2, engine.errors.size(), "existing interface and lambda external void isolation retained");
        Runnable fatal = (Runnable) engine.interpreter.eval("return new Runnable() { public void run() { throw fatalFailure; } };");
        check(failure(fatal::run, "interface Error propagates") == engine.fatal, "interface Error unchanged");
        Runnable lambdaFatal = (Runnable) engine.interpreter.eval("return (Runnable) () -> { throw fatalFailure; };");
        check(failure(lambdaFatal::run, "lambda Error propagates") == engine.fatal, "lambda Error unchanged");
        CheckedCallback checked = (CheckedCallback) engine.interpreter.eval("return new GeneratedCallbackFixture.CheckedCallback() { public void call() { throw checkedFailure; } };");
        root(engine.checked, checked::call, "existing interface checked exception propagates");
        IntSupplier result = (IntSupplier) engine.interpreter.eval("return new java.util.function.IntSupplier() { public int getAsInt() { return 41; } };");
        IntSupplier lambdaResult = (IntSupplier) engine.interpreter.eval("return (java.util.function.IntSupplier) () -> 42;");
        equal(41, result.getAsInt(), "interface nonvoid works"); equal(42, lambdaResult.getAsInt(), "lambda nonvoid works");
        engine.context.close(); proxy.run(); lambda.run(); fatal.run(); lambdaFatal.run(); checked.call();
        check(failure(result::getAsInt, "closed interface nonvoid rejects") instanceof IllegalStateException, "closed interface return unchanged");
        check(failure(lambdaResult::getAsInt, "closed lambda nonvoid rejects") instanceof IllegalStateException, "closed lambda return unchanged");
        Interpreter raw = new Interpreter();
        TimerTask rawBad = (TimerTask) raw.eval("return new java.util.TimerTask() { public void run() { throw new IllegalArgumentException(\"raw\"); } };");
        check(failure(rawBad::run, "raw interpreter legacy failure propagates") instanceof EvalException, "no-context generated callback keeps legacy wrapping");
        System.out.println("PASS existing interface/lambda runtime/Error/checked/return/close boundaries and raw interpreter compatibility");
    }

    private static void concurrentActiveClose() throws Throwable {
        Engine engine = new Engine();
        CountDownLatch entered = new CountDownLatch(2), release = new CountDownLatch(1);
        engine.interpreter.set("entered", entered); engine.interpreter.set("release", release);
        TimerTask worker = engine.timer("GeneratedCallbackFixture.observe(ownerContext, calls); GeneratedCallbackFixture.hold(entered, release); calls.incrementAndGet();");
        AtomicReference<Throwable> error = new AtomicReference<>();
        Runnable work = () -> {
            try { worker.run(); if (PluginContext.current() != null) throw new AssertionError("worker context leaked"); }
            catch (Throwable failure) { error.compareAndSet(null, failure); }
        };
        Thread first = new Thread(work, "generated-callback-1"), second = new Thread(work, "generated-callback-2");
        first.setDaemon(true); second.setDaemon(true); first.start(); second.start();
        try {
            check(entered.await(4, TimeUnit.SECONDS), "two real Java threads enter the same generated callback");
            equal(37, engine.interpreter.eval("return 37;"), "foreground eval progresses during callbacks");
            engine.context.close(); worker.run();
            equal(2, engine.calls.get(), "late callback no-op while already active callbacks remain blocked");
        } finally {
            release.countDown(); first.join(4000); second.join(4000);
        }
        check(!first.isAlive() && !second.isAlive(), "active callbacks complete after close");
        check(error.get() == null, "active callbacks propagate no unexpected failure: " + error.get());
        equal(4, engine.calls.get(), "both already-entered callbacks finish naturally");
        equal(null, PluginContext.current(), "main context remains clean");
        System.out.println("PASS concurrent generated callbacks=2; foreground eval progresses; close skips late callback and lets active callbacks finish");
    }

    public static void main(String[] args) throws Throwable {
        if (args.length != 0 && args[0].equals("--expect-unfixed")) baseline();
        else {
            generatedBoundaries(); staticAndClosures(); closeRace(); interfaceBoundaries(); concurrentActiveClose();
        }
        System.out.println("PASS classic generated callbacks: " + checks + " assertions");
    }
}
