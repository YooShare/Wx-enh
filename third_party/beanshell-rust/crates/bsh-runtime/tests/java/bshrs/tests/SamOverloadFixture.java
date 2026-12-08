package bshrs.tests;

import java.io.File;
import java.util.function.Consumer;

/** Local-only interfaces for Rust interpreter overload regressions. No I/O. */
public final class SamOverloadFixture {
    private SamOverloadFixture() { }

    public interface DownloadCallback {
        void onSuccess(File file);
        void onError(Exception error);
    }

    public interface HttpCallback {
        void onSuccess(int status, String body);
        void onError(Exception error);
    }

    public interface OtherConsumer {
        void onValue(Object value);
    }

    public interface Marker { }

    public interface NumberSource { Number get(); }
    public interface IntegerSource { Integer get(); }
    public interface CovariantSource extends NumberSource, IntegerSource { }

    public static String consumer(Consumer<Object> callback) {
        callback.accept("java");
        return "java-consumer";
    }

    public static String callback(DownloadCallback callback) {
        callback.onSuccess(null);
        callback.onError(new Exception("fixture"));
        return "java-callback";
    }
}
