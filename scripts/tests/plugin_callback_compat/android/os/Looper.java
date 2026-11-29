package android.os;
/** Public-API-shaped thread-affinity boundary only; no Android message loop is executed. */
public final class Looper {
    private static final Looper MAIN = new Looper();
    private static volatile Thread mainThread;
    private Looper() {}
    public static void installFixtureMainThread() { mainThread = Thread.currentThread(); }
    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() { return Thread.currentThread() == mainThread ? MAIN : null; }
    public Thread getThread() { return mainThread; }
}
