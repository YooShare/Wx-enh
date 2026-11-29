package dev.yoo.utils;

import java.util.ArrayList;
import java.util.List;

/** Capture the production logging boundary, including its original Throwable. */
public final class HLog {
    public static final List<String> messages = new ArrayList<>();
    public static final List<Throwable> failures = new ArrayList<>();
    public static void e(String message) { messages.add(message); }
    public static void e(String message, Throwable failure) {
        messages.add(message);
        failures.add(failure);
    }
    public static void reset() { messages.clear(); failures.clear(); }
}
