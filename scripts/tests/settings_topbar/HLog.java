package dev.yoo.utils;

public final class HLog {
    public static int errors;
    public static String lastMessage;
    public static Throwable lastError;

    public static void e(String message, Throwable error) {
        errors++;
        lastMessage = message;
        lastError = error;
    }

    public static void reset() {
        errors = 0;
        lastMessage = null;
        lastError = null;
    }
}
