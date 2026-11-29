package h.Hchat.utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Collects the actual API's error objects, including reflective cause chains. */
public final class HLog {
    public static final List<Entry> errors = Collections.synchronizedList(new ArrayList<>());
    public static void e(String message, Throwable failure) { errors.add(new Entry(message, failure)); }
    public static void e(String message) { e(message, null); }
    public static void reset() { errors.clear(); }
    public static final class Entry {
        public final String message;
        public final Throwable failure;
        public Entry(String message, Throwable failure) {
            this.message = message;
            this.failure = failure;
        }
    }
}
