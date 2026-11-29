package callbackcompat;

import android.os.Looper;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import me.yun.bsh.rust.BshEngine;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/** Real production Rust JNI and Java proxy calls with deterministic host boundaries. */
public final class CallbackCompatibilityTest {
    private static final String IMPORTS = "import callbackcompat.CallbackHost.ShowListener; import callbackcompat.CallbackHost.CountListener;";
    @Before public void mainThread() { Looper.installFixtureMainThread(); }
    private static void completed(Future<?> value) throws Exception { value.get(5, TimeUnit.SECONDS); }
    private static CallbackHost.ShowListener show(RustScriptInterpreter engine, CallbackHost.Recorder recorder) {
        engine.set("recorder", recorder);
        engine.eval(IMPORTS + "ShowListener listener = new ShowListener() { public void onShow(Object d) { recorder.hit(); } };");
        return (CallbackHost.ShowListener) engine.get("listener");
    }
    private static void shutdown(ExecutorService pool) throws Exception { pool.shutdownNow(); assertTrue("Fixture threads leaked", pool.awaitTermination(5, TimeUnit.SECONDS)); }

    @Test public void idleUiOnShowRunsSynchronouslyOnOriginalThreadExactlyOnce() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            CallbackHost.Recorder recorder = new CallbackHost.Recorder();
            CallbackHost.ShowListener listener = show(engine, recorder);
            listener.onShow(new Object());listener.onShow(new Object());
            assertEquals(2, recorder.hits.get());assertSame(Thread.currentThread(), recorder.thread);
        }
    }
    @Test public void queuedUiOnShowAcquiresReleasedOwnerWithoutAnotherEvalAndKeepsUiThread() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);CallbackHost.Gate gate = new CallbackHost.Gate();
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            CallbackHost.Recorder recorder = new CallbackHost.Recorder();CallbackHost.ShowListener listener = show(engine, recorder);
            engine.set("gate",gate);
            Future<?> busy = pool.submit(() -> engine.eval("gate.block();"));gate.awaitEntered();
            Future<?> release = pool.submit(() -> { try { TimeUnit.MILLISECONDS.sleep(100); } catch (InterruptedException error) { throw new RuntimeException(error); } finally { gate.release(); } });
            listener.onShow(new Object());
            assertEquals(1,recorder.hits.get());assertSame("onShow must not be stolen by the worker's cooperative pump",Thread.currentThread(),recorder.thread);
            completed(busy);completed(release);
        } finally { gate.release();shutdown(pool); }
    }
    @Test public void busyOtherPluginDoesNotQueueIdlePluginCallback() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();CallbackHost.Gate gate = new CallbackHost.Gate();
        try (RustScriptInterpreter first = new RustScriptInterpreter(); RustScriptInterpreter second = new RustScriptInterpreter()) {
            CallbackHost.Recorder recorder = new CallbackHost.Recorder();CallbackHost.ShowListener listener = show(first,recorder);
            second.set("gate",gate);Future<?> busy = pool.submit(() -> second.eval("gate.block();"));gate.awaitEntered();
            try { listener.onShow(new Object());assertTrue("Other engine must still be blocked",gate.isBlocked());assertEquals(1,recorder.hits.get()); }
            finally { gate.release();completed(busy); }
        } finally { gate.release();shutdown(pool); }
    }
    @Test public void expiredUiRequestNeverExecutesLaterAfterOwnerBecomesIdle() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();CallbackHost.Gate gate = new CallbackHost.Gate();
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            CallbackHost.Recorder recorder = new CallbackHost.Recorder();CallbackHost.ShowListener listener = show(engine,recorder);
            engine.set("gate",gate);Future<?> busy = pool.submit(() -> engine.eval("gate.block();"));gate.awaitEntered();
            try { listener.onShow(new Object());fail("Busy uncooperative host must respect queued callback deadline"); }
            catch (RuntimeException expected) { assertTrue(expected.toString(),expected.toString().contains("timed out")); }
            finally { gate.release();completed(busy); }
            engine.eval("int afterRelease = 1;");
            assertEquals("Expired onShow cannot be replayed by a later pump",0,recorder.hits.get());
        } finally { gate.release();shutdown(pool); }
    }
    @Test public void workerRunnableJoinAndNestedCallbacksKeepExistingSemantics() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            CallbackHost.Recorder recorder = new CallbackHost.Recorder();CallbackHost.ShowListener nested = show(engine,recorder);engine.set("nested",nested);
            engine.eval("int threadHits = 0; Thread worker = new Thread(new Runnable() { public void run() { threadHits = threadHits + 1; callbackcompat.CallbackHost.fire(nested); } });worker.start();worker.join();");
            assertEquals(1,engine.get("threadHits"));assertEquals(1,recorder.hits.get());
        }
    }
    @Test public void concurrentForeignCallbacksAreClaimedOnceAndReturnTheirOwnValues() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval(IMPORTS + "int hits = 0; CountListener listener = new CountListener() { public int count(int value) { hits = hits + 1; return value * 3; } };");
            CallbackHost.CountListener listener = (CallbackHost.CountListener)engine.get("listener");
            CountDownLatch start = new CountDownLatch(1);List<Future<Integer>> results = new ArrayList<>();
            for(int i=0;i<32;i++){final int value=i;results.add(pool.submit(() -> {start.await();return listener.count(value);}));}
            start.countDown();for(int i=0;i<results.size();i++)assertEquals(i*3,(int)results.get(i).get(5,TimeUnit.SECONDS));
            assertEquals(32,engine.get("hits"));
        } finally { shutdown(pool); }
    }
    @Test public void sameThreadCrossEngineCallbackKeepsNewProxyOwnedByCorrectEngine() throws Exception {
        RustScriptInterpreter first = new RustScriptInterpreter();
        try (RustScriptInterpreter second = new RustScriptInterpreter()) {
            second.eval(IMPORTS + "int createdHits = 0; Runnable created = null; ShowListener listener = new ShowListener() { public void onShow(Object d) { created = new Runnable() { public void run() { createdHits = createdHits + 1; } }; } };");
            first.set("other",second.get("listener"));first.eval("callbackcompat.CallbackHost.fire(other);");
            Runnable created = (Runnable)second.get("created");assertNotNull(created);first.close();
            created.run();assertEquals(1,second.get("createdHits"));
        } finally { first.close(); }
    }
    @Test public void closedOwnerRejectsOldCallbacksAndNeverRecreatesRuntime() throws Exception {
        RustScriptInterpreter engine = new RustScriptInterpreter();CallbackHost.Recorder recorder = new CallbackHost.Recorder();
        CallbackHost.ShowListener listener = show(engine,recorder);engine.close();
        try { listener.onShow(new Object());fail("Callback owner closed"); } catch (IllegalStateException expected) { assertNotNull(expected.getMessage()); }
        assertEquals(0,recorder.hits.get());
    }
    @Test public void resetRejectsPreviousGenerationCallbacksButFreshCallbackWorks() throws Exception {
        try (BshEngine engine = new BshEngine()) {
            engine.enablePluginCompatibility();CallbackHost.Recorder recorder = new CallbackHost.Recorder();engine.setVariable("recorder",recorder);
            engine.evalValue(IMPORTS + "ShowListener oldListener = new ShowListener() { public void onShow(Object d) { recorder.hit(); } };");
            CallbackHost.ShowListener old = (CallbackHost.ShowListener)engine.getVariable("oldListener");engine.reset();
            try { old.onShow(new Object());fail("Old generation callback must be rejected"); } catch (RuntimeException expected) { assertNotNull(expected.getMessage()); }
            engine.setVariable("recorder",recorder);
            engine.evalValue(IMPORTS + "ShowListener fresh = new ShowListener() { public void onShow(Object d) { recorder.hit(); } };");
            ((CallbackHost.ShowListener)engine.getVariable("fresh")).onShow(new Object());assertEquals(1,recorder.hits.get());
        }
    }
    @Test public void anAlreadyRunningCallbackDoesNotBecomeAnExpiredQueuedRequest() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();CallbackHost.Gate gate = new CallbackHost.Gate();
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            CallbackHost.Recorder recorder = new CallbackHost.Recorder();engine.set("recorder",recorder);engine.set("gate",gate);
            engine.eval(IMPORTS + "ShowListener listener = new ShowListener() { public void onShow(Object d) { recorder.blockThenHit(gate); } };");
            CallbackHost.ShowListener listener = (CallbackHost.ShowListener)engine.get("listener");
            Future<?> release=pool.submit(() -> {try {gate.awaitEntered();TimeUnit.MILLISECONDS.sleep(1200);} catch(Exception error){throw new RuntimeException(error);}finally{gate.release();}});
            listener.onShow(new Object());completed(release);assertEquals(1,recorder.hits.get());assertSame(Thread.currentThread(),recorder.thread);
        } finally {gate.release();shutdown(pool);}
    }
}
