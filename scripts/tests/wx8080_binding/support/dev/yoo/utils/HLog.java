package dev.yoo.utils;

/** Captures locator failures without Android logging. */
public final class HLog {
    public static int errors;
    public static String lastMessage;
    public static Throwable lastFailure;

    private HLog() {}

    public static void e(String message, Throwable failure) {
        errors++;
        lastMessage = message;
        lastFailure = failure;
    }
    public static void reset() {
        errors = 0;
        lastMessage = null;
        lastFailure = null;
    }
}
