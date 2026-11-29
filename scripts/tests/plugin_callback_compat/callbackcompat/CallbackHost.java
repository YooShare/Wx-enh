package callbackcompat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic Java host calls only: no network, filesystem, Android dialog or contacts. */
public final class CallbackHost {
    private CallbackHost() {}
    public interface ShowListener { void onShow(Object dialog); }
    public interface CountListener { int count(int value); }
    public static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch released = new CountDownLatch(1);
        public void block() {
            entered.countDown();
            try { if (!released.await(8, TimeUnit.SECONDS)) throw new AssertionError("Synthetic gate was never released"); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
        }
        public void awaitEntered() throws Exception { if (!entered.await(3, TimeUnit.SECONDS)) throw new AssertionError("Host gate never entered"); }
        public boolean isBlocked() { return released.getCount() != 0; }
        public void release() { released.countDown(); }
    }
    public static final class Recorder {
        public final AtomicInteger hits = new AtomicInteger();
        public volatile Thread thread;
        public void hit() { thread = Thread.currentThread(); hits.incrementAndGet(); }
        public void blockThenHit(Gate gate) { gate.block(); hit(); }
    }
    public static void fire(ShowListener listener) { listener.onShow(new Object()); }
    public static int twice(CountListener listener, int value) { return listener.count(value) + listener.count(value + 1); }
}
