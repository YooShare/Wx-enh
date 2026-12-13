package bsh;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Executes the real parser/factories, weak registry, assignment, conversion and callback path. */
public final class LambdaConcurrencyFixture {
    public interface IntOp { int apply(int value); }
    public interface IntMaker { Value make(int value); }
    public interface WrapperOp { int apply(int value); }
    public static final class Value {
        public final int value;
        public Value(int value) { this.value = value; }
        public int add(int argument) { return value + argument; }
    }

    private static final AtomicInteger checks = new AtomicInteger();
    private static final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
    private static final List<BshLambda> retained = Collections.synchronizedList(new ArrayList<>());
    private static final Set<String> names = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger duplicateNames = new AtomicInteger();
    private static final AtomicInteger successfulInvocations = new AtomicInteger();

    private static void check(boolean value, String message) {
        checks.incrementAndGet();
        if (!value) throw new AssertionError(message);
    }

    public static int triple(int value) { return value * 3; }

    private static BshLambda remember(Object value) {
        check(value instanceof BshLambda, "parser returns real BshLambda: " + value);
        BshLambda lambda = (BshLambda) value;
        retained.add(lambda); // Prevent GC from making lost-entry checks ambiguous.
        if (!names.add(lambda.dummyType.getName())) duplicateNames.incrementAndGet();
        return lambda;
    }

    private static void exercise(Interpreter interpreter, int worker, int iteration) throws Exception {
        int offset = worker * 1000 + iteration;
        interpreter.set("offset", offset);
        interpreter.set("target", new Value(offset));
        BshLambda lambda = remember(interpreter.eval("return (int value) -> value + offset;"));
        interpreter.set("offset", offset + 999999);
        check(Types.isAssignable(lambda.dummyType, IntOp.class, Types.BSH_ASSIGNABLE),
                "capturing lambda is assignable");
        check(!BshLambda.isAssignable(lambda.dummyType, Runnable.class, Types.BSH_ASSIGNABLE),
                "wrong arity remains rejected");
        IntOp operation = lambda.convertTo(IntOp.class);
        check(operation.apply(7) == offset + 7, "captured value is correct on real worker");
        check(operation.apply(-3) == offset - 3, "captured value remains stable");
        successfulInvocations.addAndGet(2);

        BshLambda staticRef = remember(interpreter.eval("return LambdaConcurrencyFixture::triple;"));
        check(Types.isAssignable(staticRef.dummyType, IntOp.class, Types.BSH_ASSIGNABLE),
                "static method reference is assignable");
        check(staticRef.convertTo(IntOp.class).apply(iteration) == iteration * 3,
                "static method reference returns correct value");
        successfulInvocations.incrementAndGet();

        BshLambda boundRef = remember(interpreter.eval("return target::add;"));
        interpreter.set("target", new Value(-offset - 100));
        check(Types.isAssignable(boundRef.dummyType, IntOp.class, Types.BSH_ASSIGNABLE),
                "bound method reference is assignable");
        check(boundRef.convertTo(IntOp.class).apply(5) == offset + 5,
                "bound method reference preserves target");
        successfulInvocations.incrementAndGet();

        BshLambda constructorRef = remember(interpreter.eval("return Value::new;"));
        check(Types.isAssignable(constructorRef.dummyType, IntMaker.class, Types.BSH_ASSIGNABLE),
                "constructor method reference is assignable");
        check(constructorRef.convertTo(IntMaker.class).make(offset).value == offset,
                "constructor method reference returns correct object");
        successfulInvocations.incrementAndGet();
    }

    private static void concurrentCreation(int threads, int iterations) throws Exception {
        CountDownLatch ready = new CountDownLatch(threads), start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        for (int number = 0; number < threads; number++) {
            final int worker = number;
            Thread thread = new Thread(() -> {
                Interpreter interpreter = new Interpreter();
                interpreter.setPluginContext(new PluginContext());
                ready.countDown();
                try {
                    interpreter.eval("import bsh.LambdaConcurrencyFixture; import bsh.LambdaConcurrencyFixture.Value;");
                    if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("start timed out");
                    for (int iteration = 0; iteration < iterations; iteration++) {
                        try { exercise(interpreter, worker, iteration); }
                        catch (Throwable failure) { failures.add(failure); }
                    }
                } catch (Throwable failure) { failures.add(failure); }
            }, "classic-lambda-" + number);
            thread.setDaemon(true);
            workers.add(thread);
            thread.start();
        }
        check(ready.await(10, TimeUnit.SECONDS), "all real Java workers ready");
        start.countDown();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        for (Thread worker : workers) {
            long remaining = deadline - System.nanoTime();
            if (remaining > 0) worker.join(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            if (worker.isAlive()) {
                boolean inWeakRegistry = false;
                System.out.println("STALLED_WORKER " + worker.getName() + " state=" + worker.getState());
                for (StackTraceElement frame : worker.getStackTrace()) {
                    System.out.println("  at " + frame);
                    if (frame.getClassName().startsWith("java.util.WeakHashMap")) inWeakRegistry = true;
                }
                check(!inWeakRegistry,
                        "LAMBDA_CONCURRENCY_REGRESSION: real worker stalled inside unsynchronized weak registry");
            }
            check(!worker.isAlive(), "real worker completed: " + worker.getName());
        }
        Map<String, Integer> types = new HashMap<>();
        for (Throwable failure : failures) types.merge(failure.getClass().getName(), 1, Integer::sum);
        int lost = 0;
        Field field = BshLambda.class.getDeclaredField("dummyTypesLambdas");
        field.setAccessible(true);
        Object registry = field.get(null);
        check(registry instanceof WeakHashMap, "registry keeps weak keys");
        synchronized (registry) {
            @SuppressWarnings("unchecked")
            Map<BshLambda, Class<?>> map = (Map<BshLambda, Class<?>>) registry;
            for (BshLambda lambda : retained) if (map.get(lambda) != lambda.dummyType) lost++;
        }
        System.out.println("CONCURRENCY threads=" + threads + " iterations=" + iterations
                + " retained=" + retained.size() + " uniqueNames=" + names.size()
                + " duplicateNames=" + duplicateNames.get() + " lostEntries=" + lost
                + " correctInvocations=" + successfulInvocations.get()
                + " failures=" + failures.size() + " failureTypes=" + types);
        if (!failures.isEmpty()) failures.peek().printStackTrace(System.out);
        boolean concurrencyRegression = duplicateNames.get() > 0 || lost > 0;
        for (Throwable failure : failures) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof ConcurrentModificationException) concurrencyRegression = true;
            }
        }
        check(!concurrencyRegression,
                "LAMBDA_CONCURRENCY_REGRESSION: duplicate dummy names, lost weak-map entries or concurrent modification");
        check(failures.isEmpty() && duplicateNames.get() == 0 && lost == 0
                        && retained.size() == threads * iterations * 4
                        && successfulInvocations.get() == threads * iterations * 5,
                "concurrent creation/assignment/conversion/value checks failed");
        check(names.size() == retained.size(), "every live lambda has a unique generated name");
        for (BshLambda lambda : retained) {
            Class<?> type = lambda.dummyType;
            check(BshLambda.isAssignable(type, IntOp.class, Types.BSH_ASSIGNABLE)
                            || BshLambda.isAssignable(type, IntMaker.class, Types.BSH_ASSIGNABLE),
                    "every retained lambda remains discoverable after concurrent writes");
        }
    }

    private static void wrapperCache(int threads) throws Exception {
        CyclicBarrier start = new CyclicBarrier(threads);
        Set<Class<?>> classes = ConcurrentHashMap.newKeySet();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        List<Thread> workers = new ArrayList<>();
        for (int number = 0; number < threads; number++) {
            Thread thread = new Thread(() -> {
                try {
                    start.await(10, TimeUnit.SECONDS);
                    for (int count = 0; count < 30; count++) classes.add(BshLambda.getClassForFI(WrapperOp.class));
                } catch (Throwable error) { failure.compareAndSet(null, error); }
            }, "classic-lambda-wrapper-" + number);
            thread.setDaemon(true);
            workers.add(thread);
            thread.start();
        }
        for (Thread worker : workers) { worker.join(15000); check(!worker.isAlive(), "wrapper worker completed"); }
        check(failure.get() == null, "concurrent wrapper generation succeeds: " + failure.get());
        check(classes.size() == 1, "concurrent cache callers receive one wrapper Class: " + classes.size());
        BshLambda lambda = retained.get(0);
        WrapperOp wrapped = (WrapperOp) classes.iterator().next().getConstructor(BshLambda.class).newInstance(lambda);
        IntOp proxy = lambda.convertTo(IntOp.class);
        check(wrapped.apply(29) == proxy.apply(29), "generated cached wrapper returns the same correct value");
        System.out.println("WRAPPER_CACHE threads=" + threads + " calls=" + threads * 30 + " classes=" + classes.size());
    }

    public static void hold(CountDownLatch entered, CountDownLatch release) throws InterruptedException {
        entered.countDown();
        if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("callback release timed out");
    }

    private static void callbacksOverlap() throws Exception {
        Interpreter interpreter = new Interpreter();
        interpreter.eval("import bsh.LambdaConcurrencyFixture;");
        CountDownLatch entered = new CountDownLatch(2), release = new CountDownLatch(1);
        interpreter.set("entered", entered);
        interpreter.set("release", release);
        IntOp callback = (IntOp) interpreter.eval("return (LambdaConcurrencyFixture.IntOp) (int value) -> {"
                + " LambdaConcurrencyFixture.hold(entered, release); return value + 31; };");
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger total = new AtomicInteger();
        List<Thread> workers = new ArrayList<>();
        for (int number = 0; number < 2; number++) {
            final int argument = number;
            Thread thread = new Thread(() -> {
                try { total.addAndGet(callback.apply(argument)); }
                catch (Throwable error) { failure.compareAndSet(null, error); }
            }, "classic-lambda-overlap-" + number);
            thread.setDaemon(true);
            workers.add(thread);
            thread.start();
        }
        try {
            check(entered.await(5, TimeUnit.SECONDS), "two actual callers enter the same lambda concurrently");
            check(new Interpreter().eval("return 37;").equals(37), "evaluation proceeds during both held callbacks");
        } finally { release.countDown(); }
        for (Thread worker : workers) { worker.join(5000); check(!worker.isAlive(), "callback completes"); }
        check(failure.get() == null && total.get() == 63, "concurrent callbacks retain correct parameter values");
        System.out.println("CALLBACK_OVERLAP actualThreads=2 correctSum=" + total.get());
    }

    private static WeakReference<BshLambda> abandonedLambda(ReferenceQueue<BshLambda> queue) throws Exception {
        Interpreter interpreter = new Interpreter();
        BshLambda lambda = (BshLambda) interpreter.eval("return (int value) -> value + 1;");
        check(lambda.convertTo(IntOp.class).apply(4) == 5, "abandoned lambda works before release");
        return new WeakReference<>(lambda, queue);
    }

    private static void weakLifetime() throws Exception {
        ReferenceQueue<BshLambda> queue = new ReferenceQueue<>();
        WeakReference<BshLambda> reference = abandonedLambda(queue);
        for (int attempt = 0; attempt < 30 && reference.get() != null; attempt++) {
            System.gc();
            queue.remove(100);
        }
        check(reference.get() == null, "static registry does not retain an abandoned lambda");
        System.out.println("WEAK_LIFETIME abandoned lambda collected while retained stress lambdas stay live");
    }

    public static void main(String[] args) throws Exception {
        int threads = Integer.parseInt(args[0]), iterations = Integer.parseInt(args[1]);
        // Warm platform reflection before the start gate; measured work still creates real new lambdas.
        new Interpreter().eval("return java.lang.Math.abs(-7);");
        concurrentCreation(threads, iterations);
        wrapperCache(threads);
        callbacksOverlap();
        weakLifetime();
        System.out.println("PASS classic lambda concurrency: " + checks.get() + " assertions");
    }
}
