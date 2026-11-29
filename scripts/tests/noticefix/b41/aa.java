package b41;

/** Distinct generated time makes accidental clock usage by insertAt observable. */
public final class aa {
    public static long generatedTime = 1800000000999L;
    public static int calls;
    public static String lastTalker;
    public static long lastSeconds;
    public static long n(String talker, long seconds) {
        calls++;
        lastTalker = talker;
        lastSeconds = seconds;
        return generatedTime;
    }
    public static void reset() {
        generatedTime = 1800000000999L;
        calls = 0;
        lastTalker = null;
        lastSeconds = 0L;
    }
}
