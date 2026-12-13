package dev.yoo.utils;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class HLog {
    public static final AtomicInteger errors = new AtomicInteger();
    public static final AtomicReference<Throwable> last = new AtomicReference<>();
    public static void e(String message, Throwable error) { errors.incrementAndGet(); last.set(error); }
    public static void e(String message) { e(message, new RuntimeException(message)); }
}
