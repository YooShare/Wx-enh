package android.os;

/** Only the dedicated fixture timer thread owns this synthetic main looper. */
public final class Looper {
    private static final Looper MAIN = new Looper();
    private static final ThreadLocal<Looper> CURRENT = new ThreadLocal<>();
    private volatile Thread thread;

    private Looper() {}
    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() { return CURRENT.get(); }
    public Thread getThread() { return thread; }

    public static synchronized void bindMainThreadForFixture() {
        if (MAIN.thread != null && MAIN.thread != Thread.currentThread())
            throw new AssertionError("Synthetic main looper already bound");
        MAIN.thread = Thread.currentThread();
        CURRENT.set(MAIN);
    }
}
