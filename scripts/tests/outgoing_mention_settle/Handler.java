package android.os;

import java.util.*;

/** Deterministic finite virtual clock: never sleeps or executes a not-yet-due task. */
public final class Handler {
    private static final int MAX_QUEUED = 512, MAX_FIRED_PER_ADVANCE = 512;
    private static final long MAX_ADVANCE = 1_000_000L;
    private static final PriorityQueue<Entry> QUEUE = new PriorityQueue<>(
            Comparator.comparingLong((Entry e) -> e.due).thenComparingLong(e -> e.sequence));
    private static final List<Long> DELAYS = new ArrayList<>();
    private static long now, sequence;
    private static int removed, fired;
    private static boolean timerWasMainLike;
    private final Looper looper;

    private static final class Entry {
        final Handler owner;
        final Runnable runnable;
        final long due, sequence;
        Entry(Handler owner, Runnable runnable, long due, long sequence) {
            this.owner=owner; this.runnable=runnable; this.due=due; this.sequence=sequence;
        }
    }

    public Handler(Looper looper) {
        if (looper != Looper.getMainLooper()) throw new AssertionError("Unexpected fixture looper");
        this.looper=looper;
    }
    public boolean postDelayed(Runnable runnable, long delay) {
        Objects.requireNonNull(runnable);
        if (delay < 0 || delay > MAX_ADVANCE) throw new AssertionError("Unbounded fixture delay");
        synchronized (QUEUE) {
            if (QUEUE.size() >= MAX_QUEUED) throw new AssertionError("Fixture timer bound exceeded");
            DELAYS.add(delay);
            QUEUE.add(new Entry(this, runnable, Math.addExact(now,delay), ++sequence));
        }
        return true;
    }
    public void removeCallbacks(Runnable runnable) {
        synchronized (QUEUE) {
            int before=QUEUE.size();
            QUEUE.removeIf(e -> e.owner==this && e.runnable==runnable);
            removed += before-QUEUE.size();
        }
    }
    private static void requireTimerThread() {
        if (Looper.myLooper()!=Looper.getMainLooper()
                || Thread.currentThread()!=Looper.getMainLooper().getThread())
            throw new AssertionError("Virtual time must advance on the main-like timer thread");
    }
    private static void advanceTime(long delta) {
        requireTimerThread();
        if (delta<0 || delta>MAX_ADVANCE) throw new AssertionError("Unbounded fixture advance");
        synchronized (QUEUE) { now=Math.addExact(now,delta); }
    }
    public static void advanceBy(long delta) {
        advanceTime(delta);
        int count=0;
        while (true) {
            Entry next;
            synchronized (QUEUE) {
                next=QUEUE.peek();
                if (next==null || next.due>now) return;
                QUEUE.remove();
            }
            if (++count>MAX_FIRED_PER_ADVANCE) throw new AssertionError("Virtual callback bound exceeded");
            runEntry(next);
        }
    }
    private static void runEntry(Entry entry) {
        requireTimerThread();
        if (entry.owner.looper!=Looper.myLooper()) throw new AssertionError("Wrong timer looper");
        synchronized (QUEUE) { fired++; timerWasMainLike=true; }
        entry.runnable.run();
    }
    /** Model a Handler task dequeued before clear, but invoked only after clear. */
    public static Runnable dequeueDueForFixture(long delta) {
        advanceTime(delta);
        final Entry next;
        synchronized (QUEUE) {
            next=QUEUE.peek();
            if (next==null || next.due>now) throw new AssertionError("No due fixture task");
            QUEUE.remove();
        }
        return () -> runEntry(next);
    }
    public static List<Runnable> pendingForFixture() {
        synchronized (QUEUE) {
            List<Runnable> result=new ArrayList<>();
            for (Entry entry:QUEUE) result.add(entry.runnable);
            return List.copyOf(result);
        }
    }
    public static List<Long> delaysForFixture() { synchronized (QUEUE) { return List.copyOf(DELAYS); } }
    public static long nowForFixture() { synchronized (QUEUE) { return now; } }
    public static int removedForFixture() { synchronized (QUEUE) { return removed; } }
    public static int firedForFixture() { synchronized (QUEUE) { return fired; } }
    public static boolean wasMainLikeForFixture() { synchronized (QUEUE) { return timerWasMainLike; } }
    public static void resetForFixture() {
        synchronized (QUEUE) {
            // Do not hide a production cancellation failure by clearing this queue.
            if (!QUEUE.isEmpty()) throw new AssertionError("Production left pending timer tasks");
            now=0; sequence=0; removed=0; fired=0; timerWasMainLike=false; DELAYS.clear();
        }
    }
}
